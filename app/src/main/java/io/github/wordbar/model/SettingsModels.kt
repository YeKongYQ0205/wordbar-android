package io.github.wordbar.model

enum class DisplayMode { SCROLL, FLASH }
enum class PlayOrder { SEQ, RAND }
enum class Accent { US, UK }
enum class ThemePreset { BLUE, PURPLE, GREEN, ORANGE, DARK, DYNAMIC }
enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class StudySessionMode { LEARN, REVIEW }

data class BarButtons(
    val showPrev: Boolean = false,
    val showPause: Boolean = true,
    val showNext: Boolean = false,
    val showFavorite: Boolean = true,
    val showSettings: Boolean = false,
    val showDock: Boolean = true,
    val showSpeak: Boolean = false,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val showKnown: Boolean = false,
    @Deprecated("v1 bridge — remove in Task 4.3")
    val showUnknown: Boolean = false,
) {
    fun enabledCount(): Int {
        var c = 0
        if (showPrev) c++
        if (showPause) c++
        if (showNext) c++
        if (showSpeak) c++
        if (showFavorite) c++
        if (showSettings) c++
        if (showDock) c++
        return c
    }

    fun toMask(): Int {
        var mask = 0
        if (showPrev) mask = mask or BIT_PREV
        if (showPause) mask = mask or BIT_PAUSE
        if (showNext) mask = mask or BIT_NEXT
        if (showFavorite) mask = mask or BIT_FAVORITE
        if (showSettings) mask = mask or BIT_SETTINGS
        if (showDock) mask = mask or BIT_DOCK
        if (showSpeak) mask = mask or BIT_SPEAK
        return mask
    }

    companion object {
        private const val BIT_PREV = 1 shl 0
        private const val BIT_PAUSE = 1 shl 1
        private const val BIT_NEXT = 1 shl 2
        @Suppress("unused")
        private const val BIT_KNOWN = 1 shl 3
        @Suppress("unused")
        private const val BIT_UNKNOWN = 1 shl 4
        private const val BIT_FAVORITE = 1 shl 5
        private const val BIT_SETTINGS = 1 shl 6
        private const val BIT_DOCK = 1 shl 7
        private const val BIT_SPEAK = 1 shl 8

        val DEFAULT = BarButtons()

        fun fromMask(mask: Int): BarButtons = BarButtons(
            showPrev = (mask and BIT_PREV) != 0,
            showPause = (mask and BIT_PAUSE) != 0,
            showNext = (mask and BIT_NEXT) != 0,
            showFavorite = (mask and BIT_FAVORITE) != 0,
            showSettings = (mask and BIT_SETTINGS) != 0,
            showDock = (mask and BIT_DOCK) != 0,
            showSpeak = (mask and BIT_SPEAK) != 0,
            showKnown = false,
            showUnknown = false,
        )
    }
}

data class DisplaySettings(
    val dictKey: String = "CET4",
    val displayMode: DisplayMode = DisplayMode.SCROLL,
    val staySec: Int = 10,
    val scrollSpeedDp: Int = 55,
    val playOrder: PlayOrder = PlayOrder.RAND,
    val sessionMode: StudySessionMode = StudySessionMode.LEARN,
    val autoSpeak: Boolean = false,
    val tapToSpeak: Boolean = false,
    val accent: Accent = Accent.US,
    val speechRate: Float = 0.92f,
    val hidePron: Boolean = false,
    val hideTrans: Boolean = false,
    val duckAudio: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themePreset: ThemePreset = ThemePreset.BLUE,
    val userNickname: String = "背单词",
    val fontSizeSp: Int = 15,
    val barOpacity: Float = 0.92f,
    val barWidthFraction: Float = 0.86f,
    val barButtons: BarButtons = BarButtons.DEFAULT,
    val overlayXFraction: Float = 0.5f,
    val overlayYPx: Int = 120,
    val autoDockLandscape: Boolean = true,
    val lockPosition: Boolean = false,
    val bootReminder: Boolean = false,
    val lastWordId: Long = -1L,
    @Deprecated("v1 bridge — remove in Task 2.2/4.3")
    val skipKnown: Boolean = true,
    @Deprecated("v1 bridge — remove in Task 2.2/4.3")
    val boostUnknown: Boolean = false,
    @Deprecated("v1 bridge — remove in Task 2.2/4.3")
    val dailyGoal: Int = 50,
) {
    fun clamped(): DisplaySettings = copy(
        staySec = staySec.coerceIn(2, 60),
        scrollSpeedDp = scrollSpeedDp.coerceIn(20, 140),
        speechRate = speechRate.coerceIn(0.60f, 1.40f),
        userNickname = userNickname.trim().ifEmpty { "背单词" }.take(20),
        fontSizeSp = fontSizeSp.coerceIn(12, 22),
        barOpacity = barOpacity.coerceIn(0.50f, 1.00f),
        barWidthFraction = barWidthFraction.coerceIn(0.60f, 0.98f),
        dailyGoal = dailyGoal.coerceIn(10, 2000),
        overlayXFraction = overlayXFraction.coerceIn(0.0f, 1.0f),
        overlayYPx = overlayYPx.coerceAtLeast(0),
    )
}
