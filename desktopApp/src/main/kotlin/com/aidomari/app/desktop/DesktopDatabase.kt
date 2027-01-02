package com.aidomari.app.desktop

import com.aidomari.app.core.database.DefaultSampleData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

/**
 * Thread-safe SQLite helper for Aidomari Desktop matching the Android Room v15 schema.
 */
class DesktopDatabase(
    databaseFile: File = DesktopAppDirs.databaseFile(),
    seedSampleDataIfEmpty: Boolean = true,
) : Closeable {

    private val lock = Any()
    private val connection: Connection
    private val _changeVersion = MutableStateFlow(0L)
    val changeVersion: StateFlow<Long> = _changeVersion.asStateFlow()

    init {
        databaseFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        connection = DriverManager.getConnection("jdbc:sqlite:${databaseFile.absolutePath}")
        synchronized(lock) {
            val isFreshDatabase = connection.createStatement().use { stmt ->
                stmt.executeQuery(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'subjects'",
                ).use { rs ->
                    !rs.next() || rs.getInt(1) == 0
                }
            }
            connection.createStatement().use { stmt ->
                stmt.execute("PRAGMA foreign_keys = ON")
                stmt.execute("PRAGMA busy_timeout = 5000")
            }
            createSchema()
            if (seedSampleDataIfEmpty && isFreshDatabase) {
                seedInitialDataIfEmpty()
            }
        }
    }

    suspend fun <T> read(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        synchronized(lock) {
            block(connection)
        }
    }

    suspend fun <T> write(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        val result = synchronized(lock) {
            connection.autoCommit = false
            try {
                val res = block(connection)
                connection.commit()
                res
            } catch (e: Throwable) {
                runCatching { connection.rollback() }
                throw e
            } finally {
                runCatching { connection.autoCommit = true }
            }
        }
        _changeVersion.update { it + 1 }
        result
    }

    fun notifyChanged() {
        _changeVersion.update { it + 1 }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { connection.close() }
        }
    }

    private fun createSchema() {
        connection.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS subjects (
                    id TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL,
                    tts_language TEXT NOT NULL DEFAULT 'auto',
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    is_archived INTEGER NOT NULL DEFAULT 0,
                    color_theme TEXT
                )
                """.trimIndent(),
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS decks (
                    id TEXT NOT NULL PRIMARY KEY,
                    subject_id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    split_size INTEGER NOT NULL DEFAULT 10,
                    auto_continue INTEGER NOT NULL DEFAULT 1,
                    shuffle_mode INTEGER NOT NULL DEFAULT 0,
                    reverse_mode INTEGER NOT NULL DEFAULT 0,
                    auto_speak INTEGER NOT NULL DEFAULT 0,
                    speech_rate REAL NOT NULL DEFAULT 1.0,
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY(subject_id) REFERENCES subjects(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            stmt.execute("CREATE INDEX IF NOT EXISTS index_decks_subject_id ON decks(subject_id)")
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS cards (
                    id TEXT NOT NULL PRIMARY KEY,
                    deck_id TEXT NOT NULL,
                    front TEXT NOT NULL,
                    back TEXT NOT NULL,
                    user_question TEXT NOT NULL DEFAULT '',
                    user_supplement TEXT NOT NULL DEFAULT '',
                    is_bookmarked INTEGER NOT NULL DEFAULT 0,
                    order_index INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    snoozed_until INTEGER,
                    snooze_level INTEGER NOT NULL DEFAULT 0,
                    bookmarked_direction TEXT,
                    FOREIGN KEY(deck_id) REFERENCES decks(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            val addedCardBookmarkedDir = ensureColumnExists(
                stmt = stmt,
                tableName = "cards",
                columnName = "bookmarked_direction",
                columnDefinition = "TEXT",
            )
            if (addedCardBookmarkedDir) {
                stmt.execute(
                    """
                    UPDATE cards
                    SET bookmarked_direction = COALESCE(
                        (
                            SELECT CASE
                                WHEN decks.reverse_mode = 1 THEN 'DESCRIPTION_TO_TERM'
                                ELSE 'TERM_TO_DESCRIPTION'
                            END
                            FROM decks
                            WHERE decks.id = cards.deck_id
                        ),
                        'TERM_TO_DESCRIPTION'
                    )
                    WHERE is_bookmarked = 1 AND bookmarked_direction IS NULL
                    """.trimIndent(),
                )
            }
            stmt.execute("CREATE INDEX IF NOT EXISTS index_cards_deck_id ON cards(deck_id)")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_cards_front ON cards(front)")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_cards_snoozed_until ON cards(snoozed_until)")
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS study_sessions (
                    deck_id TEXT NOT NULL,
                    part_index INTEGER NOT NULL DEFAULT 0,
                    current_card_index INTEGER NOT NULL DEFAULT 0,
                    queue_card_ids_json TEXT NOT NULL DEFAULT '[]',
                    retry_card_ids_json TEXT NOT NULL DEFAULT '[]',
                    is_completed INTEGER NOT NULL DEFAULT 0,
                    last_studied_at INTEGER NOT NULL,
                    completed_part_indices_json TEXT NOT NULL DEFAULT '[]',
                    study_direction TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION',
                    is_retry_round INTEGER NOT NULL DEFAULT 0,
                    carried_over_card_ids_json TEXT NOT NULL DEFAULT '[]',
                    round_total_count INTEGER,
                    round_completed_count INTEGER,
                    PRIMARY KEY(deck_id, study_direction),
                    FOREIGN KEY(deck_id) REFERENCES decks(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            if (!hasColumn(stmt, "study_sessions", "study_direction")) {
                stmt.execute(
                    """
                    CREATE TABLE IF NOT EXISTS study_sessions_new (
                        deck_id TEXT NOT NULL,
                        part_index INTEGER NOT NULL DEFAULT 0,
                        current_card_index INTEGER NOT NULL DEFAULT 0,
                        queue_card_ids_json TEXT NOT NULL DEFAULT '[]',
                        retry_card_ids_json TEXT NOT NULL DEFAULT '[]',
                        is_completed INTEGER NOT NULL DEFAULT 0,
                        last_studied_at INTEGER NOT NULL,
                        completed_part_indices_json TEXT NOT NULL DEFAULT '[]',
                        study_direction TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION',
                        PRIMARY KEY(deck_id, study_direction),
                        FOREIGN KEY(deck_id) REFERENCES decks(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT OR REPLACE INTO study_sessions_new (
                        deck_id, part_index, current_card_index, queue_card_ids_json,
                        retry_card_ids_json, is_completed, last_studied_at,
                        completed_part_indices_json, study_direction
                    )
                    SELECT
                        s.deck_id,
                        s.part_index,
                        s.current_card_index,
                        s.queue_card_ids_json,
                        s.retry_card_ids_json,
                        s.is_completed,
                        s.last_studied_at,
                        s.completed_part_indices_json,
                        CASE
                            WHEN s.deck_id LIKE 'bookmark_%' OR s.deck_id LIKE 'past_%' OR s.deck_id LIKE 'random_%'
                                THEN 'TERM_TO_DESCRIPTION'
                            WHEN EXISTS (SELECT 1 FROM decks d WHERE d.id = s.deck_id AND d.reverse_mode = 1)
                                THEN 'DESCRIPTION_TO_TERM'
                            ELSE 'TERM_TO_DESCRIPTION'
                        END
                    FROM study_sessions s
                    """.trimIndent(),
                )
                stmt.execute("DROP TABLE study_sessions")
                stmt.execute("ALTER TABLE study_sessions_new RENAME TO study_sessions")
            }
            ensureColumnExists(
                stmt = stmt,
                tableName = "study_sessions",
                columnName = "is_retry_round",
                columnDefinition = "INTEGER NOT NULL DEFAULT 0",
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "study_sessions",
                columnName = "carried_over_card_ids_json",
                columnDefinition = "TEXT NOT NULL DEFAULT '[]'",
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "study_sessions",
                columnName = "round_total_count",
                columnDefinition = "INTEGER",
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "study_sessions",
                columnName = "round_completed_count",
                columnDefinition = "INTEGER",
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS card_study_logs (
                    id TEXT NOT NULL PRIMARY KEY,
                    card_id TEXT NOT NULL,
                    is_correct INTEGER NOT NULL,
                    studied_at INTEGER NOT NULL,
                    study_direction TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION',
                    FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            val addedLogDir = ensureColumnExists(
                stmt = stmt,
                tableName = "card_study_logs",
                columnName = "study_direction",
                columnDefinition = "TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION'",
            )
            if (addedLogDir) {
                stmt.execute(
                    """
                    UPDATE card_study_logs
                    SET study_direction = COALESCE(
                        (
                            SELECT CASE
                                WHEN decks.reverse_mode = 1 THEN 'DESCRIPTION_TO_TERM'
                                ELSE 'TERM_TO_DESCRIPTION'
                            END
                            FROM cards
                            INNER JOIN decks ON cards.deck_id = decks.id
                            WHERE cards.id = card_study_logs.card_id
                        ),
                        'TERM_TO_DESCRIPTION'
                    )
                    """.trimIndent(),
                )
            }
            stmt.execute("CREATE INDEX IF NOT EXISTS index_card_study_logs_card_id ON card_study_logs(card_id)")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_card_study_logs_studied_at ON card_study_logs(studied_at)")
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS sugoroku_progress (
                    id TEXT NOT NULL PRIMARY KEY,
                    current_step_index INTEGER NOT NULL DEFAULT 0,
                    current_progress_in_step INTEGER NOT NULL DEFAULT 0,
                    target_questions_per_step INTEGER NOT NULL DEFAULT 1,
                    total_questions_answered INTEGER NOT NULL DEFAULT 0,
                    total_distance_meters REAL NOT NULL DEFAULT 0.0,
                    visited_node_ids_json TEXT NOT NULL DEFAULT '["hakodateyama"]',
                    updated_at INTEGER NOT NULL,
                    last_celebrated_step_index INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "sugoroku_progress",
                columnName = "last_celebrated_step_index",
                columnDefinition = "INTEGER NOT NULL DEFAULT 0",
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS source_articles (
                    id TEXT NOT NULL PRIMARY KEY,
                    url TEXT NOT NULL,
                    title TEXT NOT NULL,
                    domain TEXT NOT NULL,
                    extracted_text TEXT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'PENDING',
                    created_at INTEGER NOT NULL,
                    generated_card_count INTEGER NOT NULL DEFAULT 0,
                    completed_section_indices TEXT NOT NULL DEFAULT '',
                    target_deck_id TEXT,
                    extraction_mode TEXT
                )
                """.trimIndent(),
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "source_articles",
                columnName = "completed_section_indices",
                columnDefinition = "TEXT NOT NULL DEFAULT ''",
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "source_articles",
                columnName = "target_deck_id",
                columnDefinition = "TEXT",
            )
            ensureColumnExists(
                stmt = stmt,
                tableName = "source_articles",
                columnName = "extraction_mode",
                columnDefinition = "TEXT",
            )
            stmt.execute("CREATE INDEX IF NOT EXISTS index_source_articles_url ON source_articles(url)")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_source_articles_status ON source_articles(status)")
            stmt.execute("CREATE INDEX IF NOT EXISTS index_source_articles_created_at ON source_articles(created_at)")
        }
    }

    private fun hasColumn(
        stmt: java.sql.Statement,
        tableName: String,
        columnName: String,
    ): Boolean = stmt.executeQuery("PRAGMA table_info($tableName)").use { rs ->
        var found = false
        while (rs.next()) {
            if (rs.getString("name") == columnName) {
                found = true
                break
            }
        }
        found
    }

    private fun ensureColumnExists(
        stmt: java.sql.Statement,
        tableName: String,
        columnName: String,
        columnDefinition: String,
    ): Boolean {
        val exists = hasColumn(stmt, tableName, columnName)
        if (!exists) {
            stmt.execute("ALTER TABLE $tableName ADD COLUMN $columnName $columnDefinition")
        }
        return !exists
    }

    private fun seedInitialDataIfEmpty() {
        val count = connection.createStatement().use { stmt ->
            stmt.executeQuery("SELECT COUNT(*) FROM subjects").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
        if (count > 0) return

        val now = System.currentTimeMillis()
        val subjectId = UUID.randomUUID().toString()
        val deckId = UUID.randomUUID().toString()

        connection.prepareStatement(
            """
            INSERT INTO subjects (id, name, tts_language, sort_order, created_at, is_archived, color_theme)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.setString(2, DefaultSampleData.SAMPLE_SUBJECT_NAME)
            ps.setString(3, "en-US")
            ps.setInt(4, 0)
            ps.setLong(5, now)
            ps.setInt(6, 0)
            ps.setString(7, "INDIGO")
            ps.executeUpdate()
        }

        connection.prepareStatement(
            """
            INSERT INTO decks (id, subject_id, name, split_size, auto_continue, shuffle_mode, reverse_mode, auto_speak, speech_rate, sort_order, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, deckId)
            ps.setString(2, subjectId)
            ps.setString(3, DefaultSampleData.SAMPLE_DECK_NAME)
            ps.setInt(4, 10)
            ps.setInt(5, 1)
            ps.setInt(6, 0)
            ps.setInt(7, 0)
            ps.setInt(8, 0)
            ps.setFloat(9, 1.0f)
            ps.setInt(10, 0)
            ps.setLong(11, now)
            ps.executeUpdate()
        }

        connection.prepareStatement(
            """
            INSERT INTO cards (id, deck_id, front, back, user_question, user_supplement, is_bookmarked, order_index, created_at, snoozed_until, snooze_level, bookmarked_direction)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            DefaultSampleData.sampleCards.forEachIndexed { index, card ->
                ps.setString(1, UUID.randomUUID().toString())
                ps.setString(2, deckId)
                ps.setString(3, card.term)
                ps.setString(4, card.description)
                ps.setString(5, card.userQuestion)
                ps.setString(6, card.userSupplement)
                ps.setInt(7, if (card.isBookmarked) 1 else 0)
                ps.setInt(8, index)
                ps.setLong(9, now + index)
                ps.setNull(10, java.sql.Types.INTEGER)
                ps.setInt(11, 0)
                if (card.isBookmarked) {
                    ps.setString(12, "TERM_TO_DESCRIPTION")
                } else {
                    ps.setNull(12, java.sql.Types.VARCHAR)
                }
                ps.executeUpdate()
            }
        }
    }
}
