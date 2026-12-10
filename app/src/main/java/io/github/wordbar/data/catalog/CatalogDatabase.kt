package io.github.wordbar.data.catalog

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DictBookEntity::class, CatalogWordEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao

    companion object {
        private const val DB_NAME = "word_catalog.db"
        private const val ASSET_PATH = "databases/word_catalog.db"

        fun create(context: Context): CatalogDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CatalogDatabase::class.java,
                DB_NAME,
            )
                .createFromAsset(ASSET_PATH)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
