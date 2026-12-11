package io.github.wordbar.data.user

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.wordbar.model.WordbookIds

@Database(
    entities = [
        WordProgressEntity::class,
        DailyStatEntity::class,
        WordbookEntity::class,
        WordbookEntryEntity::class,
        SearchHistoryEntity::class,
        CustomBookEntity::class,
        CustomWordEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao

    companion object {
        private const val DB_NAME = "user_learning.db"

        private val DEFAULT_WORDBOOK_SEED_SQL =
            "INSERT OR IGNORE INTO `wordbooks` (`id`, `name`, `is_default`, `created_millis`, `sort_order`) " +
                "VALUES ('${WordbookIds.DEFAULT_VOCAB}', '${WordbookIds.DEFAULT_VOCAB_NAME}', 1, 0, 0)"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wordbooks` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `is_default` INTEGER NOT NULL, `created_millis` INTEGER NOT NULL, `sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wordbook_entries` (`book_id` TEXT NOT NULL, `word_lower` TEXT NOT NULL, `added_millis` INTEGER NOT NULL, PRIMARY KEY(`book_id`, `word_lower`), FOREIGN KEY(`book_id`) REFERENCES `wordbooks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_wb_entries_word` ON `wordbook_entries` (`word_lower`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_wb_entries_book_added` ON `wordbook_entries` (`book_id`, `added_millis`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `search_history` (`word_lower` TEXT NOT NULL, `display_word` TEXT NOT NULL, `searched_millis` INTEGER NOT NULL, PRIMARY KEY(`word_lower`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_search_history_time` ON `search_history` (`searched_millis`)",
                )

                db.execSQL(DEFAULT_WORDBOOK_SEED_SQL)
                db.execSQL(
                    "INSERT OR IGNORE INTO `wordbook_entries` (`book_id`, `word_lower`, `added_millis`) " +
                        "SELECT '${WordbookIds.DEFAULT_VOCAB}', `word_lower`, `last_updated_millis` " +
                        "FROM `word_progress` WHERE `is_favorite` = 1",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `word_progress_new` (`word_lower` TEXT NOT NULL, `learned_date` TEXT, `learned_millis` INTEGER NOT NULL, `last_reviewed_millis` INTEGER NOT NULL, `seen_count` INTEGER NOT NULL, PRIMARY KEY(`word_lower`))",
                )
                db.execSQL(
                    "INSERT INTO `word_progress_new` (`word_lower`, `learned_date`, `learned_millis`, `last_reviewed_millis`, `seen_count`) " +
                        "SELECT `word_lower`, " +
                        "CASE WHEN `last_updated_millis` > 0 THEN date(`last_updated_millis` / 1000, 'unixepoch', 'localtime') ELSE date('now', 'localtime') END, " +
                        "`last_updated_millis`, 0, `seen_count` " +
                        "FROM `word_progress` WHERE `mastery` = 'KNOWN'",
                )
                db.execSQL("DROP TABLE `word_progress`")
                db.execSQL("ALTER TABLE `word_progress_new` RENAME TO `word_progress`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `idx_progress_learned_date` ON `word_progress` (`learned_date`)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `daily_stats_new` (`date_key` TEXT NOT NULL, `learned_count` INTEGER NOT NULL, `reviewed_count` INTEGER NOT NULL, `study_seconds` INTEGER NOT NULL, `shown_count` INTEGER NOT NULL, PRIMARY KEY(`date_key`))",
                )
                db.execSQL(
                    "INSERT INTO `daily_stats_new` (`date_key`, `learned_count`, `reviewed_count`, `study_seconds`, `shown_count`) " +
                        "SELECT `date_key`, `marked_count`, 0, 0, `shown_count` FROM `daily_stats`",
                )
                db.execSQL("DROP TABLE `daily_stats`")
                db.execSQL("ALTER TABLE `daily_stats_new` RENAME TO `daily_stats`")
            }
        }

        fun create(context: Context): UserDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                UserDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(MIGRATION_1_2)
                .addCallback(
                    object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            db.execSQL(DEFAULT_WORDBOOK_SEED_SQL)
                        }
                    },
                )
                .build()
        }
    }
}
