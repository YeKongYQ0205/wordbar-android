package io.github.wordbar.ui

import io.github.wordbar.model.ThemeMode
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.ui.navigation.AppRoutes
import io.github.wordbar.ui.navigation.MainTab
import io.github.wordbar.ui.settings.SettingsPage
import io.github.wordbar.ui.theme.resolveDarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAndRoutesTest {

    @Test
    fun resolveDarkThemeCoversAllSixThemeModeAndSystemDarkCombinations() {
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemDark = false))

        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemDark = true))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemDark = false))

        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemDark = true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemDark = false))
    }

    @Test
    fun wordDetailRouteEncodesAndRoundTripsSpecialCharacters() {
        val cases = listOf(
            "develop into" to "develop into",
            "  Develop Into  " to "develop into",
            "don't" to "don't",
            "state-of-the-art" to "state-of-the-art",
            "c++" to "c++",
            "100%" to "100%",
            "a/b?c#d" to "a/b?c#d",
        )

        for ((input, expectedDecoded) in cases) {
            val route = AppRoutes.wordDetail(input)
            assertTrue("Expected prefix for $input: $route", route.startsWith("word_detail/"))
            val encodedSegment = route.removePrefix("word_detail/")
            assertFalse("Segment must not contain raw '/' for $input: $encodedSegment", encodedSegment.contains('/'))
            assertFalse("Segment must not contain raw space for $input: $encodedSegment", encodedSegment.contains(' '))
            assertFalse("Segment must not contain raw '?' for $input: $encodedSegment", encodedSegment.contains('?'))
            assertFalse("Segment must not contain raw '#' for $input: $encodedSegment", encodedSegment.contains('#'))
            assertEquals(expectedDecoded, AppRoutes.decodeRouteArg(encodedSegment))
        }
    }

    @Test
    fun wordbookDetailRouteEncodesAndRoundTripsBookIds() {
        val ids = listOf(
            WordbookIds.DEFAULT_VOCAB,
            "wb_abc123",
            "高频 错词/2026?v=1#top",
        )

        for (bookId in ids) {
            val route = AppRoutes.wordbookDetail(bookId)
            assertTrue("Expected prefix for $bookId: $route", route.startsWith("library/wordbook/"))
            val encodedSegment = route.removePrefix("library/wordbook/")
            assertFalse("Segment must not contain raw '/' for $bookId: $encodedSegment", encodedSegment.contains('/'))
            assertEquals(bookId, AppRoutes.decodeRouteArg(encodedSegment))
        }
    }

    @Test
    fun settingsShortcutsAndSectionsHaveDistinctDestinations() {
        assertEquals(AppRoutes.SETTINGS, AppRoutes.settingsPage(SettingsPage.INDEX))
        val routes = SettingsPage.entries.map(AppRoutes::settingsPage)
        assertEquals(routes.size, routes.toSet().size)
        assertTrue(routes.contains("settings/speech"))
    }

    @Test
    fun mainTabsContainExactlyThreeTopLevelTabsInOrder() {
        assertEquals(listOf(MainTab.HOME, MainTab.LIBRARY, MainTab.STATS), MainTab.entries)
    }
}
