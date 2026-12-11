package io.github.wordbar.model

import io.github.wordbar.engine.SpacedRepetition
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Deprecated("v1 bridge — remove in Task 4.3")
enum class MasteryStatus {
    NEW,
    UNKNOWN,
    KNOWN,
}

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
    @Deprecated("v1 bridge — remove in Task 4.3")
    val mastery: MasteryStatus = MasteryStatus.NEW,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val isFavorite: Boolean = false,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val unknownStreak: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val lastUpdatedMillis: Long = 0L,
) {
    val isLearned: Boolean
        get() = !learnedDate.isNullOrBlank()

    @Deprecated("v1 bridge — remove in Task 4.3")
    constructor(
        wordLower: String,
        v1Mastery: MasteryStatus,
        isFavorite: Boolean = false,
        seenCount: Int = 0,
        unknownStreak: Int = 0,
        lastUpdatedMillis: Long = 0L,
    ) : this(
        wordLower = wordLower,
        learnedDate = null,
        learnedMillis = 0L,
        lastReviewedMillis = 0L,
        seenCount = seenCount,
        mastery = v1Mastery,
        isFavorite = isFavorite,
        unknownStreak = unknownStreak,
        lastUpdatedMillis = lastUpdatedMillis,
    )
}

data class DailyStat(
    val dateKey: String, // YYYY-MM-DD
    val shownCount: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val markedCount: Int = 0,
    val learnedCount: Int = 0,
    val reviewedCount: Int = 0,
    val studySeconds: Int = 0,
)

data class StatsSummary(
    val days: List<DailyStat>,
    val streakDays: Int,
    val todayLearned: Int = 0,
    val todayReviewed: Int = 0,
    val todayStudySeconds: Int = 0,
    val totalStudySeconds: Int = 0,
    val totalLearnedWords: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val todayShown: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val todayMarked: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val totalShown: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val totalMarked: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val knownCount: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val unknownCount: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val favoriteCount: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val touchedCount: Int = 0,
    @Deprecated("v1 bridge — remove in Task 4.3")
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
                    stat.shownCount > 0 ||
                    stat.markedCount > 0
                )
            if (active) {
                streak++
            } else if (offset > 0L) {
                break
            }
        }

        val todayStat = byDate[formatDate(today)] ?: DailyStat(formatDate(today))
        val totalShown = dailyStats.sumOf { it.shownCount }
        val totalMarked = dailyStats.sumOf { it.markedCount }
        val totalStudySeconds = dailyStats.sumOf { it.studySeconds }
        val totalLearnedWords = progressList.count { it.isLearned }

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
            todayLearned = todayStat.learnedCount,
            todayReviewed = todayStat.reviewedCount,
            todayStudySeconds = todayStat.studySeconds,
            totalStudySeconds = totalStudySeconds,
            totalLearnedWords = totalLearnedWords,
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
