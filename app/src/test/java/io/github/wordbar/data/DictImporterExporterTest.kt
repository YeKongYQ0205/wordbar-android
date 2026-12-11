package io.github.wordbar.data

import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.WordProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictImporterExporterTest {

    @Test
    fun parsesDesktopWordHelperJsonFormatAndDeduplicates() {
        val raw = """
            [
              {
                "word": "Abruptly",
                "us": "ə'brʌptli",
                "uk": "ə'brʌptlɪ",
                "trans": [{"pos": "adv", "tran": "突然地"}],
                "sentences": [{"en": "He stopped <b>abruptly</b>.", "cn": "他突然停下。"}],
                "exam": [{"en": "Quit <em>abruptly</em>.", "src": "2017.6 阅读"}]
              },
              {
                "word": "abruptly",
                "trans": [{"pos": "adv", "tran": "重复应忽略"}]
              },
              {
                "word": "vivid",
                "trans": [{"pos": "adj", "tran": "生动的"}]
              }
            ]
        """.trimIndent()

        val words = DictImporterExporter.parseWordBookJson(raw, dictKey = "custom_test")
        assertEquals(2, words.size)
        assertEquals("Abruptly", words[0].word)
        assertEquals("abruptly", words[0].wordLower)
        assertEquals("He stopped abruptly.", words[0].sentences.first().en)
        assertEquals("Quit abruptly.", words[0].exams.first().en)
        assertEquals("vivid", words[1].word)
    }

    @Test
    fun parsesCsvWithHeaderQuotedCommasAndThreeColumns() {
        val csv = """
            word,phonetic,meaning
            abandon,əˈbændən,"v. 放弃, 遗弃"
            concise,kənˈsaɪs,adj. 简明的
            # comment line ignored
            badlinewithoutcomma
            resilient,,adj. 有韧性的
        """.trimIndent()

        val words = DictImporterExporter.parseWordBookCsv(csv, dictKey = "custom_csv")
        assertEquals(3, words.size)
        assertEquals("abandon", words[0].word)
        assertEquals("əˈbændən", words[0].usPhonetic)
        assertEquals("v. 放弃, 遗弃", words[0].trans.first().tran)
        assertEquals("resilient", words[2].word)
        assertEquals("", words[2].usPhonetic)
        assertEquals("adj. 有韧性的", words[2].trans.first().tran)
    }

    @Test
    fun exportsAndRestoresAndroidBackupLosslessly() {
        val progress = listOf(
            WordProgress("absorb", MasteryStatus.KNOWN, isFavorite = true, seenCount = 4, unknownStreak = 0, lastUpdatedMillis = 1700000001L),
            WordProgress("adapt", MasteryStatus.UNKNOWN, isFavorite = false, seenCount = 2, unknownStreak = 2, lastUpdatedMillis = 1700000002L),
        )
        val daily = listOf(
            DailyStat("2026-12-09", shownCount = 30, markedCount = 8),
            DailyStat("2026-12-10", shownCount = 15, markedCount = 3),
        )

        val exported = DictImporterExporter.exportBackupJson(progress, daily)
        val (restoredProgress, restoredDaily) = DictImporterExporter.parseBackupJson(exported)

        assertEquals(progress, restoredProgress)
        assertEquals(daily, restoredDaily)
    }

    @Test
    fun importsLegacyDesktopWordHelperConfigJson() {
        val legacyDesktopConfig = """
            {
              "settings": { "dict": "CET4" },
              "progress": {
                "absorb": { "s": "known", "n": 3, "t": 1700000000000 },
                "abruptly": { "s": "unknown", "n": 2, "t": 1700000001000 },
                "access": { "s": "fav", "n": 1, "t": 1700000002000 }
              },
              "stats": {
                "byDay": {
                  "2026-12-08": { "shown": 42, "marked": 9 }
                },
                "shownTotal": 42,
                "markedTotal": 9
              }
            }
        """.trimIndent()

        val (progress, daily) = DictImporterExporter.parseBackupJson(legacyDesktopConfig)
        val byWord = progress.associateBy { it.wordLower }

        assertEquals(MasteryStatus.KNOWN, byWord["absorb"]?.mastery)
        assertFalse(byWord["absorb"]?.isFavorite == true)

        assertEquals(MasteryStatus.UNKNOWN, byWord["abruptly"]?.mastery)

        assertEquals(MasteryStatus.NEW, byWord["access"]?.mastery)
        assertTrue(byWord["access"]?.isFavorite == true)

        assertEquals(1, daily.size)
        assertEquals("2026-12-08", daily[0].dateKey)
        assertEquals(42, daily[0].shownCount)
        assertEquals(9, daily[0].markedCount)
    }

    @Test
    fun parsesTsvWithCommasInTranslationAndOptionalExampleColumn() {
        val tsv = listOf(
            "word\tphonetic\tmeaning\texample",
            "abandon\t/əˈbændən/\tv. 放弃, 遗弃\tHe abandoned the plan.",
            "hello\tinterj. 你好, 喂",
        ).joinToString("\n")

        val words = DictImporterExporter.parseWordBookCsv(tsv, dictKey = "custom_tsv")
        assertEquals(2, words.size)
        assertEquals("abandon", words[0].word)
        assertEquals("əˈbændən", words[0].usPhonetic)
        assertEquals("v. 放弃, 遗弃", words[0].trans.first().tran)
        assertEquals(1, words[0].sentences.size)
        assertEquals("He abandoned the plan.", words[0].sentences.first().en)

        assertEquals("hello", words[1].word)
        assertEquals("", words[1].usPhonetic)
        assertEquals("interj. 你好, 喂", words[1].trans.first().tran)
    }

    @Test
    fun exportsAndRestoresFullBackupV2WithSettingsAndCustomBooks() {
        val progress = listOf(
            WordProgress("absorb", MasteryStatus.KNOWN, isFavorite = true, seenCount = 4, unknownStreak = 0, lastUpdatedMillis = 1700000001L),
        )
        val daily = listOf(DailyStat("2026-12-10", shownCount = 20, markedCount = 5))
        val settings = io.github.wordbar.model.DisplaySettings(
            dictKey = "GRE",
            speechRate = 1.15f,
            hideTrans = true,
            lockPosition = true,
            barButtons = io.github.wordbar.model.BarButtons(showSpeak = true),
        )
        val customBooks = listOf(
            CustomBookBundle(
                dictKey = "custom_demo",
                name = "我的生词本",
                words = DictImporterExporter.parseWordBookCsv("hello\t/həˈləʊ/\t你好, 喂", "custom_demo"),
            ),
        )

        val raw = DictImporterExporter.exportFullBackupJson(progress, daily, settings, customBooks)
        val restored = DictImporterExporter.parseFullBackupJson(raw)

        assertEquals(progress, restored.progress)
        assertEquals(daily, restored.dailyStats)
        assertEquals("GRE", restored.settings?.dictKey)
        assertEquals(1.15f, restored.settings?.speechRate ?: 0f, 0.001f)
        assertTrue(restored.settings?.hideTrans == true)
        assertTrue(restored.settings?.lockPosition == true)
        assertTrue(restored.settings?.barButtons?.showSpeak == true)
        assertEquals(1, restored.customBooks.size)
        assertEquals("我的生词本", restored.customBooks.first().name)
        assertEquals("hello", restored.customBooks.first().words.first().word)
    }

    @Test
    fun exportsWordsToCsvAndReimportsCleanly() {
        val words = DictImporterExporter.parseWordBookCsv(
            "abandon\t/əˈbændən/\tv. 放弃, 遗弃\tHe abandoned it.",
            "custom_src",
        )
        val csv = DictImporterExporter.exportWordsToCsv(words)
        val reparsed = DictImporterExporter.parseWordBookCsv(csv, "custom_dst")
        assertEquals(1, reparsed.size)
        assertEquals("abandon", reparsed[0].word)
        assertEquals("əˈbændən", reparsed[0].usPhonetic)
        assertEquals("v. 放弃, 遗弃", reparsed[0].trans.first().tran)
        assertEquals("He abandoned it.", reparsed[0].sentences.first().en)
    }
}
