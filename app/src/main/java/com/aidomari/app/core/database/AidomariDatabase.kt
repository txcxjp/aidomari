package com.aidomari.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.aidomari.app.core.database.dao.SourceArticleDao
import com.aidomari.app.core.database.entity.CardEntity
import com.aidomari.app.core.database.entity.CardStudyLogEntity
import com.aidomari.app.core.database.entity.DeckEntity
import com.aidomari.app.core.database.entity.SourceArticleEntity
import com.aidomari.app.core.database.entity.StudySessionEntity
import com.aidomari.app.core.database.entity.SubjectEntity
import com.aidomari.app.core.database.entity.SugorokuProgressEntity

@Database(
    entities = [
        SubjectEntity::class,
        DeckEntity::class,
        CardEntity::class,
        StudySessionEntity::class,
        CardStudyLogEntity::class,
        SugorokuProgressEntity::class,
        SourceArticleEntity::class,
    ],
    version = 18,
    exportSchema = false,
)
abstract class AidomariDatabase : RoomDatabase() {

    abstract fun aidomariDao(): AidomariDao
    abstract fun sourceArticleDao(): SourceArticleDao

    companion object {
        private const val DATABASE_NAME = "aidomari.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE decks ADD COLUMN auto_speak INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decks ADD COLUMN speech_rate REAL NOT NULL DEFAULT 1.0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE study_sessions ADD COLUMN completed_part_indices_json TEXT NOT NULL DEFAULT '[]'")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subjects ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS card_study_logs (
                        id TEXT NOT NULL PRIMARY KEY,
                        card_id TEXT NOT NULL,
                        is_correct INTEGER NOT NULL,
                        studied_at INTEGER NOT NULL,
                        FOREIGN KEY(card_id) REFERENCES cards(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_card_study_logs_card_id ON card_study_logs(card_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_card_study_logs_studied_at ON card_study_logs(studied_at)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN snoozed_until INTEGER")
                db.execSQL("ALTER TABLE cards ADD COLUMN snooze_level INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_cards_snoozed_until ON cards(snoozed_until)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subjects ADD COLUMN color_theme TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sugoroku_progress (
                        id TEXT NOT NULL PRIMARY KEY,
                        current_step_index INTEGER NOT NULL DEFAULT 0,
                        current_progress_in_step INTEGER NOT NULL DEFAULT 0,
                        target_questions_per_step INTEGER NOT NULL DEFAULT 5,
                        total_questions_answered INTEGER NOT NULL DEFAULT 0,
                        visited_node_ids_json TEXT NOT NULL DEFAULT '["node_000"]',
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sugoroku_progress ADD COLUMN total_distance_meters REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS source_articles (
                        id TEXT NOT NULL PRIMARY KEY,
                        url TEXT NOT NULL,
                        title TEXT NOT NULL,
                        domain TEXT NOT NULL,
                        extracted_text TEXT NOT NULL,
                        status TEXT NOT NULL DEFAULT 'PENDING',
                        created_at INTEGER NOT NULL,
                        generated_card_count INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_source_articles_url ON source_articles(url)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_source_articles_status ON source_articles(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_source_articles_created_at ON source_articles(created_at)")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE source_articles ADD COLUMN completed_section_indices TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureColumnExists(
                    db = db,
                    tableName = "source_articles",
                    columnName = "target_deck_id",
                    alterSql = "ALTER TABLE source_articles ADD COLUMN target_deck_id TEXT",
                )
                ensureColumnExists(
                    db = db,
                    tableName = "source_articles",
                    columnName = "extraction_mode",
                    alterSql = "ALTER TABLE source_articles ADD COLUMN extraction_mode TEXT",
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureSugorokuLastCelebratedColumn(db)
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Recover v12 databases created before #120 appended extraction_mode in-place at v12.
                ensureSourceArticleUpgradeColumns(db)
                ensureSugorokuLastCelebratedColumn(db)
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureDirectionColumnsAndDualSessions(db)
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Recover pre-rebase #134 databases created at v15 without direction columns.
                ensureSourceArticleUpgradeColumns(db)
                ensureSugorokuLastCelebratedColumn(db)
                ensureDirectionColumnsAndDualSessions(db)
                ensureStudySessionCarryOverColumns(db)
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureSourceArticleUpgradeColumns(db)
                ensureSugorokuLastCelebratedColumn(db)
                ensureDirectionColumnsAndDualSessions(db)
                ensureStudySessionCarryOverColumns(db)
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureSourceArticleUpgradeColumns(db)
                ensureSugorokuLastCelebratedColumn(db)
                ensureDirectionColumnsAndDualSessions(db)
                ensureStudySessionCarryOverColumns(db)
                ensureStudySessionRoundProgressColumns(db)
            }
        }

        private fun ensureDirectionColumnsAndDualSessions(db: SupportSQLiteDatabase) {
            val addedBookmarkedDir = ensureColumnExists(
                db = db,
                tableName = "cards",
                columnName = "bookmarked_direction",
                alterSql = "ALTER TABLE cards ADD COLUMN bookmarked_direction TEXT",
            )
            if (addedBookmarkedDir) {
                db.execSQL(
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

            val addedLogDir = ensureColumnExists(
                db = db,
                tableName = "card_study_logs",
                columnName = "study_direction",
                alterSql = "ALTER TABLE card_study_logs ADD COLUMN study_direction TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION'",
            )
            if (addedLogDir) {
                db.execSQL(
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

            if (!hasColumn(db, "study_sessions", "study_direction")) {
                val hasRetryRound = hasColumn(db, "study_sessions", "is_retry_round")
                val hasCarriedOver = hasColumn(db, "study_sessions", "carried_over_card_ids_json")
                val hasRoundTotal = hasColumn(db, "study_sessions", "round_total_count")
                val hasRoundCompleted = hasColumn(db, "study_sessions", "round_completed_count")
                val extraCreateCols = buildString {
                    if (hasRetryRound) {
                        append(",\n                        `is_retry_round` INTEGER NOT NULL DEFAULT 0")
                    }
                    if (hasCarriedOver) {
                        append(",\n                        `carried_over_card_ids_json` TEXT NOT NULL DEFAULT '[]'")
                    }
                    if (hasRoundTotal) {
                        append(",\n                        `round_total_count` INTEGER")
                    }
                    if (hasRoundCompleted) {
                        append(",\n                        `round_completed_count` INTEGER")
                    }
                }
                val extraInsertCols = buildString {
                    if (hasRetryRound) append(",\n                        `is_retry_round`")
                    if (hasCarriedOver) append(",\n                        `carried_over_card_ids_json`")
                    if (hasRoundTotal) append(",\n                        `round_total_count`")
                    if (hasRoundCompleted) append(",\n                        `round_completed_count`")
                }
                val extraSelectCols = buildString {
                    if (hasRetryRound) append(",\n                        s.is_retry_round")
                    if (hasCarriedOver) append(",\n                        s.carried_over_card_ids_json")
                    if (hasRoundTotal) append(",\n                        s.round_total_count")
                    if (hasRoundCompleted) append(",\n                        s.round_completed_count")
                }

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `study_sessions_new` (
                        `deck_id` TEXT NOT NULL,
                        `part_index` INTEGER NOT NULL,
                        `current_card_index` INTEGER NOT NULL,
                        `queue_card_ids_json` TEXT NOT NULL,
                        `retry_card_ids_json` TEXT NOT NULL,
                        `is_completed` INTEGER NOT NULL,
                        `last_studied_at` INTEGER NOT NULL,
                        `completed_part_indices_json` TEXT NOT NULL,
                        `study_direction` TEXT NOT NULL DEFAULT 'TERM_TO_DESCRIPTION'$extraCreateCols,
                        PRIMARY KEY(`deck_id`, `study_direction`),
                        FOREIGN KEY(`deck_id`) REFERENCES `decks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `study_sessions_new` (
                        `deck_id`,
                        `part_index`,
                        `current_card_index`,
                        `queue_card_ids_json`,
                        `retry_card_ids_json`,
                        `is_completed`,
                        `last_studied_at`,
                        `completed_part_indices_json`,
                        `study_direction`$extraInsertCols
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
                        END$extraSelectCols
                    FROM study_sessions s
                    WHERE EXISTS (SELECT 1 FROM decks d WHERE d.id = s.deck_id)
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `study_sessions`")
                db.execSQL("ALTER TABLE `study_sessions_new` RENAME TO `study_sessions`")
            }
        }

        private fun ensureStudySessionCarryOverColumns(db: SupportSQLiteDatabase) {
            ensureColumnExists(
                db = db,
                tableName = "study_sessions",
                columnName = "is_retry_round",
                alterSql = "ALTER TABLE study_sessions ADD COLUMN is_retry_round INTEGER NOT NULL DEFAULT 0",
            )
            ensureColumnExists(
                db = db,
                tableName = "study_sessions",
                columnName = "carried_over_card_ids_json",
                alterSql = "ALTER TABLE study_sessions ADD COLUMN carried_over_card_ids_json TEXT NOT NULL DEFAULT '[]'",
            )
        }

        private fun ensureStudySessionRoundProgressColumns(db: SupportSQLiteDatabase) {
            ensureColumnExists(
                db = db,
                tableName = "study_sessions",
                columnName = "round_total_count",
                alterSql = "ALTER TABLE study_sessions ADD COLUMN round_total_count INTEGER",
            )
            ensureColumnExists(
                db = db,
                tableName = "study_sessions",
                columnName = "round_completed_count",
                alterSql = "ALTER TABLE study_sessions ADD COLUMN round_completed_count INTEGER",
            )
        }
        private fun ensureSourceArticleUpgradeColumns(db: SupportSQLiteDatabase) {
            ensureColumnExists(
                db = db,
                tableName = "source_articles",
                columnName = "completed_section_indices",
                alterSql = "ALTER TABLE source_articles ADD COLUMN completed_section_indices TEXT NOT NULL DEFAULT ''",
            )
            ensureColumnExists(
                db = db,
                tableName = "source_articles",
                columnName = "target_deck_id",
                alterSql = "ALTER TABLE source_articles ADD COLUMN target_deck_id TEXT",
            )
            ensureColumnExists(
                db = db,
                tableName = "source_articles",
                columnName = "extraction_mode",
                alterSql = "ALTER TABLE source_articles ADD COLUMN extraction_mode TEXT",
            )
        }

        private fun ensureSugorokuLastCelebratedColumn(db: SupportSQLiteDatabase) {
            val added = ensureColumnExists(
                db = db,
                tableName = "sugoroku_progress",
                columnName = "last_celebrated_step_index",
                alterSql = "ALTER TABLE sugoroku_progress ADD COLUMN last_celebrated_step_index INTEGER NOT NULL DEFAULT 0",
            )
            if (added) {
                db.execSQL(
                    "UPDATE sugoroku_progress SET last_celebrated_step_index = current_step_index",
                )
            }
        }

        private fun hasColumn(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String,
        ): Boolean = db.query("PRAGMA table_info($tableName)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            var found = false
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && cursor.getString(nameIndex) == columnName) {
                    found = true
                    break
                }
            }
            found
        }

        private fun ensureColumnExists(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String,
            alterSql: String,
        ): Boolean {
            val exists = hasColumn(db, tableName, columnName)
            if (!exists) {
                db.execSQL(alterSql)
            }
            return !exists
        }

        @Volatile
        private var instance: AidomariDatabase? = null

        fun getInstance(context: Context): AidomariDatabase =
            instance ?: synchronized(this) {
                instance ?: buildDatabase(context).also { instance = it }
            }

        private fun buildDatabase(context: Context): AidomariDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AidomariDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                )
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            SampleData.seedDatabase(db)
                        }
                    },
                )
                .fallbackToDestructiveMigration()
                .build()
    }
}
