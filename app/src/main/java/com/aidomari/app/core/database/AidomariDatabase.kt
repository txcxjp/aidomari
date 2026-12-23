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
    version = 14,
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

        private fun ensureColumnExists(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String,
            alterSql: String,
        ): Boolean {
            val exists = db.query("PRAGMA table_info($tableName)").use { cursor ->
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
