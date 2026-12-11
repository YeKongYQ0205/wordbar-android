package io.github.wordbar.overlay

import android.app.ForegroundServiceStartNotAllowedException
import android.app.KeyguardManager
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
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.overlay.ui.OverlayRoot
import io.github.wordbar.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class OverlayWordService : Service() {

    private data class NotificationRenderKey(
        val wordId: Long?,
        val dictName: String,
        val todayLearned: Int,
        val todayReviewed: Int,
        val isPaused: Boolean,
        val overlayVisible: Boolean,
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var coordinator: WordPlaybackCoordinator
    private lateinit var windowController: OverlayWindowController

    private val overlayModeFlow = MutableStateFlow(OverlayDisplayMode.BAR)
    private val dockSideState = mutableStateOf(DockSide.RIGHT)
    private val expandUpwardState = mutableStateOf(false)
    private val screenInteractiveFlow = MutableStateFlow(true)
    private val keyguardLockedFlow = MutableStateFlow(false)
    private val overlayVisibleFlow = MutableStateFlow(true)

    private val studyTimerAccumulator = StudyTimerAccumulator()
    private var stateObserversJob: Job? = null
    private var autoDockedByLandscape = false
    private var screenReceiver: ScreenStateReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        coordinator = (application as WordBarApplication).container.coordinator
        windowController = OverlayWindowController(this) {
            collapseToBar()
        }

        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        screenInteractiveFlow.value = pm?.isInteractive ?: true
        keyguardLockedFlow.value = km?.isKeyguardLocked ?: false

        screenReceiver = ScreenStateReceiver { interactive, locked ->
            screenInteractiveFlow.value = interactive
            keyguardLockedFlow.value = locked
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
                    val nextVisible = !overlayVisibleFlow.value
                    overlayVisibleFlow.value = nextVisible
                    windowController.setVisible(nextVisible)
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
                serviceScope.launch {
                    coordinator.nextWord(recordStudyProgress = true, allowAutoSpeak = overlayVisibleFlow.value, syncWidgetImmediately = true)
                }
                return START_NOT_STICKY
            }
            ACTION_SPEAK -> {
                coordinator.speakCurrent()
                return START_NOT_STICKY
            }
        }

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
            overlayVisibleFlow.value = true
            windowController.setVisible(true)
            updateNotification(coordinator.snapshot.value)
        }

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
            val overlayMode by overlayModeFlow.collectAsState()
            val overlayVisible by overlayVisibleFlow.collectAsState()
            val screenInteractive by screenInteractiveFlow.collectAsState()
            val keyguardLocked by keyguardLockedFlow.collectAsState()
            val isRenderingActive = overlayVisible &&
                screenInteractive &&
                !keyguardLocked

            OverlayRoot(
                snapshot = snap,
                settings = settings,
                mode = overlayMode,
                dockSide = dockSideState.value,
                expandUpward = expandUpwardState.value,
                isScreenInteractive = isRenderingActive,
                onTapBar = {
                    if (overlayModeFlow.value == OverlayDisplayMode.QUICK_MENU) {
                        collapseToBar()
                        return@OverlayRoot
                    }
                    if (settings.tapToSpeak && overlayModeFlow.value == OverlayDisplayMode.BAR) {
                        coordinator.speakCurrent()
                    }
                    if (overlayModeFlow.value == OverlayDisplayMode.EXPANDED) {
                        collapseToBar()
                    } else {
                        expandCard()
                    }
                },
                onLongPressBar = {
                    if (overlayModeFlow.value == OverlayDisplayMode.BAR) {
                        openQuickMenu()
                    } else if (overlayModeFlow.value == OverlayDisplayMode.QUICK_MENU) {
                        collapseToBar()
                    }
                },
                onDismissQuickMenu = { collapseToBar() },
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
                onToggleHideTrans = {
                    serviceScope.launch {
                        coordinator.updateSettings { cur -> cur.copy(hideTrans = !cur.hideTrans) }
                    }
                },
                onToggleLockPosition = {
                    serviceScope.launch {
                        coordinator.updateSettings { cur -> cur.copy(lockPosition = !cur.lockPosition) }
                    }
                },
                onAutoAdvanceNext = {
                    serviceScope.launch {
                        coordinator.nextWord(
                            recordStudyProgress = true,
                            allowAutoSpeak = isRenderingActive,
                            syncWidgetImmediately = false,
                        )
                    }
                },
                onSwipeNext = {
                    serviceScope.launch {
                        coordinator.nextWord(recordStudyProgress = true, allowAutoSpeak = true, syncWidgetImmediately = true)
                    }
                },
                onSwipePrev = { serviceScope.launch { coordinator.prevWord() } },
                onDragStart = { windowController.currentPosition() },
                onReadRawTouch = { windowController.currentRawTouch() },
                onDragTo = { tx, ty -> windowController.dragTo(tx, ty) },
                onDragEnd = {
                    val (xFrac, yPx, docked) = windowController.finishDrag()
                    if (docked != null) {
                        autoDockedByLandscape = false
                        dockSideState.value = docked
                        overlayModeFlow.value = OverlayDisplayMode.EDGE_DOCKED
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
                    overlayModeFlow.value = OverlayDisplayMode.BAR
                    expandUpwardState.value = false
                },
                onPrev = { serviceScope.launch { coordinator.prevWord() } },
                onTogglePause = { coordinator.togglePaused() },
                onNext = {
                    serviceScope.launch {
                        coordinator.nextWord(recordStudyProgress = true, allowAutoSpeak = true, syncWidgetImmediately = true)
                    }
                },
                onSpeak = { accent -> coordinator.speakCurrent(accentOverride = accent) },
                onSpeakText = { text -> coordinator.speakText(text) },
                onToggleFavorite = {
                    val w = snap.currentWord?.wordLower ?: return@OverlayRoot
                    serviceScope.launch { coordinator.toggleFavorite(w) }
                },
                onOpenSettings = { openSettingsScreen() },
                onDockToEdge = {
                    autoDockedByLandscape = false
                    windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
                    overlayModeFlow.value = OverlayDisplayMode.EDGE_DOCKED
                    expandUpwardState.value = false
                },
                onToastConsumed = { coordinator.clearToast() },
            )
        }

        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && cfg.autoDockLandscape) {
            autoDockedByLandscape = true
            windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
            overlayModeFlow.value = OverlayDisplayMode.EDGE_DOCKED
        }
    }

    private fun observeStateUpdates() {
        val appContainer = (application as WordBarApplication).container
        stateObserversJob?.cancel()
        stateObserversJob = serviceScope.launch {
            launch {
                combine(coordinator.snapshot, overlayVisibleFlow) { snap, visible ->
                    NotificationRenderKey(
                        wordId = snap.currentWord?.id,
                        dictName = snap.dictName,
                        todayLearned = snap.todayLearned,
                        todayReviewed = snap.todayReviewed,
                        isPaused = snap.isPaused,
                        overlayVisible = visible,
                    )
                }
                    .distinctUntilChanged()
                    .collectLatest {
                        updateNotification(coordinator.snapshot.value)
                    }
            }
            launch {
                coordinator.settings
                    .map { it.barWidthFraction }
                    .distinctUntilChanged()
                    .collectLatest { frac ->
                        windowController.updateWidthFraction(frac)
                    }
            }
            launch {
                val activeStudyFlow = combine(
                    overlayVisibleFlow,
                    screenInteractiveFlow,
                    keyguardLockedFlow,
                    coordinator.snapshot.map { it.isPaused }.distinctUntilChanged(),
                    overlayModeFlow,
                ) { visible, interactive, locked, paused, mode ->
                    visible && interactive && !locked && !paused && mode != OverlayDisplayMode.EDGE_DOCKED
                }
                studyTimerAccumulator.observeAndTrack(
                    activeFlow = activeStudyFlow,
                    flushScope = appContainer.appScope,
                    onFlush = { deltaSeconds ->
                        runCatching { coordinator.addStudySeconds(deltaSeconds) }
                    },
                )
            }
        }
    }

    private fun openQuickMenu() {
        windowController.setMode(OverlayDisplayMode.QUICK_MENU)
        expandUpwardState.value = windowController.expandUpward
        overlayModeFlow.value = OverlayDisplayMode.QUICK_MENU
    }

    private fun expandCard() {
        windowController.setMode(OverlayDisplayMode.EXPANDED)
        expandUpwardState.value = windowController.expandUpward
        overlayModeFlow.value = OverlayDisplayMode.EXPANDED
    }

    private fun collapseToBar() {
        if (overlayModeFlow.value == OverlayDisplayMode.BAR) return
        windowController.setMode(OverlayDisplayMode.BAR)
        expandUpwardState.value = false
        overlayModeFlow.value = OverlayDisplayMode.BAR
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!windowController.isAttached) return
        val cfg = coordinator.settings.value
        val isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape && cfg.autoDockLandscape && overlayModeFlow.value != OverlayDisplayMode.EDGE_DOCKED) {
            autoDockedByLandscape = true
            windowController.setMode(OverlayDisplayMode.EDGE_DOCKED, dockSideState.value)
            overlayModeFlow.value = OverlayDisplayMode.EDGE_DOCKED
            expandUpwardState.value = false
        } else if (!isLandscape && autoDockedByLandscape && overlayModeFlow.value == OverlayDisplayMode.EDGE_DOCKED) {
            autoDockedByLandscape = false
            windowController.setMode(OverlayDisplayMode.BAR)
            overlayModeFlow.value = OverlayDisplayMode.BAR
            expandUpwardState.value = false
        } else {
            windowController.reclampForDisplayChange()
        }
    }

    override fun onDestroy() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        val appContainer = (application as WordBarApplication).container
        val remainingStudySeconds = studyTimerAccumulator.drain()
        if (remainingStudySeconds > 0) {
            appContainer.appScope.launch {
                runCatching { coordinator.addStudySeconds(remainingStudySeconds) }
            }
        }
        windowController.detach()
        coordinator.setOverlayRunning(false)
        appContainer.widgetSyncBridge.requestSync(urgent = true)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun openSettingsScreen() {
        collapseToBar()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_SETTINGS
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(intent) }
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
        val contentText = "${snapshot.dictName} · 今日学习 ${snapshot.todayLearned} · 回顾 ${snapshot.todayReviewed}"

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
            .addAction(0, if (overlayVisibleFlow.value) "隐藏" else "显示", toggleVisPi)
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
