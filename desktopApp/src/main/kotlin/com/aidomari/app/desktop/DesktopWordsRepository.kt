package com.aidomari.app.desktop

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DatabaseBackupSnapshot
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayCardEntry
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.SugorokuProgress
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.PastDayDecksCalculator
import com.aidomari.app.domain.util.escapeSqlLikePattern
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Types
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * SQLite-backed [WordsRepository] implementation for Compose Desktop.
 */
class DesktopWordsRepository(
    private val db: DesktopDatabase,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val nowProvider: () -> ZonedDateTime = { ZonedDateTime.now(zoneId) },
) : WordsRepository {

    override fun getAllSubjects(): Flow<List<Subject>> = reactiveQuery { conn ->
        conn.prepareStatement(
            "SELECT * FROM subjects ORDER BY sort_order ASC, created_at ASC",
        ).use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toSubject())
                }
            }
        }
    }

    override suspend fun getSubjectById(id: String): Subject? = db.read { conn ->
        conn.prepareStatement("SELECT * FROM subjects WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toSubject() else null
            }
        }
    }

    override suspend fun saveSubject(subject: Subject) {
        db.write { conn ->
            conn.prepareStatement(
                """
                INSERT INTO subjects (id, name, tts_language, sort_order, created_at, is_archived, color_theme)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    tts_language = excluded.tts_language,
                    sort_order = excluded.sort_order,
                    created_at = excluded.created_at,
                    is_archived = excluded.is_archived,
                    color_theme = excluded.color_theme
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, subject.id)
                ps.setString(2, subject.name)
                ps.setString(3, subject.ttsLanguage)
                ps.setInt(4, subject.sortOrder)
                ps.setLong(5, subject.createdAt)
                ps.setInt(6, if (subject.isArchived) 1 else 0)
                if (subject.colorTheme != null) {
                    ps.setString(7, subject.colorTheme)
                } else {
                    ps.setNull(7, Types.VARCHAR)
                }
                ps.executeUpdate()
            }
        }
    }

    override suspend fun deleteSubject(id: String) {
        db.write { conn ->
            conn.prepareStatement("DELETE FROM subjects WHERE id = ?").use { ps ->
                ps.setString(1, id)
                ps.executeUpdate()
            }
        }
    }

    override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = reactiveQuery { conn ->
        queryDecksBySubject(
            conn = conn,
            subjectId = subjectId,
            extraWhereClause = """
                AND id NOT LIKE 'bookmark\_%' ESCAPE '\'
                AND id NOT LIKE 'random\_%' ESCAPE '\'
                AND id NOT LIKE 'past\_%' ESCAPE '\'
            """.trimIndent(),
            orderByClause = "sort_order ASC, created_at ASC",
        )
    }

    override fun getPastDayDecksFlow(subjectId: String): Flow<List<Deck>> = reactiveQuery { conn ->
        queryDecksBySubject(
            conn = conn,
            subjectId = subjectId,
            extraWhereClause = "AND id LIKE 'past\\_%' ESCAPE '\\'",
            orderByClause = "id ASC",
        )
    }

    private fun queryDecksBySubject(
        conn: Connection,
        subjectId: String,
        extraWhereClause: String,
        orderByClause: String,
    ): List<Deck> =
        conn.prepareStatement(
            """
            SELECT * FROM decks
            WHERE subject_id = ?
              $extraWhereClause
            ORDER BY $orderByClause
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toDeck())
                }
            }
        }

    override suspend fun getDeckById(deckId: String): Deck? = db.read { conn ->
        queryDeckById(conn, deckId)
    }

    override fun getDeckFlow(deckId: String): Flow<Deck?> = reactiveQuery { conn ->
        queryDeckById(conn, deckId)
    }

    override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck =
        getOrCreateVirtualDeck(
            id = "bookmark_$subjectId",
            subjectId = subjectId,
            name = "ブックマーク",
            splitSize = Deck.DEFAULT_SPLIT_SIZE,
            autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
            shuffleMode = false,
        )

    override suspend fun getOrCreateRandomDeck(subjectId: String): Deck =
        getOrCreateVirtualDeck(
            id = "random_$subjectId",
            subjectId = subjectId,
            name = "ランダム出題",
            splitSize = 10,
            autoContinue = false,
            shuffleMode = true,
        )

    override suspend fun getOrCreatePastDayDeck(subjectId: String, type: PastDayDeckType): Deck =
        getOrCreateVirtualDeck(
            id = "${type.idPrefix}$subjectId",
            subjectId = subjectId,
            name = type.title,
            splitSize = Deck.DEFAULT_SPLIT_SIZE,
            autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
            shuffleMode = false,
        )

    private suspend fun getOrCreateVirtualDeck(
        id: String,
        subjectId: String,
        name: String,
        splitSize: Int,
        autoContinue: Boolean,
        shuffleMode: Boolean,
    ): Deck {
        val existing = getDeckById(id)
        if (existing != null) {
            if (existing.name == name) return existing
            val renamed = existing.copy(name = name)
            saveDeck(renamed)
            return renamed
        }
        val newDeck = Deck(
            id = id,
            subjectId = subjectId,
            name = name,
            splitSize = splitSize,
            autoContinue = autoContinue,
            shuffleMode = shuffleMode,
        )
        saveDeck(newDeck)
        return newDeck
    }

    override suspend fun saveDeck(deck: Deck) {
        db.write { conn ->
            upsertDeck(conn, deck)
        }
    }

    override suspend fun deleteDeck(deckId: String) {
        db.write { conn ->
            conn.prepareStatement("DELETE FROM decks WHERE id = ?").use { ps ->
                ps.setString(1, deckId)
                ps.executeUpdate()
            }
        }
    }

    override fun getCardsByDeck(deckId: String): Flow<List<Card>> = reactiveQuery { conn ->
        queryCardsByDeck(conn, deckId)
    }

    override suspend fun getCardsByDeckSync(deckId: String): List<Card> = db.read { conn ->
        queryCardsByDeck(conn, deckId)
    }

    override suspend fun getCardById(cardId: String): Card? = db.read { conn ->
        queryCardById(conn, cardId)
    }

    override suspend fun saveCard(card: Card) {
        db.write { conn ->
            upsertCard(conn, card)
        }
    }

    override suspend fun saveCards(cards: List<Card>) {
        if (cards.isEmpty()) return
        db.write { conn ->
            cards.forEach { card -> upsertCard(conn, card) }
        }
    }

    override suspend fun deleteCard(cardId: String) {
        db.write { conn ->
            conn.prepareStatement("DELETE FROM cards WHERE id = ?").use { ps ->
                ps.setString(1, cardId)
                ps.executeUpdate()
            }
        }
    }

    override suspend fun setBookmark(
        cardId: String,
        isBookmarked: Boolean,
        bookmarkedDirection: StudyDirection?,
    ) {
        db.write { conn ->
            val resolvedDirection = if (isBookmarked) {
                bookmarkedDirection ?: resolveParentDeckDirection(conn, cardId)
            } else {
                null
            }
            conn.prepareStatement(
                "UPDATE cards SET is_bookmarked = ?, bookmarked_direction = ? WHERE id = ?",
            ).use { ps ->
                ps.setInt(1, if (isBookmarked) 1 else 0)
                if (resolvedDirection != null) {
                    ps.setString(2, resolvedDirection.name)
                } else {
                    ps.setNull(2, Types.VARCHAR)
                }
                ps.setString(3, cardId)
                ps.executeUpdate()
            }
        }
    }

    private fun resolveParentDeckDirection(conn: Connection, cardId: String): StudyDirection {
        val card = queryCardById(conn, cardId) ?: return StudyDirection.TERM_TO_DESCRIPTION
        val deck = queryDeckById(conn, card.deckId) ?: return StudyDirection.TERM_TO_DESCRIPTION
        return deck.studyDirection
    }

    override suspend fun snoozeCard(cardId: String): Card? {
        val card = getCardById(cardId) ?: return null
        val snoozeResult = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel)
        val updated = card.copy(
            snoozedUntil = snoozeResult.snoozedUntil,
            snoozeLevel = snoozeResult.newLevel,
        )
        db.write { conn ->
            conn.prepareStatement(
                "UPDATE cards SET snoozed_until = ?, snooze_level = ? WHERE id = ?",
            ).use { ps ->
                ps.setLong(1, snoozeResult.snoozedUntil)
                ps.setInt(2, snoozeResult.newLevel)
                ps.setString(3, cardId)
                ps.executeUpdate()
            }
        }
        return updated
    }

    override suspend fun unsnoozeCard(cardId: String): Card? {
        val card = getCardById(cardId) ?: return null
        val updated = card.copy(snoozedUntil = null, snoozeLevel = 0)
        db.write { conn ->
            conn.prepareStatement(
                "UPDATE cards SET snoozed_until = NULL, snooze_level = 0 WHERE id = ?",
            ).use { ps ->
                ps.setString(1, cardId)
                ps.executeUpdate()
            }
        }
        return updated
    }

    override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = reactiveQuery { conn ->
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            WHERE decks.subject_id = ? AND cards.is_bookmarked = 1
            ORDER BY cards.created_at DESC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toCard())
                }
            }
        }
    }

    override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = db.read { conn ->
        val pattern = "%${escapeSqlLikePattern(query)}%"
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            WHERE decks.subject_id = ? AND (
                cards.front LIKE ? ESCAPE '\'
                OR cards.back LIKE ? ESCAPE '\'
                OR cards.user_question LIKE ? ESCAPE '\'
                OR cards.user_supplement LIKE ? ESCAPE '\'
            )
            ORDER BY cards.front ASC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.setString(2, pattern)
            ps.setString(3, pattern)
            ps.setString(4, pattern)
            ps.setString(5, pattern)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toCard())
                }
            }
        }
    }

    override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = db.read { conn ->
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            WHERE decks.subject_id = ? AND cards.front = ?
            LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.setString(2, frontWord)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toCard() else null
            }
        }
    }

    override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = db.read { conn ->
        queryAllCardsInSubject(conn, subjectId)
    }

    override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> = reactiveQuery { conn ->
        queryAllCardsInSubject(conn, subjectId)
    }

    override fun getLearnedCardsBySubject(subjectId: String): Flow<List<Card>> = reactiveQuery { conn ->
        queryCardsWithLatestStudyTimeBySubject(conn, subjectId).map { it.first }
    }

    override suspend fun getLearnedCardsBySubjectSync(subjectId: String): List<Card> = db.read { conn ->
        queryCardsWithLatestStudyTimeBySubject(conn, subjectId).map { it.first }
    }

    override fun getLearnedCardsByDeck(deckId: String): Flow<List<Card>> = reactiveQuery { conn ->
        queryCardsWithLatestStudyTimeByDeck(conn, deckId)
    }

    override suspend fun getLearnedCardsByDeckSync(deckId: String): List<Card> = db.read { conn ->
        queryCardsWithLatestStudyTimeByDeck(conn, deckId)
    }

    override fun getPastDayCardsBySubject(subjectId: String): Flow<Map<PastDayDeckType, PastDayGroup>> = reactiveQuery { conn ->
        queryPastDayGroups(conn, subjectId)
    }

    override suspend fun getCardsForPastDayDeckSync(subjectId: String, type: PastDayDeckType): List<Card> =
        getPastDayEntriesSync(subjectId, type).map { it.card }

    override suspend fun getPastDayEntriesSync(
        subjectId: String,
        type: PastDayDeckType,
    ): List<PastDayCardEntry> = db.read { conn ->
        queryPastDayGroups(conn, subjectId)[type]?.entries ?: emptyList()
    }

    private fun queryPastDayGroups(
        conn: Connection,
        subjectId: String,
    ): Map<PastDayDeckType, PastDayGroup> {
        val today = LogicalDayBoundary.logicalToday(zoneId = zoneId, now = nowProvider())
        val beforeTimestamp = PastDayDecksCalculator.startOfTodayEpochMillis(
            today = today,
            zoneId = zoneId,
        )
        val cards = queryAllCardsInSubject(conn, subjectId)
        if (cards.isEmpty()) return emptyMap()
        val logs = queryStudyLogsBeforeBySubject(conn, subjectId, beforeTimestamp)
        return PastDayDecksCalculator.calculateFromLogs(
            cards = cards,
            studyLogsBeforeToday = logs,
            today = today,
            zoneId = zoneId,
        )
    }

    private fun queryStudyLogsBeforeBySubject(
        conn: Connection,
        subjectId: String,
        beforeTimestamp: Long,
    ): List<CardStudyLog> =
        conn.prepareStatement(
            """
            SELECT l.* FROM card_study_logs l
            INNER JOIN cards c ON l.card_id = c.id
            INNER JOIN decks d ON c.deck_id = d.id
            WHERE d.subject_id = ?
              AND l.studied_at < ?
            ORDER BY l.studied_at ASC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.setLong(2, beforeTimestamp)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudyLog())
                }
            }
        }

    override suspend fun getRandomCard(bookmarkOnly: Boolean): Card? = db.read { conn ->
        val now = System.currentTimeMillis()
        val bookmarkClause = if (bookmarkOnly) "AND cards.is_bookmarked = 1" else ""
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            INNER JOIN subjects ON decks.subject_id = subjects.id
            WHERE subjects.is_archived = 0
              $bookmarkClause
              AND (cards.snoozed_until IS NULL OR cards.snoozed_until <= ?)
            ORDER BY RANDOM() LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setLong(1, now)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toCard() else null
            }
        }
    }

    override suspend fun getRandomCardOverDaysAgo(cutoffTimestamp: Long): Card? = db.read { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            INNER JOIN subjects ON decks.subject_id = subjects.id
            INNER JOIN (
                SELECT card_id, study_direction, MAX(studied_at) AS max_studied_at
                FROM card_study_logs
                GROUP BY card_id, study_direction
            ) latest_log ON cards.id = latest_log.card_id
            WHERE subjects.is_archived = 0
              AND latest_log.max_studied_at <= ?
              AND (cards.snoozed_until IS NULL OR cards.snoozed_until <= ?)
            ORDER BY RANDOM() LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setLong(1, cutoffTimestamp)
            ps.setLong(2, now)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toCard() else null
            }
        }
    }

    override suspend fun getOldestStudiedCard(): Card? = db.read { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            INNER JOIN subjects ON decks.subject_id = subjects.id
            INNER JOIN (
                SELECT card_id, study_direction, MAX(studied_at) AS max_studied_at
                FROM card_study_logs
                GROUP BY card_id, study_direction
            ) latest_log ON cards.id = latest_log.card_id
            WHERE subjects.is_archived = 0
              AND (cards.snoozed_until IS NULL OR cards.snoozed_until <= ?)
            ORDER BY latest_log.max_studied_at ASC
            LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setLong(1, now)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toCard() else null
            }
        }
    }

    override suspend fun getSession(deckId: String, studyDirection: StudyDirection): StudySession? = db.read { conn ->
        val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
        querySession(conn, deckId, canonicalDir)
    }

    override fun getSessionFlow(deckId: String, studyDirection: StudyDirection): Flow<StudySession?> = reactiveQuery { conn ->
        val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
        querySession(conn, deckId, canonicalDir)
    }

    override fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> = reactiveQuery { conn ->
        querySessionsBySubject(conn, subjectId)
    }

    override suspend fun saveSession(session: StudySession) {
        val canonicalDir = StudyDirection.canonicalSessionDirection(session.deckId, session.studyDirection)
        db.write { conn ->
            conn.prepareStatement(
                """
                INSERT INTO study_sessions (
                    deck_id, part_index, current_card_index, queue_card_ids_json,
                    retry_card_ids_json, is_completed, last_studied_at, completed_part_indices_json,
                    study_direction, is_retry_round, carried_over_card_ids_json,
                    round_total_count, round_completed_count
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(deck_id, study_direction) DO UPDATE SET
                    part_index = excluded.part_index,
                    current_card_index = excluded.current_card_index,
                    queue_card_ids_json = excluded.queue_card_ids_json,
                    retry_card_ids_json = excluded.retry_card_ids_json,
                    is_completed = excluded.is_completed,
                    last_studied_at = excluded.last_studied_at,
                    completed_part_indices_json = excluded.completed_part_indices_json,
                    is_retry_round = excluded.is_retry_round,
                    carried_over_card_ids_json = excluded.carried_over_card_ids_json,
                    round_total_count = excluded.round_total_count,
                    round_completed_count = excluded.round_completed_count
                """.trimIndent(),
            ).use { ps ->
                bindStudySessionStatement(ps, session, canonicalDir)
                ps.executeUpdate()
            }
        }
    }

    override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {
        db.write { conn ->
            if (studyDirection == null) {
                conn.prepareStatement("DELETE FROM study_sessions WHERE deck_id = ?").use { ps ->
                    ps.setString(1, deckId)
                    ps.executeUpdate()
                }
            } else {
                val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
                conn.prepareStatement(
                    "DELETE FROM study_sessions WHERE deck_id = ? AND study_direction = ?",
                ).use { ps ->
                    ps.setString(1, deckId)
                    ps.setString(2, canonicalDir.name)
                    ps.executeUpdate()
                }
            }
        }
    }

    override suspend fun recordStudyLog(
        cardId: String,
        isCorrect: Boolean,
        studyDirection: StudyDirection,
    ): CardStudyLog {
        val log = CardStudyLog(
            id = UUID.randomUUID().toString(),
            cardId = cardId,
            isCorrect = isCorrect,
            studiedAt = System.currentTimeMillis(),
            studyDirection = studyDirection,
        )
        db.write { conn ->
            conn.prepareStatement(
                """
                INSERT INTO card_study_logs (id, card_id, is_correct, studied_at, study_direction)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    card_id = excluded.card_id,
                    is_correct = excluded.is_correct,
                    studied_at = excluded.studied_at,
                    study_direction = excluded.study_direction
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, log.id)
                ps.setString(2, log.cardId)
                ps.setInt(3, if (log.isCorrect) 1 else 0)
                ps.setLong(4, log.studiedAt)
                ps.setString(5, log.studyDirection.name)
                ps.executeUpdate()
            }
        }
        return log
    }

    override suspend fun getLatestLogForCard(
        cardId: String,
        studyDirection: StudyDirection,
    ): CardStudyLog? = db.read { conn ->
        conn.prepareStatement(
            """
            SELECT * FROM card_study_logs
            WHERE card_id = ? AND study_direction = ?
            ORDER BY studied_at DESC, rowid DESC
            LIMIT 1
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, cardId)
            ps.setString(2, studyDirection.name)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toStudyLog() else null
            }
        }
    }

    override suspend fun getRecentLogsForCard(cardId: String, limit: Int): List<CardStudyLog> = db.read { conn ->
        conn.prepareStatement(
            "SELECT * FROM card_study_logs WHERE card_id = ? ORDER BY studied_at DESC LIMIT ?",
        ).use { ps ->
            ps.setString(1, cardId)
            ps.setInt(2, limit)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudyLog())
                }
            }
        }
    }

    override fun getLogsForCardFlow(cardId: String): Flow<List<CardStudyLog>> = reactiveQuery { conn ->
        conn.prepareStatement(
            "SELECT * FROM card_study_logs WHERE card_id = ? ORDER BY studied_at DESC",
        ).use { ps ->
            ps.setString(1, cardId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudyLog())
                }
            }
        }
    }

    override fun getLatestLogsForDeck(deckId: String): Flow<List<CardStudyLog>> = reactiveQuery { conn ->
        queryLatestLogsForDeck(conn, deckId)
    }

    override suspend fun getLatestLogsForDeckSync(deckId: String): List<CardStudyLog> = db.read { conn ->
        queryLatestLogsForDeck(conn, deckId)
    }

    override fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> = reactiveQuery { conn ->
        queryAllStudyLogs(conn)
    }

    override suspend fun getAllStudyLogsSync(): List<CardStudyLog> = db.read { conn ->
        queryAllStudyLogs(conn)
    }

    private fun <T> reactiveQuery(block: (Connection) -> T): Flow<T> =
        db.changeVersion
            .map { db.read(block) }
            .distinctUntilChanged()

    private fun queryDeckById(conn: Connection, deckId: String): Deck? =
        conn.prepareStatement("SELECT * FROM decks WHERE id = ?").use { ps ->
            ps.setString(1, deckId)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toDeck() else null
            }
        }

    private fun queryCardsByDeck(conn: Connection, deckId: String): List<Card> =
        conn.prepareStatement(
            "SELECT * FROM cards WHERE deck_id = ? ORDER BY order_index ASC, created_at ASC",
        ).use { ps ->
            ps.setString(1, deckId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toCard())
                }
            }
        }

    private fun queryCardById(conn: Connection, cardId: String): Card? =
        conn.prepareStatement("SELECT * FROM cards WHERE id = ?").use { ps ->
            ps.setString(1, cardId)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toCard() else null
            }
        }

    private fun querySession(conn: Connection, deckId: String, studyDirection: StudyDirection): StudySession? =
        conn.prepareStatement(
            "SELECT * FROM study_sessions WHERE deck_id = ? AND study_direction = ?",
        ).use { ps ->
            ps.setString(1, deckId)
            ps.setString(2, studyDirection.name)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.toStudySession() else null
            }
        }

    private fun queryAllCardsInSubject(conn: Connection, subjectId: String): List<Card> =
        conn.prepareStatement(
            """
            SELECT cards.* FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            WHERE decks.subject_id = ?
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toCard())
                }
            }
        }

    private fun querySessionsBySubject(conn: Connection, subjectId: String): List<StudySession> =
        conn.prepareStatement(
            """
            SELECT study_sessions.* FROM study_sessions
            INNER JOIN decks ON study_sessions.deck_id = decks.id
            WHERE decks.subject_id = ?
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudySession())
                }
            }
        }

    private fun queryLatestLogsForDeck(conn: Connection, deckId: String): List<CardStudyLog> =
        conn.prepareStatement(
            """
            SELECT l.* FROM card_study_logs l
            INNER JOIN cards c ON c.id = l.card_id
            INNER JOIN decks d ON c.deck_id = d.id
            WHERE c.deck_id = ?
              AND l.study_direction = CASE WHEN d.reverse_mode = 1 THEN 'DESCRIPTION_TO_TERM' ELSE 'TERM_TO_DESCRIPTION' END
              AND l.id = (
                  SELECT l2.id FROM card_study_logs l2
                  WHERE l2.card_id = l.card_id
                    AND l2.study_direction = l.study_direction
                  ORDER BY l2.studied_at DESC, l2.rowid DESC
                  LIMIT 1
              )
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, deckId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudyLog())
                }
            }
        }

    private fun queryAllStudyLogs(conn: Connection): List<CardStudyLog> =
        conn.prepareStatement("SELECT * FROM card_study_logs ORDER BY studied_at ASC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toStudyLog())
                }
            }
        }

    private fun queryCardsWithLatestStudyTimeBySubject(
        conn: Connection,
        subjectId: String,
    ): List<Pair<Card, Long>> =
        conn.prepareStatement(
            """
            SELECT cards.*, latest_log.max_studied_at
            FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            INNER JOIN (
                SELECT card_id, study_direction, MAX(studied_at) AS max_studied_at
                FROM card_study_logs
                GROUP BY card_id, study_direction
            ) latest_log
              ON cards.id = latest_log.card_id
             AND latest_log.study_direction = CASE WHEN decks.reverse_mode = 1 THEN 'DESCRIPTION_TO_TERM' ELSE 'TERM_TO_DESCRIPTION' END
            WHERE decks.subject_id = ?
            ORDER BY latest_log.max_studied_at DESC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, subjectId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(rs.toCard() to rs.getLong("max_studied_at"))
                    }
                }
            }
        }

    private fun queryCardsWithLatestStudyTimeByDeck(
        conn: Connection,
        deckId: String,
    ): List<Card> =
        conn.prepareStatement(
            """
            SELECT cards.*, latest_log.max_studied_at
            FROM cards
            INNER JOIN decks ON cards.deck_id = decks.id
            INNER JOIN (
                SELECT card_id, study_direction, MAX(studied_at) AS max_studied_at
                FROM card_study_logs
                GROUP BY card_id, study_direction
            ) latest_log
              ON cards.id = latest_log.card_id
             AND latest_log.study_direction = CASE WHEN decks.reverse_mode = 1 THEN 'DESCRIPTION_TO_TERM' ELSE 'TERM_TO_DESCRIPTION' END
            WHERE cards.deck_id = ?
            ORDER BY latest_log.max_studied_at DESC
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, deckId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(rs.toCard())
                }
            }
        }

    private fun upsertDeck(conn: Connection, deck: Deck) {
        conn.prepareStatement(
            """
            INSERT INTO decks (
                id, subject_id, name, split_size, auto_continue, shuffle_mode,
                reverse_mode, auto_speak, speech_rate, sort_order, created_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                subject_id = excluded.subject_id,
                name = excluded.name,
                split_size = excluded.split_size,
                auto_continue = excluded.auto_continue,
                shuffle_mode = excluded.shuffle_mode,
                reverse_mode = excluded.reverse_mode,
                auto_speak = excluded.auto_speak,
                speech_rate = excluded.speech_rate,
                sort_order = excluded.sort_order,
                created_at = excluded.created_at
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, deck.id)
            ps.setString(2, deck.subjectId)
            ps.setString(3, deck.name)
            ps.setInt(4, deck.splitSize)
            ps.setInt(5, if (deck.autoContinue) 1 else 0)
            ps.setInt(6, if (deck.shuffleMode) 1 else 0)
            ps.setInt(7, if (deck.studyDirection == StudyDirection.DESCRIPTION_TO_TERM) 1 else 0)
            ps.setInt(8, if (deck.autoSpeak) 1 else 0)
            ps.setFloat(9, deck.speechRate)
            ps.setInt(10, deck.sortOrder)
            ps.setLong(11, deck.createdAt)
            ps.executeUpdate()
        }
    }

    private fun upsertCard(conn: Connection, card: Card) {
        conn.prepareStatement(
            """
            INSERT INTO cards (
                id, deck_id, front, back, user_question, user_supplement,
                is_bookmarked, order_index, created_at, snoozed_until, snooze_level,
                bookmarked_direction
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                deck_id = excluded.deck_id,
                front = excluded.front,
                back = excluded.back,
                user_question = excluded.user_question,
                user_supplement = excluded.user_supplement,
                is_bookmarked = excluded.is_bookmarked,
                order_index = excluded.order_index,
                created_at = excluded.created_at,
                snoozed_until = excluded.snoozed_until,
                snooze_level = excluded.snooze_level,
                bookmarked_direction = excluded.bookmarked_direction
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, card.id)
            ps.setString(2, card.deckId)
            ps.setString(3, card.term)
            ps.setString(4, card.description)
            ps.setString(5, card.userQuestion)
            ps.setString(6, card.userSupplement)
            ps.setInt(7, if (card.isBookmarked) 1 else 0)
            ps.setInt(8, card.orderIndex)
            ps.setLong(9, card.createdAt)
            if (card.snoozedUntil != null) {
                ps.setLong(10, card.snoozedUntil!!)
            } else {
                ps.setNull(10, Types.INTEGER)
            }
            ps.setInt(11, card.snoozeLevel)
            if (card.isBookmarked && card.bookmarkedDirection != null) {
                ps.setString(12, card.bookmarkedDirection!!.name)
            } else {
                ps.setNull(12, Types.VARCHAR)
            }
            ps.executeUpdate()
        }
    }

    private fun ResultSet.toSubject(): Subject = Subject(
        id = getString("id"),
        name = getString("name"),
        ttsLanguage = getString("tts_language"),
        sortOrder = getInt("sort_order"),
        createdAt = getLong("created_at"),
        isArchived = getInt("is_archived") != 0,
        colorTheme = getString("color_theme"),
    )

    private fun ResultSet.toDeck(): Deck = Deck(
        id = getString("id"),
        subjectId = getString("subject_id"),
        name = getString("name"),
        splitSize = getInt("split_size"),
        autoContinue = getInt("auto_continue") != 0,
        shuffleMode = getInt("shuffle_mode") != 0,
        studyDirection = if (getInt("reverse_mode") != 0) {
            StudyDirection.DESCRIPTION_TO_TERM
        } else {
            StudyDirection.TERM_TO_DESCRIPTION
        },
        autoSpeak = getInt("auto_speak") != 0,
        speechRate = getFloat("speech_rate"),
        sortOrder = getInt("sort_order"),
        createdAt = getLong("created_at"),
    )

    private fun ResultSet.toCard(): Card {
        val rawSnooze = getLong("snoozed_until")
        val snoozedUntil = if (wasNull()) null else rawSnooze
        val isBookmarked = getInt("is_bookmarked") != 0
        return Card(
            id = getString("id"),
            deckId = getString("deck_id"),
            term = getString("front"),
            description = getString("back"),
            userQuestion = getString("user_question"),
            userSupplement = getString("user_supplement"),
            isBookmarked = isBookmarked,
            orderIndex = getInt("order_index"),
            createdAt = getLong("created_at"),
            snoozedUntil = snoozedUntil,
            snoozeLevel = getInt("snooze_level"),
            bookmarkedDirection = if (isBookmarked) {
                StudyDirection.fromStorageOrNull(getString("bookmarked_direction"))
            } else {
                null
            },
        )
    }

    private fun ResultSet.getNullableInt(columnName: String): Int? {
        val raw = getInt(columnName)
        return if (wasNull()) null else raw
    }

    private fun bindStudySessionStatement(
        ps: java.sql.PreparedStatement,
        session: StudySession,
        canonicalDir: StudyDirection,
    ) {
        ps.setString(1, session.deckId)
        ps.setInt(2, session.partIndex)
        ps.setInt(3, session.currentCardIndex)
        ps.setString(4, session.queueCardIdsJson())
        ps.setString(5, session.retryCardIdsJson())
        ps.setInt(6, if (session.isCompleted) 1 else 0)
        ps.setLong(7, session.lastStudiedAt)
        ps.setString(8, session.completedPartIndicesJson())
        ps.setString(9, canonicalDir.name)
        ps.setInt(10, if (session.isRetryRound) 1 else 0)
        ps.setString(11, session.carriedOverCardIdsJson())
        if (session.roundTotalCount != null) {
            ps.setInt(12, session.roundTotalCount!!)
        } else {
            ps.setNull(12, Types.INTEGER)
        }
        if (session.roundCompletedCount != null) {
            ps.setInt(13, session.roundCompletedCount!!)
        } else {
            ps.setNull(13, Types.INTEGER)
        }
    }

    private fun ResultSet.toStudySession(): StudySession {
        val deckId = getString("deck_id")
        return StudySession(
            deckId = deckId,
            partIndex = getInt("part_index"),
            currentCardIndex = getInt("current_card_index"),
            queueCardIds = StudySession.parseCardIds(getString("queue_card_ids_json")),
            retryCardIds = StudySession.parseCardIds(getString("retry_card_ids_json")),
            isCompleted = getInt("is_completed") != 0,
            lastStudiedAt = getLong("last_studied_at"),
            completedPartIndices = StudySession.parsePartIndices(getString("completed_part_indices_json")),
            studyDirection = StudyDirection.canonicalSessionDirection(
                deckId = deckId,
                studyDirection = StudyDirection.fromStorage(getString("study_direction")),
            ),
            isRetryRound = getInt("is_retry_round") != 0,
            carriedOverCardIds = StudySession.parseCardIds(getString("carried_over_card_ids_json")),
            roundTotalCount = getNullableInt("round_total_count"),
            roundCompletedCount = getNullableInt("round_completed_count"),
        )
    }

    private fun ResultSet.toStudyLog(): CardStudyLog = CardStudyLog(
        id = getString("id"),
        cardId = getString("card_id"),
        isCorrect = getInt("is_correct") != 0,
        studiedAt = getLong("studied_at"),
        studyDirection = StudyDirection.fromStorage(getString("study_direction")),
    )

    override fun getSugorokuProgress(): Flow<SugorokuProgress> = reactiveQuery { conn ->
        querySugorokuProgress(conn) ?: SugorokuProgress()
    }

    override suspend fun getSugorokuProgressSync(): SugorokuProgress = db.read { conn ->
        querySugorokuProgress(conn) ?: SugorokuProgress()
    }

    override suspend fun saveSugorokuProgress(progress: SugorokuProgress) {
        db.write { conn ->
            upsertSugorokuProgress(conn, progress)
        }
    }

    override suspend fun markSugorokuAnchorCelebrated(stepIndex: Int) {
        db.write { conn ->
            val current = querySugorokuProgress(conn) ?: SugorokuProgress()
            if (stepIndex > current.lastCelebratedStepIndex) {
                upsertSugorokuProgress(
                    conn,
                    current.copy(
                        lastCelebratedStepIndex = stepIndex,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    override suspend fun exportSnapshot(): DatabaseBackupSnapshot = db.read { conn ->
        val subjects = conn.prepareStatement("SELECT * FROM subjects ORDER BY sort_order ASC, created_at ASC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(rs.toSubject()) }
            }
        }
        val decks = conn.prepareStatement("SELECT * FROM decks ORDER BY sort_order ASC, created_at ASC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(rs.toDeck()) }
            }
        }
        val cards = conn.prepareStatement("SELECT * FROM cards ORDER BY deck_id ASC, order_index ASC, created_at ASC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(rs.toCard()) }
            }
        }
        val sessions = conn.prepareStatement("SELECT * FROM study_sessions ORDER BY last_studied_at DESC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(rs.toStudySession()) }
            }
        }
        val logs = conn.prepareStatement("SELECT * FROM card_study_logs ORDER BY studied_at ASC").use { ps ->
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(rs.toStudyLog()) }
            }
        }
        val progress = querySugorokuProgress(conn)
        DatabaseBackupSnapshot(
            subjects = subjects,
            decks = decks,
            cards = cards,
            studySessions = sessions,
            cardStudyLogs = logs,
            sugorokuProgress = progress,
        )
    }

    override val restoresSourceArticlesAtomically: Boolean
        get() = true

    override suspend fun restoreSnapshot(snapshot: DatabaseBackupSnapshot) {
        db.write { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("DELETE FROM card_study_logs")
                stmt.execute("DELETE FROM study_sessions")
                stmt.execute("DELETE FROM cards")
                stmt.execute("DELETE FROM decks")
                stmt.execute("DELETE FROM subjects")
                stmt.execute("DELETE FROM sugoroku_progress")
            }

            if (snapshot.subjects.isNotEmpty()) {
                conn.prepareStatement(
                    """
                    INSERT INTO subjects (id, name, tts_language, sort_order, created_at, is_archived, color_theme)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    for (subject in snapshot.subjects) {
                        ps.setString(1, subject.id)
                        ps.setString(2, subject.name)
                        ps.setString(3, subject.ttsLanguage)
                        ps.setInt(4, subject.sortOrder)
                        ps.setLong(5, subject.createdAt)
                        ps.setInt(6, if (subject.isArchived) 1 else 0)
                        if (subject.colorTheme != null) {
                            ps.setString(7, subject.colorTheme)
                        } else {
                            ps.setNull(7, Types.VARCHAR)
                        }
                        ps.executeUpdate()
                    }
                }
            }

            if (snapshot.decks.isNotEmpty()) {
                conn.prepareStatement(
                    """
                    INSERT INTO decks (
                        id, subject_id, name, split_size, auto_continue, shuffle_mode,
                        reverse_mode, auto_speak, speech_rate, sort_order, created_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    for (deck in snapshot.decks) {
                        ps.setString(1, deck.id)
                        ps.setString(2, deck.subjectId)
                        ps.setString(3, deck.name)
                        ps.setInt(4, deck.splitSize)
                        ps.setInt(5, if (deck.autoContinue) 1 else 0)
                        ps.setInt(6, if (deck.shuffleMode) 1 else 0)
                        ps.setInt(7, if (deck.studyDirection == StudyDirection.DESCRIPTION_TO_TERM) 1 else 0)
                        ps.setInt(8, if (deck.autoSpeak) 1 else 0)
                        ps.setFloat(9, deck.speechRate)
                        ps.setInt(10, deck.sortOrder)
                        ps.setLong(11, deck.createdAt)
                        ps.executeUpdate()
                    }
                }
            }

            for (card in snapshot.cards) {
                upsertCard(conn, card)
            }

            if (snapshot.studySessions.isNotEmpty()) {
                conn.prepareStatement(
                    """
                    INSERT INTO study_sessions (
                        deck_id, part_index, current_card_index, queue_card_ids_json,
                        retry_card_ids_json, is_completed, last_studied_at, completed_part_indices_json,
                        study_direction, is_retry_round, carried_over_card_ids_json,
                        round_total_count, round_completed_count
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    for (session in snapshot.studySessions) {
                        val canonicalDir = StudyDirection.canonicalSessionDirection(
                            session.deckId,
                            session.studyDirection,
                        )
                        bindStudySessionStatement(ps, session, canonicalDir)
                        ps.executeUpdate()
                    }
                }
            }

            if (snapshot.cardStudyLogs.isNotEmpty()) {
                conn.prepareStatement(
                    """
                    INSERT INTO card_study_logs (id, card_id, is_correct, studied_at, study_direction)
                    VALUES (?, ?, ?, ?, ?)
                    """.trimIndent(),
                ).use { ps ->
                    for (log in snapshot.cardStudyLogs) {
                        ps.setString(1, log.id)
                        ps.setString(2, log.cardId)
                        ps.setInt(3, if (log.isCorrect) 1 else 0)
                        ps.setLong(4, log.studiedAt)
                        ps.setString(5, log.studyDirection.name)
                        ps.executeUpdate()
                    }
                }
            }

            snapshot.sugorokuProgress?.let { progress ->
                upsertSugorokuProgress(conn, progress)
            }

            replaceAllSourceArticles(conn, snapshot.sourceArticles)
        }
    }

    private fun querySugorokuProgress(conn: Connection): SugorokuProgress? =
        conn.prepareStatement("SELECT * FROM sugoroku_progress WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, "default_progress")
            ps.executeQuery().use { rs ->
                if (!rs.next()) return@use null
                val visitedIds = SugorokuProgress.parseVisitedNodeIdsJson(
                    rs.getString("visited_node_ids_json").orEmpty(),
                )
                SugorokuProgress(
                    id = rs.getString("id"),
                    currentStepIndex = rs.getInt("current_step_index"),
                    currentProgressInStep = rs.getInt("current_progress_in_step"),
                    targetQuestionsPerStep = rs.getInt("target_questions_per_step"),
                    totalQuestionsAnswered = rs.getInt("total_questions_answered"),
                    totalDistanceMeters = rs.getFloat("total_distance_meters"),
                    visitedNodeIds = visitedIds.ifEmpty { setOf("hakodateyama") },
                    updatedAt = rs.getLong("updated_at"),
                    lastCelebratedStepIndex = rs.getInt("last_celebrated_step_index"),
                )
            }
        }

    private fun upsertSugorokuProgress(conn: Connection, progress: SugorokuProgress) {
        val visitedJson = SugorokuProgress.serializeVisitedNodeIdsJson(progress.visitedNodeIds)
        conn.prepareStatement(
            """
            INSERT INTO sugoroku_progress (
                id, current_step_index, current_progress_in_step, target_questions_per_step,
                total_questions_answered, total_distance_meters, visited_node_ids_json, updated_at,
                last_celebrated_step_index
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                current_step_index = excluded.current_step_index,
                current_progress_in_step = excluded.current_progress_in_step,
                target_questions_per_step = excluded.target_questions_per_step,
                total_questions_answered = excluded.total_questions_answered,
                total_distance_meters = excluded.total_distance_meters,
                visited_node_ids_json = excluded.visited_node_ids_json,
                updated_at = excluded.updated_at,
                last_celebrated_step_index = excluded.last_celebrated_step_index
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, progress.id)
            ps.setInt(2, progress.currentStepIndex)
            ps.setInt(3, progress.currentProgressInStep)
            ps.setInt(4, progress.targetQuestionsPerStep)
            ps.setInt(5, progress.totalQuestionsAnswered)
            ps.setFloat(6, progress.totalDistanceMeters)
            ps.setString(7, visitedJson)
            ps.setLong(8, progress.updatedAt)
            ps.setInt(9, progress.lastCelebratedStepIndex)
            ps.executeUpdate()
        }
    }
}
