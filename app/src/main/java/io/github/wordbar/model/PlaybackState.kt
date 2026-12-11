package io.github.wordbar.model

data class PlaybackSnapshot(
    val currentWord: WordEntry? = null,
    val currentProgress: WordProgress? = null,
    val dictKey: String = "CET4",
    val dictName: String = "大学英语四级",
    val queueIndex: Int = 0,
    val queueTotal: Int = 0,
    val todayShown: Int = 0,
    val dailyGoal: Int = 50,
    val isPaused: Boolean = false,
    val isOverlayRunning: Boolean = false,
    val canUndoMark: Boolean = false,
    val toastMessage: String? = null,
)
