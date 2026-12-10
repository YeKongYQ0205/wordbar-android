package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogDao
import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.user.CustomBookEntity
import io.github.wordbar.data.user.CustomWordEntity
import io.github.wordbar.data.user.DailyStatEntity
import io.github.wordbar.data.user.UserDao
import io.github.wordbar.data.user.WordProgressEntity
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
    suspend fun searchWords(query: String, dictKey: String? = null, limit: Int = 50): List<WordEntry>
    suspend fun getProgress(wordLower: String): WordProgress?
    suspend fun getAllProgress(): List<WordProgress>
    suspend fun markMastery(wordLower: String, status: MasteryStatus, nowMillis: Long = System.currentTimeMillis()): WordProgress
    suspend fun toggleFavorite(wordLower: String, nowMillis: Long = System.currentTimeMillis()): WordProgress
    suspend fun incrementShown(dateKey: String = StatsCalculator.formatDate(LocalDate.now()), delta: Int = 1)
    suspend fun getStatsSummary(rangeDays: Int = 7, today: LocalDate = LocalDate.now()): StatsSummary
    fun observeStatsSummary(rangeDays: Int = 7): Flow<StatsSummary>
    suspend fun getAllDailyStats(): List<DailyStat>
    suspend fun restoreLearningData(progress: List<WordProgress>, dailyStats: List<DailyStat>)
    suspend fun resetAllLearningData()
    suspend fun saveCustomBook(dictKey: String, name: String, words: List<WordEntry>)
    suspend fun deleteCustomBook(dictKey: String)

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

    override suspend fun getAllDicts(): List<DictMeta> {
        val progressMap = userDao.getAllProgress().associateBy { it.wordLower }
        val knownSet = progressMap.values
            .filter { it.mastery == MasteryStatus.KNOWN.name }
            .mapTo(HashSet()) { it.wordLower }

        val builtIn = catalogDao.getAllBooks().map { book ->
            val lowers = catalogDao.getWordLowersForDict(book.dictKey)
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
        val allProgress = userDao.getAllProgress().associate { it.wordLower to it.toModel() }

        if (VirtualDictKeys.isVirtual(dictKey)) {
            val targetLowers = when (dictKey) {
                VirtualDictKeys.FAVORITES -> userDao.getFavoriteWordLowers()
                VirtualDictKeys.UNKNOWN -> userDao.getWordLowersByMastery(MasteryStatus.UNKNOWN.name)
                VirtualDictKeys.KNOWN -> userDao.getWordLowersByMastery(MasteryStatus.KNOWN.name)
                else -> emptyList()
            }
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

    override suspend fun getWordById(id: Long): WordEntry? {
        return if (id >= WordRepository.CUSTOM_ID_OFFSET) {
            userDao.getCustomWordById(id - WordRepository.CUSTOM_ID_OFFSET)?.toModel(json)
        } else {
            catalogDao.getWordById(id)?.toModel(json)
        }
    }

    override suspend fun searchWords(query: String, dictKey: String?, limit: Int): List<WordEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val prefix = trimmed.lowercase()
        val scopeKey = dictKey?.takeUnless { VirtualDictKeys.isVirtual(it) }

        val results = mutableListOf<WordEntry>()
        if (scopeKey == null || !scopeKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            results += catalogDao.searchWords(scopeKey, prefix, trimmed, limit).map { it.toModel(json) }
        }
        if (scopeKey == null || scopeKey.startsWith(WordRepository.CUSTOM_BOOK_PREFIX)) {
            results += userDao.searchCustomWords(scopeKey, prefix, trimmed, limit).map { it.toModel(json) }
        }
        return results.distinctBy { it.wordLower }.take(limit)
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
            updated = existing.copy(
                mastery = status,
                seenCount = existing.seenCount + 1,
                unknownStreak = if (status == MasteryStatus.UNKNOWN) existing.unknownStreak + 1 else 0,
                lastUpdatedMillis = nowMillis,
            )
            userDao.upsertProgress(updated.toEntity())
            bumpDaily(markedDelta = 1)
        }
        return updated
    }

    override suspend fun toggleFavorite(wordLower: String, nowMillis: Long): WordProgress {
        val key = wordLower.trim().lowercase()
        lateinit var updated: WordProgress
        runInUserTransaction {
            val existing = userDao.getProgress(key)?.toModel() ?: WordProgress(wordLower = key)
            updated = existing.copy(
                isFavorite = !existing.isFavorite,
                seenCount = existing.seenCount + 1,
                lastUpdatedMillis = nowMillis,
            )
            userDao.upsertProgress(updated.toEntity())
            bumpDaily(markedDelta = 1)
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

    override suspend fun restoreLearningData(progress: List<WordProgress>, dailyStats: List<DailyStat>) {
        runInUserTransaction {
            progress.chunked(500).forEach { chunk ->
                userDao.upsertProgressBatch(chunk.map { it.toEntity() })
            }
            dailyStats.chunked(500).forEach { chunk ->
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

    override suspend fun deleteCustomBook(dictKey: String) {
        userDao.deleteCustomBookWithWords(dictKey)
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
