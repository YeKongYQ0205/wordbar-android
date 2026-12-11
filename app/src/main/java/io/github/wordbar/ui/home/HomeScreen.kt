package io.github.wordbar.ui.home

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.overlay.ui.FloatingBarContent
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.system.RomGuideProvider
import io.github.wordbar.ui.theme.ThemePalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onNavigateToDicts: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onPinWidgetClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val snapshot by container.coordinator.snapshot.collectAsState()
    val settings by container.coordinator.settings.collectAsState()
    val stats by remember { container.wordRepository.observeStatsSummary(7) }
        .collectAsState(initial = null)

    var permStatus by remember { mutableStateOf(PermissionHelper.inspect(context)) }
    var pendingAutoStartAfterOverlayGrant by remember { mutableStateOf(false) }
    var notifPromptedOnce by remember { mutableStateOf(false) }
    var romGuideExpanded by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifPromptedOnce = true
        permStatus = PermissionHelper.inspect(context)
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val activity = context as? Activity
            val canAskAgain = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            if (!canAskAgain) {
                runCatching { context.startActivity(PermissionHelper.notificationSettingsIntent(context)) }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = PermissionHelper.inspect(context)
                permStatus = updated
                if (pendingAutoStartAfterOverlayGrant && updated.overlayGranted) {
                    pendingAutoStartAfterOverlayGrant = false
                    OverlayWordService.startSafely(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val palette = remember(settings.themePreset) { ThemePalette.resolve(settings.themePreset, context) }
    val romGuide = remember { RomGuideProvider.currentGuide() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "桌面背单词",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "利用屏幕余光，不知不觉记住单词",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onNavigateToDicts)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = snapshot.dictName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Hero floating bar switch + live preview
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (snapshot.isOverlayRunning) "悬浮条运行中" else "悬浮条已关闭",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (snapshot.isOverlayRunning) {
                                "单击词条展卡 · 左右滑切词 · 拖边缩成耳标"
                            } else {
                                "开启后常驻屏幕顶部，息屏自动休眠省电"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            if (snapshot.isOverlayRunning) {
                                OverlayWordService.stop(context)
                            } else if (!permStatus.overlayGranted) {
                                pendingAutoStartAfterOverlayGrant = true
                                context.startActivity(PermissionHelper.overlaySettingsIntent(context))
                            } else {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permStatus.notificationGranted) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                OverlayWordService.startSafely(context)
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (snapshot.isOverlayRunning) {
                                Color(0xFFE5484D)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = if (snapshot.isOverlayRunning) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            },
                        ),
                    ) {
                        Icon(
                            imageVector = if (snapshot.isOverlayRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (snapshot.isOverlayRunning) "关闭" else "开启悬浮条")
                    }
                }

                // Live interactive preview bar: autoAdvance = false so preview never fights with active overlay
                Text(
                    text = if (snapshot.isOverlayRunning) {
                        "实时预览（悬浮条运行中，手动点击/滑动可同步控制）"
                    } else {
                        "实时预览（可直接点按朗读、滑动切词或标记）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FloatingBarContent(
                    snapshot = snapshot,
                    settings = settings,
                    isExpanded = false,
                    isScreenInteractive = !snapshot.isOverlayRunning,
                    autoAdvance = false,
                    onTapBar = { container.coordinator.speakCurrent() },
                    onLongPressBar = {},
                    onSwipeNext = {
                        scope.launch {
                            container.coordinator.nextWord(recordStudyProgress = false, allowAutoSpeak = true, syncWidgetImmediately = true)
                        }
                    },
                    onSwipePrev = { scope.launch { container.coordinator.prevWord() } },
                    onDragStart = { Pair(0, 0) },
                    onDragTo = { _, _ -> },
                    onDragEnd = {},
                    onPrev = { scope.launch { container.coordinator.prevWord() } },
                    onTogglePause = { container.coordinator.togglePaused() },
                    onNext = {
                        scope.launch {
                            container.coordinator.nextWord(recordStudyProgress = false, allowAutoSpeak = true, syncWidgetImmediately = true)
                        }
                    },
                    onSpeak = { container.coordinator.speakCurrent() },
                    onMarkKnown = {
                        snapshot.currentWord?.let { w ->
                            scope.launch { container.coordinator.markMasteryAndNext(w.wordLower, MasteryStatus.KNOWN) }
                        }
                    },
                    onMarkUnknown = {
                        snapshot.currentWord?.let { w ->
                            scope.launch { container.coordinator.markMasteryAndNext(w.wordLower, MasteryStatus.UNKNOWN) }
                        }
                    },
                    onUndoMark = { scope.launch { container.coordinator.undoLastMark() } },
                    onToggleFavorite = {
                        snapshot.currentWord?.let { w ->
                            scope.launch { container.coordinator.toggleFavorite(w.wordLower) }
                        }
                    },
                    onOpenSettings = onNavigateToSettings,
                    onDockToEdge = {},
                    onToastConsumed = { container.coordinator.clearToast() },
                )

                // Quick mode & self-test switcher (FlowRow avoids narrow-screen vertical chip squishing)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = settings.displayMode == DisplayMode.SCROLL,
                        onClick = {
                            scope.launch {
                                container.coordinator.updateSettings { it.copy(displayMode = DisplayMode.SCROLL) }
                            }
                        },
                        label = { Text("跑马灯滚动") },
                    )
                    FilterChip(
                        selected = settings.displayMode == DisplayMode.FLASH,
                        onClick = {
                            scope.launch {
                                container.coordinator.updateSettings { it.copy(displayMode = DisplayMode.FLASH) }
                            }
                        },
                        label = { Text("定时静止 (${settings.staySec}s)") },
                    )
                    FilterChip(
                        selected = settings.hideTrans,
                        onClick = {
                            scope.launch {
                                container.coordinator.updateSettings { it.copy(hideTrans = !it.hideTrans) }
                            }
                        },
                        label = { Text("自测遮义") },
                    )
                }
            }
        }

        // Today goal ring + Widget pin CTA
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val goal = settings.dailyGoal.coerceAtLeast(1)
                val todayShown = stats?.todayShown ?: snapshot.todayShown
                val fraction = (todayShown.toFloat() / goal.toFloat()).coerceIn(0f, 1f)
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                val ringColor = MaterialTheme.colorScheme.primary

                Box(modifier = Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(trackColor, startAngle = 0f, sweepAngle = 360f, useCenter = false, style = stroke)
                        drawArc(
                            brush = Brush.sweepGradient(listOf(palette.start, palette.end, ringColor)),
                            startAngle = -90f,
                            sweepAngle = 360f * fraction,
                            useCenter = false,
                            style = stroke,
                        )
                    }
                    Text(
                        text = "${(fraction * 100).toInt()}%",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "今日已展示 $todayShown / $goal 次",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val dueCount = stats?.dueCount ?: 0
                    val subLine = if (dueCount > 0) {
                        "连续打卡 ${stats?.streakDays ?: 0} 天 · 已认识 ${stats?.knownCount ?: 0} · 待复习 $dueCount 词"
                    } else {
                        "连续打卡 ${stats?.streakDays ?: 0} 天 · 已认识 ${stats?.knownCount ?: 0} 词"
                    }
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (onPinWidgetClick != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onPinWidgetClick,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Widgets, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("添加主屏桌面小组件", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Permission Health Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "权限与保活检查",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                PermissionRow(
                    icon = Icons.Rounded.Layers,
                    title = "悬浮窗权限（必需）",
                    subtitle = if (permStatus.overlayGranted) "已授权，可在其他应用上方展示词条" else "点击前往开启「显示在其他应用上层」",
                    granted = permStatus.overlayGranted,
                    onClick = { context.startActivity(PermissionHelper.overlaySettingsIntent(context)) },
                )

                PermissionRow(
                    icon = Icons.Rounded.Notifications,
                    title = "通知栏权限（推荐）",
                    subtitle = if (permStatus.notificationGranted) "已开启，支持下拉快捷切词与暂停" else "用于常驻服务保活及通知栏控制",
                    granted = permStatus.notificationGranted,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permStatus.notificationGranted) {
                            val activity = context as? Activity
                            val permanentlyDenied = notifPromptedOnce && activity != null &&
                                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
                            if (permanentlyDenied) {
                                context.startActivity(PermissionHelper.notificationSettingsIntent(context))
                            } else {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        } else {
                            context.startActivity(PermissionHelper.notificationSettingsIntent(context))
                        }
                    },
                )

                PermissionRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "忽略电池优化（防杀后台）",
                    subtitle = if (permStatus.batteryOptimizationIgnored) "已加入白名单" else "减少国产 ROM 切后台时误杀悬浮条",
                    granted = permStatus.batteryOptimizationIgnored,
                    onClick = { context.startActivity(PermissionHelper.batteryOptimizationSettingsIntent()) },
                )

                // OEM ROM guide expandable footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .clickable { romGuideExpanded = !romGuideExpanded }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${romGuide.brandLabel} 保活指引",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(
                        imageVector = if (romGuideExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(visible = romGuideExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        romGuide.steps.forEachIndexed { idx, step ->
                            Text(
                                text = "${idx + 1}. $step",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 18.sp,
                            )
                        }
                        OutlinedButton(
                            onClick = { context.startActivity(PermissionHelper.appDetailsIntent(context)) },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("打开系统应用详情页", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    if (granted) Color(0x1F0FA968) else Color(0x1FF2711C),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) Color(0xFF0FA968) else Color(0xFFF2711C),
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (granted) Color(0xFF0FA968) else Color(0xFFF2711C),
            modifier = Modifier.size(18.dp),
        )
        if (!granted) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
