package io.github.wordbar.data

import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.WordProgress
import org.junit.Assert.assertEquals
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
}
