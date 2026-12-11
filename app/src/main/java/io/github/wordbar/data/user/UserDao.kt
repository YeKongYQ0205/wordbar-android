package io.github.wordbar.data.user

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.wordbar.data.catalog.WordIdKey
import kotlinx.coroutines.flow.Flow

data class WordbookCountRow(
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "cnt") val count: Int,
)

@Dao
interface UserDao {
    // Word progress
    @Query("SELECT * FROM word_progress")
    suspend fun getAllProgress(): List<WordProgressEntity>

    @Query("SELECT * FROM word_progress")
    fun observeAllProgress(): Flow<List<WordProgressEntity>>

    @Query("SELECT * FROM word_progress WHERE word_lower = :wordLower LIMIT 1")
    suspend fun getProgress(wordLower: String): WordProgressEntity?

    @Query(
        """
        SELECT * FROM word_progress
        WHERE learned_date IS NOT NULL AND learned_date != ''
        ORDER BY learned_date DESC, learned_millis DESC, word_lower ASC
        """,
    )
    suspend fun getAllLearnedProgress(): List<WordProgressEntity>

    @Query(
        """
        SELECT * FROM word_progress
        WHERE learned_date IN (:dateKeys)
        ORDER BY learned_date DESC, learned_millis DESC, word_lower ASC
        """,
    )
    suspend fun getLearnedProgressByDates(dateKeys: List<String>): List<WordProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(entity: WordProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgressBatch(entities: List<WordProgressEntity>)

    @Query("DELETE FROM word_progress WHERE word_lower = :wordLower")
    suspend fun deleteProgress(wordLower: String)

    @Query("DELETE FROM word_progress")
    suspend fun clearProgress()

    // Daily stats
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

    @Query("SELECT * FROM custom_words WHERE dict_key = :dictKey ORDER BY word_lower COLLATE NOCASE ASC")
    suspend fun getCustomWordsAlphabetical(dictKey: String): List<CustomWordEntity>

    @Query("UPDATE custom_books SET name = :newName WHERE dict_key = :dictKey")
    suspend fun renameCustomBook(dictKey: String, newName: String)

    @Query("SELECT word_lower FROM custom_words WHERE dict_key = :dictKey")
    suspend fun getCustomWordLowers(dictKey: String): List<String>

    @Query("SELECT * FROM custom_words WHERE word_lower = :wordLower LIMIT 1")
    suspend fun getFirstCustomWordByLower(wordLower: String): CustomWordEntity?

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

    // Wordbooks
    @Query("SELECT * FROM wordbooks ORDER BY is_default DESC, sort_order ASC, created_millis ASC, id ASC")
    suspend fun getAllWordbooks(): List<WordbookEntity>

    @Query("SELECT * FROM wordbooks ORDER BY is_default DESC, sort_order ASC, created_millis ASC, id ASC")
    fun observeWordbooks(): Flow<List<WordbookEntity>>

    @Query("SELECT * FROM wordbooks WHERE id = :bookId LIMIT 1")
    suspend fun getWordbook(bookId: String): WordbookEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertWordbookIgnore(entity: WordbookEntity)

    @Query("UPDATE wordbooks SET name = :newName WHERE id = :bookId")
    suspend fun renameWordbook(bookId: String, newName: String)

    @Query("DELETE FROM wordbooks WHERE id = :bookId")
    suspend fun deleteWordbook(bookId: String)

    @Query("DELETE FROM wordbooks WHERE is_default = 0")
    suspend fun deleteNonDefaultWordbooks()

    @Query("SELECT book_id, COUNT(*) AS cnt FROM wordbook_entries GROUP BY book_id")
    suspend fun getWordbookCounts(): List<WordbookCountRow>

    @Query("SELECT book_id, COUNT(*) AS cnt FROM wordbook_entries GROUP BY book_id")
    fun observeWordbookCounts(): Flow<List<WordbookCountRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM wordbook_entries WHERE book_id = :bookId AND word_lower = :wordLower)")
    suspend fun isWordInWordbook(bookId: String, wordLower: String): Boolean

    @Query("SELECT word_lower FROM wordbook_entries WHERE book_id = :bookId ORDER BY added_millis DESC, word_lower ASC")
    suspend fun getWordbookWordLowers(bookId: String): List<String>

    @Query("SELECT word_lower FROM wordbook_entries WHERE book_id = :bookId ORDER BY added_millis DESC, word_lower ASC")
    fun observeWordbookWordLowers(bookId: String): Flow<List<String>>

    @Query("SELECT book_id FROM wordbook_entries WHERE word_lower = :wordLower")
    suspend fun getWordbookIdsForWord(wordLower: String): List<String>

    @Query("SELECT * FROM wordbook_entries WHERE word_lower = :wordLower")
    suspend fun getEntriesForWord(wordLower: String): List<WordbookEntryEntity>

    @Query("SELECT * FROM wordbook_entries ORDER BY book_id ASC, added_millis DESC, word_lower ASC")
    suspend fun getAllWordbookEntries(): List<WordbookEntryEntity>

    @Query("SELECT * FROM wordbook_entries ORDER BY book_id ASC, added_millis DESC, word_lower ASC")
    fun observeAllWordbookEntries(): Flow<List<WordbookEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWordbookEntry(entry: WordbookEntryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun upsertWordbookEntriesIgnore(entries: List<WordbookEntryEntity>)

    @Query("DELETE FROM wordbook_entries WHERE book_id = :bookId AND word_lower = :wordLower")
    suspend fun deleteWordbookEntry(bookId: String, wordLower: String)

    @Query("DELETE FROM wordbook_entries WHERE book_id = :bookId")
    suspend fun deleteWordbookEntries(bookId: String)

    @Query("DELETE FROM wordbook_entries")
    suspend fun clearAllWordbookEntries()

    // Search history
    @Query("SELECT * FROM search_history ORDER BY searched_millis DESC, word_lower ASC LIMIT :limit")
    fun observeSearchHistory(limit: Int = 50): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(entry: SearchHistoryEntity)

    @Query(
        """
        DELETE FROM search_history
        WHERE word_lower NOT IN (
            SELECT word_lower FROM search_history
            ORDER BY searched_millis DESC, word_lower ASC
            LIMIT :limit
        )
        """,
    )
    suspend fun trimSearchHistory(limit: Int = 50)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Transaction
    suspend fun resetAllLearningData() {
        clearProgress()
        clearDailyStats()
        clearSearchHistory()
    }
}
