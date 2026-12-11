package io.github.wordbar.data

import io.github.wordbar.model.ActiveBookProgress
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.WordProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatsCalculatorTest {

    @Test
    fun emptyInputsProduceZeroStatsAndPaddedSevenDays() {
        val today = LocalDate.of(2026, 3, 10)
        val summary = StatsCalculator.buildSummary(
            dailyStats = emptyList(),
            progressList = emptyList(),
            today = today,
            rangeDays = 7,
        )
        assertEquals(0, summary.streakDays)
        assertEquals(0, summary.todayLearned)
        assertEquals(0, summary.todayReviewed)
        assertEquals(0, summary.todayStudySeconds)
        assertEquals(0, summary.totalStudySeconds)
        assertEquals(0, summary.totalLearnedWords)
        assertEquals(0, summary.todayShown)
        assertEquals(0, summary.todayMarked)
        assertEquals(0, summary.totalShown)
        assertEquals(0, summary.totalMarked)
        assertEquals(0, summary.knownCount)
        assertEquals(0, summary.unknownCount)
        assertEquals(0, summary.favoriteCount)
        assertEquals(0, summary.touchedCount)
        assertEquals(7, summary.days.size)
        assertEquals("2026-03-04", summary.days.first().dateKey)
        assertEquals("2026-03-10", summary.days.last().dateKey)
        assertTrue(summary.days.all { it.learnedCount == 0 && it.reviewedCount == 0 && it.studySeconds == 0 })
    }

    @Test
    fun streakCountsAcrossYearBoundaryAndKeepsAliveWhenTodayUnstudied() {
        val today = LocalDate.of(2026, 1, 2)
        val stats = listOf(
            DailyStat("2025-12-30", shownCount = 5, markedCount = 0),
            DailyStat("2025-12-31", shownCount = 0, markedCount = 2),
            DailyStat("2026-01-01", shownCount = 12, markedCount = 3),
            // 2026-01-02 intentionally missing -> streak should still be 3
        )
        val summary = StatsCalculator.buildSummary(
            dailyStats = stats,
            progressList = emptyList(),
            today = today,
            rangeDays = 7,
        )
        assertEquals(3, summary.streakDays)
        assertEquals(0, summary.todayShown)
        assertEquals(17, summary.totalShown)
        assertEquals(5, summary.totalMarked)
    }

    @Test
    fun streakStopsAtGapDay() {
        val today = LocalDate.of(2026, 5, 10)
        val stats = listOf(
            DailyStat("2026-05-07", shownCount = 10, markedCount = 1),
            // 2026-05-08 gap
            DailyStat("2026-05-09", shownCount = 8, markedCount = 0),
            DailyStat("2026-05-10", shownCount = 4, markedCount = 2),
        )
        val summary = StatsCalculator.buildSummary(stats, emptyList(), today, 30)
        assertEquals(2, summary.streakDays)
        assertEquals(4, summary.todayShown)
        assertEquals(2, summary.todayMarked)
        assertEquals(30, summary.days.size)
        assertEquals("2026-04-11", summary.days.first().dateKey)
    }

    @Test
    fun countsKnownUnknownAndFavoriteIndependently() {
        val progress = listOf(
            WordProgress("absorb", mastery = MasteryStatus.KNOWN, isFavorite = true),
            WordProgress("abruptly", mastery = MasteryStatus.UNKNOWN, isFavorite = true),
            WordProgress("access", mastery = MasteryStatus.KNOWN, isFavorite = false),
            WordProgress("adapt", mastery = MasteryStatus.NEW, isFavorite = true),
        )
        val summary = StatsCalculator.buildSummary(
            dailyStats = emptyList(),
            progressList = progress,
            today = LocalDate.of(2026, 6, 1),
            rangeDays = 7,
        )
        assertEquals(2, summary.knownCount)
        assertEquals(1, summary.unknownCount)
        assertEquals(3, summary.favoriteCount)
        assertEquals(4, summary.touchedCount)
    }

    @Test
    fun v2MetricsAggregateLearnedReviewedStudySecondsAndStreakAcross7And30Days() {
        val today = LocalDate.of(2026, 5, 10)
        val stats = listOf(
            DailyStat(dateKey = "2026-04-01", learnedCount = 10, reviewedCount = 2, studySeconds = 180),
            DailyStat(dateKey = "2026-05-08", learnedCount = 5, reviewedCount = 0, studySeconds = 90),
            DailyStat(dateKey = "2026-05-09", learnedCount = 0, reviewedCount = 8, studySeconds = 120),
            DailyStat(dateKey = "2026-05-10", learnedCount = 7, reviewedCount = 3, studySeconds = 210),
        )

        val sevenDay = StatsCalculator.buildSummary(stats, emptyList(), today, rangeDays = 7)
        assertEquals(7, sevenDay.days.size)
        assertEquals("2026-05-04", sevenDay.days.first().dateKey)
        assertEquals(0, sevenDay.days.first().learnedCount)
        assertEquals(0, sevenDay.days.first().reviewedCount)
        assertEquals(0, sevenDay.days.first().studySeconds)
        assertEquals("2026-05-10", sevenDay.days.last().dateKey)
        assertEquals(3, sevenDay.streakDays)
        assertEquals(7, sevenDay.todayLearned)
        assertEquals(3, sevenDay.todayReviewed)
        assertEquals(210, sevenDay.todayStudySeconds)
        assertEquals(600, sevenDay.totalStudySeconds)

        val thirtyDay = StatsCalculator.buildSummary(stats, emptyList(), today, rangeDays = 30)
        assertEquals(30, thirtyDay.days.size)
        assertEquals("2026-04-11", thirtyDay.days.first().dateKey)
        assertEquals("2026-05-10", thirtyDay.days.last().dateKey)
        assertEquals(3, thirtyDay.streakDays)
        assertEquals(600, thirtyDay.totalStudySeconds)
    }

    @Test
    fun streakCountsYesterdayV2ActivityWhenTodayHasNone() {
        val today = LocalDate.of(2026, 3, 2)
        val stats = listOf(
            DailyStat(dateKey = "2026-02-28", learnedCount = 4, studySeconds = 60),
            DailyStat(dateKey = "2026-03-01", reviewedCount = 6, studySeconds = 45),
        )
        val summary = StatsCalculator.buildSummary(stats, emptyList(), today, rangeDays = 7)
        assertEquals(2, summary.streakDays)
        assertEquals(0, summary.todayLearned)
        assertEquals(0, summary.todayReviewed)
        assertEquals(0, summary.todayStudySeconds)
        assertEquals(105, summary.totalStudySeconds)
    }

    @Test
    fun totalLearnedWordsCountsOnlyEntriesWithLearnedDate() {
        val progress = listOf(
            WordProgress(wordLower = "alpha", learnedDate = "2026-05-10", learnedMillis = 1000L, seenCount = 1),
            WordProgress(wordLower = "beta", learnedDate = "2026-05-09", learnedMillis = 900L, lastReviewedMillis = 1500L, seenCount = 2),
            WordProgress(wordLower = "gamma", learnedDate = null, lastReviewedMillis = 1200L, seenCount = 3),
            WordProgress(wordLower = "delta", learnedDate = "", seenCount = 1),
            WordProgress(wordLower = "epsilon", learnedDate = "   ", seenCount = 1),
        )
        assertTrue(progress[0].isLearned)
        assertTrue(progress[1].isLearned)
        assertFalse(progress[2].isLearned)
        assertFalse(progress[3].isLearned)
        assertFalse(progress[4].isLearned)

        val summary = StatsCalculator.buildSummary(
            dailyStats = emptyList(),
            progressList = progress,
            today = LocalDate.of(2026, 5, 10),
            rangeDays = 7,
        )
        assertEquals(2, summary.totalLearnedWords)
    }

    @Test
    fun activeBookProgressComputesClampedUnlearnedCount() {
        val active = ActiveBookProgress(
            dictKey = "CET4",
            dictName = "大学英语四级",
            totalCount = 100,
            learnedCount = 35,
        )
        assertEquals(65, active.unlearnedCount)

        val overflow = active.copy(learnedCount = 120)
        assertEquals(0, overflow.unlearnedCount)
    }
}
