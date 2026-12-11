package io.github.wordbar.data

import io.github.wordbar.engine.SpacedRepetition
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndBackupMergerTest {

    @Test
    fun escapeLikeEscapesSqlWildcardsAndBackslash() {
        assertEquals("""a\%b\_c\\d""", SearchQueryHelper.escapeLike("""a%b_c\d"""))
    }

    @Test
    fun matchesWordRejectsJsonFieldKeysAndMatchesEnglishSubstrings() {
        val word = WordEntry(
            id = 1L,
            dictKey = "CET4",
            word = "inspect",
            wordLower = "inspect",
            usPhonetic = "ɪnˈspekt",
            ukPhonetic = "",
            trans = listOf(TransItem(pos = "v", tran = "检查，视察")),
            sentences = emptyList(),
            exams = emptyList(),
        )
        assertFalse("JSON key 'pos' must not match unrelated words", SearchQueryHelper.matchesWord(word, "pos"))
        assertFalse("JSON key 'tran' must not match unrelated words", SearchQueryHelper.matchesWord(word, "tran"))
        assertTrue("English substring must match", SearchQueryHelper.matchesWord(word, "spect"))
        assertTrue("Chinese meaning must match", SearchQueryHelper.matchesWord(word, "视察"))
    }

    @Test
    fun mergeProgressKeepsNewerTimestampAndMaxDailyStats() {
        val local = listOf(
            WordProgress("alpha", MasteryStatus.KNOWN, isFavorite = false, seenCount = 3, lastUpdatedMillis = 2000L),
            WordProgress("beta", MasteryStatus.UNKNOWN, isFavorite = true, seenCount = 1, lastUpdatedMillis = 1000L),
        )
        val incoming = listOf(
            WordProgress("alpha", MasteryStatus.UNKNOWN, isFavorite = true, seenCount = 1, lastUpdatedMillis = 1000L),
            WordProgress("beta", MasteryStatus.KNOWN, isFavorite = false, seenCount = 4, lastUpdatedMillis = 3000L),
            WordProgress("gamma", MasteryStatus.KNOWN, isFavorite = true, seenCount = 2, lastUpdatedMillis = 1500L),
        )
        val merged = BackupMerger.mergeProgress(local, incoming).associateBy { it.wordLower }
        assertEquals(MasteryStatus.KNOWN, merged["alpha"]?.mastery)
        assertEquals(MasteryStatus.KNOWN, merged["beta"]?.mastery)
        assertEquals(MasteryStatus.KNOWN, merged["gamma"]?.mastery)

        val mergedDaily = BackupMerger.mergeDailyStats(
            local = listOf(DailyStat("2026-12-10", shownCount = 50, markedCount = 4)),
            incoming = listOf(
                DailyStat("2026-12-09", shownCount = 20, markedCount = 2),
                DailyStat("2026-12-10", shownCount = 30, markedCount = 9),
            ),
        )
        assertEquals(2, mergedDaily.size)
        assertEquals(50, mergedDaily[1].shownCount)
        assertEquals(9, mergedDaily[1].markedCount)
    }

    @Test
    fun spacedRepetitionEvaluatesUnknownAndKnownIntervalsAndUrgency() {
        val now = 10_000_000_000L
        val hour = 3_600_000L
        val day = 24L * hour

        val freshKnown = WordProgress("a", MasteryStatus.KNOWN, seenCount = 1, lastUpdatedMillis = now - 6 * hour)
        val dueKnown = WordProgress("b", MasteryStatus.KNOWN, seenCount = 1, lastUpdatedMillis = now - 2 * day)
        val dueUnknownHighStreak = WordProgress("c", MasteryStatus.UNKNOWN, unknownStreak = 3, lastUpdatedMillis = now - 20 * 60_000L)
        val freshUnknownLowStreak = WordProgress("d", MasteryStatus.UNKNOWN, unknownStreak = 1, lastUpdatedMillis = now - 20 * 60_000L)

        assertFalse(SpacedRepetition.isDue(freshKnown, now))
        assertTrue(SpacedRepetition.isDue(dueKnown, now))
        assertTrue(SpacedRepetition.isDue(dueUnknownHighStreak, now))
        assertFalse(SpacedRepetition.isDue(freshUnknownLowStreak, now))

        val sorted = SpacedRepetition.sortDueWordLowers(
            listOf(freshKnown, dueKnown, dueUnknownHighStreak, freshUnknownLowStreak),
            nowMillis = now,
        )
        assertEquals(listOf("c", "b"), sorted)
    }
}
