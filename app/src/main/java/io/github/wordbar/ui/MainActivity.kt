package io.github.wordbar.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.ui.navigation.MainNavHost
import io.github.wordbar.ui.navigation.MainTab
import io.github.wordbar.ui.theme.WordBarTheme
import io.github.wordbar.widget.WordBarCardWidgetReceiver
import io.github.wordbar.widget.WordBarCompactWidgetReceiver
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val pendingRouteState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as WordBarApplication).container
        val startRoute = handleShortcutIntent(intent, container)

        setContent {
            val settings by container.coordinator.settings.collectAsState()
            var showPinDialog by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                container.coordinator.ensureInitialized()
            }

            WordBarTheme(themePreset = settings.themePreset) {
                MainNavHost(
                    container = container,
                    startRoute = startRoute,
                    pendingNavigationRoute = pendingRouteState.value,
                    onNavigationHandled = { pendingRouteState.value = null },
                    onPinWidgetClick = { showPinDialog = true },
                )

                if (showPinDialog) {
                    AlertDialog(
                        onDismissRequest = { showPinDialog = false },
                        title = { Text("添加主屏桌面小组件") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("选择小组件尺寸，添加后与悬浮条实时同步词条和学习进度：")
                                OutlinedButton(
                                    onClick = {
                                        showPinDialog = false
                                        requestPinWidget(WordBarCompactWidgetReceiver::class.java)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("4×1 紧凑词条（致敬桌面悬浮条）")
                                }
                                OutlinedButton(
                                    onClick = {
                                        showPinDialog = false
                                        requestPinWidget(WordBarCardWidgetReceiver::class.java)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("4×2 标准卡片（含音标、释义与例句）")
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { showPinDialog = false }) { Text("关闭") }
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
        val targetRoute = handleShortcutIntent(intent, container)
        if (intent.action in setOf(
                ACTION_SHORTCUT_TOGGLE_OVERLAY,
                ACTION_SHORTCUT_FAVORITES,
                ACTION_SHORTCUT_STATS,
                ACTION_RESUME_OVERLAY,
                ACTION_OPEN_SETTINGS,
            )
        ) {
            pendingRouteState.value = targetRoute
        }
    }

    private fun requestPinWidget(receiverClass: Class<*>) {
        val manager = AppWidgetManager.getInstance(this)
        if (!manager.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "当前桌面不支持快捷添加，请长按手机桌面手动添加「桌面背单词」小组件", Toast.LENGTH_LONG).show()
            return
        }
        val provider = ComponentName(this, receiverClass)
        val ok = manager.requestPinAppWidget(provider, null, null)
        if (!ok) {
            Toast.makeText(this, "请长按手机桌面空白处 → 小组件 → 添加「桌面背单词」", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleShortcutIntent(
        intent: Intent?,
        container: AppContainer,
    ): String {
        return when (intent?.action) {
            ACTION_RESUME_OVERLAY -> {
                if (PermissionHelper.inspect(this).overlayGranted) {
                    OverlayWordService.startSafely(this)
                }
                MainTab.HOME.route
            }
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
            ACTION_OPEN_SETTINGS -> MainTab.SETTINGS.route
            else -> MainTab.HOME.route
        }
    }

    companion object {
        const val ACTION_RESUME_OVERLAY = "io.github.wordbar.ACTION_RESUME_OVERLAY"
        const val ACTION_OPEN_SETTINGS = "io.github.wordbar.ACTION_OPEN_SETTINGS"
        const val ACTION_SHORTCUT_TOGGLE_OVERLAY = "io.github.wordbar.SHORTCUT_TOGGLE_OVERLAY"
        const val ACTION_SHORTCUT_FAVORITES = "io.github.wordbar.SHORTCUT_FAVORITES"
        const val ACTION_SHORTCUT_STATS = "io.github.wordbar.SHORTCUT_STATS"
    }
}
