package io.github.wordbar.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.wordbar.WordBarApplication
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.ui.navigation.AppRoutes
import io.github.wordbar.ui.navigation.MainNavHost
import io.github.wordbar.ui.navigation.MainTab
import io.github.wordbar.ui.navigation.PendingNavTarget
import io.github.wordbar.ui.theme.WordBarTheme
import io.github.wordbar.ui.theme.resolveDarkTheme
import io.github.wordbar.widget.WordBarCardWidgetReceiver
import io.github.wordbar.widget.WordBarCompactWidgetReceiver

class MainActivity : ComponentActivity() {

    private var navSequence = 0L
    private val pendingNavTargetState = mutableStateOf<PendingNavTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as WordBarApplication).container
        val isShortcutLaunch = savedInstanceState == null && intent?.action in SHORTCUT_ACTIONS
        val initialTarget = if (isShortcutLaunch) {
            handleShortcutIntent(intent, container)
        } else {
            null
        }
        if (initialTarget?.route != null) {
            pendingNavTargetState.value = initialTarget
        }

        setContent {
            val settings by container.coordinator.settings.collectAsState()
            val isDark = resolveDarkTheme(settings.themeMode, isSystemInDarkTheme())
            var showPinDialog by remember { mutableStateOf(false) }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                )
                onDispose {}
            }

            LaunchedEffect(Unit) {
                container.coordinator.ensureInitialized()
            }

            WordBarTheme(themeMode = settings.themeMode) {
                MainNavHost(
                    container = container,
                    initialTab = initialTarget?.tab ?: MainTab.HOME,
                    pendingNavTarget = pendingNavTargetState.value,
                    onNavigationHandled = { pendingNavTargetState.value = null },
                    onPinWidgetClick = { showPinDialog = true },
                )

                if (showPinDialog) {
                    AlertDialog(
                        onDismissRequest = { showPinDialog = false },
                        title = { Text("添加桌面小组件") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        showPinDialog = false
                                        requestPinWidget(WordBarCompactWidgetReceiver::class.java)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("4×1 紧凑词条")
                                }
                                OutlinedButton(
                                    onClick = {
                                        showPinDialog = false
                                        requestPinWidget(WordBarCardWidgetReceiver::class.java)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("4×2 标准词卡")
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { showPinDialog = false }) { Text("取消") }
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val container = (application as WordBarApplication).container
        if (intent.action in SHORTCUT_ACTIONS) {
            pendingNavTargetState.value = handleShortcutIntent(intent, container)
        }
    }

    private fun requestPinWidget(receiverClass: Class<*>) {
        val manager = AppWidgetManager.getInstance(this)
        if (!manager.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "当前桌面不支持快捷添加，请长按桌面手动添加", Toast.LENGTH_LONG).show()
            return
        }
        val provider = ComponentName(this, receiverClass)
        val ok = manager.requestPinAppWidget(provider, null, null)
        if (!ok) {
            Toast.makeText(this, "请长按桌面空白处添加「桌面背单词」小组件", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleShortcutIntent(
        intent: Intent?,
        container: AppContainer,
    ): PendingNavTarget {
        val nextId = ++navSequence
        return when (intent?.action) {
            ACTION_RESUME_OVERLAY -> {
                if (PermissionHelper.inspect(this).overlayGranted) {
                    OverlayWordService.startSafely(this)
                }
                PendingNavTarget(id = nextId, tab = MainTab.HOME)
            }
            ACTION_SHORTCUT_TOGGLE_OVERLAY -> {
                if (container.coordinator.snapshot.value.isOverlayRunning) {
                    OverlayWordService.stop(this)
                } else if (PermissionHelper.inspect(this).overlayGranted) {
                    OverlayWordService.startSafely(this)
                }
                PendingNavTarget(id = nextId, tab = MainTab.HOME)
            }
            ACTION_SHORTCUT_FAVORITES -> PendingNavTarget(
                id = nextId,
                route = AppRoutes.wordbookDetail(WordbookIds.DEFAULT_VOCAB),
            )
            ACTION_SHORTCUT_STATS -> PendingNavTarget(id = nextId, tab = MainTab.STATS)
            ACTION_OPEN_SETTINGS -> PendingNavTarget(id = nextId, route = AppRoutes.SETTINGS)
            else -> PendingNavTarget(id = nextId, tab = MainTab.HOME)
        }
    }

    companion object {
        const val ACTION_RESUME_OVERLAY = "io.github.wordbar.ACTION_RESUME_OVERLAY"
        const val ACTION_OPEN_SETTINGS = "io.github.wordbar.ACTION_OPEN_SETTINGS"
        const val ACTION_SHORTCUT_TOGGLE_OVERLAY = "io.github.wordbar.SHORTCUT_TOGGLE_OVERLAY"
        const val ACTION_SHORTCUT_FAVORITES = "io.github.wordbar.SHORTCUT_FAVORITES"
        const val ACTION_SHORTCUT_STATS = "io.github.wordbar.SHORTCUT_STATS"

        private val SHORTCUT_ACTIONS = setOf(
            ACTION_RESUME_OVERLAY,
            ACTION_OPEN_SETTINGS,
            ACTION_SHORTCUT_TOGGLE_OVERLAY,
            ACTION_SHORTCUT_FAVORITES,
            ACTION_SHORTCUT_STATS,
        )
    }
}
