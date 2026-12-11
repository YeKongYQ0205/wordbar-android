package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogDao
import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.catalog.DictBookEntity
import io.github.wordbar.data.catalog.WordIdKey
import io.github.wordbar.data.user.CustomBookEntity
import io.github.wordbar.data.user.CustomWordEntity
import io.github.wordbar.data.user.DailyStatEntity
import io.github.wordbar.data.user.SearchHistoryEntity
import io.github.wordbar.data.user.UserDao
import io.github.wordbar.data.user.WordProgressEntity
import io.github.wordbar.data.user.WordbookCountRow
import io.github.wordbar.data.user.WordbookEntity
import io.github.wordbar.data.user.WordbookEntryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal class InMemoryCatalogDao(
    books: List<DictBookEntity> = defaultBooks(),
    words: List<CatalogWordEntity> = defaultWords(),
) : CatalogDao {
    var wordLowersQueries = 0
    private val books = books.toList()
    private val words = words.toList()

    override suspend fun getAllBooks(): List<DictBookEntity> = books.sortedBy { it.sortOrder }

    override suspend fun getBook(dictKey: String): DictBookEntity? = books.find { it.dictKey == dictKey }

    override suspend fun getWordIdsForDict(dictKey: String): List<WordIdKey> =
        words.filter { it.dictKey == dictKey }.sortedBy { it.seqIndex }.map { WordIdKey(it.id, it.wordLower) }

    override suspend fun getWordById(id: Long): CatalogWordEntity? = words.find { it.id == id }

    override suspend fun getWordsByIds(ids: List<Long>): List<CatalogWordEntity> = words.filter { it.id in ids }

    override suspend fun getWordsForDictPaged(dictKey: String, limit: Int, offset: Int): List<CatalogWordEntity> =
        words.filter { it.dictKey == dictKey }.sortedBy { it.seqIndex }.drop(offset).take(limit)

    override suspend fun getWordsForDictAlphabetical(dictKey: String): List<CatalogWordEntity> =
        words.filter { it.dictKey == dictKey }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.wordLower })

    override suspend fun getFirstWordByLower(wordLower: String): CatalogWordEntity? =
        words.firstOrNull { it.wordLower == wordLower }

    override suspend fun getFirstWordsByLowers(wordLowers: List<String>): List<CatalogWordEntity> {
        val set = wordLowers.toHashSet()
        return words.filter { it.wordLower in set }.distinctBy { it.wordLower }
    }

    override suspend fun searchWords(
        dictKey: String?,
        rawLower: String,
        escapedLower: String,
        escapedRaw: String,
        limit: Int,
    ): List<CatalogWordEntity> {
        return words.filter { w ->
            (dictKey == null || w.dictKey == dictKey) &&
                (w.wordLower.contains(rawLower) || w.transJson.contains(rawLower, ignoreCase = true))
        }.take(limit)
    }

    override suspend fun getWordLowersForDict(dictKey: String): List<String> {
        wordLowersQueries++
        return words.filter { it.dictKey == dictKey }.map { it.wordLower }
    }

    companion object {
        fun defaultBooks(): List<DictBookEntity> = listOf(
            DictBookEntity("CET4", "大学英语四级", 2, 0),
        )

        fun defaultWords(): List<CatalogWordEntity> = listOf(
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
    }
}

internal class InMemoryUserDao : UserDao {
    private var nextCustomWordId = 1L
    private val progress = LinkedHashMap<String, WordProgressEntity>()
    private val daily = LinkedHashMap<String, DailyStatEntity>()
    private val customBooks = LinkedHashMap<String, CustomBookEntity>()
    private val customWords = mutableListOf<CustomWordEntity>()
    private val wordbooks = LinkedHashMap<String, WordbookEntity>()
    private val wordbookEntries = LinkedHashMap<Pair<String, String>, WordbookEntryEntity>()
    private val searchHistory = LinkedHashMap<String, SearchHistoryEntity>()

    private val progressFlow = MutableStateFlow<List<WordProgressEntity>>(emptyList())
    private val dailyFlow = MutableStateFlow<List<DailyStatEntity>>(emptyList())
    private val customBooksFlow = MutableStateFlow<List<CustomBookEntity>>(emptyList())
    private val wordbooksFlow = MutableStateFlow<List<WordbookEntity>>(emptyList())
    private val wordbookEntriesFlow = MutableStateFlow<List<WordbookEntryEntity>>(emptyList())
    private val searchHistoryFlow = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())

    override suspend fun getAllProgress(): List<WordProgressEntity> = progress.values.toList()
    override fun observeAllProgress(): Flow<List<WordProgressEntity>> = progressFlow
    override suspend fun getProgress(wordLower: String): WordProgressEntity? = progress[wordLower]

    override suspend fun getAllLearnedProgress(): List<WordProgressEntity> =
        progress.values
            .filter { !it.learnedDate.isNullOrBlank() }
            .sortedWith(
                compareByDescending<WordProgressEntity> { it.learnedDate }
                    .thenByDescending { it.learnedMillis }
                    .thenBy { it.wordLower },
            )

    override suspend fun getLearnedProgressByDates(dateKeys: List<String>): List<WordProgressEntity> {
        val set = dateKeys.toHashSet()
        return progress.values
            .filter { !it.learnedDate.isNullOrBlank() && it.learnedDate in set }
            .sortedWith(
                compareByDescending<WordProgressEntity> { it.learnedDate }
                    .thenByDescending { it.learnedMillis }
                    .thenBy { it.wordLower },
            )
    }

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
    override fun observeAllCustomBooks(): Flow<List<CustomBookEntity>> = customBooksFlow
    override suspend fun getCustomBook(dictKey: String): CustomBookEntity? = customBooks[dictKey]

    override suspend fun insertCustomBook(book: CustomBookEntity) {
        customBooks[book.dictKey] = book
        customBooksFlow.value = customBooks.values.toList()
    }

    override suspend fun insertCustomWords(words: List<CustomWordEntity>) {
        words.forEach { w ->
            val assignedId = if (w.id == 0L) nextCustomWordId++ else w.id
            customWords.add(w.copy(id = assignedId))
        }
    }

    override suspend fun getCustomWordIds(dictKey: String): List<WordIdKey> =
        customWords.filter { it.dictKey == dictKey }.sortedBy { it.seqIndex }.map { WordIdKey(it.id, it.wordLower) }

    override suspend fun getCustomWordById(rawId: Long): CustomWordEntity? = customWords.find { it.id == rawId }
    override suspend fun getCustomWordsByIds(rawIds: List<Long>): List<CustomWordEntity> = customWords.filter { it.id in rawIds }

    override suspend fun getCustomWordsPaged(dictKey: String, limit: Int, offset: Int): List<CustomWordEntity> =
        customWords.filter { it.dictKey == dictKey }.sortedBy { it.seqIndex }.drop(offset).take(limit)

    override suspend fun getAllCustomWordsForBook(dictKey: String): List<CustomWordEntity> =
        customWords.filter { it.dictKey == dictKey }.sortedBy { it.seqIndex }

    override suspend fun getCustomWordsAlphabetical(dictKey: String): List<CustomWordEntity> =
        customWords.filter { it.dictKey == dictKey }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.wordLower })

    override suspend fun renameCustomBook(dictKey: String, newName: String) {
        customBooks[dictKey]?.let {
            customBooks[dictKey] = it.copy(name = newName)
            customBooksFlow.value = customBooks.values.toList()
        }
    }

    override suspend fun getCustomWordLowers(dictKey: String): List<String> =
        customWords.filter { it.dictKey == dictKey }.map { it.wordLower }

    override suspend fun getFirstCustomWordByLower(wordLower: String): CustomWordEntity? =
        customWords.firstOrNull { it.wordLower == wordLower }

    override suspend fun getFirstCustomWordsByLowers(wordLowers: List<String>): List<CustomWordEntity> {
        val set = wordLowers.toHashSet()
        return customWords.filter { it.wordLower in set }.distinctBy { it.wordLower }
    }

    override suspend fun searchCustomWords(
        dictKey: String?,
        rawLower: String,
        escapedLower: String,
        escapedRaw: String,
        limit: Int,
    ): List<CustomWordEntity> {
        return customWords.filter { w ->
            (dictKey == null || w.dictKey == dictKey) &&
                (w.wordLower.contains(rawLower) || w.transJson.contains(rawLower, ignoreCase = true))
        }.take(limit)
    }

    override suspend fun deleteCustomWords(dictKey: String) {
        customWords.removeAll { it.dictKey == dictKey }
    }

    override suspend fun deleteCustomBook(dictKey: String) {
        customBooks.remove(dictKey)
        customBooksFlow.value = customBooks.values.toList()
    }

    // Wordbooks
    private fun sortedWordbooks(): List<WordbookEntity> =
        wordbooks.values.sortedWith(
            compareByDescending<WordbookEntity> { it.isDefault }
                .thenBy { it.sortOrder }
                .thenBy { it.createdMillis }
                .thenBy { it.id },
        )

    private fun refreshWordbooksFlow() {
        wordbooksFlow.value = sortedWordbooks()
    }

    private fun refreshWordbookEntriesFlow() {
        wordbookEntriesFlow.value = wordbookEntries.values.toList()
    }

    override suspend fun getAllWordbooks(): List<WordbookEntity> = sortedWordbooks()
    override fun observeWordbooks(): Flow<List<WordbookEntity>> = wordbooksFlow
    override suspend fun getWordbook(bookId: String): WordbookEntity? = wordbooks[bookId]

    override suspend fun insertWordbookIgnore(entity: WordbookEntity) {
        if (!wordbooks.containsKey(entity.id)) {
            wordbooks[entity.id] = entity
            refreshWordbooksFlow()
        }
    }

    override suspend fun renameWordbook(bookId: String, newName: String) {
        wordbooks[bookId]?.let {
            wordbooks[bookId] = it.copy(name = newName)
            refreshWordbooksFlow()
        }
    }

    override suspend fun deleteWordbook(bookId: String) {
        wordbooks.remove(bookId)
        wordbookEntries.keys.removeAll { it.first == bookId }
        refreshWordbooksFlow()
        refreshWordbookEntriesFlow()
    }

    override suspend fun deleteNonDefaultWordbooks() {
        val removedIds = wordbooks.values.filter { !it.isDefault }.map { it.id }.toSet()
        removedIds.forEach { wordbooks.remove(it) }
        wordbookEntries.keys.removeAll { it.first in removedIds }
        refreshWordbooksFlow()
        refreshWordbookEntriesFlow()
    }

    override suspend fun getWordbookCounts(): List<WordbookCountRow> =
        wordbookEntries.values.groupingBy { it.bookId }.eachCount()
            .map { (bookId, cnt) -> WordbookCountRow(bookId, cnt) }

    override fun observeWordbookCounts(): Flow<List<WordbookCountRow>> =
        wordbookEntriesFlow.map { list ->
            list.groupingBy { it.bookId }.eachCount()
                .map { (bookId, cnt) -> WordbookCountRow(bookId, cnt) }
        }

    override suspend fun isWordInWordbook(bookId: String, wordLower: String): Boolean =
        wordbookEntries.containsKey(bookId to wordLower)

    override suspend fun getWordbookWordLowers(bookId: String): List<String> =
        wordbookEntries.values
            .filter { it.bookId == bookId }
            .sortedWith(compareByDescending<WordbookEntryEntity> { it.addedMillis }.thenBy { it.wordLower })
            .map { it.wordLower }

    override fun observeWordbookWordLowers(bookId: String): Flow<List<String>> =
        wordbookEntriesFlow.map { list ->
            list.filter { it.bookId == bookId }
                .sortedWith(compareByDescending<WordbookEntryEntity> { it.addedMillis }.thenBy { it.wordLower })
                .map { it.wordLower }
        }

    override suspend fun getWordbookIdsForWord(wordLower: String): List<String> =
        wordbookEntries.values.filter { it.wordLower == wordLower }.map { it.bookId }

    override suspend fun getEntriesForWord(wordLower: String): List<WordbookEntryEntity> =
        wordbookEntries.values.filter { it.wordLower == wordLower }

    override suspend fun getAllWordbookEntries(): List<WordbookEntryEntity> =
        wordbookEntries.values.sortedWith(
            compareBy<WordbookEntryEntity> { it.bookId }
                .thenByDescending { it.addedMillis }
                .thenBy { it.wordLower },
        )

    override fun observeAllWordbookEntries(): Flow<List<WordbookEntryEntity>> =
        wordbookEntriesFlow.map { list ->
            list.sortedWith(
                compareBy<WordbookEntryEntity> { it.bookId }
                    .thenByDescending { it.addedMillis }
                    .thenBy { it.wordLower },
            )
        }

    override suspend fun upsertWordbookEntry(entry: WordbookEntryEntity) {
        wordbookEntries[entry.bookId to entry.wordLower] = entry
        refreshWordbookEntriesFlow()
    }

    override suspend fun upsertWordbookEntriesIgnore(entries: List<WordbookEntryEntity>) {
        var changed = false
        for (entry in entries) {
            val key = entry.bookId to entry.wordLower
            if (!wordbookEntries.containsKey(key)) {
                wordbookEntries[key] = entry
                changed = true
            }
        }
        if (changed) refreshWordbookEntriesFlow()
    }

    override suspend fun deleteWordbookEntry(bookId: String, wordLower: String) {
        if (wordbookEntries.remove(bookId to wordLower) != null) {
            refreshWordbookEntriesFlow()
        }
    }

    override suspend fun deleteWordbookEntries(bookId: String) {
        if (wordbookEntries.keys.removeAll { it.first == bookId }) {
            refreshWordbookEntriesFlow()
        }
    }

    override suspend fun clearAllWordbookEntries() {
        wordbookEntries.clear()
        refreshWordbookEntriesFlow()
    }

    // Search history
    private fun sortedHistory(limit: Int): List<SearchHistoryEntity> =
        searchHistory.values
            .sortedWith(compareByDescending<SearchHistoryEntity> { it.searchedMillis }.thenBy { it.wordLower })
            .take(limit)

    override fun observeSearchHistory(limit: Int): Flow<List<SearchHistoryEntity>> =
        searchHistoryFlow.map { list ->
            list.sortedWith(compareByDescending<SearchHistoryEntity> { it.searchedMillis }.thenBy { it.wordLower })
                .take(limit)
        }

    override suspend fun upsertSearchHistory(entry: SearchHistoryEntity) {
        searchHistory[entry.wordLower] = entry
        searchHistoryFlow.value = searchHistory.values.toList()
    }

    override suspend fun trimSearchHistory(limit: Int) {
        val keep = sortedHistory(limit).map { it.wordLower }.toHashSet()
        searchHistory.keys.retainAll(keep)
        searchHistoryFlow.value = searchHistory.values.toList()
    }

    override suspend fun clearSearchHistory() {
        searchHistory.clear()
        searchHistoryFlow.value = emptyList()
    }
}
