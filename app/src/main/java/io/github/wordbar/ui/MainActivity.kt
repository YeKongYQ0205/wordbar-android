package io.github.wordbar.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.wordbar.WordBarApplication
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.ui.navigation.MainNavHost
import io.github.wordbar.ui.navigation.MainTab
import io.github.wordbar.ui.theme.WordBarTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as WordBarApplication).container
        val startRoute = handleShortcutIntent(intent, container)

        setContent {
            val settings by container.coordinator.settings.collectAsState()
            LaunchedEffect(Unit) {
                container.coordinator.ensureInitialized()
            }
            WordBarTheme(themePreset = settings.themePreset) {
                MainNavHost(
                    container = container,
                    startRoute = startRoute,
                    onPinWidgetClick = null, // Wired to AppWidgetManager.requestPinAppWidget in M4
                )
            }
        }
    }

    private fun handleShortcutIntent(
        intent: Intent?,
        container: io.github.wordbar.di.AppContainer,
    ): String {
        return when (intent?.action) {
            ACTION_SHORTCUT_TOGGLE_OVERLAY -> {
                if (container.coordinator.snapshot.value.isOverlayRunning) {
                    OverlayWordService.stop(this)
                } else if (PermissionHelper.inspect(this).overlayGranted) {
                    OverlayWordService.startSafely(this)
                }
                MainTab.HOME.route
            }
            ACTION_SHORTCUT_FAVORITES -> {
                container.appScope.launch { container.coordinator.switchDict(VirtualDictKeys.FAVORITES) }
                MainTab.DICTS.route
            }
            ACTION_SHORTCUT_STATS -> MainTab.STATS.route
            else -> MainTab.HOME.route
        }
    }

    companion object {
        const val ACTION_SHORTCUT_TOGGLE_OVERLAY = "io.github.wordbar.SHORTCUT_TOGGLE_OVERLAY"
        const val ACTION_SHORTCUT_FAVORITES = "io.github.wordbar.SHORTCUT_FAVORITES"
        const val ACTION_SHORTCUT_STATS = "io.github.wordbar.SHORTCUT_STATS"
    }
}
