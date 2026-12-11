package io.github.wordbar.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class DateWordCount(
    val dateKey: String,
    val count: Int,
)

data class ActiveBookProgress(
    val dictKey: String,
    val dictName: String,
    val totalCount: Int,
    val learnedCount: Int,
) {
    val unlearnedCount: Int
        get() = (totalCount - learnedCount).coerceAtLeast(0)
}

data class WordProgress(
    val wordLower: String,
    val learnedDate: String? = null,
    val learnedMillis: Long = 0L,
    val lastReviewedMillis: Long = 0L,
    val seenCount: Int = 0,
) {
    val isLearned: Boolean
        get() = !learnedDate.isNullOrBlank()
}

data class DailyStat(
    val dateKey: String, // YYYY-MM-DD
    val learnedCount: Int = 0,
    val reviewedCount: Int = 0,
    val studySeconds: Int = 0,
    val shownCount: Int = 0,
)

data class StatsSummary(
    val days: List<DailyStat>,
    val streakDays: Int,
    val todayLearned: Int = 0,
    val todayReviewed: Int = 0,
    val todayStudySeconds: Int = 0,
    val totalStudySeconds: Int = 0,
    val totalLearnedWords: Int = 0,
)

object StatsCalculator {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun formatDate(date: LocalDate): String = date.format(formatter)

    fun buildSummary(
        dailyStats: List<DailyStat>,
        progressList: List<WordProgress>,
        today: LocalDate = LocalDate.now(),
        rangeDays: Int = 7,
    ): StatsSummary {
        val safeRange = rangeDays.coerceIn(1, 365)
        val byDate = dailyStats.associateBy { it.dateKey }

        val days = (safeRange - 1 downTo 0).map { offset ->
            val key = formatDate(today.minusDays(offset.toLong()))
            byDate[key] ?: DailyStat(dateKey = key)
        }

        // Streak: consecutive studied days backwards from today (if today is 0, allow yesterday to continue streak)
        var streak = 0
        for (offset in 0L until 3650L) {
            val key = formatDate(today.minusDays(offset))
            val stat = byDate[key]
            val active = stat != null && (
                stat.learnedCount > 0 ||
                    stat.reviewedCount > 0 ||
                    stat.shownCount > 0
                )
            if (active) {
                streak++
            } else if (offset > 0L) {
                break
            }
        }

        val todayStat = byDate[formatDate(today)] ?: DailyStat(formatDate(today))
        val totalStudySeconds = dailyStats.sumOf { it.studySeconds }
        val totalLearnedWords = progressList.count { it.isLearned }

        return StatsSummary(
            days = days,
            streakDays = streak,
            todayLearned = todayStat.learnedCount,
            todayReviewed = todayStat.reviewedCount,
            todayStudySeconds = todayStat.studySeconds,
            totalStudySeconds = totalStudySeconds,
            totalLearnedWords = totalLearnedWords,
        )
    }
}
