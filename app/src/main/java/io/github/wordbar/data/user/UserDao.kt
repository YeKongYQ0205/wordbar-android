package io.github.wordbar.data.user

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.wordbar.data.catalog.WordIdKey
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM word_progress")
    suspend fun getAllProgress(): List<WordProgressEntity>

    @Query("SELECT * FROM word_progress")
    fun observeAllProgress(): Flow<List<WordProgressEntity>>

    @Query("SELECT * FROM word_progress WHERE word_lower = :wordLower LIMIT 1")
    suspend fun getProgress(wordLower: String): WordProgressEntity?

    @Query("SELECT word_lower FROM word_progress WHERE mastery = :mastery ORDER BY last_updated_millis DESC")
    suspend fun getWordLowersByMastery(mastery: String): List<String>

    @Query("SELECT word_lower FROM word_progress WHERE is_favorite = 1 ORDER BY last_updated_millis DESC")
    suspend fun getFavoriteWordLowers(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(entity: WordProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgressBatch(entities: List<WordProgressEntity>)

    @Query("DELETE FROM word_progress WHERE word_lower = :wordLower")
    suspend fun deleteProgress(wordLower: String)

    @Query("DELETE FROM word_progress")
    suspend fun clearProgress()

    @Query("SELECT * FROM daily_stats ORDER BY date_key ASC")
    suspend fun getAllDailyStats(): List<DailyStatEntity>

    @Query("SELECT * FROM daily_stats ORDER BY date_key ASC")
    fun observeAllDailyStats(): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats WHERE date_key = :dateKey LIMIT 1")
    suspend fun getDailyStat(dateKey: String): DailyStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyStat(entity: DailyStatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyStatBatch(entities: List<DailyStatEntity>)

    @Query("DELETE FROM daily_stats")
    suspend fun clearDailyStats()

    // Custom books
    @Query("SELECT * FROM custom_books ORDER BY created_millis DESC")
    suspend fun getAllCustomBooks(): List<CustomBookEntity>

    @Query("SELECT * FROM custom_books ORDER BY created_millis DESC")
    fun observeAllCustomBooks(): Flow<List<CustomBookEntity>>

    @Query("SELECT * FROM custom_books WHERE dict_key = :dictKey LIMIT 1")
    suspend fun getCustomBook(dictKey: String): CustomBookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomBook(book: CustomBookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomWords(words: List<CustomWordEntity>)

    @Query("SELECT id, word_lower FROM custom_words WHERE dict_key = :dictKey ORDER BY seq_index ASC")
    suspend fun getCustomWordIds(dictKey: String): List<WordIdKey>

    @Query("SELECT * FROM custom_words WHERE id = :rawId LIMIT 1")
    suspend fun getCustomWordById(rawId: Long): CustomWordEntity?

    @Query("SELECT * FROM custom_words WHERE id IN (:rawIds)")
    suspend fun getCustomWordsByIds(rawIds: List<Long>): List<CustomWordEntity>

    @Query("SELECT * FROM custom_words WHERE dict_key = :dictKey ORDER BY seq_index ASC LIMIT :limit OFFSET :offset")
    suspend fun getCustomWordsPaged(dictKey: String, limit: Int, offset: Int): List<CustomWordEntity>

    @Query("SELECT * FROM custom_words WHERE dict_key = :dictKey ORDER BY seq_index ASC")
    suspend fun getAllCustomWordsForBook(dictKey: String): List<CustomWordEntity>

    @Query("UPDATE custom_books SET name = :newName WHERE dict_key = :dictKey")
    suspend fun renameCustomBook(dictKey: String, newName: String)

    @Query("SELECT word_lower FROM custom_words WHERE dict_key = :dictKey")
    suspend fun getCustomWordLowers(dictKey: String): List<String>

    @Query(
        """
        SELECT * FROM custom_words
        WHERE word_lower IN (:wordLowers)
        GROUP BY word_lower
        """,
    )
    suspend fun getFirstCustomWordsByLowers(wordLowers: List<String>): List<CustomWordEntity>

    @Query(
        """
        SELECT * FROM custom_words
        WHERE (:dictKey IS NULL OR dict_key = :dictKey)
          AND (
            word_lower LIKE '%' || :escapedLower || '%' ESCAPE '\'
            OR trans_json LIKE '%' || :escapedRaw || '%' ESCAPE '\'
          )
        ORDER BY
          CASE
            WHEN word_lower = :rawLower THEN 0
            WHEN word_lower LIKE :escapedLower || '%' ESCAPE '\' THEN 1
            WHEN word_lower LIKE '%' || :escapedLower || '%' ESCAPE '\' THEN 2
            ELSE 3
          END,
          seq_index ASC
        LIMIT :limit
        """,
    )
    suspend fun searchCustomWords(
        dictKey: String?,
        rawLower: String,
        escapedLower: String,
        escapedRaw: String,
        limit: Int = 100,
    ): List<CustomWordEntity>

    @Query("DELETE FROM custom_words WHERE dict_key = :dictKey")
    suspend fun deleteCustomWords(dictKey: String)

    @Query("DELETE FROM custom_books WHERE dict_key = :dictKey")
    suspend fun deleteCustomBook(dictKey: String)

    @Transaction
    suspend fun deleteCustomBookWithWords(dictKey: String) {
        deleteCustomWords(dictKey)
        deleteCustomBook(dictKey)
    }

    @Transaction
    suspend fun resetAllLearningData() {
        clearProgress()
        clearDailyStats()
    }
}
