package io.github.wordbar.data

import io.github.wordbar.model.BarButtons
import io.github.wordbar.model.DisplaySettings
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
    fun barButtonsBitmaskRoundTripsLosslessly() {
        val custom = BarButtons(
            showPrev = true,
            showPause = false,
            showNext = true,
            showKnown = true,
            showUnknown = false,
            showFavorite = true,
            showSettings = false,
            showDock = true,
        )
        val mask = custom.toMask()
        val decoded = BarButtons.fromMask(mask)
        assertEquals(custom, decoded)
    }

    @Test
    fun defaultBarButtonsKeepMobileCompactPreset() {
        val defaults = BarButtons.DEFAULT
        assertFalse(defaults.showPrev)
        assertTrue(defaults.showPause)
        assertFalse(defaults.showNext)
        assertTrue(defaults.showKnown)
        assertTrue(defaults.showUnknown)
        assertFalse(defaults.showFavorite)
        assertFalse(defaults.showSettings)
        assertTrue(defaults.showDock)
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
}
