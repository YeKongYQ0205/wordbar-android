package io.github.wordbar.overlay

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.wordbar.R
import io.github.wordbar.WordBarApplication
import io.github.wordbar.engine.WordPlaybackCoordinator
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.overlay.ui.OverlayRoot
import io.github.wordbar.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class OverlayWordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var coordinator: WordPlaybackCoordinator
    private lateinit var windowController: OverlayWindowController

    private val overlayModeState = mutableStateOf(OverlayDisplayMode.BAR)
    private val dockSideState = mutableStateOf(DockSide.RIGHT)
    private val expandUpwardState = mutableStateOf(false)
    private val quickMenuState = mutableStateOf(false)
    private val screenInteractiveState = mutableStateOf(true)

    private var autoDockedByLandscape = false
    private var screenReceiver: ScreenStateReceiver? = null
    private var overlayVisible = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        coordinator = (application as WordBarApplication).container.coordinator
        windowController = OverlayWindowController(this) {
            collapseCard()
        }

        val pm = getSystemService(PowerManager::class.java)
        screenInteractiveState.value = pm?.isInteractive ?: true

        screenReceiver = ScreenStateReceiver { interactive ->
            screenInteractiveState.value = interactive
        }.also { receiver ->
            ContextCompat.registerReceiver(
                this,
                receiver,
                ScreenStateReceiver.createIntentFilter(),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_VISIBILITY -> {
                if (windowController.isAttached) {
                    overlayVisible = !overlayVisible
                    windowController.setVisible(overlayVisible)
                    updateNotification(coordinator.snapshot.value)
                }
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                coordinator.togglePaused()
                updateNotification(coordinator.snapshot.value)
                return START_NOT_STICKY
            }
            ACTION_NEXT_WORD -> {
                serviceScope.launch { coordinator.nextWord(countAsShown = true) }
                return START_NOT_STICKY
            }
            ACTION_SPEAK -> {
                coordinator.speakCurrent()
                return START_NOT_STICKY
            }
        }

        // Always enter foreground safely before checking overlay permission or stopping,
        // preventing ForegroundServiceDidNotStartInTimeException and catching Android 15+ FGS blocks.
        if (!startForegroundSafely(coordinator.snapshot.value)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!windowController.isAttached) {
            serviceScope.launch {
                coordinator.ensureInitialized()
                coordinator.setOverlayRunning(true)
                attachOverlayWindow()
                observeStateUpdates()
            }
        } else {
            overlayVisible = true
            windowController.setVisible(true)
            updateNotification(coordinator.snapshot.value)
        }

        // START_NOT_STICKY avoids unexempted background LMK restarts throwing ForegroundServiceStartNotAllowedException on Android 15+
        return START_NOT_STICKY
    }

    private fun attachOverlayWindow() {
        val cfg = coordinator.settings.value
        windowController.attach(
            initialXFraction = cfg.overlayXFraction,
            initialYPx = cfg.overlayYPx,
            widthFraction = cfg.barWidthFraction,
        ) {
            val snap by coordinator.snapshot.collectAsState()
            val settings by coordinator.settings.collectAsState()

            OverlayRoot(
                snapshot = snap,
                settings = settings,
                mode = overlayModeState.value,
                dockSide = dockSideState.value,
                expandUpward = expandUpwardState.value,
                showQuickMenu = quickMenuState.value,
                isScreenInteractive = screenInteractiveState.value,
                onTapBar = {
                    quickMenuState.value = false
                    if (settings.tapToSpeak && overlayModeState.value == OverlayDisplayMode.BAR) {
                        coordinator.speakCurrent()
                    }
                    if (overlayModeState.value == OverlayDisplayMode.EXPANDED) {
                        collapseCard()
                    } else {
                        expandCard()
                    }
                },
                onLongPressBar = {
                    if (overlayModeState.value == OverlayDisplayMode.BAR) {
                        quickMenuState.value = !quickMenuState.value
                    }
                },
                onDismissQuickMenu = { quickMenuState.value = false },
                onSwitchDisplayMode = {
                    serviceScope.launch {
                        coordinator.updateSettings { cur ->
                            cur.copy(
                                displayMode = if (cur.displayMode == DisplayMode.SCROLL) {
                                    DisplayMode.FLASH
                                } else {
                                    DisplayMode.SCROLL
                                },
                            )
                        }
                    }
                },
                onSwipeNext = { serviceScope.launch { coordinator.nextWord(countAsShown = true) } },
                onSwipePrev = { serviceScope.launch { coordinator.prevWord() } },
                onDragStart = { windowController.currentPosition() },
                onReadRawTouch = { windowController.currentRawTouch() },
                onDragTo = { tx, ty -> windowController.dragTo(tx, ty) },
                onDragEnd = {
                    val (xFrac, yPx, docked) = windowController.finishDrag()
                    if (docked != null) {
                        autoDockedByLandscape = false
                        dockSideState.value = docked
                        overlayModeState.value = OverlayDisplayMode.EDGE_DOCKED
                    }
                    serviceScope.launch {
                        coordinator.updateSettings { cur ->
                            cur.copy(overlayXFraction = xFrac, overlayYPx = yPx)
                        }
                    }
                },
                onTapRestoreFromDock = {
                    autoDockedByLandscape = false
                    windowController.setMode(OverlayDisplayMode.BAR)
                    overlayModeState.value = OverlayDisplayMode.BAR
                    expandUpwardState.value = false
                },
                onPrev = { serviceScope.launch { coordinator.prevWord() } },
                onTogglePause = { coordinator.togglePaused() },
                onNext = { serviceScope.launch { coordinator.nextWord(countAsShown = true) } },
                onSpeak = { accent -> coordinator.speakCurrent(accentOverride = accent) },
                onMarkKnown = {
                    val w = snap.currentWord?.wordLower ?: return@OverlayRoot
                    serviceScope.launch { coordinator.markMasteryAndNext(w, MasteryStatus.KNOWN) }
                },
                onMarkUnknown = {
                    val w = snap.currentWord?.wordLower ?: return@OverlayRoot
                    serviceScope.launch { coordinator.markMasteryAndNext(w, MasteryStatus.UNKNOWN) }
                },
                onToggleFavorite = {
                    val w = snap.currentWord?.wordLower ?: return@OverlayRoot
                    serviceScope.launch { coordinator.toggleFavorite(w) }
                },
                onOpenSettings = { openMainApp() },
                onDockToEdge = {
                    autoDockedByLandscape = false
                    windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
                    overlayModeState.value = OverlayDisplayMode.EDGE_DOCKED
                },
                onToastConsumed = { coordinator.clearToast() },
            )
        }

        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && cfg.autoDockLandscape) {
            autoDockedByLandscape = true
            windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
            overlayModeState.value = OverlayDisplayMode.EDGE_DOCKED
        }
    }

    private fun observeStateUpdates() {
        serviceScope.launch {
            coordinator.snapshot.collectLatest { snap ->
                updateNotification(snap)
            }
        }
        serviceScope.launch {
            coordinator.settings.collectLatest { cfg ->
                windowController.updateWidthFraction(cfg.barWidthFraction)
            }
        }
    }

    private fun expandCard() {
        quickMenuState.value = false
        windowController.setMode(OverlayDisplayMode.EXPANDED)
        expandUpwardState.value = windowController.expandUpward
        overlayModeState.value = OverlayDisplayMode.EXPANDED
    }

    private fun collapseCard() {
        windowController.setMode(OverlayDisplayMode.BAR)
        expandUpwardState.value = false
        overlayModeState.value = OverlayDisplayMode.BAR
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!windowController.isAttached) return
        val cfg = coordinator.settings.value
        val isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape && cfg.autoDockLandscape && overlayModeState.value != OverlayDisplayMode.EDGE_DOCKED) {
            autoDockedByLandscape = true
            windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
            overlayModeState.value = OverlayDisplayMode.EDGE_DOCKED
        } else if (!isLandscape && autoDockedByLandscape && overlayModeState.value == OverlayDisplayMode.EDGE_DOCKED) {
            autoDockedByLandscape = false
            windowController.setMode(OverlayDisplayMode.BAR)
            overlayModeState.value = OverlayDisplayMode.BAR
        } else {
            windowController.reclampForDisplayChange()
        }
    }

    override fun onDestroy() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        windowController.detach()
        coordinator.setOverlayRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun openMainApp() {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } ?: return
        runCatching { startActivity(launch) }
    }

    private fun startForegroundSafely(snapshot: PlaybackSnapshot): Boolean {
        val notification = buildNotification(snapshot)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            postResumeReminderNotification(this)
            false
        }
    }

    private fun updateNotification(snapshot: PlaybackSnapshot) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: PlaybackSnapshot): Notification {
        val word = snapshot.currentWord
        val title = if (word != null) {
            "${word.word}  ${word.summaryTrans().take(28)}"
        } else {
            getString(R.string.app_name)
        }
        val contentText = "${snapshot.dictName} · 今日 ${snapshot.todayShown}/${snapshot.dailyGoal}"

        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 10, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        val toggleVisPi = serviceActionPendingIntent(ACTION_TOGGLE_VISIBILITY, 11)
        val pausePi = serviceActionPendingIntent(ACTION_TOGGLE_PAUSE, 12)
        val nextPi = serviceActionPendingIntent(ACTION_NEXT_WORD, 13)

        return NotificationCompat.Builder(this, WordBarApplication.CHANNEL_OVERLAY)
            .setSmallIcon(R.drawable.ic_stat_wordbar)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, if (overlayVisible) "隐藏" else "显示", toggleVisPi)
            .addAction(0, if (snapshot.isPaused) "继续" else "暂停", pausePi)
            .addAction(0, "下一个", nextPi)
            .build()
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, OverlayWordService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val NOTIFICATION_ID = 1001
        const val REMINDER_NOTIFICATION_ID = 1002

        const val ACTION_START = "io.github.wordbar.ACTION_START"
        const val ACTION_STOP = "io.github.wordbar.ACTION_STOP"
        const val ACTION_TOGGLE_VISIBILITY = "io.github.wordbar.ACTION_TOGGLE_VISIBILITY"
        const val ACTION_TOGGLE_PAUSE = "io.github.wordbar.ACTION_TOGGLE_PAUSE"
        const val ACTION_NEXT_WORD = "io.github.wordbar.ACTION_NEXT_WORD"
        const val ACTION_SPEAK = "io.github.wordbar.ACTION_SPEAK"

        /**
         * Safely starts the overlay foreground service.
         * On Android 12+/15+, catches ForegroundServiceStartNotAllowedException and posts a tap-to-resume notification.
         */
        fun startSafely(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, OverlayWordService::class.java).setAction(ACTION_START)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                    postResumeReminderNotification(context)
                }
                false
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayWordService::class.java).setAction(ACTION_STOP)
            context.stopService(intent)
        }

        /**
         * Routes through MainActivity (ACTION_RESUME_OVERLAY) so tapping the notification is always
         * foreground-exempt and safely verifies overlay permission before calling startForegroundService.
         */
        fun postResumeReminderNotification(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val resumeIntent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_RESUME_OVERLAY
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pi = PendingIntent.getActivity(
                context,
                20,
                resumeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, WordBarApplication.CHANNEL_REMINDER)
                .setSmallIcon(R.drawable.ic_stat_wordbar)
                .setContentTitle("恢复桌面背单词悬浮条")
                .setContentText("轻点此处立即启动背单词悬浮条")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(REMINDER_NOTIFICATION_ID, notif)
        }
    }
}
