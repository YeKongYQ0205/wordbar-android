package io.github.wordbar.data

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.wordbar.data.prefs.DataStoreSettingsRepository
import io.github.wordbar.model.BarButtons
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.StudySessionMode
import io.github.wordbar.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsClampTest {

    @Test
    fun clampedEnforcesAllLowerAndUpperBounds() {
        val tooLow = DisplaySettings(
            staySec = 0,
            scrollSpeedDp = 1,
            fontSizeSp = 4,
            barOpacity = 0.1f,
            barWidthFraction = 0.2f,
            dailyGoal = 1,
            overlayXFraction = -0.5f,
            overlayYPx = -100,
        ).clamped()

        assertEquals(2, tooLow.staySec)
        assertEquals(20, tooLow.scrollSpeedDp)
        assertEquals(12, tooLow.fontSizeSp)
        assertEquals(0.50f, tooLow.barOpacity, 0.0001f)
        assertEquals(0.60f, tooLow.barWidthFraction, 0.0001f)
        assertEquals(10, tooLow.dailyGoal)
        assertEquals(0.0f, tooLow.overlayXFraction, 0.0001f)
        assertEquals(0, tooLow.overlayYPx)

        val tooHigh = DisplaySettings(
            staySec = 999,
            scrollSpeedDp = 500,
            fontSizeSp = 48,
            barOpacity = 2.0f,
            barWidthFraction = 1.5f,
            dailyGoal = 50_000,
            overlayXFraction = 3.0f,
        ).clamped()

        assertEquals(60, tooHigh.staySec)
        assertEquals(140, tooHigh.scrollSpeedDp)
        assertEquals(22, tooHigh.fontSizeSp)
        assertEquals(1.00f, tooHigh.barOpacity, 0.0001f)
        assertEquals(0.98f, tooHigh.barWidthFraction, 0.0001f)
        assertEquals(2000, tooHigh.dailyGoal)
        assertEquals(1.0f, tooHigh.overlayXFraction, 0.0001f)
    }

    @Test
    fun barButtonsBitmaskRoundTripsV2BitsAndIgnoresLegacyKnownUnknownBits() {
        val custom = BarButtons(
            showPrev = true,
            showPause = false,
            showNext = true,
            showFavorite = true,
            showSettings = true,
            showDock = false,
            showSpeak = true,
        )
        val mask = custom.toMask()
        assertEquals(0, mask and (1 shl 3))
        assertEquals(0, mask and (1 shl 4))
        assertEquals(custom, BarButtons.fromMask(mask))

        val legacyMaskWithKnownAndUnknown = mask or (1 shl 3) or (1 shl 4)
        val decodedLegacy = BarButtons.fromMask(legacyMaskWithKnownAndUnknown)
        assertEquals(custom, decodedLegacy)
        assertFalse(decodedLegacy.showKnown)
        assertFalse(decodedLegacy.showUnknown)

        val withDeprecatedSet = BarButtons(showPause = true, showKnown = true, showUnknown = true)
        assertEquals(0, withDeprecatedSet.toMask() and ((1 shl 3) or (1 shl 4)))
    }

    @Test
    fun defaultBarButtonsKeepV2MinimalPreset() {
        val defaults = BarButtons.DEFAULT
        assertFalse(defaults.showPrev)
        assertTrue(defaults.showPause)
        assertFalse(defaults.showNext)
        assertTrue(defaults.showFavorite)
        assertFalse(defaults.showSettings)
        assertTrue(defaults.showDock)
        assertFalse(defaults.showSpeak)
        assertFalse(defaults.showKnown)
        assertFalse(defaults.showUnknown)
        assertEquals(defaults, BarButtons.fromMask(defaults.toMask()))
    }

    @Test
    fun speechRateClampsAndSpeakButtonRoundTrips() {
        assertEquals(0.60f, DisplaySettings(speechRate = 0.1f).clamped().speechRate, 0.0001f)
        assertEquals(1.40f, DisplaySettings(speechRate = 3.0f).clamped().speechRate, 0.0001f)
        val withSpeak = BarButtons.DEFAULT.copy(showSpeak = true)
        assertEquals(withSpeak, BarButtons.fromMask(withSpeak.toMask()))
        assertFalse(BarButtons.DEFAULT.showSpeak)
    }

    @Test
    fun v2DefaultsAndUserNicknameClampingWorkCorrectly() {
        val defaults = DisplaySettings()
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertEquals(StudySessionMode.LEARN, defaults.sessionMode)
        assertEquals("背单词", defaults.userNickname)

        assertEquals("背单词", DisplaySettings(userNickname = "").clamped().userNickname)
        assertEquals("背单词", DisplaySettings(userNickname = "   \t\n  ").clamped().userNickname)
        assertEquals("WordMaster", DisplaySettings(userNickname = "  WordMaster  ").clamped().userNickname)
        assertEquals(
            "12345678901234567890",
            DisplaySettings(userNickname = "  1234567890123456789012345  ").clamped().userNickname,
        )
    }

    @Test
    fun dataStorePreferenceMapperPersistsV2KeysAndStopsWritingDeprecatedKeys() {
        val mutable = mutablePreferencesOf()
        val input = DisplaySettings(
            themeMode = ThemeMode.DARK,
            sessionMode = StudySessionMode.REVIEW,
            userNickname = "  AlexLearner  ",
            skipKnown = false,
            boostUnknown = true,
            dailyGoal = 120,
        ).clamped()

        DataStoreSettingsRepository.writeDisplaySettings(mutable, input)

        assertEquals("DARK", mutable[stringPreferencesKey("theme_mode")])
        assertEquals("REVIEW", mutable[stringPreferencesKey("session_mode")])
        assertEquals("AlexLearner", mutable[stringPreferencesKey("user_nickname")])
        assertFalse(mutable.asMap().keys.any { it.name in setOf("skip_known", "boost_unknown", "daily_goal") })

        val loaded = DataStoreSettingsRepository.readDisplaySettings(mutable)
        assertEquals(ThemeMode.DARK, loaded.themeMode)
        assertEquals(StudySessionMode.REVIEW, loaded.sessionMode)
        assertEquals("AlexLearner", loaded.userNickname)
        assertEquals(DisplaySettings().skipKnown, loaded.skipKnown)
        assertEquals(DisplaySettings().boostUnknown, loaded.boostUnknown)
        assertEquals(DisplaySettings().dailyGoal, loaded.dailyGoal)

        val fallback = DataStoreSettingsRepository.readDisplaySettings(
            preferencesOf(
                stringPreferencesKey("theme_mode") to "INVALID",
                stringPreferencesKey("session_mode") to "INVALID",
                stringPreferencesKey("user_nickname") to "   ",
            ),
        )
        assertEquals(ThemeMode.SYSTEM, fallback.themeMode)
        assertEquals(StudySessionMode.LEARN, fallback.sessionMode)
        assertEquals("背单词", fallback.userNickname)
    }
}
