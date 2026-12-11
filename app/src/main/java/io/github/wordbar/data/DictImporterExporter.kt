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
import io.github.wordbar.model.ThemePreset
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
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

data class FullBackupData(
    val progress: List<WordProgress>,
    val dailyStats: List<DailyStat>,
    val settings: DisplaySettings? = null,
    val customBooks: List<CustomBookBundle> = emptyList(),
)

object BackupMerger {
    fun mergeProgress(
        local: List<WordProgress>,
        incoming: List<WordProgress>,
    ): List<WordProgress> {
        val merged = LinkedHashMap<String, WordProgress>(local.size + incoming.size)
        for (item in local) {
            merged[item.wordLower.lowercase()] = item.copy(wordLower = item.wordLower.lowercase())
        }
        for (raw in incoming) {
            val item = raw.copy(wordLower = raw.wordLower.lowercase())
            val existing = merged[item.wordLower]
            if (existing == null) {
                merged[item.wordLower] = item
            } else {
                val winner = when {
                    item.lastUpdatedMillis > existing.lastUpdatedMillis -> item
                    existing.lastUpdatedMillis > item.lastUpdatedMillis -> existing
                    else -> item.copy(
                        isFavorite = existing.isFavorite || item.isFavorite,
                        seenCount = max(existing.seenCount, item.seenCount),
                        unknownStreak = max(existing.unknownStreak, item.unknownStreak),
                    )
                }
                merged[item.wordLower] = winner
            }
        }
        return merged.values.toList()
    }

    fun mergeDailyStats(
        local: List<DailyStat>,
        incoming: List<DailyStat>,
    ): List<DailyStat> {
        val merged = LinkedHashMap<String, DailyStat>(local.size + incoming.size)
        for (stat in local) {
            merged[stat.dateKey] = stat
        }
        for (stat in incoming) {
            val existing = merged[stat.dateKey]
            merged[stat.dateKey] = if (existing == null) {
                stat
            } else {
                DailyStat(
                    dateKey = stat.dateKey,
                    shownCount = max(existing.shownCount, stat.shownCount),
                    markedCount = max(existing.markedCount, stat.markedCount),
                )
            }
        }
        return merged.values.sortedBy { it.dateKey }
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
            nowMillis = nowMillis,
        )
    }

    fun exportFullBackupJson(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        settings: DisplaySettings? = null,
        customBooks: List<CustomBookBundle> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val payload = BackupPayloadV2(
            version = 2,
            exportedAtMillis = nowMillis,
            progress = progress.map {
                BackupProgressItem(
                    wordLower = it.wordLower,
                    mastery = it.mastery.name,
                    isFavorite = it.isFavorite,
                    seenCount = it.seenCount,
                    unknownStreak = it.unknownStreak,
                    lastUpdatedMillis = it.lastUpdatedMillis,
                )
            },
            dailyStats = dailyStats.map {
                BackupDailyItem(
                    dateKey = it.dateKey,
                    shownCount = it.shownCount,
                    markedCount = it.markedCount,
                )
            },
            settings = settings?.toBackupItem(),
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
            val payload = json.decodeFromString<BackupPayloadV2>(cleaned)
            val progress = payload.progress.map {
                WordProgress(
                    wordLower = it.wordLower.lowercase(),
                    mastery = runCatching { MasteryStatus.valueOf(it.mastery) }.getOrDefault(MasteryStatus.NEW),
                    isFavorite = it.isFavorite,
                    seenCount = it.seenCount.coerceAtLeast(0),
                    unknownStreak = it.unknownStreak.coerceAtLeast(0),
                    lastUpdatedMillis = it.lastUpdatedMillis,
                )
            }
            val daily = payload.dailyStats.map {
                DailyStat(
                    dateKey = it.dateKey,
                    shownCount = it.shownCount.coerceAtLeast(0),
                    markedCount = it.markedCount.coerceAtLeast(0),
                )
            }
            val restoredSettings = payload.settings?.toDisplaySettings()
            val restoredBooks = payload.customBooks.mapNotNull { b ->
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
            return FullBackupData(
                progress = progress,
                dailyStats = daily,
                settings = restoredSettings,
                customBooks = restoredBooks,
            )
        }

        // Legacy PC desktop-word-helper config.json compatibility
        val progressList = mutableListOf<WordProgress>()
        val progressObj = root["progress"] as? JsonObject
        if (progressObj != null) {
            for ((word, value) in progressObj) {
                val pObj = value as? JsonObject ?: continue
                val s = pObj["s"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val mastery = when (s) {
                    "known" -> MasteryStatus.KNOWN
                    "unknown" -> MasteryStatus.UNKNOWN
                    else -> MasteryStatus.NEW
                }
                val isFav = s == "fav"
                val seen = pObj["n"]?.jsonPrimitive?.intOrNull ?: 0
                val ts = pObj["t"]?.jsonPrimitive?.longOrNull ?: 0L
                progressList.add(
                    WordProgress(
                        wordLower = word.trim().lowercase(),
                        mastery = mastery,
                        isFavorite = isFav,
                        seenCount = seen.coerceAtLeast(0),
                        unknownStreak = if (mastery == MasteryStatus.UNKNOWN) 1 else 0,
                        lastUpdatedMillis = ts,
                    ),
                )
            }
        }

        val dailyList = mutableListOf<DailyStat>()
        val statsObj = root["stats"] as? JsonObject
        val byDayObj = statsObj?.get("byDay") as? JsonObject
        if (byDayObj != null) {
            for ((dateKey, value) in byDayObj) {
                val dObj = value as? JsonObject ?: continue
                dailyList.add(
                    DailyStat(
                        dateKey = dateKey,
                        shownCount = (dObj["shown"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0),
                        markedCount = (dObj["marked"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0),
                    ),
                )
            }
        }

        return FullBackupData(
            progress = progressList,
            dailyStats = dailyList.sortedBy { it.dateKey },
        )
    }

    private fun DisplaySettings.toBackupItem(): BackupSettingsItem = BackupSettingsItem(
        dictKey = dictKey,
        displayMode = displayMode.name,
        staySec = staySec,
        scrollSpeedDp = scrollSpeedDp,
        playOrder = playOrder.name,
        skipKnown = skipKnown,
        boostUnknown = boostUnknown,
        autoSpeak = autoSpeak,
        tapToSpeak = tapToSpeak,
        accent = accent.name,
        speechRate = speechRate,
        hidePron = hidePron,
        hideTrans = hideTrans,
        duckAudio = duckAudio,
        themePreset = themePreset.name,
        fontSizeSp = fontSizeSp,
        barOpacity = barOpacity,
        barWidthFraction = barWidthFraction,
        barButtonsMask = barButtons.toMask(),
        dailyGoal = dailyGoal,
        autoDockLandscape = autoDockLandscape,
        lockPosition = lockPosition,
        bootReminder = bootReminder,
    )

    private fun BackupSettingsItem.toDisplaySettings(): DisplaySettings {
        val d = DisplaySettings()
        return DisplaySettings(
            dictKey = dictKey.ifBlank { d.dictKey },
            displayMode = runCatching { DisplayMode.valueOf(displayMode) }.getOrDefault(d.displayMode),
            staySec = staySec,
            scrollSpeedDp = scrollSpeedDp,
            playOrder = runCatching { PlayOrder.valueOf(playOrder) }.getOrDefault(d.playOrder),
            skipKnown = skipKnown,
            boostUnknown = boostUnknown,
            autoSpeak = autoSpeak,
            tapToSpeak = tapToSpeak,
            accent = runCatching { Accent.valueOf(accent) }.getOrDefault(d.accent),
            speechRate = speechRate,
            hidePron = hidePron,
            hideTrans = hideTrans,
            duckAudio = duckAudio,
            themePreset = runCatching { ThemePreset.valueOf(themePreset) }.getOrDefault(d.themePreset),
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
