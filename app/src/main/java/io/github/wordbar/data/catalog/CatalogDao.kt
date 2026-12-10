package io.github.wordbar.data.catalog

import androidx.room.Dao
import androidx.room.Query

@Dao
interface CatalogDao {
    @Query("SELECT * FROM dict_books ORDER BY sort_order ASC")
    suspend fun getAllBooks(): List<DictBookEntity>

    @Query("SELECT * FROM dict_books WHERE dict_key = :dictKey LIMIT 1")
    suspend fun getBook(dictKey: String): DictBookEntity?

    @Query("SELECT id, word_lower FROM catalog_words WHERE dict_key = :dictKey ORDER BY seq_index ASC")
    suspend fun getWordIdsForDict(dictKey: String): List<WordIdKey>

    @Query("SELECT * FROM catalog_words WHERE id = :id LIMIT 1")
    suspend fun getWordById(id: Long): CatalogWordEntity?

    @Query(
        """
        SELECT * FROM catalog_words
        WHERE word_lower IN (:wordLowers)
        GROUP BY word_lower
        """,
    )
    suspend fun getFirstWordsByLowers(wordLowers: List<String>): List<CatalogWordEntity>

    @Query(
        """
        SELECT * FROM catalog_words
        WHERE (:dictKey IS NULL OR dict_key = :dictKey)
          AND (word_lower LIKE :prefix || '%' OR trans_json LIKE '%' || :query || '%')
        ORDER BY CASE WHEN word_lower LIKE :prefix || '%' THEN 0 ELSE 1 END, seq_index ASC
        LIMIT :limit
        """,
    )
    suspend fun searchWords(
        dictKey: String?,
        prefix: String,
        query: String,
        limit: Int = 50,
    ): List<CatalogWordEntity>

    @Query("SELECT word_lower FROM catalog_words WHERE dict_key = :dictKey")
    suspend fun getWordLowersForDict(dictKey: String): List<String>
}
