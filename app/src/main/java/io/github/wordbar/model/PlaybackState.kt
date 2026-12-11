package io.github.wordbar.model

data class PlaybackSnapshot(
    val currentWord: WordEntry? = null,
    val isCurrentFavorite: Boolean = false,
    val dictKey: String = "CET4",
    val dictName: String = "大学英语四级",
    val sessionMode: StudySessionMode = StudySessionMode.LEARN,
    val queueIndex: Int = 0,
    val queueTotal: Int = 0,
    val activeBookLearnedCount: Int = 0,
    val activeBookUnlearnedCount: Int = 0,
    val activeBookTotalCount: Int = 0,
    val todayLearned: Int = 0,
    val todayReviewed: Int = 0,
    val isPaused: Boolean = false,
    val isOverlayRunning: Boolean = false,
    val toastMessage: String? = null,
    @Deprecated("v1 bridge — remove in Task 2.2/2.3")
    val currentProgress: WordProgress? = null,
    @Deprecated("v1 bridge — remove in Task 2.2/2.3")
    val todayShown: Int = 0,
    @Deprecated("v1 bridge — remove in Task 2.2/2.3")
    val dailyGoal: Int = 50,
    @Deprecated("v1 bridge — remove in Task 2.2/2.3")
    val canUndoMark: Boolean = false,
)
