package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogDao
import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.catalog.DictBookEntity
import io.github.wordbar.data.catalog.WordIdKey
import io.github.wordbar.data.user.CustomBookEntity
import io.github.wordbar.data.user.CustomWordEntity
import io.github.wordbar.data.user.DailyStatEntity
import io.github.wordbar.data.user.UserDao
import io.github.wordbar.data.user.WordProgressEntity
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomWordRepositoryTest {

    @Test
    fun getAllDictsCachesReadOnlyCatalogWordLowersAcrossCalls() = runTest {
        val catalogDao = InMemoryCatalogDao()
        val userDao = InMemoryUserDao()
        val repo = RoomWordRepository(catalogDao, userDao)

        val first = repo.getAllDicts()
        assertEquals(1, first.size)
        assertEquals(1, catalogDao.wordLowersQueries)

        val second = repo.getAllDicts()
        assertEquals(1, second.size)
        assertEquals("Catalog lowers must be cached instead of re-querying SQLite", 1, catalogDao.wordLowersQueries)
    }

    @Test
    fun toggleFavoriteDoesNotInflateSeenCountOrUnfavoriteMarkedCount() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val favOn = repo.toggleFavorite("inspect", nowMillis = 1000L)
        assertTrue(favOn.isFavorite)
        assertEquals(0, favOn.seenCount)
        assertEquals(1, repo.getAllDailyStats().sumOf { it.markedCount })

        val favOff = repo.toggleFavorite("inspect", nowMillis = 2000L)
        assertFalse(favOff.isFavorite)
        assertEquals(0, favOff.seenCount)
        assertEquals("Unfavoriting must not increment markedCount", 1, repo.getAllDailyStats().sumOf { it.markedCount })
    }

    @Test
    fun searchWordsFiltersOutJsonKeyFalsePositivesAndSupportsVirtualScope() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val posHits = repo.searchWords("pos")
        assertTrue("Searching JSON key 'pos' must not return words whose trans_json only has {\"pos\":...}", posHits.isEmpty())

        val substrHits = repo.searchWords("spect")
        assertEquals(listOf("inspect"), substrHits.map { it.wordLower })

        repo.toggleFavorite("vivid", nowMillis = 1000L)
        val favOnly = repo.searchWords("生", dictKey = VirtualDictKeys.FAVORITES)
        assertEquals(listOf("vivid"), favOnly.map { it.wordLower })
    }

    @Test
    fun restoreLearningDataSupportsMergeAndOverwriteModes() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.markMastery("inspect", MasteryStatus.KNOWN, nowMillis = 5000L)
        repo.incrementShown(dateKey = "2026-12-10", delta = 40)

        // Merge with older progress for 'inspect' + new progress for 'vivid'
        repo.restoreLearningData(
            progress = listOf(
                WordProgress("inspect", MasteryStatus.UNKNOWN, lastUpdatedMillis = 1000L),
                WordProgress("vivid", MasteryStatus.KNOWN, isFavorite = true, lastUpdatedMillis = 2000L),
            ),
            dailyStats = listOf(DailyStat("2026-12-10", shownCount = 15, markedCount = 9)),
            mode = RestoreMode.MERGE_LATEST,
        )
        assertEquals(MasteryStatus.KNOWN, repo.getProgress("inspect")?.mastery)
        assertEquals(MasteryStatus.KNOWN, repo.getProgress("vivid")?.mastery)
        assertEquals(40, repo.getTodayShown("2026-12-10"))

        // Overwrite replaces local records cleanly
        repo.restoreLearningData(
            progress = listOf(WordProgress("vivid", MasteryStatus.UNKNOWN, lastUpdatedMillis = 3000L)),
            dailyStats = listOf(DailyStat("2026-12-10", shownCount = 5, markedCount = 1)),
            mode = RestoreMode.OVERWRITE,
        )
        assertEquals(null, repo.getProgress("inspect"))
        assertEquals(MasteryStatus.UNKNOWN, repo.getProgress("vivid")?.mastery)
        assertEquals(5, repo.getTodayShown("2026-12-10"))
    }

    private class InMemoryCatalogDao : CatalogDao {
        var wordLowersQueries = 0
        private val books = listOf(DictBookEntity("CET4", "大学英语四级", 2, 0))
        private val words = listOf(
            CatalogWordEntity(
                id = 1L,
                dictKey = "CET4",
                seqIndex = 0,
                word = "inspect",
                wordLower = "inspect",
                usPhonetic = "ɪnˈspekt",
                ukPhonetic = "",
                transJson = """[{"pos":"v","tran":"检查，视察"}]""",
                sentsJson = "[]",
                examsJson = "[]",
            ),
            CatalogWordEntity(
                id = 2L,
                dictKey = "CET4",
                seqIndex = 1,
                word = "vivid",
                wordLower = "vivid",
                usPhonetic = "ˈvɪvɪd",
                ukPhonetic = "",
                transJson = """[{"pos":"adj","tran":"生动的"}]""",
                sentsJson = "[]",
                examsJson = "[]",
            ),
        )

        override suspend fun getAllBooks(): List<DictBookEntity> = books
        override suspend fun getBook(dictKey: String): DictBookEntity? = books.find { it.dictKey == dictKey }
        override suspend fun getWordIdsForDict(dictKey: String): List<WordIdKey> =
            words.filter { it.dictKey == dictKey }.map { WordIdKey(it.id, it.wordLower) }
        override suspend fun getWordById(id: Long): CatalogWordEntity? = words.find { it.id == id }
        override suspend fun getWordsByIds(ids: List<Long>): List<CatalogWordEntity> = words.filter { it.id in ids }
        override suspend fun getWordsForDictPaged(dictKey: String, limit: Int, offset: Int): List<CatalogWordEntity> =
            words.filter { it.dictKey == dictKey }.drop(offset).take(limit)
        override suspend fun getFirstWordsByLowers(wordLowers: List<String>): List<CatalogWordEntity> =
            words.filter { it.wordLower in wordLowers }
        override suspend fun searchWords(
            dictKey: String?,
            rawLower: String,
            escapedLower: String,
            escapedRaw: String,
            limit: Int,
        ): List<CatalogWordEntity> {
            // Simulate SQLite LIKE matching trans_json raw text (including JSON keys!)
            return words.filter { w ->
                (dictKey == null || w.dictKey == dictKey) &&
                    (w.wordLower.contains(rawLower) || w.transJson.contains(rawLower, ignoreCase = true))
            }.take(limit)
        }
        override suspend fun getWordLowersForDict(dictKey: String): List<String> {
            wordLowersQueries++
            return words.filter { it.dictKey == dictKey }.map { it.wordLower }
        }
    }

    private class InMemoryUserDao : UserDao {
        private val progress = LinkedHashMap<String, WordProgressEntity>()
        private val daily = LinkedHashMap<String, DailyStatEntity>()
        private val customBooks = LinkedHashMap<String, CustomBookEntity>()
        private val customWords = mutableListOf<CustomWordEntity>()
        private val progressFlow = MutableStateFlow<List<WordProgressEntity>>(emptyList())
        private val dailyFlow = MutableStateFlow<List<DailyStatEntity>>(emptyList())
        private val booksFlow = MutableStateFlow<List<CustomBookEntity>>(emptyList())

        override suspend fun getAllProgress(): List<WordProgressEntity> = progress.values.toList()
        override fun observeAllProgress(): Flow<List<WordProgressEntity>> = progressFlow
        override suspend fun getProgress(wordLower: String): WordProgressEntity? = progress[wordLower]
        override suspend fun getWordLowersByMastery(mastery: String): List<String> =
            progress.values.filter { it.mastery == mastery }.map { it.wordLower }
        override suspend fun getFavoriteWordLowers(): List<String> =
            progress.values.filter { it.isFavorite }.map { it.wordLower }
        override suspend fun upsertProgress(entity: WordProgressEntity) {
            progress[entity.wordLower] = entity
            progressFlow.value = progress.values.toList()
        }
        override suspend fun upsertProgressBatch(entities: List<WordProgressEntity>) {
            entities.forEach { progress[it.wordLower] = it }
            progressFlow.value = progress.values.toList()
        }
        override suspend fun deleteProgress(wordLower: String) {
            progress.remove(wordLower)
            progressFlow.value = progress.values.toList()
        }
        override suspend fun clearProgress() {
            progress.clear()
            progressFlow.value = emptyList()
        }
        override suspend fun getAllDailyStats(): List<DailyStatEntity> = daily.values.sortedBy { it.dateKey }
        override fun observeAllDailyStats(): Flow<List<DailyStatEntity>> = dailyFlow
        override suspend fun getDailyStat(dateKey: String): DailyStatEntity? = daily[dateKey]
        override suspend fun upsertDailyStat(entity: DailyStatEntity) {
            daily[entity.dateKey] = entity
            dailyFlow.value = daily.values.sortedBy { it.dateKey }
        }
        override suspend fun upsertDailyStatBatch(entities: List<DailyStatEntity>) {
            entities.forEach { daily[it.dateKey] = it }
            dailyFlow.value = daily.values.sortedBy { it.dateKey }
        }
        override suspend fun clearDailyStats() {
            daily.clear()
            dailyFlow.value = emptyList()
        }
        override suspend fun getAllCustomBooks(): List<CustomBookEntity> = customBooks.values.toList()
        override fun observeAllCustomBooks(): Flow<List<CustomBookEntity>> = booksFlow
        override suspend fun getCustomBook(dictKey: String): CustomBookEntity? = customBooks[dictKey]
        override suspend fun insertCustomBook(book: CustomBookEntity) {
            customBooks[book.dictKey] = book
            booksFlow.value = customBooks.values.toList()
        }
        override suspend fun insertCustomWords(words: List<CustomWordEntity>) {
            customWords.addAll(words)
        }
        override suspend fun getCustomWordIds(dictKey: String): List<WordIdKey> =
            customWords.filter { it.dictKey == dictKey }.map { WordIdKey(it.id, it.wordLower) }
        override suspend fun getCustomWordById(rawId: Long): CustomWordEntity? = customWords.find { it.id == rawId }
        override suspend fun getCustomWordsByIds(rawIds: List<Long>): List<CustomWordEntity> = customWords.filter { it.id in rawIds }
        override suspend fun getCustomWordsPaged(dictKey: String, limit: Int, offset: Int): List<CustomWordEntity> =
            customWords.filter { it.dictKey == dictKey }.drop(offset).take(limit)
        override suspend fun getAllCustomWordsForBook(dictKey: String): List<CustomWordEntity> =
            customWords.filter { it.dictKey == dictKey }
        override suspend fun renameCustomBook(dictKey: String, newName: String) {
            customBooks[dictKey]?.let { customBooks[dictKey] = it.copy(name = newName) }
        }
        override suspend fun getCustomWordLowers(dictKey: String): List<String> =
            customWords.filter { it.dictKey == dictKey }.map { it.wordLower }
        override suspend fun getFirstCustomWordsByLowers(wordLowers: List<String>): List<CustomWordEntity> =
            customWords.filter { it.wordLower in wordLowers }
        override suspend fun searchCustomWords(
            dictKey: String?,
            rawLower: String,
            escapedLower: String,
            escapedRaw: String,
            limit: Int,
        ): List<CustomWordEntity> = emptyList()
        override suspend fun deleteCustomWords(dictKey: String) {
            customWords.removeAll { it.dictKey == dictKey }
        }
        override suspend fun deleteCustomBook(dictKey: String) {
            customBooks.remove(dictKey)
            booksFlow.value = customBooks.values.toList()
        }
    }
}
