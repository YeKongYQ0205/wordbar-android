package io.github.wordbar.data

import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.ExamItem
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.SentenceItem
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

object DictImporterExporter {
    private val htmlTagRegex = Regex("<[^>]+>")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Serializable
    private data class BackupPayloadV1(
        val version: Int = 1,
        val exportedAtMillis: Long = 0L,
        val progress: List<BackupProgressItem> = emptyList(),
        val dailyStats: List<BackupDailyItem> = emptyList(),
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

    fun parseWordBookJson(raw: String, dictKey: String): List<WordEntry> {
        val root = json.parseToJsonElement(raw.trim().removePrefix("\uFEFF"))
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
                    usPhonetic = cleanText(obj["us"]?.jsonPrimitive?.contentOrNull),
                    ukPhonetic = cleanText(obj["uk"]?.jsonPrimitive?.contentOrNull),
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
            val fields = if ('\t' in line && ',' !in line) {
                line.split('\t').map { it.trim() }
            } else {
                parseCsvLine(line)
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

            val (phonetic, meaning) = if (fields.size >= 3) {
                cleanText(fields[1]) to cleanText(fields[2])
            } else {
                "" to cleanText(fields[1])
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
                    trans = listOf(TransItem(pos = "", tran = meaning)),
                    sentences = emptyList(),
                    exams = emptyList(),
                ),
            )
        }
        return result
    }

    fun exportBackupJson(
        progress: List<WordProgress>,
        dailyStats: List<DailyStat>,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val payload = BackupPayloadV1(
            version = 1,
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
        )
        return json.encodeToString(payload)
    }

    fun parseBackupJson(raw: String): Pair<List<WordProgress>, List<DailyStat>> {
        val root = json.parseToJsonElement(raw.trim().removePrefix("\uFEFF")).jsonObject
        val version = root["version"]?.jsonPrimitive?.intOrNull
        if (version != null) {
            val payload = json.decodeFromString<BackupPayloadV1>(raw.trim().removePrefix("\uFEFF"))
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
            return Pair(progress, daily)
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

        return Pair(progressList, dailyList.sortedBy { it.dateKey })
    }

    private fun cleanText(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return htmlTagRegex.replace(value, "").trim()
    }

    private fun parseCsvLine(line: String): List<String> {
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
                ch == ',' && !inQuotes -> {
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
