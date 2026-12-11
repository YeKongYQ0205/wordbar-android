package io.github.wordbar.engine

import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.WordProgress

object SpacedRepetition {
    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60L * MINUTE_MS
    private const val DAY_MS = 24L * HOUR_MS

    /**
     * Returns the interval after which a studied word becomes due for review.
     * - UNKNOWN words review much sooner as unknownStreak grows (10m -> 30m -> 2h).
     * - KNOWN words follow an expanding Ebbinghaus schedule based on seenCount (1d, 3d, 7d, 15d, 30d).
     */
    fun reviewIntervalMillis(progress: WordProgress): Long = when (progress.mastery) {
        MasteryStatus.NEW -> Long.MAX_VALUE
        MasteryStatus.UNKNOWN -> when {
            progress.unknownStreak >= 3 -> 10L * MINUTE_MS
            progress.unknownStreak == 2 -> 30L * MINUTE_MS
            else -> 2L * HOUR_MS
        }
        MasteryStatus.KNOWN -> when {
            progress.seenCount <= 1 -> 1L * DAY_MS
            progress.seenCount == 2 -> 3L * DAY_MS
            progress.seenCount == 3 -> 7L * DAY_MS
            progress.seenCount == 4 -> 15L * DAY_MS
            else -> 30L * DAY_MS
        }
    }

    fun isDue(progress: WordProgress, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (progress.mastery == MasteryStatus.NEW) return false
        if (progress.lastUpdatedMillis <= 0L) return progress.mastery == MasteryStatus.UNKNOWN
        val elapsed = (nowMillis - progress.lastUpdatedMillis).coerceAtLeast(0L)
        return elapsed >= reviewIntervalMillis(progress)
    }

    /** Higher score = more urgent to review first. */
    fun urgencyScore(progress: WordProgress, nowMillis: Long = System.currentTimeMillis()): Double {
        if (progress.mastery == MasteryStatus.NEW) return 0.0
        val interval = reviewIntervalMillis(progress).coerceAtLeast(1L).toDouble()
        val elapsed = if (progress.lastUpdatedMillis <= 0L) {
            interval * 2.0
        } else {
            (nowMillis - progress.lastUpdatedMillis).coerceAtLeast(0L).toDouble()
        }
        val overdueRatio = elapsed / interval
        val masteryBonus = when (progress.mastery) {
            MasteryStatus.UNKNOWN -> 10.0 + progress.unknownStreak * 2.0
            MasteryStatus.KNOWN -> 1.0
            MasteryStatus.NEW -> 0.0
        }
        return masteryBonus + overdueRatio
    }

    fun countDue(progressList: List<WordProgress>, nowMillis: Long = System.currentTimeMillis()): Int {
        return progressList.count { isDue(it, nowMillis) }
    }

    fun sortDueWordLowers(progressList: List<WordProgress>, nowMillis: Long = System.currentTimeMillis()): List<String> {
        return progressList
            .filter { isDue(it, nowMillis) }
            .sortedByDescending { urgencyScore(it, nowMillis) }
            .map { it.wordLower }
    }
}
