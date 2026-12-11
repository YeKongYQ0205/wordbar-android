package io.github.wordbar.model

import io.github.wordbar.engine.SpacedRepetition
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class MasteryStatus {
    NEW,
    UNKNOWN,
    KNOWN,
}

data class WordProgress(
    val wordLower: String,
    val mastery: MasteryStatus = MasteryStatus.NEW,
    val isFavorite: Boolean = false,
    val seenCount: Int = 0,
    val unknownStreak: Int = 0,
    val lastUpdatedMillis: Long = 0L,
)

data class DailyStat(
    val dateKey: String, // YYYY-MM-DD
    val shownCount: Int = 0,
    val markedCount: Int = 0,
)

data class StatsSummary(
    val days: List<DailyStat>,
    val streakDays: Int,
    val todayShown: Int,
    val todayMarked: Int,
    val totalShown: Int,
    val totalMarked: Int,
    val knownCount: Int,
    val unknownCount: Int,
    val favoriteCount: Int,
    val touchedCount: Int,
    val dueCount: Int = 0,
)

object StatsCalculator {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun formatDate(date: LocalDate): String = date.format(formatter)

    fun buildSummary(
        dailyStats: List<DailyStat>,
        progressList: List<WordProgress>,
        today: LocalDate = LocalDate.now(),
        rangeDays: Int = 7,
        nowMillis: Long = System.currentTimeMillis(),
    ): StatsSummary {
        val safeRange = rangeDays.coerceIn(1, 365)
        val byDate = dailyStats.associateBy { it.dateKey }

        val days = (safeRange - 1 downTo 0).map { offset ->
            val key = formatDate(today.minusDays(offset.toLong()))
            byDate[key] ?: DailyStat(dateKey = key, shownCount = 0, markedCount = 0)
        }

        // Streak: consecutive studied days backwards from today (if today is 0, allow yesterday to continue streak)
        var streak = 0
        for (offset in 0L until 3650L) {
            val key = formatDate(today.minusDays(offset))
            val stat = byDate[key]
            val active = stat != null && (stat.shownCount > 0 || stat.markedCount > 0)
            if (active) {
                streak++
            } else if (offset > 0L) {
                break
            }
        }

        val todayStat = byDate[formatDate(today)] ?: DailyStat(formatDate(today))
        val totalShown = dailyStats.sumOf { it.shownCount }
        val totalMarked = dailyStats.sumOf { it.markedCount }

        var known = 0
        var unknown = 0
        var favorite = 0
        var due = 0
        for (p in progressList) {
            when (p.mastery) {
                MasteryStatus.KNOWN -> known++
                MasteryStatus.UNKNOWN -> unknown++
                MasteryStatus.NEW -> Unit
            }
            if (p.isFavorite) favorite++
            if (SpacedRepetition.isDue(p, nowMillis)) due++
        }

        return StatsSummary(
            days = days,
            streakDays = streak,
            todayShown = todayStat.shownCount,
            todayMarked = todayStat.markedCount,
            totalShown = totalShown,
            totalMarked = totalMarked,
            knownCount = known,
            unknownCount = unknown,
            favoriteCount = favorite,
            touchedCount = progressList.size,
            dueCount = due,
        )
    }
}
