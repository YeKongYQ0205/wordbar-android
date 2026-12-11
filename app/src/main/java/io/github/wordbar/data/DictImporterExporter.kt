package io.github.wordbar.data

import io.github.wordbar.model.Accent
import io.github.wordbar.model.BarButtons
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.ExamItem
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.SentenceItem
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.StudySessionMode
import io.github.wordbar.model.ThemeMode
import io.github.wordbar.model.ThemePreset
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.model.WordbookMeta
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max

enum class RestoreMode {
    MERGE_LATEST,
    OVERWRITE,
}

data class CustomBookBundle(
    val dictKey: String,
    val name: String,
    val words: List<WordEntry>,
)

data class WordbookBackupItem(
    val id: String,
    val name: String,
    val isDefault: Boolean = false,
    val createdMillis: Long = 0L,
    val entries: List<WordbookBackupEntry> = emptyList(),
)

data class WordbookBackupEntry(
    val wordLower: String,
    val addedMillis: Long = 0L,
)

data class FullBackupData(
    val progress: List<WordProgress>,
    val dailyStats: List<DailyStat>,
    val settings: DisplaySettings? = null,
    val customBooks: List<CustomBookBundle> = emptyList(),
    val wordbooks: List<WordbookBackupItem> = emptyList(),
    val isLegacyWordbookFormat: Boolean = false,
)

object BackupMerger {
    @Suppress("DEPRECATION")
    fun mergeProgress(
        local: List<WordProgress>,
        incoming: List<WordProgress>,
    ): List<WordProgress> {
        val merged = LinkedHashMap<String, WordProgress>(local.size + incoming.size)
        fun accept(raw: WordProgress) {
            val key = raw.wordLower.trim().lowercase()
            if (key.isEmpty()) return
            val item = raw.copy(
                wordLower = key,
                learnedDate = raw.learnedDate?.trim()?.takeIf { it.isNotEmpty() },
                learnedMillis = raw.learnedMillis.coerceAtLeast(0L),
                lastReviewedMillis = raw.lastReviewedMillis.coerceAtLeast(0L),
                seenCount = raw.seenCount.coerceAtLeast(0),
            )
            val existing = merged[key]
            if (existing == null) {
                merged[key] = item
            } else {
                val (winnerDate, winnerMillis) = pickEarlierLearned(
                    existing.learnedDate,
                    existing.learnedMillis,
                    item.learnedDate,
                    item.learnedMillis,
                )
                val mergedLastReviewed = max(existing.lastReviewedMillis, item.lastReviewedMillis)
                val mergedSeen = max(existing.seenCount, item.seenCount)
                val mergedFav = existing.isFavorite || item.isFavorite
                val mergedStreak = max(existing.unknownStreak, item.unknownStreak)
                val mergedMastery = when {
                    winnerDate != null -> MasteryStatus.KNOWN
                    existing.mastery == MasteryStatus.KNOWN || item.mastery == MasteryStatus.KNOWN -> MasteryStatus.KNOWN
                    existing.mastery == MasteryStatus.UNKNOWN || item.mastery == MasteryStatus.UNKNOWN -> MasteryStatus.UNKNOWN
                    else -> MasteryStatus.NEW
                }
                val mergedUpdated = maxOf(
                    winnerMillis,
                    mergedLastReviewed,
                    existing.lastUpdatedMillis,
                    item.lastUpdatedMillis,
                )
                merged[key] = WordProgress(
                    wordLower = key,
                    learnedDate = winnerDate,
                    learnedMillis = winnerMillis,
                    lastReviewedMillis = mergedLastReviewed,
                    seenCount = mergedSeen,
                    mastery = mergedMastery,
                    isFavorite = mergedFav,
                    unknownStreak = mergedStreak,
                    lastUpdatedMillis = mergedUpdated,
                )
            }
        }
        for (item in local) accept(item)
        for (item in incoming) accept(item)
        return merged.values.toList()
    }

    @Suppress("DEPRECATION")
    fun mergeDailyStats(
        local: List<DailyStat>,
        incoming: List<DailyStat>,
    ): List<DailyStat> {
        val merged = LinkedHashMap<String, DailyStat>(local.size + incoming.size)
        fun accept(raw: DailyStat) {
            val key = raw.dateKey.trim()
            if (key.isEmpty()) return
            val stat = DailyStat(
                dateKey = key,
                shownCount = raw.shownCount.coerceAtLeast(0),
                markedCount = raw.markedCount.coerceAtLeast(0),
                learnedCount = raw.learnedCount.coerceAtLeast(0),
                reviewedCount = raw.reviewedCount.coerceAtLeast(0),
                studySeconds = raw.studySeconds.coerceAtLeast(0),
            )
            val existing = merged[key]
            merged[key] = if (existing == null) {
                stat
            } else {
                DailyStat(
                    dateKey = key,
                    shownCount = max(existing.shownCount, stat.shownCount),
                    markedCount = max(existing.markedCount, stat.markedCount),
                    learnedCount = max(existing.learnedCount, stat.learnedCount),
                    reviewedCount = max(existing.reviewedCount, stat.reviewedCount),
                    studySeconds = max(existing.studySeconds, stat.studySeconds),
                )
            }
        }
        for (stat in local) accept(stat)
        for (stat in incoming) accept(stat)
        return merged.values.sortedBy { it.dateKey }
    }

    fun mergeWordbooks(
        local: List<WordbookBackupItem>,
        incoming: List<WordbookBackupItem>,
    ): List<WordbookBackupItem> {
        val defaultEntries = LinkedHashMap<String, Long>()
        data class CustomAccumulator(
            val id: String,
            val name: String,
            var createdMillis: Long,
            val entries: LinkedHashMap<String, Long> = LinkedHashMap(),
        )
        val customBooks = mutableListOf<CustomAccumulator>()
        val byId = HashMap<String, CustomAccumulator>()
        val byNameLower = HashMap<String, CustomAccumulator>()

        fun mergeEntries(target: LinkedHashMap<String, Long>, entries: List<WordbookBackupEntry>) {
            for (raw in entries) {
                val key = raw.wordLower.trim().lowercase()
                if (key.isEmpty()) continue
                val added = raw.addedMillis.coerceAtLeast(0L)
                val prev = target[key]
                target[key] = if (prev == null) added else max(prev, added)
            }
        }

        fun accept(book: WordbookBackupItem) {
            if (book.isDefault || book.id == WordbookIds.DEFAULT_VOCAB) {
                mergeEntries(defaultEntries, book.entries)
                return
            }
            val trimmedId = book.id.trim()
            val trimmedName = book.name.trim()
            if (trimmedId.isEmpty() || trimmedName.isEmpty()) return
            val nameKey = trimmedName.lowercase()
            val existing = byId[trimmedId] ?: byNameLower[nameKey]
            if (existing != null) {
                val incomingCreated = book.createdMillis.coerceAtLeast(0L)
                if (incomingCreated > 0L && (existing.createdMillis == 0L || incomingCreated < existing.createdMillis)) {
                    existing.createdMillis = incomingCreated
                }
                mergeEntries(existing.entries, book.entries)
            } else {
                val acc = CustomAccumulator(
                    id = trimmedId,
                    name = trimmedName,
                    createdMillis = book.createdMillis.coerceAtLeast(0L),
                )
                mergeEntries(acc.entries, book.entries)
                customBooks.add(acc)
                byId[trimmedId] = acc
                byNameLower[nameKey] = acc
            }
        }

        for (book in local) accept(book)
        for (book in incoming) accept(book)

        val result = ArrayList<WordbookBackupItem>(1 + customBooks.size)
        result.add(
            WordbookBackupItem(
                id = WordbookIds.DEFAULT_VOCAB,
                name = WordbookIds.DEFAULT_VOCAB_NAME,
                isDefault = true,
                createdMillis = 0L,
                entries = defaultEntries.map { (word, added) -> WordbookBackupEntry(word, added) },
            ),
        )
        for (acc in customBooks) {
            result.add(
                WordbookBackupItem(
                    id = acc.id,
                    name = acc.name,
                    isDefault = false,
                    createdMillis = acc.createdMillis,
                    entries = acc.entries.map { (word, added) -> WordbookBackupEntry(word, added) },
                ),
            )
        }
        return result
    }

    private fun pickEarlierLearned(
        dateA: String?,
        millisA: Long,
        dateB: String?,
        millisB: Long,
    ): Pair<String?, Long> {
        val dA = dateA?.trim()?.takeIf { it.isNotEmpty() }
        val dB = dateB?.trim()?.takeIf { it.isNotEmpty() }
        val mA = millisA.coerceAtLeast(0L)
        val mB = millisB.coerceAtLeast(0L)
        return when {
            dA != null && dB == null -> dA to mA
            dA == null && dB != null -> dB to mB
            dA == null && dB == null -> null to 0L
            dA!! < dB!! -> dA to mA
            dB < dA -> dB to mB
            else -> {
                val winnerMillis = when {
                    mA > 0L && mB > 0L -> minOf(mA, mB)
                    else -> max(mA, mB)
                }
                dA to winnerMillis
            }
        }
    }
}

object DictImporterExporter {
    private val htmlTagRegex = Regex("<[^>]+>")
    private val posOnlyRegex = Regex("^(n|v|vt|vi|adj|adv|prep|conj|pron|art|num|interj|aux|abbr)\\.?$", RegexOption.IGNORE_CASE)
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Serializable
    private data class BackupPayloadV3(
        val version: Int = 3,
        val exportedAtMillis: Long = 0L,
        val progress: List<BackupProgressItemV3> = emptyList(),
        val dailyStats: List<BackupDailyItemV3> = emptyList(),
        val settings: BackupSettingsItemV3? = null,
        val customBooks: List<BackupCustomBookItem> = emptyList(),
        val wordbooks: List<BackupWordbookItemV3> = emptyList(),
    )

    @Serializable
    private data class BackupProgressItemV3(
        val wordLower: String,
        val learnedDate: String? = null,
        val learnedMillis: Long = 0L,
        val lastReviewedMillis: Long = 0L,
        val seenCount: Int = 0,
    )

    @Serializable
    private data class BackupDailyItemV3(
        val dateKey: String,
        val learnedCount: Int = 0,
        val reviewedCount: Int = 0,
        val studySeconds: Int = 0,
        val shownCount: Int = 0,
    )

    @Serializable
    private data class BackupSettingsItemV3(
        val dictKey: String = "CET4",
        val displayMode: String = DisplayMode.SCROLL.name,
        val staySec: Int = 10,
        val scrollSpeedDp: Int = 55,
        val playOrder: String = PlayOrder.RAND.name,
        val autoSpeak: Boolean = false,
        val tapToSpeak: Boolean = false,
        val accent: String = Accent.US.name,
        val speechRate: Float = 0.92f,
        val hidePron: Boolean = false,
        val hideTrans: Boolean = false,
        val duckAudio: Boolean = true,
        val themeMode: String = ThemeMode.SYSTEM.name,
        val themePreset: String = ThemePreset.BLUE.name,
        val sessionMode: String = StudySessionMode.LEARN.name,
        val userNickname: String = "背单词",
        val fontSizeSp: Int = 15,
        val barOpacity: Float = 0.92f,
        val barWidthFraction: Float = 0.86f,
        val barButtonsMask: Int = BarButtons.DEFAULT.toMask(),
        val autoDockLandscape: Boolean = true,
        val lockPosition: Boolean = false,
        val bootReminder: Boolean = false,
    )

    @Serializable
    private data class BackupWordbookItemV3(
        val id: String,
        val name: String,
        val isDefault: Boolean = false,
        val createdMillis: Long = 0L,
        val entries: List<BackupWordbookEntryV3> = emptyList(),
    )

    @Serializable
    private data class BackupWordbookEntryV3(
        val wordLower: String,
        val addedMillis: Long = 0L,
    )

    @Serializable
    private data class BackupPayloadV2(
        val version: Int = 2,
        val exportedAtMillis: Long = 0L,
        val progress: List<BackupProgressItem> = emptyList(),
        val dailyStats: List<BackupDailyItem> = emptyList(),
        val settings: BackupSettingsItem? = null,
        val customBooks: List<BackupCustomBookItem> = emptyList(),
    )

    @Serializable
    private data class BackupProgressItem(
        val wordLower: String,
        val mastery: String,
        val isFavorite: Boolean = false,
        val seenCount: Int = 0,
        val unknownStreak: Int = 0,
        val lastUpdatedMillis: Long = 0L,
    )

    @Serializable
    private data class BackupDailyItem(
        val dateKey: String,
        val shownCount: Int = 0,
        val markedCount: Int = 0,
    )

    @Serializable
    private data class BackupSettingsItem(
        val dictKey: String = "CET4",
        val displayMode: String = DisplayMode.SCROLL.name,
        val staySec: Int = 10,
        val scrollSpeedDp: Int = 55,
        val playOrder: String = PlayOrder.RAND.name,
        val skipKnown: Boolean = true,
        val boostUnknown: Boolean = false,
        val autoSpeak: Boolean = false,
        val tapToSpeak: Boolean = false,
        val accent: String = Accent.US.name,
        val speechRate: Float = 0.92f,
        val hidePron: Boolean = false,
        val hideTrans: Boolean = false,
        val duckAudio: Boolean = true,
        val themePreset: String = ThemePreset.BLUE.name,
        val fontSizeSp: Int = 15,
        val barOpacity: Float = 0.92f,
        val barWidthFraction: Float = 0.86f,
        val barButtonsMask: Int = BarButtons.DEFAULT.toMask(),
        val dailyGoal: Int = 50,
        val autoDockLandscape: Boolean = true,
        val lockPosition: Boolean = false,
        val bootReminder: Boolean = false,
    )

    @Serializable
    private data class BackupCustomBookItem(
        val dictKey: String,
        val name: String,
        val words: List<ExportWordItem> = emptyList(),
    )

    @Serializable
    private data class ExportWordItem(
        val word: String,
        val us: String = "",
        val uk: String = "",
        val trans: List<TransItem> = emptyList(),
        val sentences: List<SentenceItem> = emptyList(),
        val exams: List<ExamItem> = emptyList(),
    )

    fun parseWordBookJson(raw: String, dictKey: String): List<WordEntry> {
        val cleanedRaw = raw.removePrefix("\uFEFF").trim()
        val root = json.parseToJsonElement(cleanedRaw)
        val arr = when (root) {
            is JsonArray -> root
            is JsonObject -> root["words"]?.jsonArray ?: throw IllegalArgumentException("JSON 缺少 words 数组")
            else -> throw IllegalArgumentException("不支持的词库 JSON 结构")
        }

        val seen = HashSet<String>()
        val result = ArrayList<WordEntry>(arr.size)
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val word = cleanText(obj["word"]?.jsonPrimitive?.contentOrNull)
            if (word.isEmpty()) continue
            val lower = word.lowercase()
            if (!seen.add(lower)) continue

            val transList = mutableListOf<TransItem>()
            val transEl = obj["trans"]
            if (transEl is JsonArray) {
                for (t in transEl) {
                    val tObj = t as? JsonObject ?: continue
                    val tran = cleanText(
                        tObj["tran"]?.jsonPrimitive?.contentOrNull
                            ?: tObj["tranCn"]?.jsonPrimitive?.contentOrNull,
                    )
                    if (tran.isNotEmpty()) {
                        transList.add(
                            TransItem(
                                pos = cleanText(tObj["pos"]?.jsonPrimitive?.contentOrNull),
                                tran = tran,
                            ),
                        )
                    }
                }
            } else if (transEl is JsonPrimitive && transEl.isString) {
                val tran = cleanText(transEl.content)
                if (tran.isNotEmpty()) transList.add(TransItem(tran = tran))
            } else {
                val fallbackTran = cleanText(
                    obj["meaning"]?.jsonPrimitive?.contentOrNull
                        ?: obj["cn"]?.jsonPrimitive?.contentOrNull
                        ?: obj["definition"]?.jsonPrimitive?.contentOrNull,
                )
                if (fallbackTran.isNotEmpty()) transList.add(TransItem(tran = fallbackTran))
            }
            if (transList.isEmpty()) continue

            val sents = (obj["sentences"] as? JsonArray)?.mapNotNull { s ->
                val sObj = s as? JsonObject ?: return@mapNotNull null
                val en = cleanText(sObj["en"]?.jsonPrimitive?.contentOrNull)
                if (en.isEmpty()) return@mapNotNull null
                SentenceItem(en = en, cn = cleanText(sObj["cn"]?.jsonPrimitive?.contentOrNull))
            } ?: emptyList()

            val examsArr = (obj["exam"] as? JsonArray) ?: (obj["exams"] as? JsonArray)
            val exams = examsArr?.mapNotNull { ex ->
                val eObj = ex as? JsonObject ?: return@mapNotNull null
                val en = cleanText(eObj["en"]?.jsonPrimitive?.contentOrNull)
                if (en.isEmpty()) return@mapNotNull null
                ExamItem(en = en, src = cleanText(eObj["src"]?.jsonPrimitive?.contentOrNull))
            } ?: emptyList()

            result.add(
                WordEntry(
                    id = 0L,
                    dictKey = dictKey,
                    word = word,
                    wordLower = lower,
                    usPhonetic = cleanPhonetic(obj["us"]?.jsonPrimitive?.contentOrNull),
                    ukPhonetic = cleanPhonetic(obj["uk"]?.jsonPrimitive?.contentOrNull),
                    trans = transList,
                    sentences = sents,
                    exams = exams,
                ),
            )
        }
        return result
    }

    fun parseWordBookCsv(raw: String, dictKey: String): List<WordEntry> {
        val cleaned = raw.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

        val seen = HashSet<String>()
        val result = ArrayList<WordEntry>()
        lines.forEachIndexed { lineIdx, line ->
            // Prefer tab separation whenever a line contains tabs (TSV values often contain commas).
            val fields = if ('\t' in line) {
                parseDelimitedLine(line, '\t')
            } else {
                parseDelimitedLine(line, ',')
            }
            if (fields.size < 2) return@forEachIndexed

            val firstLower = fields[0].trim().lowercase()
            if (lineIdx == 0 && (firstLower == "word" || firstLower == "english" || firstLower == "单词")) {
                return@forEachIndexed
            }

            val word = cleanText(fields[0])
            if (word.isEmpty()) return@forEachIndexed
            val lower = word.lowercase()
            if (!seen.add(lower)) return@forEachIndexed

            val phonetic: String
            val pos: String
            val meaning: String
            val sentences = mutableListOf<SentenceItem>()

            when {
                fields.size >= 3 -> {
                    val col1 = cleanText(fields[1])
                    val col2 = cleanText(fields[2])
                    if (col1.isNotEmpty() && posOnlyRegex.matches(col1)) {
                        phonetic = ""
                        pos = col1.trimEnd('.')
                        meaning = col2
                    } else {
                        phonetic = cleanPhonetic(col1)
                        pos = ""
                        meaning = col2
                    }
                    if (fields.size >= 4) {
                        val exEn = cleanText(fields[3])
                        val exCn = if (fields.size >= 5) cleanText(fields[4]) else ""
                        if (exEn.isNotEmpty()) {
                            sentences.add(SentenceItem(en = exEn, cn = exCn))
                        }
                    }
                }
                else -> {
                    phonetic = ""
                    pos = ""
                    meaning = cleanText(fields[1])
                }
            }
            if (meaning.isEmpty()) return@forEachIndexed

            result.add(
                WordEntry(
                    id = 0L,
                    dictKey = dictKey,
                    word = word,
                    wordLower = lower,
                    usPhonetic = phonetic,
                    ukPhonetic = "",
                    trans = listOf(TransItem(pos = pos, tran = meaning)),
                    sentences = sentences,
                    exams = emptyList(),
                ),
            )
        }
        return result
    }

    fun exportWordsToCsv(words: List<WordEntry>): String {
        val sb = StringBuilder()
        sb.appendLine("word,phonetic,meaning,example,example_cn")
        for (w in words) {
            val ph = w.primaryPhonetic()
            val mean = w.summaryTrans()
            val firstSent = w.sentences.firstOrNull()
            sb.append(csvEscape(w.word))
            sb.append(',')
            sb.append(csvEscape(ph))
            sb.append(',')
            sb.append(csvEscape(mean))
            if (firstSent != null) {
                sb.append(',')
                sb.append(csvEscape(firstSent.en))
                if (firstSent.cn.isNotBlank()) {
                    sb.append(',')
                    sb.append(csvEscape(firstSent.cn))
                }
            }
            sb.appendLine()
        }
        return sb.toString()
    }

    fun exportWordsToJson(words: List<WordEntry>): String {
        val items = words.map { w ->
            ExportWordItem(
                word = w.word,
                us = w.usPhonetic,
                uk = w.ukPhonetic,
                trans = w.trans,
                sentences = w.sentences,
                exams = w.exams,
            )
        }
        return json.encodeToString(items)
    }

    fun buildWordbookBackupItems(
        books: List<WordbookMeta>,
        entriesByBook: Map<String, List<Pair<String, Long>>>,
    ): List<WordbookBackupItem> {
        return books.mapNotNull { book ->
            normalizeWordbookBackupItem(
                id = book.id,
                name = book.name,
                isDefault = book.isDefault,
                createdMillis = book.createdMillis,
                rawEntries = entriesByBook[book.id].orEmpty(),
            )
        }
    }

    fun exportBackupJson(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        return exportFullBackupJson(
            progress = progress,
            dailyStats = dailyStats,
            settings = null,
            customBooks = emptyList(),
            wordbooks = emptyList(),
            nowMillis = nowMillis,
        )
    }

    fun exportFullBackupJson(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        settings: DisplaySettings? = null,
        customBooks: List<CustomBookBundle> = emptyList(),
        wordbooks: List<WordbookBackupItem> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val payload = BackupPayloadV3(
            version = 3,
            exportedAtMillis = nowMillis,
            progress = progress.mapNotNull {
                val lower = it.wordLower.trim().lowercase()
                if (lower.isEmpty()) return@mapNotNull null
                BackupProgressItemV3(
                    wordLower = lower,
                    learnedDate = it.learnedDate?.trim()?.takeIf { d -> d.isNotEmpty() },
                    learnedMillis = it.learnedMillis.coerceAtLeast(0L),
                    lastReviewedMillis = it.lastReviewedMillis.coerceAtLeast(0L),
                    seenCount = it.seenCount.coerceAtLeast(0),
                )
            },
            dailyStats = dailyStats.mapNotNull {
                val key = it.dateKey.trim()
                if (key.isEmpty()) return@mapNotNull null
                @Suppress("DEPRECATION")
                BackupDailyItemV3(
                    dateKey = key,
                    learnedCount = max(it.learnedCount, it.markedCount).coerceAtLeast(0),
                    reviewedCount = it.reviewedCount.coerceAtLeast(0),
                    studySeconds = it.studySeconds.coerceAtLeast(0),
                    shownCount = it.shownCount.coerceAtLeast(0),
                )
            },
            settings = settings?.toBackupItemV3(),
            customBooks = customBooks.map { book ->
                BackupCustomBookItem(
                    dictKey = book.dictKey,
                    name = book.name,
                    words = book.words.map { w ->
                        ExportWordItem(
                            word = w.word,
                            us = w.usPhonetic,
                            uk = w.ukPhonetic,
                            trans = w.trans,
                            sentences = w.sentences,
                            exams = w.exams,
                        )
                    },
                )
            },
            wordbooks = wordbooks.mapNotNull { book ->
                val normalized = normalizeWordbookBackupItem(
                    id = book.id,
                    name = book.name,
                    isDefault = book.isDefault,
                    createdMillis = book.createdMillis,
                    rawEntries = book.entries.map { it.wordLower to it.addedMillis },
                ) ?: return@mapNotNull null
                BackupWordbookItemV3(
                    id = normalized.id,
                    name = normalized.name,
                    isDefault = normalized.isDefault,
                    createdMillis = normalized.createdMillis,
                    entries = normalized.entries.map {
                        BackupWordbookEntryV3(wordLower = it.wordLower, addedMillis = it.addedMillis)
                    },
                )
            },
        )
        return json.encodeToString(payload)
    }

    fun parseBackupJson(raw: String): Pair<List<WordProgress>, List<DailyStat>> {
        val full = parseFullBackupJson(raw)
        return Pair(full.progress, full.dailyStats)
    }

    fun parseFullBackupJson(raw: String): FullBackupData {
        val cleaned = raw.removePrefix("\uFEFF").trim()
        val root = json.parseToJsonElement(cleaned).jsonObject
        val version = root["version"]?.jsonPrimitive?.intOrNull
        if (version != null) {
            return when (version) {
                3 -> parseV3Payload(json.decodeFromString<BackupPayloadV3>(cleaned))
                1, 2 -> parseLegacyV2Payload(json.decodeFromString<BackupPayloadV2>(cleaned))
                else -> throw IllegalArgumentException("不支持的备份版本: $version")
            }
        }
        return parseLegacyPcConfig(root)
    }

    private fun parseV3Payload(payload: BackupPayloadV3): FullBackupData {
        val progress = payload.progress.mapNotNull { item ->
            val lower = item.wordLower.trim().lowercase()
            if (lower.isEmpty()) return@mapNotNull null
            WordProgress(
                wordLower = lower,
                learnedDate = item.learnedDate?.trim()?.takeIf { it.isNotEmpty() },
                learnedMillis = item.learnedMillis.coerceAtLeast(0L),
                lastReviewedMillis = item.lastReviewedMillis.coerceAtLeast(0L),
                seenCount = item.seenCount.coerceAtLeast(0),
            )
        }
        val daily = payload.dailyStats.mapNotNull { item ->
            val key = item.dateKey.trim()
            if (key.isEmpty()) return@mapNotNull null
            DailyStat(
                dateKey = key,
                shownCount = item.shownCount.coerceAtLeast(0),
                learnedCount = item.learnedCount.coerceAtLeast(0),
                reviewedCount = item.reviewedCount.coerceAtLeast(0),
                studySeconds = item.studySeconds.coerceAtLeast(0),
            )
        }
        val wordbooks = payload.wordbooks.mapNotNull { book ->
            normalizeWordbookBackupItem(
                id = book.id,
                name = book.name,
                isDefault = book.isDefault,
                createdMillis = book.createdMillis,
                rawEntries = book.entries.map { it.wordLower to it.addedMillis },
            )
        }
        return FullBackupData(
            progress = progress,
            dailyStats = daily,
            settings = payload.settings?.toDisplaySettings(),
            customBooks = decodeCustomBooks(payload.customBooks),
            wordbooks = wordbooks,
            isLegacyWordbookFormat = false,
        )
    }

    private fun normalizeWordbookBackupItem(
        id: String,
        name: String,
        isDefault: Boolean,
        createdMillis: Long,
        rawEntries: List<Pair<String, Long>>,
    ): WordbookBackupItem? {
        val defaultBook = isDefault || id.trim() == WordbookIds.DEFAULT_VOCAB
        val cleanId = if (defaultBook) WordbookIds.DEFAULT_VOCAB else id.trim()
        val cleanName = if (defaultBook) WordbookIds.DEFAULT_VOCAB_NAME else name.trim()
        if (cleanId.isEmpty() || cleanName.isEmpty()) return null
        val dedupEntries = LinkedHashMap<String, Long>()
        for ((rawWord, rawAdded) in rawEntries) {
            val lower = rawWord.trim().lowercase()
            if (lower.isEmpty()) continue
            val added = rawAdded.coerceAtLeast(0L)
            val prev = dedupEntries[lower]
            dedupEntries[lower] = if (prev == null) added else max(prev, added)
        }
        return WordbookBackupItem(
            id = cleanId,
            name = cleanName,
            isDefault = defaultBook,
            createdMillis = if (defaultBook) 0L else createdMillis.coerceAtLeast(0L),
            entries = dedupEntries.map { (wordLower, addedMillis) ->
                WordbookBackupEntry(wordLower = wordLower, addedMillis = addedMillis)
            },
        )
    }

    private fun parseLegacyV2Payload(payload: BackupPayloadV2): FullBackupData {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val progressList = mutableListOf<WordProgress>()
        val favEntries = LinkedHashMap<String, Long>()

        for (item in payload.progress) {
            val lower = item.wordLower.trim().lowercase()
            if (lower.isEmpty()) continue
            val ts = item.lastUpdatedMillis.coerceAtLeast(0L)
            val seen = item.seenCount.coerceAtLeast(0)
            val mastery = item.mastery.trim().uppercase()

            if (item.isFavorite) {
                val prev = favEntries[lower]
                favEntries[lower] = if (prev == null) ts else max(prev, ts)
            }

            when (mastery) {
                "KNOWN" -> {
                    progressList.add(
                        WordProgress(
                            wordLower = lower,
                            learnedDate = epochMillisToDateKey(ts, today, zone),
                            learnedMillis = ts,
                            lastReviewedMillis = 0L,
                            seenCount = seen,
                        ),
                    )
                }
                "UNKNOWN" -> {
                    if (seen > 0 || ts > 0L) {
                        progressList.add(
                            WordProgress(
                                wordLower = lower,
                                learnedDate = null,
                                learnedMillis = 0L,
                                lastReviewedMillis = ts,
                                seenCount = seen,
                            ),
                        )
                    }
                }
                else -> {
                    if (!item.isFavorite && seen > 0) {
                        progressList.add(
                            WordProgress(
                                wordLower = lower,
                                learnedDate = null,
                                learnedMillis = 0L,
                                lastReviewedMillis = 0L,
                                seenCount = seen,
                            ),
                        )
                    }
                }
            }
        }

        val daily = payload.dailyStats.mapNotNull { item ->
            val key = item.dateKey.trim()
            if (key.isEmpty()) return@mapNotNull null
            DailyStat(
                dateKey = key,
                shownCount = item.shownCount.coerceAtLeast(0),
                learnedCount = item.markedCount.coerceAtLeast(0),
                reviewedCount = 0,
                studySeconds = 0,
            )
        }

        return FullBackupData(
            progress = progressList,
            dailyStats = daily,
            settings = payload.settings?.toDisplaySettings(),
            customBooks = decodeCustomBooks(payload.customBooks),
            wordbooks = buildDefaultVocabWordbooks(favEntries),
            isLegacyWordbookFormat = true,
        )
    }

    private fun parseLegacyPcConfig(root: JsonObject): FullBackupData {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val progressList = mutableListOf<WordProgress>()
        val favEntries = LinkedHashMap<String, Long>()

        val progressObj = root["progress"] as? JsonObject
        if (progressObj != null) {
            for ((word, value) in progressObj) {
                val lower = word.trim().lowercase()
                if (lower.isEmpty()) continue
                val pObj = value as? JsonObject ?: continue
                val s = pObj["s"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().lowercase()
                val seen = (pObj["n"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
                val ts = (pObj["t"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)

                when (s) {
                    "known" -> {
                        progressList.add(
                            WordProgress(
                                wordLower = lower,
                                learnedDate = epochMillisToDateKey(ts, today, zone),
                                learnedMillis = ts,
                                lastReviewedMillis = 0L,
                                seenCount = seen,
                            ),
                        )
                    }
                    "unknown" -> {
                        if (seen > 0 || ts > 0L) {
                            progressList.add(
                                WordProgress(
                                    wordLower = lower,
                                    learnedDate = null,
                                    learnedMillis = 0L,
                                    lastReviewedMillis = ts,
                                    seenCount = seen,
                                ),
                            )
                        }
                    }
                    "fav" -> {
                        val prev = favEntries[lower]
                        favEntries[lower] = if (prev == null) ts else max(prev, ts)
                    }
                }
            }
        }

        val dailyList = mutableListOf<DailyStat>()
        val statsObj = root["stats"] as? JsonObject
        val byDayObj = statsObj?.get("byDay") as? JsonObject
        if (byDayObj != null) {
            for ((dateKey, value) in byDayObj) {
                val key = dateKey.trim()
                if (key.isEmpty()) continue
                val dObj = value as? JsonObject ?: continue
                dailyList.add(
                    DailyStat(
                        dateKey = key,
                        shownCount = (dObj["shown"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0),
                        learnedCount = (dObj["marked"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0),
                        reviewedCount = 0,
                        studySeconds = 0,
                    ),
                )
            }
        }

        return FullBackupData(
            progress = progressList,
            dailyStats = dailyList.sortedBy { it.dateKey },
            settings = null,
            customBooks = emptyList(),
            wordbooks = buildDefaultVocabWordbooks(favEntries),
            isLegacyWordbookFormat = true,
        )
    }

    private fun buildDefaultVocabWordbooks(favEntries: Map<String, Long>): List<WordbookBackupItem> {
        if (favEntries.isEmpty()) return emptyList()
        return listOf(
            WordbookBackupItem(
                id = WordbookIds.DEFAULT_VOCAB,
                name = WordbookIds.DEFAULT_VOCAB_NAME,
                isDefault = true,
                createdMillis = 0L,
                entries = favEntries.map { (wordLower, addedMillis) ->
                    WordbookBackupEntry(wordLower = wordLower, addedMillis = addedMillis)
                },
            ),
        )
    }

    private fun decodeCustomBooks(items: List<BackupCustomBookItem>): List<CustomBookBundle> {
        return items.mapNotNull { b ->
            val entries = b.words.mapNotNull { item ->
                val w = cleanText(item.word)
                if (w.isEmpty() || item.trans.isEmpty()) return@mapNotNull null
                WordEntry(
                    id = 0L,
                    dictKey = b.dictKey,
                    word = w,
                    wordLower = w.lowercase(),
                    usPhonetic = cleanPhonetic(item.us),
                    ukPhonetic = cleanPhonetic(item.uk),
                    trans = item.trans,
                    sentences = item.sentences,
                    exams = item.exams,
                )
            }
            if (entries.isEmpty()) null else CustomBookBundle(b.dictKey, b.name.ifBlank { "自定义词库" }, entries)
        }
    }

    private fun epochMillisToDateKey(
        millis: Long,
        today: LocalDate,
        zone: ZoneId,
    ): String {
        val date = if (millis > 0L) {
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        } else {
            today
        }
        return StatsCalculator.formatDate(date)
    }

    private fun DisplaySettings.toBackupItemV3(): BackupSettingsItemV3 = BackupSettingsItemV3(
        dictKey = dictKey,
        displayMode = displayMode.name,
        staySec = staySec,
        scrollSpeedDp = scrollSpeedDp,
        playOrder = playOrder.name,
        autoSpeak = autoSpeak,
        tapToSpeak = tapToSpeak,
        accent = accent.name,
        speechRate = speechRate,
        hidePron = hidePron,
        hideTrans = hideTrans,
        duckAudio = duckAudio,
        themeMode = themeMode.name,
        themePreset = themePreset.name,
        sessionMode = sessionMode.name,
        userNickname = userNickname,
        fontSizeSp = fontSizeSp,
        barOpacity = barOpacity,
        barWidthFraction = barWidthFraction,
        barButtonsMask = barButtons.toMask(),
        autoDockLandscape = autoDockLandscape,
        lockPosition = lockPosition,
        bootReminder = bootReminder,
    )

    private fun BackupSettingsItemV3.toDisplaySettings(): DisplaySettings {
        val d = DisplaySettings()
        return DisplaySettings(
            dictKey = dictKey.ifBlank { d.dictKey },
            displayMode = enumOrDefault(displayMode, d.displayMode),
            staySec = staySec,
            scrollSpeedDp = scrollSpeedDp,
            playOrder = enumOrDefault(playOrder, d.playOrder),
            sessionMode = enumOrDefault(sessionMode, d.sessionMode),
            autoSpeak = autoSpeak,
            tapToSpeak = tapToSpeak,
            accent = enumOrDefault(accent, d.accent),
            speechRate = speechRate,
            hidePron = hidePron,
            hideTrans = hideTrans,
            duckAudio = duckAudio,
            themeMode = enumOrDefault(themeMode, d.themeMode),
            themePreset = enumOrDefault(themePreset, d.themePreset),
            userNickname = userNickname.ifBlank { d.userNickname },
            fontSizeSp = fontSizeSp,
            barOpacity = barOpacity,
            barWidthFraction = barWidthFraction,
            barButtons = BarButtons.fromMask(barButtonsMask),
            autoDockLandscape = autoDockLandscape,
            lockPosition = lockPosition,
            bootReminder = bootReminder,
        ).clamped()
    }

    @Suppress("DEPRECATION")
    private fun BackupSettingsItem.toDisplaySettings(): DisplaySettings {
        val d = DisplaySettings()
        return DisplaySettings(
            dictKey = dictKey.ifBlank { d.dictKey },
            displayMode = enumOrDefault(displayMode, d.displayMode),
            staySec = staySec,
            scrollSpeedDp = scrollSpeedDp,
            playOrder = enumOrDefault(playOrder, d.playOrder),
            skipKnown = skipKnown,
            boostUnknown = boostUnknown,
            autoSpeak = autoSpeak,
            tapToSpeak = tapToSpeak,
            accent = enumOrDefault(accent, d.accent),
            speechRate = speechRate,
            hidePron = hidePron,
            hideTrans = hideTrans,
            duckAudio = duckAudio,
            themePreset = enumOrDefault(themePreset, d.themePreset),
            fontSizeSp = fontSizeSp,
            barOpacity = barOpacity,
            barWidthFraction = barWidthFraction,
            barButtons = BarButtons.fromMask(barButtonsMask),
            dailyGoal = dailyGoal,
            autoDockLandscape = autoDockLandscape,
            lockPosition = lockPosition,
            bootReminder = bootReminder,
        ).clamped()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String, fallback: T): T {
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private fun cleanText(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val unescaped = value
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        return htmlTagRegex.replace(unescaped, "").trim()
    }

    private fun cleanPhonetic(value: String?): String {
        val text = cleanText(value)
        if (text.length >= 2 && ((text.startsWith("/") && text.endsWith("/")) || (text.startsWith("[") && text.endsWith("]")))) {
            return text.substring(1, text.length - 1).trim()
        }
        return text
    }

    private fun csvEscape(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseDelimitedLine(line: String, delimiter: Char): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    fields.add(current.toString().trim())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        fields.add(current.toString().trim())
        return fields
    }
}
