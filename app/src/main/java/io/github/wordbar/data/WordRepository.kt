package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogDao
import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.user.CustomBookEntity
import io.github.wordbar.data.user.CustomWordEntity
import io.github.wordbar.data.user.DailyStatEntity
import io.github.wordbar.data.user.SearchHistoryEntity
import io.github.wordbar.data.user.UserDao
import io.github.wordbar.data.user.WordProgressEntity
import io.github.wordbar.data.user.WordbookEntity
import io.github.wordbar.data.user.WordbookEntryEntity
import io.github.wordbar.model.ActiveBookProgress
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DateWordCount
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.ExamItem
import io.github.wordbar.model.SearchHistoryItem
import io.github.wordbar.model.SentenceItem
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.StatsSummary
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.model.WordbookMeta
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

object SearchQueryHelper {
    fun escapeLike(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                '\\', '%', '_' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Filters out false-positive hits caused by SQL LIKE matching JSON field keys
     * (e.g. searching "pos" or "tran" against trans_json).
     */
    fun matchesWord(entry: WordEntry, query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        if (entry.wordLower.contains(lower)) return true
        return entry.trans.any { t ->
            t.tran.contains(trimmed, ignoreCase = true)
        }
    }
}

data class DictPool(
    val dictKey: String,
    val dictName: String,
    val orderedIds: LongArray,
    val progressById: Map<Long, WordProgress>,
)

interface WordRepository {
    suspend fun getAllDicts(): List<DictMeta>
    suspend fun loadDictPool(dictKey: String): DictPool
    suspend fun getWordById(id: Long): WordEntry?
    suspend fun getWordByLower(wordLower: String): WordEntry? = null
    suspend fun getWordsForDict(dictKey: String, limit: Int = 200, offset: Int = 0): List<WordEntry> = emptyList()
    suspend fun getActiveBookWordsAlphabetical(dictKey: String): List<WordEntry> = emptyList()
    suspend fun getActiveBookProgress(dictKey: String): ActiveBookProgress =
        ActiveBookProgress(dictKey = dictKey, dictName = dictKey, totalCount = 0, learnedCount = 0)
    fun observeActiveBookProgress(dictKey: String): Flow<ActiveBookProgress> =
        flowOf(ActiveBookProgress(dictKey = dictKey, dictName = dictKey, totalCount = 0, learnedCount = 0))

    suspend fun searchWords(query: String, dictKey: String? = null, limit: Int = 50): List<WordEntry>
    suspend fun getProgress(wordLower: String): WordProgress?
    suspend fun getAllProgress(): List<WordProgress>

    // v2 learned / review / study duration APIs
    suspend fun markWordLearned(
        wordLower: String,
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
        nowMillis: Long = System.currentTimeMillis(),
    ): WordProgress = WordProgress(wordLower = wordLower.trim().lowercase())

    suspend fun recordWordReviewed(
        wordLower: String,
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
        nowMillis: Long = System.currentTimeMillis(),
    ): WordProgress = WordProgress(wordLower = wordLower.trim().lowercase())

    suspend fun addStudySeconds(
        deltaSeconds: Int,
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
    ) {}

    suspend fun getLearnedDateCounts(): List<DateWordCount> = emptyList()
    suspend fun getLearnedWordsByDates(dateKeys: Set<String>): List<Pair<String, WordEntry>> = emptyList()
    fun observeLearnedWordCount(): Flow<Int> = flowOf(0)
    fun observeRecentLearnedCount(dateKeys: Set<String>): Flow<Int> = flowOf(0)

    // v2 Wordbooks (Single Source of Truth = wordbook_entries)
    suspend fun ensureDefaultWordbook() {}
    suspend fun getAllWordbooks(): List<WordbookMeta> = emptyList()
    fun observeWordbooks(): Flow<List<WordbookMeta>> = flowOf(emptyList())
    suspend fun createWordbook(name: String, nowMillis: Long = System.currentTimeMillis()): WordbookMeta =
        WordbookMeta(id = "", name = name, isDefault = false, wordCount = 0, createdMillis = nowMillis)
    suspend fun renameWordbook(bookId: String, newName: String) {}
    suspend fun deleteWordbook(bookId: String) {}
    suspend fun isWordInDefaultVocab(wordLower: String): Boolean = false
    fun observeDefaultFavoriteLowers(): Flow<Set<String>> = flowOf(emptySet())
    suspend fun toggleDefaultFavorite(wordLower: String, nowMillis: Long = System.currentTimeMillis()): Boolean = false
    suspend fun getWordbookIdsForWord(wordLower: String): Set<String> = emptySet()
    suspend fun setWordbooksForWord(
        wordLower: String,
        bookIds: Set<String>,
        nowMillis: Long = System.currentTimeMillis(),
    ) {}
    suspend fun addWordToWordbook(
        bookId: String,
        wordLower: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {}
    suspend fun removeWordFromWordbook(bookId: String, wordLower: String) {}
    suspend fun getWordsInWordbook(bookId: String): List<WordEntry> = emptyList()
    fun observeWordsInWordbook(bookId: String): Flow<List<WordEntry>> = flowOf(emptyList())
    suspend fun getAllWordbookExportData(): Pair<List<WordbookMeta>, Map<String, List<Pair<String, Long>>>> =
        emptyList<WordbookMeta>() to emptyMap()

    // v2 Search History
    suspend fun recordSearchHistory(word: WordEntry, nowMillis: Long = System.currentTimeMillis()) {}
    fun observeSearchHistory(): Flow<List<Pair<SearchHistoryItem, WordEntry?>>> = flowOf(emptyList())
    suspend fun clearSearchHistory() {}

    suspend fun getStatsSummary(rangeDays: Int = 7, today: LocalDate = LocalDate.now()): StatsSummary
    fun observeStatsSummary(rangeDays: Int = 7): Flow<StatsSummary>
    suspend fun getAllDailyStats(): List<DailyStat>
    suspend fun getTodayDailyStat(
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
    ): DailyStat? = getAllDailyStats().firstOrNull { it.dateKey == dateKey }
    suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode = RestoreMode.MERGE_LATEST,
    )
    suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode,
        wordbooks: List<WordbookMeta> = emptyList(),
        wordbookEntries: Map<String, List<Pair<String, Long>>> = emptyMap(),
        isLegacyWordbookFormat: Boolean = false,
    ) {
        restoreLearningData(progress, dailyStats, mode)
    }
    suspend fun restoreLearningData(
        backup: FullBackupData,
        mode: RestoreMode = RestoreMode.MERGE_LATEST,
    ) {
        val metas = backup.wordbooks.map { wb ->
            WordbookMeta(
                id = wb.id,
                name = wb.name,
                isDefault = wb.isDefault,
                wordCount = wb.entries.size,
                createdMillis = wb.createdMillis,
            )
        }
        val entriesMap = backup.wordbooks.associate { wb ->
            wb.id to wb.entries.map { it.wordLower to it.addedMillis }
        }
        restoreLearningData(
            progress = backup.progress,
            dailyStats = backup.dailyStats,
            mode = mode,
            wordbooks = metas,
            wordbookEntries = entriesMap,
            isLegacyWordbookFormat = backup.isLegacyWordbookFormat,
        )
    }
    suspend fun resetAllLearningData()
    suspend fun saveCustomBook(dictKey: String, name: String, words: List<WordEntry>)
    suspend fun renameCustomBook(dictKey: String, newName: String) {}
    suspend fun deleteCustomBook(dictKey: String)
    suspend fun getAllCustomBookBundles(): List<CustomBookBundle> = emptyList()

    companion object {
        const val CUSTOM_ID_OFFSET: Long = 1_000_000_000L
        const val CUSTOM_BOOK_PREFIX: String = "custom_"
    }
}

class RoomWordRepository(
    private val catalogDao: CatalogDao,
    private val userDao: UserDao,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val runInUserTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
) : WordRepository {

    // word_catalog.db is immutable read-only; cache per-book word lowers to avoid 49k-row scans on every dict picker open.
    private val catalogLowersCache = ConcurrentHashMap<String, List<String>>()

    private suspend fun getCatalogLowersCached(dictKey: String): List<String> {
        return catalogLowersCache[dictKey] ?: catalogDao.getWordLowersForDict(dictKey).also {
            catalogLowersCache[dictKey] = it
        }
    }

    override suspend fun getAllDicts(): List<DictMeta> {
        val learnedSet = userDao.getAllLearnedProgress().mapTo(HashSet()) { it.wordLower }

        val builtIn = catalogDao.getAllBooks().map { book ->
            val lowers = getCatalogLowersCached(book.dictKey)
            val learnedCount = lowers.count { it in learnedSet }.coerceAtMost(book.wordCount)
            DictMeta(
                key = book.dictKey,
                name = book.name,
                totalCount = book.wordCount,
                learnedCount = learnedCount,
                isCustom = false,
            )
        }

        val custom = userDao.getAllCustomBooks().map { book ->
            val lowers = userDao.getCustomWordLowers(book.dictKey)
            val learnedCount = lowers.count { it in learnedSet }.coerceAtMost(book.wordCount)
            DictMeta(
                key = book.dictKey,
                name = book.name,
                totalCount = book.wordCount,
                learnedCount = learnedCount,
                isCustom = true,
            )
        }

        return builtIn + custom
    }

    override suspend fun loadDictPool(dictKey: String): DictPool {
        val allProgress = userDao.getAllProgress().associate { it.wordLower to it.toModel() }

        if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            val book = userDao.getCustomBook(dictKey)
            if (book != null) {
                val pairs = userDao.getCustomWordIds(dictKey)
                val ids = LongArray(pairs.size)
                val progressById = HashMap<Long, WordProgress>(pairs.size)
                pairs.forEachIndexed { idx, pair ->
                    val encodedId = pair.id + WordRepository.CUSTOM_ID_OFFSET
                    ids[idx] = encodedId
                    allProgress[pair.wordLower]?.let { progressById[encodedId] = it }
                }
                return DictPool(book.dictKey, book.name, ids, progressById)
            }
        }

        // Built-in catalog book (fallback to first available book if key missing)
        val book = catalogDao.getBook(dictKey) ?: catalogDao.getAllBooks().firstOrNull()
        if (book == null) {
            return DictPool(dictKey, dictKey, LongArray(0), emptyMap())
        }
        val pairs = catalogDao.getWordIdsForDict(book.dictKey)
        val ids = LongArray(pairs.size)
        val progressById = HashMap<Long, WordProgress>(pairs.size)
        pairs.forEachIndexed { idx, pair ->
            ids[idx] = pair.id
            allProgress[pair.wordLower]?.let { progressById[pair.id] = it }
        }
        return DictPool(book.dictKey, book.name, ids, progressById)
    }

    override suspend fun getWordById(id: Long): WordEntry? {
        return if (id >= WordRepository.CUSTOM_ID_OFFSET) {
            userDao.getCustomWordById(id - WordRepository.CUSTOM_ID_OFFSET)?.toModel(json)
        } else {
            catalogDao.getWordById(id)?.toModel(json)
        }
    }

    override suspend fun getWordByLower(wordLower: String): WordEntry? {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return null
        return catalogDao.getFirstWordByLower(key)?.toModel(json)
            ?: userDao.getFirstCustomWordByLower(key)?.toModel(json)
    }

    override suspend fun getWordsForDict(dictKey: String, limit: Int, offset: Int): List<WordEntry> {
        val safeLimit = limit.coerceIn(1, 50_000)
        val safeOffset = offset.coerceAtLeast(0)
        if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            return userDao.getCustomWordsPaged(dictKey, safeLimit, safeOffset).map { it.toModel(json) }
        }
        return catalogDao.getWordsForDictPaged(dictKey, safeLimit, safeOffset).map { it.toModel(json) }
    }

    override suspend fun getActiveBookWordsAlphabetical(dictKey: String): List<WordEntry> {
        return if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            userDao.getCustomWordsAlphabetical(dictKey).map { it.toModel(json) }
        } else {
            catalogDao.getWordsForDictAlphabetical(dictKey).map { it.toModel(json) }
        }
    }

    override suspend fun getActiveBookProgress(dictKey: String): ActiveBookProgress {
        val learnedSet = userDao.getAllLearnedProgress().mapTo(HashSet()) { it.wordLower }
        return computeActiveBookProgress(dictKey, learnedSet)
    }

    override fun observeActiveBookProgress(dictKey: String): Flow<ActiveBookProgress> {
        return combine(
            userDao.observeAllProgress(),
            userDao.observeAllCustomBooks(),
        ) { progress, _ ->
            val learnedSet = progress.asSequence()
                .filter { !it.learnedDate.isNullOrBlank() }
                .mapTo(HashSet()) { it.wordLower }
            computeActiveBookProgress(dictKey, learnedSet)
        }
    }

    private suspend fun computeActiveBookProgress(
        dictKey: String,
        learnedSet: Set<String>,
    ): ActiveBookProgress {
        if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            val customBook = userDao.getCustomBook(dictKey)
            if (customBook != null) {
                val lowers = userDao.getCustomWordLowers(customBook.dictKey)
                val learnedCount = lowers.count { it in learnedSet }.coerceAtMost(customBook.wordCount)
                return ActiveBookProgress(
                    dictKey = customBook.dictKey,
                    dictName = customBook.name,
                    totalCount = customBook.wordCount,
                    learnedCount = learnedCount,
                )
            }
        }
        val book = catalogDao.getBook(dictKey) ?: catalogDao.getAllBooks().firstOrNull()
            ?: return ActiveBookProgress(dictKey = dictKey, dictName = dictKey, totalCount = 0, learnedCount = 0)
        val lowers = getCatalogLowersCached(book.dictKey)
        val learnedCount = lowers.count { it in learnedSet }.coerceAtMost(book.wordCount)
        return ActiveBookProgress(
            dictKey = book.dictKey,
            dictName = book.name,
            totalCount = book.wordCount,
            learnedCount = learnedCount,
        )
    }

    override suspend fun searchWords(query: String, dictKey: String?, limit: Int): List<WordEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val rawLower = trimmed.lowercase()
        val escapedLower = SearchQueryHelper.escapeLike(rawLower)
        val escapedRaw = SearchQueryHelper.escapeLike(trimmed)

        val queryLimit = (limit * 3).coerceAtLeast(100)
        val results = mutableListOf<WordEntry>()
        if (dictKey == null || !dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            results += catalogDao.searchWords(dictKey, rawLower, escapedLower, escapedRaw, queryLimit)
                .map { it.toModel(json) }
                .filter { SearchQueryHelper.matchesWord(it, trimmed) }
        }
        if (dictKey == null || dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            results += userDao.searchCustomWords(dictKey, rawLower, escapedLower, escapedRaw, queryLimit)
                .map { it.toModel(json) }
                .filter { SearchQueryHelper.matchesWord(it, trimmed) }
        }
        return results
            .distinctBy { it.wordLower }
            .sortedBy {
                when {
                    it.wordLower == rawLower -> 0
                    it.wordLower.startsWith(rawLower) -> 1
                    it.wordLower.contains(rawLower) -> 2
                    else -> 3
                }
            }
            .take(limit)
    }

    override suspend fun getProgress(wordLower: String): WordProgress? {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return null
        return userDao.getProgress(key)?.toModel()
    }

    override suspend fun getAllProgress(): List<WordProgress> {
        return userDao.getAllProgress().map { it.toModel() }
    }

    override suspend fun markWordLearned(
        wordLower: String,
        dateKey: String,
        nowMillis: Long,
    ): WordProgress {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return WordProgress(wordLower = key)
        val cleanDate = dateKey.trim().ifEmpty { StatsCalculator.formatDate(LocalDate.now()) }
        val cleanMillis = nowMillis.coerceAtLeast(0L)
        lateinit var result: WordProgressEntity
        runInUserTransaction {
            val existing = userDao.getProgress(key)
            if (existing != null && !existing.learnedDate.isNullOrBlank()) {
                result = existing
            } else {
                result = WordProgressEntity(
                    wordLower = key,
                    learnedDate = cleanDate,
                    learnedMillis = cleanMillis,
                    lastReviewedMillis = (existing?.lastReviewedMillis ?: 0L).coerceAtLeast(0L),
                    seenCount = (existing?.seenCount ?: 0).coerceAtLeast(0) + 1,
                )
                userDao.upsertProgress(result)
                bumpDailyStats(dateKey = cleanDate, learnedDelta = 1, shownDelta = 1)
            }
        }
        return result.toModel()
    }

    override suspend fun recordWordReviewed(
        wordLower: String,
        dateKey: String,
        nowMillis: Long,
    ): WordProgress {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return WordProgress(wordLower = key)
        val cleanDate = dateKey.trim().ifEmpty { StatsCalculator.formatDate(LocalDate.now()) }
        val cleanMillis = nowMillis.coerceAtLeast(0L)
        lateinit var result: WordProgressEntity
        runInUserTransaction {
            val existing = userDao.getProgress(key)
            result = WordProgressEntity(
                wordLower = key,
                learnedDate = existing?.learnedDate,
                learnedMillis = (existing?.learnedMillis ?: 0L).coerceAtLeast(0L),
                lastReviewedMillis = cleanMillis,
                seenCount = (existing?.seenCount ?: 0).coerceAtLeast(0) + 1,
            )
            userDao.upsertProgress(result)
            bumpDailyStats(dateKey = cleanDate, reviewedDelta = 1, shownDelta = 1)
        }
        return result.toModel()
    }

    override suspend fun addStudySeconds(deltaSeconds: Int, dateKey: String) {
        val cleanDate = dateKey.trim()
        if (deltaSeconds <= 0 || cleanDate.isEmpty()) return
        runInUserTransaction {
            bumpDailyStats(dateKey = cleanDate, studySecondsDelta = deltaSeconds)
        }
    }

    override suspend fun getLearnedDateCounts(): List<DateWordCount> {
        val learnedRows = userDao.getAllLearnedProgress()
        if (learnedRows.isEmpty()) return emptyList()
        val existingLowers = resolveExistingLowers(learnedRows.map { it.wordLower })
        val countsByDate = LinkedHashMap<String, Int>()
        for (row in learnedRows) {
            val date = row.learnedDate
            if (date.isNullOrBlank() || row.wordLower !in existingLowers) continue
            countsByDate[date] = (countsByDate[date] ?: 0) + 1
        }
        return countsByDate.entries
            .sortedByDescending { it.key }
            .map { DateWordCount(dateKey = it.key, count = it.value) }
    }

    override suspend fun getLearnedWordsByDates(dateKeys: Set<String>): List<Pair<String, WordEntry>> {
        if (dateKeys.isEmpty()) return emptyList()
        val rows = dateKeys.toList()
            .chunked(500)
            .flatMap { chunk -> userDao.getLearnedProgressByDates(chunk) }
            .sortedWith(
                compareByDescending<WordProgressEntity> { it.learnedDate.orEmpty() }
                    .thenByDescending { it.learnedMillis }
                    .thenBy { it.wordLower },
            )
        if (rows.isEmpty()) return emptyList()
        val resolved = resolveWordEntriesByLowers(rows.map { it.wordLower })
        return rows.mapNotNull { row ->
            val date = row.learnedDate?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val entry = resolved[row.wordLower] ?: return@mapNotNull null
            date to entry
        }
    }

    override fun observeLearnedWordCount(): Flow<Int> {
        return combine(
            userDao.observeAllProgress(),
            userDao.observeAllCustomBooks(),
        ) { progress, _ ->
            val learnedLowers = progress.asSequence()
                .filter { !it.learnedDate.isNullOrBlank() }
                .map { it.wordLower }
                .distinct()
                .toList()
            resolveExistingLowers(learnedLowers).size
        }
    }

    override fun observeRecentLearnedCount(dateKeys: Set<String>): Flow<Int> {
        if (dateKeys.isEmpty()) return flowOf(0)
        return combine(
            userDao.observeAllProgress(),
            userDao.observeAllCustomBooks(),
        ) { progress, _ ->
            val learnedLowers = progress.asSequence()
                .filter { entity ->
                    val d = entity.learnedDate
                    !d.isNullOrBlank() && d in dateKeys
                }
                .map { it.wordLower }
                .distinct()
                .toList()
            resolveExistingLowers(learnedLowers).size
        }
    }

    // Wordbooks
    override suspend fun ensureDefaultWordbook() {
        ensureDefaultWordbookLocked()
    }

    private suspend fun ensureDefaultWordbookLocked() {
        userDao.insertWordbookIgnore(
            WordbookEntity(
                id = WordbookIds.DEFAULT_VOCAB,
                name = WordbookIds.DEFAULT_VOCAB_NAME,
                isDefault = true,
                createdMillis = 0L,
                sortOrder = 0,
            ),
        )
    }

    override suspend fun getAllWordbooks(): List<WordbookMeta> {
        ensureDefaultWordbookLocked()
        return mapWordbooksWithExistingCounts(
            books = userDao.getAllWordbooks(),
            entries = userDao.getAllWordbookEntries(),
        )
    }

    override fun observeWordbooks(): Flow<List<WordbookMeta>> {
        return combine(
            userDao.observeWordbooks(),
            userDao.observeAllWordbookEntries(),
            userDao.observeAllCustomBooks(),
        ) { books, entries, _ ->
            mapWordbooksWithExistingCounts(books, entries)
        }.onStart { ensureDefaultWordbook() }
    }

    private suspend fun mapWordbooksWithExistingCounts(
        books: List<WordbookEntity>,
        entries: List<WordbookEntryEntity>,
    ): List<WordbookMeta> {
        val existingLowers = resolveExistingLowers(entries.map { it.wordLower })
        val countMap = HashMap<String, Int>(books.size)
        for (entry in entries) {
            if (entry.wordLower in existingLowers) {
                countMap[entry.bookId] = (countMap[entry.bookId] ?: 0) + 1
            }
        }
        return books.sortedWith(
            compareByDescending<WordbookEntity> { it.isDefault }
                .thenBy { it.sortOrder }
                .thenBy { it.createdMillis }
                .thenBy { it.id },
        ).map { entity ->
            WordbookMeta(
                id = entity.id,
                name = entity.name,
                isDefault = entity.isDefault,
                wordCount = countMap[entity.id] ?: 0,
                createdMillis = entity.createdMillis,
            )
        }
    }

    override suspend fun createWordbook(name: String, nowMillis: Long): WordbookMeta {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "词本名称不能为空" }
        lateinit var created: WordbookEntity
        runInUserTransaction {
            ensureDefaultWordbookLocked()
            val existing = userDao.getAllWordbooks()
            require(existing.none { it.name.trim().equals(trimmed, ignoreCase = true) }) {
                "词本名称「$trimmed」已存在"
            }
            val nextSortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1
            val id = "wb_" + UUID.randomUUID().toString().replace("-", "").take(12)
            created = WordbookEntity(
                id = id,
                name = trimmed,
                isDefault = false,
                createdMillis = nowMillis,
                sortOrder = nextSortOrder,
            )
            userDao.insertWordbookIgnore(created)
        }
        return WordbookMeta(
            id = created.id,
            name = created.name,
            isDefault = false,
            wordCount = 0,
            createdMillis = created.createdMillis,
        )
    }

    override suspend fun renameWordbook(bookId: String, newName: String) {
        require(bookId != WordbookIds.DEFAULT_VOCAB) { "默认生词本不可重命名" }
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "词本名称不能为空" }
        runInUserTransaction {
            ensureDefaultWordbookLocked()
            val existing = userDao.getAllWordbooks()
            require(existing.any { it.id == bookId }) { "词本不存在" }
            require(existing.none { it.id != bookId && it.name.trim().equals(trimmed, ignoreCase = true) }) {
                "词本名称「$trimmed」已存在"
            }
            userDao.renameWordbook(bookId, trimmed)
        }
    }

    override suspend fun deleteWordbook(bookId: String) {
        require(bookId != WordbookIds.DEFAULT_VOCAB) { "默认生词本不可删除" }
        runInUserTransaction {
            userDao.deleteWordbookEntries(bookId)
            userDao.deleteWordbook(bookId)
        }
    }

    override suspend fun isWordInDefaultVocab(wordLower: String): Boolean {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return false
        return userDao.isWordInWordbook(WordbookIds.DEFAULT_VOCAB, key)
    }

    override fun observeDefaultFavoriteLowers(): Flow<Set<String>> {
        return userDao.observeWordbookWordLowers(WordbookIds.DEFAULT_VOCAB).map { it.toSet() }
    }

    override suspend fun toggleDefaultFavorite(wordLower: String, nowMillis: Long): Boolean {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return false
        var isNowFav = false
        runInUserTransaction {
            ensureDefaultWordbookLocked()
            val exists = userDao.isWordInWordbook(WordbookIds.DEFAULT_VOCAB, key)
            if (exists) {
                userDao.deleteWordbookEntry(WordbookIds.DEFAULT_VOCAB, key)
                isNowFav = false
            } else {
                userDao.upsertWordbookEntry(
                    WordbookEntryEntity(
                        bookId = WordbookIds.DEFAULT_VOCAB,
                        wordLower = key,
                        addedMillis = nowMillis,
                    ),
                )
                isNowFav = true
            }
        }
        return isNowFav
    }

    override suspend fun getWordbookIdsForWord(wordLower: String): Set<String> {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return emptySet()
        return userDao.getWordbookIdsForWord(key).toSet()
    }

    override suspend fun setWordbooksForWord(
        wordLower: String,
        bookIds: Set<String>,
        nowMillis: Long,
    ) {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return
        runInUserTransaction {
            ensureDefaultWordbookLocked()
            val validIds = userDao.getAllWordbooks().mapTo(HashSet()) { it.id }
            val targetIds = bookIds.filterTo(LinkedHashSet()) { it in validIds }
            val existingEntries = userDao.getEntriesForWord(key).associateBy { it.bookId }
            for (oldBookId in existingEntries.keys) {
                if (oldBookId !in targetIds) {
                    userDao.deleteWordbookEntry(oldBookId, key)
                }
            }
            for (targetId in targetIds) {
                if (targetId !in existingEntries) {
                    userDao.upsertWordbookEntry(
                        WordbookEntryEntity(
                            bookId = targetId,
                            wordLower = key,
                            addedMillis = nowMillis,
                        ),
                    )
                }
            }
        }
    }

    override suspend fun addWordToWordbook(bookId: String, wordLower: String, nowMillis: Long) {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return
        runInUserTransaction {
            if (bookId == WordbookIds.DEFAULT_VOCAB) {
                ensureDefaultWordbookLocked()
            }
            if (userDao.getWordbook(bookId) == null) return@runInUserTransaction
            if (!userDao.isWordInWordbook(bookId, key)) {
                userDao.upsertWordbookEntry(
                    WordbookEntryEntity(
                        bookId = bookId,
                        wordLower = key,
                        addedMillis = nowMillis,
                    ),
                )
            }
        }
    }

    override suspend fun removeWordFromWordbook(bookId: String, wordLower: String) {
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return
        userDao.deleteWordbookEntry(bookId, key)
    }

    override suspend fun getWordsInWordbook(bookId: String): List<WordEntry> {
        val lowers = userDao.getWordbookWordLowers(bookId)
        return resolveOrderedWordEntries(lowers)
    }

    override fun observeWordsInWordbook(bookId: String): Flow<List<WordEntry>> {
        return combine(
            userDao.observeWordbookWordLowers(bookId),
            userDao.observeAllCustomBooks(),
        ) { lowers, _ ->
            resolveOrderedWordEntries(lowers)
        }
    }

    override suspend fun getAllWordbookExportData(): Pair<List<WordbookMeta>, Map<String, List<Pair<String, Long>>>> {
        val books = getAllWordbooks()
        val grouped = userDao.getAllWordbookEntries()
            .groupBy { it.bookId }
            .mapValues { (_, entries) -> entries.map { it.wordLower to it.addedMillis } }
        return books to grouped
    }

    // Search History
    override suspend fun recordSearchHistory(word: WordEntry, nowMillis: Long) {
        val key = word.wordLower.trim().lowercase()
        if (key.isEmpty()) return
        val display = word.word.trim().ifEmpty { key }
        runInUserTransaction {
            userDao.upsertSearchHistory(
                SearchHistoryEntity(
                    wordLower = key,
                    displayWord = display,
                    searchedMillis = nowMillis,
                ),
            )
            userDao.trimSearchHistory(limit = SEARCH_HISTORY_LIMIT)
        }
    }

    override fun observeSearchHistory(): Flow<List<Pair<SearchHistoryItem, WordEntry?>>> {
        return combine(
            userDao.observeSearchHistory(limit = SEARCH_HISTORY_LIMIT),
            userDao.observeAllCustomBooks(),
        ) { historyEntities, _ ->
            val resolved = resolveWordEntriesByLowers(historyEntities.map { it.wordLower })
            historyEntities.map { entity ->
                val item = SearchHistoryItem(
                    wordLower = entity.wordLower,
                    displayWord = entity.displayWord,
                    searchedMillis = entity.searchedMillis,
                )
                item to resolved[entity.wordLower]
            }
        }
    }

    override suspend fun clearSearchHistory() {
        userDao.clearSearchHistory()
    }

    private suspend fun bumpDailyStats(
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
        shownDelta: Int = 0,
        learnedDelta: Int = 0,
        reviewedDelta: Int = 0,
        studySecondsDelta: Int = 0,
    ) {
        val cleanDate = dateKey.trim()
        if (cleanDate.isEmpty()) return
        val existing = userDao.getDailyStat(cleanDate)
        userDao.upsertDailyStat(
            DailyStatEntity(
                dateKey = cleanDate,
                learnedCount = (existing?.learnedCount ?: 0) + learnedDelta,
                reviewedCount = (existing?.reviewedCount ?: 0) + reviewedDelta,
                studySeconds = (existing?.studySeconds ?: 0) + studySecondsDelta,
                shownCount = (existing?.shownCount ?: 0) + shownDelta,
            ),
        )
    }

    override suspend fun getStatsSummary(rangeDays: Int, today: LocalDate): StatsSummary {
        val daily = userDao.getAllDailyStats().map { it.toModel() }
        val progress = filterExistingProgress(userDao.getAllProgress())
        return StatsCalculator.buildSummary(daily, progress, today, rangeDays)
    }

    override fun observeStatsSummary(rangeDays: Int): Flow<StatsSummary> {
        return combine(
            userDao.observeAllDailyStats(),
            userDao.observeAllProgress(),
            userDao.observeAllCustomBooks(),
        ) { daily, progress, _ ->
            StatsCalculator.buildSummary(
                dailyStats = daily.map { it.toModel() },
                progressList = filterExistingProgress(progress),
                today = LocalDate.now(),
                rangeDays = rangeDays,
            )
        }
    }

    private suspend fun filterExistingProgress(
        progress: List<WordProgressEntity>,
    ): List<WordProgress> {
        if (progress.isEmpty()) return emptyList()
        val existingLowers = resolveExistingLowers(progress.map { it.wordLower })
        return progress
            .asSequence()
            .filter { it.wordLower in existingLowers }
            .map { it.toModel() }
            .toList()
    }

    override suspend fun getAllDailyStats(): List<DailyStat> {
        return userDao.getAllDailyStats().map { it.toModel() }
    }

    override suspend fun getTodayDailyStat(dateKey: String): DailyStat? {
        val cleanDate = dateKey.trim()
        if (cleanDate.isEmpty()) return null
        return userDao.getDailyStat(cleanDate)?.toModel()
    }

    override suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode,
    ) {
        restoreLearningDataImpl(
            progress = progress,
            dailyStats = dailyStats,
            mode = mode,
            wordbooks = emptyList(),
            wordbookEntries = emptyMap(),
            isLegacyWordbookFormat = true,
        )
    }

    override suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode,
        wordbooks: List<WordbookMeta>,
        wordbookEntries: Map<String, List<Pair<String, Long>>>,
        isLegacyWordbookFormat: Boolean,
    ) {
        restoreLearningDataImpl(
            progress = progress,
            dailyStats = dailyStats,
            mode = mode,
            wordbooks = wordbooks,
            wordbookEntries = wordbookEntries,
            isLegacyWordbookFormat = isLegacyWordbookFormat,
        )
    }

    private suspend fun restoreLearningDataImpl(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode,
        wordbooks: List<WordbookMeta>,
        wordbookEntries: Map<String, List<Pair<String, Long>>>,
        isLegacyWordbookFormat: Boolean,
    ) {
        runInUserTransaction {
            ensureDefaultWordbookLocked()

            val incomingProgress = mutableListOf<WordProgress>()
            for (raw in progress) {
                val key = raw.wordLower.trim().lowercase()
                if (key.isEmpty()) continue
                val learnedDate = raw.learnedDate?.trim()?.takeIf { it.isNotEmpty() }
                val learnedMillis = raw.learnedMillis.coerceAtLeast(0L)
                val lastReviewedMillis = raw.lastReviewedMillis.coerceAtLeast(0L)
                val seenCount = raw.seenCount.coerceAtLeast(0)
                if (learnedDate != null || lastReviewedMillis > 0L || seenCount > 0) {
                    incomingProgress.add(
                        WordProgress(
                            wordLower = key,
                            learnedDate = learnedDate,
                            learnedMillis = learnedMillis,
                            lastReviewedMillis = lastReviewedMillis,
                            seenCount = seenCount,
                        ),
                    )
                }
            }

            val incomingDaily = dailyStats.mapNotNull { stat ->
                val cleanDate = stat.dateKey.trim()
                if (cleanDate.isEmpty()) return@mapNotNull null
                DailyStat(
                    dateKey = cleanDate,
                    learnedCount = stat.learnedCount.coerceAtLeast(0),
                    reviewedCount = stat.reviewedCount.coerceAtLeast(0),
                    studySeconds = stat.studySeconds.coerceAtLeast(0),
                    shownCount = stat.shownCount.coerceAtLeast(0),
                )
            }

            val finalProgress: List<WordProgress>
            val finalDaily: List<DailyStat>

            if (mode == RestoreMode.OVERWRITE) {
                userDao.resetAllLearningData()
                if (isLegacyWordbookFormat) {
                    userDao.deleteWordbookEntries(WordbookIds.DEFAULT_VOCAB)
                } else {
                    userDao.clearAllWordbookEntries()
                    userDao.deleteNonDefaultWordbooks()
                }
                ensureDefaultWordbookLocked()
                finalProgress = BackupMerger.mergeProgress(emptyList(), incomingProgress)
                finalDaily = BackupMerger.mergeDailyStats(emptyList(), incomingDaily)
            } else {
                val localProgress = userDao.getAllProgress().map { it.toModel() }
                val localDaily = userDao.getAllDailyStats().map { it.toModel() }
                finalProgress = BackupMerger.mergeProgress(localProgress, incomingProgress)
                finalDaily = BackupMerger.mergeDailyStats(localDaily, incomingDaily)
            }

            finalProgress.chunked(500).forEach { chunk ->
                userDao.upsertProgressBatch(chunk.map { it.toEntity() })
            }
            finalDaily.chunked(500).forEach { chunk ->
                userDao.upsertDailyStatBatch(chunk.map { it.toEntity() })
            }

            restoreWordbooksAndEntries(wordbooks, wordbookEntries, isLegacyWordbookFormat)
        }
    }

    private suspend fun restoreWordbooksAndEntries(
        wordbooks: List<WordbookMeta>,
        wordbookEntries: Map<String, List<Pair<String, Long>>>,
        isLegacyWordbookFormat: Boolean,
    ): Map<String, String> {
        val idRemap = HashMap<String, String>()
        if (wordbooks.isNotEmpty()) {
            val existingBooks = userDao.getAllWordbooks()
            var nextSort = (existingBooks.maxOfOrNull { it.sortOrder } ?: 0) + 1
            val byId = existingBooks.associateBy { it.id }.toMutableMap()
            val byNameLower = existingBooks.associateBy { it.name.trim().lowercase() }.toMutableMap()

            for (wb in wordbooks) {
                if (wb.id == WordbookIds.DEFAULT_VOCAB || wb.isDefault) {
                    idRemap[wb.id] = WordbookIds.DEFAULT_VOCAB
                    continue
                }
                if (isLegacyWordbookFormat) continue
                val trimmedName = wb.name.trim()
                if (wb.id.isBlank() || trimmedName.isEmpty()) continue
                val existingById = byId[wb.id]
                if (existingById != null) {
                    idRemap[wb.id] = existingById.id
                    continue
                }
                val existingByName = byNameLower[trimmedName.lowercase()]
                if (existingByName != null) {
                    idRemap[wb.id] = existingByName.id
                    continue
                }
                val entity = WordbookEntity(
                    id = wb.id,
                    name = trimmedName,
                    isDefault = false,
                    createdMillis = wb.createdMillis.coerceAtLeast(0L),
                    sortOrder = nextSort++,
                )
                userDao.insertWordbookIgnore(entity)
                byId[entity.id] = entity
                byNameLower[trimmedName.lowercase()] = entity
                idRemap[wb.id] = wb.id
            }
        }

        if (wordbookEntries.isNotEmpty()) {
            val validBookIds = if (isLegacyWordbookFormat) {
                setOf(WordbookIds.DEFAULT_VOCAB)
            } else {
                userDao.getAllWordbooks().mapTo(HashSet()) { it.id }
            }
            val dedupIncoming = LinkedHashMap<Pair<String, String>, Long>()
            for ((rawBookId, items) in wordbookEntries) {
                val targetBookId = idRemap[rawBookId] ?: rawBookId
                if (targetBookId !in validBookIds) continue
                for ((rawWord, addedMillis) in items) {
                    val lower = rawWord.trim().lowercase()
                    if (lower.isEmpty()) continue
                    val cleanMillis = addedMillis.coerceAtLeast(0L)
                    val key = targetBookId to lower
                    val prev = dedupIncoming[key]
                    dedupIncoming[key] = if (prev == null) cleanMillis else max(prev, cleanMillis)
                }
            }
            if (dedupIncoming.isNotEmpty()) {
                val existingMillis = userDao.getAllWordbookEntries()
                    .associate { (it.bookId to it.wordLower) to it.addedMillis }
                val toInsert = mutableListOf<WordbookEntryEntity>()
                for ((key, incomingAdded) in dedupIncoming) {
                    val existingAdded = existingMillis[key]
                    val entity = WordbookEntryEntity(
                        bookId = key.first,
                        wordLower = key.second,
                        addedMillis = incomingAdded,
                    )
                    if (existingAdded == null) {
                        toInsert.add(entity)
                    } else if (incomingAdded > existingAdded) {
                        userDao.upsertWordbookEntry(entity)
                    }
                }
                toInsert.chunked(500).forEach { chunk ->
                    userDao.upsertWordbookEntriesIgnore(chunk)
                }
            }
        }
        return idRemap
    }

    override suspend fun resetAllLearningData() {
        userDao.resetAllLearningData()
    }

    override suspend fun saveCustomBook(dictKey: String, name: String, words: List<WordEntry>) {
        val normalizedKey = if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            dictKey
        } else {
            WordRepository.CUSTOM_BOOK_PREFIX + dictKey
        }
        runInUserTransaction {
            userDao.deleteCustomBookWithWords(normalizedKey)
            userDao.insertCustomBook(
                CustomBookEntity(
                    dictKey = normalizedKey,
                    name = name,
                    wordCount = words.size,
                    createdMillis = System.currentTimeMillis(),
                ),
            )
            words.chunked(500).forEachIndexed { chunkIdx, chunk ->
                val baseSeq = chunkIdx * 500
                val entities = chunk.mapIndexed { idx, w ->
                    CustomWordEntity(
                        dictKey = normalizedKey,
                        seqIndex = baseSeq + idx,
                        word = w.word,
                        wordLower = w.wordLower,
                        usPhonetic = w.usPhonetic,
                        ukPhonetic = w.ukPhonetic,
                        transJson = json.encodeToString(w.trans),
                        sentsJson = json.encodeToString(w.sentences),
                        examsJson = json.encodeToString(w.exams),
                    )
                }
                userDao.insertCustomWords(entities)
            }
        }
    }

    override suspend fun renameCustomBook(dictKey: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        userDao.renameCustomBook(dictKey, trimmed)
    }

    override suspend fun deleteCustomBook(dictKey: String) {
        userDao.deleteCustomBookWithWords(dictKey)
    }

    override suspend fun getAllCustomBookBundles(): List<CustomBookBundle> {
        return userDao.getAllCustomBooks().map { book ->
            val words = userDao.getAllCustomWordsForBook(book.dictKey).map { it.toModel(json) }
            CustomBookBundle(dictKey = book.dictKey, name = book.name, words = words)
        }
    }

    private suspend fun resolveExistingLowers(wordLowers: List<String>): Set<String> {
        if (wordLowers.isEmpty()) return emptySet()
        val existing = HashSet<String>(wordLowers.size)
        for (chunk in wordLowers.distinct().chunked(500)) {
            catalogDao.getFirstWordsByLowers(chunk).forEach { existing.add(it.wordLower) }
            val remaining = chunk.filter { it !in existing }
            if (remaining.isNotEmpty()) {
                userDao.getFirstCustomWordsByLowers(remaining).forEach { existing.add(it.wordLower) }
            }
        }
        return existing
    }

    private suspend fun resolveWordEntriesByLowers(wordLowers: List<String>): Map<String, WordEntry> {
        if (wordLowers.isEmpty()) return emptyMap()
        val map = HashMap<String, WordEntry>(wordLowers.size)
        for (chunk in wordLowers.distinct().chunked(500)) {
            for (c in catalogDao.getFirstWordsByLowers(chunk)) {
                map.putIfAbsent(c.wordLower, c.toModel(json))
            }
            val remaining = chunk.filter { it !in map }
            if (remaining.isNotEmpty()) {
                for (cw in userDao.getFirstCustomWordsByLowers(remaining)) {
                    map.putIfAbsent(cw.wordLower, cw.toModel(json))
                }
            }
        }
        return map
    }

    private suspend fun resolveOrderedWordEntries(orderedLowers: List<String>): List<WordEntry> {
        if (orderedLowers.isEmpty()) return emptyList()
        val resolved = resolveWordEntriesByLowers(orderedLowers)
        val result = ArrayList<WordEntry>(orderedLowers.size)
        val seen = HashSet<String>(orderedLowers.size)
        for (lower in orderedLowers) {
            if (!seen.add(lower)) continue
            resolved[lower]?.let { result.add(it) }
        }
        return result
    }

    private companion object {
        const val SEARCH_HISTORY_LIMIT = 50
    }
}

private fun CatalogWordEntity.toModel(json: Json): WordEntry = WordEntry(
    id = id,
    dictKey = dictKey,
    word = word,
    wordLower = wordLower,
    usPhonetic = usPhonetic,
    ukPhonetic = ukPhonetic,
    trans = runCatching { json.decodeFromString<List<TransItem>>(transJson) }.getOrDefault(emptyList()),
    sentences = runCatching { json.decodeFromString<List<SentenceItem>>(sentsJson) }.getOrDefault(emptyList()),
    exams = runCatching { json.decodeFromString<List<ExamItem>>(examsJson) }.getOrDefault(emptyList()),
)

private fun CustomWordEntity.toModel(json: Json): WordEntry = WordEntry(
    id = id + WordRepository.CUSTOM_ID_OFFSET,
    dictKey = dictKey,
    word = word,
    wordLower = wordLower,
    usPhonetic = usPhonetic,
    ukPhonetic = ukPhonetic,
    trans = runCatching { json.decodeFromString<List<TransItem>>(transJson) }.getOrDefault(emptyList()),
    sentences = runCatching { json.decodeFromString<List<SentenceItem>>(sentsJson) }.getOrDefault(emptyList()),
    exams = runCatching { json.decodeFromString<List<ExamItem>>(examsJson) }.getOrDefault(emptyList()),
)

private fun WordProgressEntity.toModel(): WordProgress = WordProgress(
    wordLower = wordLower,
    learnedDate = learnedDate,
    learnedMillis = learnedMillis.coerceAtLeast(0L),
    lastReviewedMillis = lastReviewedMillis.coerceAtLeast(0L),
    seenCount = seenCount.coerceAtLeast(0),
)

private fun WordProgress.toEntity(): WordProgressEntity = WordProgressEntity(
    wordLower = wordLower.trim().lowercase(),
    learnedDate = learnedDate?.trim()?.takeIf { it.isNotEmpty() },
    learnedMillis = learnedMillis.coerceAtLeast(0L),
    lastReviewedMillis = lastReviewedMillis.coerceAtLeast(0L),
    seenCount = seenCount.coerceAtLeast(0),
)

private fun DailyStatEntity.toModel(): DailyStat = DailyStat(
    dateKey = dateKey,
    learnedCount = learnedCount,
    reviewedCount = reviewedCount,
    studySeconds = studySeconds,
    shownCount = shownCount,
)

private fun DailyStat.toEntity(): DailyStatEntity = DailyStatEntity(
    dateKey = dateKey.trim(),
    learnedCount = learnedCount.coerceAtLeast(0),
    reviewedCount = reviewedCount.coerceAtLeast(0),
    studySeconds = studySeconds.coerceAtLeast(0),
    shownCount = shownCount.coerceAtLeast(0),
)
