package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogDao
import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.user.CustomBookEntity
import io.github.wordbar.data.user.CustomWordEntity
import io.github.wordbar.data.user.DailyStatEntity
import io.github.wordbar.data.user.UserDao
import io.github.wordbar.data.user.WordProgressEntity
import io.github.wordbar.engine.SpacedRepetition
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.ExamItem
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.SentenceItem
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.StatsSummary
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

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
    suspend fun getWordsForDict(dictKey: String, limit: Int = 200, offset: Int = 0): List<WordEntry> = emptyList()
    suspend fun searchWords(query: String, dictKey: String? = null, limit: Int = 50): List<WordEntry>
    suspend fun getProgress(wordLower: String): WordProgress?
    suspend fun getAllProgress(): List<WordProgress>
    suspend fun markMastery(wordLower: String, status: MasteryStatus, nowMillis: Long = System.currentTimeMillis()): WordProgress
    suspend fun restoreWordProgress(wordLower: String, previous: WordProgress?) {}
    suspend fun toggleFavorite(wordLower: String, nowMillis: Long = System.currentTimeMillis()): WordProgress
    suspend fun incrementShown(dateKey: String = StatsCalculator.formatDate(LocalDate.now()), delta: Int = 1)
    suspend fun getTodayShown(dateKey: String = StatsCalculator.formatDate(LocalDate.now())): Int =
        getStatsSummary(rangeDays = 1).todayShown
    suspend fun getStatsSummary(rangeDays: Int = 7, today: LocalDate = LocalDate.now()): StatsSummary
    fun observeStatsSummary(rangeDays: Int = 7): Flow<StatsSummary>
    suspend fun getAllDailyStats(): List<DailyStat>
    suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode = RestoreMode.MERGE_LATEST,
    )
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

    // word_catalog.db is immutable read-only; cache per-book word lowers to avoid 49k-row scans on every DictsScreen open.
    private val catalogLowersCache = ConcurrentHashMap<String, List<String>>()

    override suspend fun getAllDicts(): List<DictMeta> {
        val progressMap = userDao.getAllProgress().associateBy { it.wordLower }
        val knownSet = progressMap.values
            .filter { it.mastery == MasteryStatus.KNOWN.name }
            .mapTo(HashSet()) { it.wordLower }

        val builtIn = catalogDao.getAllBooks().map { book ->
            val lowers = catalogLowersCache[book.dictKey] ?: catalogDao.getWordLowersForDict(book.dictKey).also {
                catalogLowersCache[book.dictKey] = it
            }
            val knownCount = lowers.count { it in knownSet }
            DictMeta(
                key = book.dictKey,
                name = book.name,
                totalCount = book.wordCount,
                knownCount = knownCount,
                isCustom = false,
            )
        }

        val custom = userDao.getAllCustomBooks().map { book ->
            val lowers = userDao.getCustomWordLowers(book.dictKey)
            val knownCount = lowers.count { it in knownSet }
            DictMeta(
                key = book.dictKey,
                name = book.name,
                totalCount = book.wordCount,
                knownCount = knownCount,
                isCustom = true,
            )
        }

        return builtIn + custom
    }

    override suspend fun loadDictPool(dictKey: String): DictPool {
        val allProgressList = userDao.getAllProgress().map { it.toModel() }
        val allProgress = allProgressList.associateBy { it.wordLower }

        if (VirtualDictKeys.isVirtual(dictKey)) {
            val targetLowers = resolveVirtualLowers(dictKey, allProgressList)
            val resolvedIds = mutableListOf<Long>()
            val progressById = HashMap<Long, WordProgress>()
            val seen = HashSet<String>()

            for (chunk in targetLowers.chunked(500)) {
                val catWords = catalogDao.getFirstWordsByLowers(chunk).associateBy { it.wordLower }
                val custWords = userDao.getFirstCustomWordsByLowers(chunk).associateBy { it.wordLower }
                for (lower in chunk) {
                    if (!seen.add(lower)) continue
                    val id = catWords[lower]?.id
                        ?: custWords[lower]?.id?.plus(WordRepository.CUSTOM_ID_OFFSET)
                        ?: continue
                    resolvedIds.add(id)
                    allProgress[lower]?.let { progressById[id] = it }
                }
            }

            return DictPool(
                dictKey = dictKey,
                dictName = VirtualDictKeys.displayName(dictKey),
                orderedIds = resolvedIds.toLongArray(),
                progressById = progressById,
            )
        }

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

    private suspend fun resolveVirtualLowers(
        dictKey: String,
        allProgressList: List<WordProgress>? = null,
    ): List<String> = when (dictKey) {
        VirtualDictKeys.DUE_REVIEW -> {
            val list = allProgressList ?: userDao.getAllProgress().map { it.toModel() }
            SpacedRepetition.sortDueWordLowers(list)
        }
        VirtualDictKeys.FAVORITES -> userDao.getFavoriteWordLowers()
        VirtualDictKeys.UNKNOWN -> userDao.getWordLowersByMastery(MasteryStatus.UNKNOWN.name)
        VirtualDictKeys.KNOWN -> userDao.getWordLowersByMastery(MasteryStatus.KNOWN.name)
        else -> emptyList()
    }

    override suspend fun getWordById(id: Long): WordEntry? {
        return if (id >= WordRepository.CUSTOM_ID_OFFSET) {
            userDao.getCustomWordById(id - WordRepository.CUSTOM_ID_OFFSET)?.toModel(json)
        } else {
            catalogDao.getWordById(id)?.toModel(json)
        }
    }

    override suspend fun getWordsForDict(dictKey: String, limit: Int, offset: Int): List<WordEntry> {
        val safeLimit = limit.coerceIn(1, 50_000)
        val safeOffset = offset.coerceAtLeast(0)
        if (VirtualDictKeys.isVirtual(dictKey)) {
            val allLowers = resolveVirtualLowers(dictKey)
            if (safeOffset >= allLowers.size) return emptyList()
            val slice = allLowers.subList(safeOffset, (safeOffset + safeLimit).coerceAtMost(allLowers.size))
            val result = ArrayList<WordEntry>(slice.size)
            val seen = HashSet<String>()
            for (chunk in slice.chunked(500)) {
                val catWords = catalogDao.getFirstWordsByLowers(chunk).associateBy { it.wordLower }
                val custWords = userDao.getFirstCustomWordsByLowers(chunk).associateBy { it.wordLower }
                for (lower in chunk) {
                    if (!seen.add(lower)) continue
                    val entry = catWords[lower]?.toModel(json) ?: custWords[lower]?.toModel(json) ?: continue
                    result.add(entry)
                }
            }
            return result
        }
        if (dictKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            return userDao.getCustomWordsPaged(dictKey, safeLimit, safeOffset).map { it.toModel(json) }
        }
        return catalogDao.getWordsForDictPaged(dictKey, safeLimit, safeOffset).map { it.toModel(json) }
    }

    override suspend fun searchWords(query: String, dictKey: String?, limit: Int): List<WordEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val rawLower = trimmed.lowercase()
        val escapedLower = SearchQueryHelper.escapeLike(rawLower)
        val escapedRaw = SearchQueryHelper.escapeLike(trimmed)

        if (dictKey != null && VirtualDictKeys.isVirtual(dictKey)) {
            val words = getWordsForDict(dictKey, limit = 5_000, offset = 0)
            return words.filter { SearchQueryHelper.matchesWord(it, trimmed) }
                .distinctBy { it.wordLower }
                .take(limit)
        }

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
        return userDao.getProgress(wordLower.lowercase())?.toModel()
    }

    override suspend fun getAllProgress(): List<WordProgress> {
        return userDao.getAllProgress().map { it.toModel() }
    }

    override suspend fun markMastery(
        wordLower: String,
        status: MasteryStatus,
        nowMillis: Long,
    ): WordProgress {
        val key = wordLower.trim().lowercase()
        lateinit var updated: WordProgress
        runInUserTransaction {
            val existing = userDao.getProgress(key)?.toModel() ?: WordProgress(wordLower = key)
            val isResetToNew = status == MasteryStatus.NEW
            updated = existing.copy(
                mastery = status,
                seenCount = if (isResetToNew) existing.seenCount else existing.seenCount + 1,
                unknownStreak = when (status) {
                    MasteryStatus.UNKNOWN -> existing.unknownStreak + 1
                    MasteryStatus.KNOWN, MasteryStatus.NEW -> 0
                },
                lastUpdatedMillis = nowMillis,
            )
            userDao.upsertProgress(updated.toEntity())
            if (!isResetToNew) {
                bumpDaily(markedDelta = 1)
            }
        }
        return updated
    }

    override suspend fun restoreWordProgress(wordLower: String, previous: WordProgress?) {
        val key = wordLower.trim().lowercase()
        runInUserTransaction {
            if (previous == null) {
                userDao.deleteProgress(key)
            } else {
                userDao.upsertProgress(previous.toEntity())
            }
        }
    }

    override suspend fun toggleFavorite(wordLower: String, nowMillis: Long): WordProgress {
        val key = wordLower.trim().lowercase()
        lateinit var updated: WordProgress
        runInUserTransaction {
            val existing = userDao.getProgress(key)?.toModel() ?: WordProgress(wordLower = key)
            val nextFav = !existing.isFavorite
            updated = existing.copy(
                isFavorite = nextFav,
                lastUpdatedMillis = nowMillis,
            )
            userDao.upsertProgress(updated.toEntity())
            if (nextFav) {
                bumpDaily(markedDelta = 1)
            }
        }
        return updated
    }

    override suspend fun incrementShown(dateKey: String, delta: Int) {
        if (delta <= 0) return
        runInUserTransaction {
            val existing = userDao.getDailyStat(dateKey)
            val updated = DailyStatEntity(
                dateKey = dateKey,
                shownCount = (existing?.shownCount ?: 0) + delta,
                markedCount = existing?.markedCount ?: 0,
            )
            userDao.upsertDailyStat(updated)
        }
    }

    override suspend fun getTodayShown(dateKey: String): Int {
        return userDao.getDailyStat(dateKey)?.shownCount ?: 0
    }

    private suspend fun bumpDaily(
        dateKey: String = StatsCalculator.formatDate(LocalDate.now()),
        shownDelta: Int = 0,
        markedDelta: Int = 0,
    ) {
        val existing = userDao.getDailyStat(dateKey)
        userDao.upsertDailyStat(
            DailyStatEntity(
                dateKey = dateKey,
                shownCount = (existing?.shownCount ?: 0) + shownDelta,
                markedCount = (existing?.markedCount ?: 0) + markedDelta,
            ),
        )
    }

    override suspend fun getStatsSummary(rangeDays: Int, today: LocalDate): StatsSummary {
        val daily = userDao.getAllDailyStats().map { DailyStat(it.dateKey, it.shownCount, it.markedCount) }
        val progress = userDao.getAllProgress().map { it.toModel() }
        return StatsCalculator.buildSummary(daily, progress, today, rangeDays)
    }

    override fun observeStatsSummary(rangeDays: Int): Flow<StatsSummary> {
        return combine(userDao.observeAllDailyStats(), userDao.observeAllProgress()) { daily, progress ->
            StatsCalculator.buildSummary(
                dailyStats = daily.map { DailyStat(it.dateKey, it.shownCount, it.markedCount) },
                progressList = progress.map { it.toModel() },
                today = LocalDate.now(),
                rangeDays = rangeDays,
            )
        }
    }

    override suspend fun getAllDailyStats(): List<DailyStat> {
        return userDao.getAllDailyStats().map { DailyStat(it.dateKey, it.shownCount, it.markedCount) }
    }

    override suspend fun restoreLearningData(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        mode: RestoreMode,
    ) {
        runInUserTransaction {
            val finalProgress: List<WordProgress>
            val finalDaily: List<DailyStat>
            if (mode == RestoreMode.OVERWRITE) {
                userDao.resetAllLearningData()
                finalProgress = progress
                finalDaily = dailyStats
            } else {
                val localProgress = userDao.getAllProgress().map { it.toModel() }
                val localDaily = userDao.getAllDailyStats().map { DailyStat(it.dateKey, it.shownCount, it.markedCount) }
                finalProgress = BackupMerger.mergeProgress(localProgress, progress)
                finalDaily = BackupMerger.mergeDailyStats(localDaily, dailyStats)
            }
            finalProgress.chunked(500).forEach { chunk ->
                userDao.upsertProgressBatch(chunk.map { it.toEntity() })
            }
            finalDaily.chunked(500).forEach { chunk ->
                userDao.upsertDailyStatBatch(
                    chunk.map { DailyStatEntity(it.dateKey, it.shownCount, it.markedCount) },
                )
            }
        }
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
    mastery = runCatching { MasteryStatus.valueOf(mastery) }.getOrDefault(MasteryStatus.NEW),
    isFavorite = isFavorite,
    seenCount = seenCount,
    unknownStreak = unknownStreak,
    lastUpdatedMillis = lastUpdatedMillis,
)

private fun WordProgress.toEntity(): WordProgressEntity = WordProgressEntity(
    wordLower = wordLower,
    mastery = mastery.name,
    isFavorite = isFavorite,
    seenCount = seenCount,
    unknownStreak = unknownStreak,
    lastUpdatedMillis = lastUpdatedMillis,
)
