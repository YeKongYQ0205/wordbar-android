package io.github.wordbar.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wordbar.BuildConfig
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.data.FullBackupData
import io.github.wordbar.data.RestoreMode
import io.github.wordbar.di.AppContainer
import io.github.wordbar.engine.TtsAvailability
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.ThemeMode
import io.github.wordbar.model.ThemePreset
import io.github.wordbar.overlay.ui.FloatingBarContent
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.system.RomGuideProvider
import io.github.wordbar.ui.components.bounceClickable
import io.github.wordbar.ui.theme.ThemePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private val GrantedGreen = Color(0xFF22A06B)

/**
 * Minimalist user profile and settings sub-page pushed from the Home top-left avatar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onPinWidgetClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settings by container.coordinator.settings.collectAsState()
    val snapshot by container.coordinator.snapshot.collectAsState()
    val ttsState by container.speechEngine.availability.collectAsState()
    val romGuide = remember { RomGuideProvider.currentGuide() }

    var permStatus by remember { mutableStateOf(PermissionHelper.inspect(context)) }
    var guideExpanded by remember { mutableStateOf(false) }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<FullBackupData?>(null) }
    var restoreExtras by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        container.speechEngine.warmUp()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                container.speechEngine.recheckAvailability()
                permStatus = PermissionHelper.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun update(transform: (DisplaySettings) -> DisplaySettings) {
        scope.launch { container.coordinator.updateSettings(transform) }
    }

    fun launchSystemIntent(intent: Intent) {
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, "无法打开系统设置", Toast.LENGTH_SHORT).show() }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    val progress = container.wordRepository.getAllProgress()
                    val daily = container.wordRepository.getAllDailyStats()
                    val customBooks = container.wordRepository.getAllCustomBookBundles()
                    val (wbBooks, wbEntries) = container.wordRepository.getAllWordbookExportData()
                    val curSettings = container.settingsRepository.getCurrent()
                    val payload = DictImporterExporter.exportFullBackupJson(
                        progress = progress,
                        dailyStats = daily,
                        settings = curSettings,
                        customBooks = customBooks,
                        wordbooks = DictImporterExporter.buildWordbookBackupItems(wbBooks, wbEntries),
                    )
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: error("无法写入目标文件")
                    out.bufferedWriter().use { it.write(payload) }
                }
            }
            if (result.isSuccess) {
                Toast.makeText(context, "完整备份已导出", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "导出失败：${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: error("无法读取备份文件")
                    DictImporterExporter.parseFullBackupJson(raw)
                }
            }
            result.onSuccess { parsed ->
                restoreExtras = true
                pendingRestore = parsed
            }.onFailure { err ->
                Toast.makeText(context, "解析备份失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun applyRestore(data: FullBackupData, mode: RestoreMode, includeExtras: Boolean) {
        scope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                runCatching {
                    container.wordRepository.restoreLearningData(data, mode)
                    if (includeExtras) {
                        for (book in data.customBooks) {
                            container.wordRepository.saveCustomBook(book.dictKey, book.name, book.words)
                        }
                        data.settings?.let { restoredCfg ->
                            container.settingsRepository.update { restoredCfg }
                        }
                    }
                    container.coordinator.refreshAfterExternalDataChange()
                }
            }
            result.onSuccess {
                val label = if (mode == RestoreMode.MERGE_LATEST) "智能合并" else "覆盖恢复"
                Toast.makeText(context, "${label}完成", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "恢复失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val avatarInitial = remember(settings.userNickname) {
        val trimmed = settings.userNickname.trim()
        if (trimmed.isNotEmpty() && trimmed != "背单词") {
            val cp = trimmed.codePointAt(0)
            String(Character.toChars(cp)).uppercase()
        } else {
            null
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Minimalist top bar with back button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .height(48.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(40.dp)
                        .clip(CircleShape)
                        .bounceClickable(pressedScale = 0.90f, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Centered minimalist avatar & editable local nickname
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .bounceClickable(pressedScale = 0.94f) { showNicknameDialog = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (avatarInitial != null) {
                            Text(
                                text = avatarInitial,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "用户头像",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .bounceClickable(pressedScale = 0.96f) { showNicknameDialog = true }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = settings.userNickname,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "编辑昵称",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                // Card 1: 外观主题
                SettingsGroupCard(title = "外观主题") {
                    SegmentedRow(
                        options = listOf(
                            ThemeMode.SYSTEM to "跟随系统",
                            ThemeMode.LIGHT to "浅色",
                            ThemeMode.DARK to "深色",
                        ),
                        selected = settings.themeMode,
                        onSelect = { mode -> update { it.copy(themeMode = mode) } },
                    )

                    SettingsDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        ThemePreset.entries.forEach { preset ->
                            val pal = ThemePalette.resolve(preset, context)
                            val selected = settings.themePreset == preset
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .bounceClickable(pressedScale = 0.92f) {
                                        update { it.copy(themePreset = preset) }
                                    }
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(pal.start, pal.end)))
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    2.5.dp,
                                                    MaterialTheme.colorScheme.onSurface,
                                                    CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        ),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = pal.label,
                                    fontSize = 10.sp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }

                    FloatingBarContent(
                        snapshot = snapshot.copy(toastMessage = null),
                        settings = settings,
                        isExpanded = false,
                        isScreenInteractive = false,
                        autoAdvance = false,
                        onTapBar = { container.coordinator.speakCurrent() },
                        onLongPressBar = {},
                        onSwipeNext = {},
                        onSwipePrev = {},
                        onDragStart = { Pair(0, 0) },
                        onDragTo = { _, _ -> },
                        onDragEnd = {},
                        onPrev = {},
                        onTogglePause = {},
                        onNext = {},
                        onSpeak = { container.coordinator.speakCurrent() },
                        onToggleFavorite = {},
                        onOpenSettings = {},
                        onDockToEdge = {},
                        onToastConsumed = {},
                    )
                }

                // Card 2: 悬浮条与发音
                SettingsGroupCard(title = "悬浮条与发音") {
                    SegmentedRow(
                        options = listOf(
                            DisplayMode.SCROLL to "跑马灯滚动",
                            DisplayMode.FLASH to "定时静止",
                        ),
                        selected = settings.displayMode,
                        onSelect = { mode -> update { it.copy(displayMode = mode) } },
                    )

                    if (settings.displayMode == DisplayMode.SCROLL) {
                        SliderRow(
                            label = "滚动速度",
                            value = settings.scrollSpeedDp.toFloat(),
                            range = 20f..140f,
                            formatValue = { "${it.roundToInt()} dp/s" },
                            onChange = { v -> update { it.copy(scrollSpeedDp = v.roundToInt()) } },
                        )
                    } else {
                        SliderRow(
                            label = "停留秒数",
                            value = settings.staySec.toFloat(),
                            range = 2f..60f,
                            formatValue = { "${it.roundToInt()} 秒" },
                            onChange = { v -> update { it.copy(staySec = v.roundToInt()) } },
                        )
                    }

                    SegmentedRow(
                        options = listOf(
                            PlayOrder.RAND to "随机乱序",
                            PlayOrder.SEQ to "词书顺序",
                        ),
                        selected = settings.playOrder,
                        onSelect = { order -> update { it.copy(playOrder = order) } },
                    )

                    MinimalSwitchRow(
                        title = "自测遮义",
                        checked = settings.hideTrans,
                        onCheckedChange = { on -> update { it.copy(hideTrans = on) } },
                    )

                    SliderRow(
                        label = "字号",
                        value = settings.fontSizeSp.toFloat(),
                        range = 12f..22f,
                        formatValue = { "${it.roundToInt()} sp" },
                        onChange = { v -> update { it.copy(fontSizeSp = v.roundToInt()) } },
                    )
                    SliderRow(
                        label = "透明度",
                        value = settings.barOpacity,
                        range = 0.50f..1.00f,
                        formatValue = { "${(it * 100).roundToInt()}%" },
                        onChange = { v -> update { it.copy(barOpacity = v) } },
                    )
                    SliderRow(
                        label = "宽度",
                        value = settings.barWidthFraction,
                        range = 0.60f..0.98f,
                        formatValue = { "${(it * 100).roundToInt()}%" },
                        onChange = { v -> update { it.copy(barWidthFraction = v) } },
                    )

                    SettingsDivider()

                    val b = settings.barButtons
                    Text(
                        text = "悬浮条按钮",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ButtonToggleChip("上一个", b.showPrev) {
                            update { it.copy(barButtons = it.barButtons.copy(showPrev = !it.barButtons.showPrev)) }
                        }
                        ButtonToggleChip("暂停", b.showPause) {
                            update { it.copy(barButtons = it.barButtons.copy(showPause = !it.barButtons.showPause)) }
                        }
                        ButtonToggleChip("下一个", b.showNext) {
                            update { it.copy(barButtons = it.barButtons.copy(showNext = !it.barButtons.showNext)) }
                        }
                        ButtonToggleChip("朗读", b.showSpeak) {
                            update { it.copy(barButtons = it.barButtons.copy(showSpeak = !it.barButtons.showSpeak)) }
                        }
                        ButtonToggleChip("收藏", b.showFavorite) {
                            update { it.copy(barButtons = it.barButtons.copy(showFavorite = !it.barButtons.showFavorite)) }
                        }
                        ButtonToggleChip("设置", b.showSettings) {
                            update { it.copy(barButtons = it.barButtons.copy(showSettings = !it.barButtons.showSettings)) }
                        }
                        ButtonToggleChip("收边", b.showDock) {
                            update { it.copy(barButtons = it.barButtons.copy(showDock = !it.barButtons.showDock)) }
                        }
                    }

                    SettingsDivider()

                    SegmentedRow(
                        options = listOf(
                            Accent.US to "美音",
                            Accent.UK to "英音",
                        ),
                        selected = settings.accent,
                        onSelect = { acc -> update { it.copy(accent = acc) } },
                    )

                    SliderRow(
                        label = "语速",
                        value = settings.speechRate,
                        range = 0.60f..1.40f,
                        formatValue = { String.format(Locale.US, "%.2fx", it) },
                        onChange = { v -> update { it.copy(speechRate = (v * 20f).roundToInt() / 20f) } },
                    )

                    MinimalSwitchRow(
                        title = "切词自动发音",
                        checked = settings.autoSpeak,
                        onCheckedChange = { on -> update { it.copy(autoSpeak = on) } },
                    )
                    MinimalSwitchRow(
                        title = "单击朗读",
                        checked = settings.tapToSpeak,
                        onCheckedChange = { on -> update { it.copy(tapToSpeak = on) } },
                    )
                    MinimalSwitchRow(
                        title = "压低背景音",
                        checked = settings.duckAudio,
                        onCheckedChange = { on -> update { it.copy(duckAudio = on) } },
                    )
                    MinimalSwitchRow(
                        title = "静音并隐藏音标",
                        checked = settings.hidePron,
                        onCheckedChange = { on -> update { it.copy(hidePron = on) } },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val (ttsLabel, ttsColor) = when (ttsState) {
                            TtsAvailability.READY -> "TTS 可用" to GrantedGreen
                            TtsAvailability.INITIALIZING -> "TTS 初始化中" to MaterialTheme.colorScheme.onSurfaceVariant
                            TtsAvailability.MISSING_ENGLISH_VOICE -> "缺少英文语音包" to MaterialTheme.colorScheme.error
                            TtsAvailability.UNAVAILABLE -> "TTS 不可用" to MaterialTheme.colorScheme.error
                        }
                        Text(
                            text = ttsLabel,
                            fontSize = 13.sp,
                            color = ttsColor,
                            fontWeight = FontWeight.Medium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactActionPill(
                                label = "试听",
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                onClick = {
                                    if (settings.hidePron) {
                                        Toast.makeText(context, "请先关闭静音", Toast.LENGTH_SHORT).show()
                                    } else {
                                        container.coordinator.speakText(snapshot.currentWord?.word ?: "resilient")
                                    }
                                },
                            )
                            if (ttsState == TtsAvailability.MISSING_ENGLISH_VOICE ||
                                ttsState == TtsAvailability.UNAVAILABLE
                            ) {
                                CompactActionPill(
                                    label = "安装语音",
                                    onClick = { launchSystemIntent(PermissionHelper.installTtsDataIntent()) },
                                )
                            }
                        }
                    }
                }

                // Card 3: 小组件与系统
                SettingsGroupCard(title = "小组件与系统") {
                    if (onPinWidgetClick != null) {
                        SettingsActionRow(
                            icon = Icons.Rounded.Widgets,
                            title = "添加桌面小组件",
                            onClick = onPinWidgetClick,
                        )
                        SettingsDivider()
                    }

                    PermissionStatusRow(
                        title = "悬浮窗权限",
                        granted = permStatus.overlayGranted,
                        grantedLabel = "已开启",
                        pendingLabel = "去开启",
                        onClick = { launchSystemIntent(PermissionHelper.overlaySettingsIntent(context)) },
                    )
                    PermissionStatusRow(
                        title = "通知权限",
                        granted = permStatus.notificationGranted,
                        grantedLabel = "已开启",
                        pendingLabel = "去开启",
                        onClick = { launchSystemIntent(PermissionHelper.notificationSettingsIntent(context)) },
                    )
                    PermissionStatusRow(
                        title = "电池优化",
                        granted = permStatus.batteryOptimizationIgnored,
                        grantedLabel = "不受限制",
                        pendingLabel = "去设置",
                        onClick = { launchSystemIntent(PermissionHelper.batteryOptimizationSettingsIntent()) },
                    )

                    SettingsDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .bounceClickable(pressedScale = 0.985f) { guideExpanded = !guideExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${romGuide.brandLabel} 保活步骤",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (guideExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (guideExpanded) "收起" else "展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    AnimatedVisibility(
                        visible = guideExpanded,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            romGuide.steps.forEachIndexed { idx, step ->
                                Text(
                                    text = "${idx + 1}. $step",
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    SettingsDivider()

                    MinimalSwitchRow(
                        title = "锁定悬浮条位置",
                        checked = settings.lockPosition,
                        onCheckedChange = { on -> update { it.copy(lockPosition = on) } },
                    )
                    MinimalSwitchRow(
                        title = "横屏自动收边",
                        checked = settings.autoDockLandscape,
                        onCheckedChange = { on -> update { it.copy(autoDockLandscape = on) } },
                    )
                    MinimalSwitchRow(
                        title = "开机恢复提醒",
                        checked = settings.bootReminder,
                        onCheckedChange = { on -> update { it.copy(bootReminder = on) } },
                    )
                }

                // Card 4: 数据与关于
                SettingsGroupCard(title = "数据与关于") {
                    SettingsActionRow(
                        icon = Icons.Rounded.Upload,
                        title = "导出完整备份",
                        onClick = {
                            exportBackupLauncher.launch("wordbar-backup-${LocalDate.now()}.json")
                        },
                    )
                    SettingsDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.Download,
                        title = "导入恢复备份",
                        onClick = {
                            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                    )
                    SettingsDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = "清空学习记录",
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { showResetDialog = true },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "WordBar Android v${BuildConfig.VERSION_NAME}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showNicknameDialog) {
        EditNicknameDialog(
            initialNickname = settings.userNickname,
            onDismiss = { showNicknameDialog = false },
            onSave = { nextName ->
                showNicknameDialog = false
                update { it.copy(userNickname = nextName) }
            },
        )
    }

    pendingRestore?.let { data ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("恢复备份", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val parts = buildList {
                        add("${data.progress.size} 条词进度")
                        add("${data.dailyStats.size} 天记录")
                        if (data.wordbooks.isNotEmpty()) add("${data.wordbooks.size} 个单词本")
                        if (data.customBooks.isNotEmpty()) add("${data.customBooks.size} 本导入词书")
                    }
                    Text(
                        text = parts.joinToString(" · "),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (data.settings != null || data.customBooks.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .bounceClickable(pressedScale = 0.985f) {
                                    restoreExtras = !restoreExtras
                                },
                        ) {
                            Checkbox(
                                checked = restoreExtras,
                                onCheckedChange = { restoreExtras = it },
                            )
                            Text(
                                text = "同时恢复设置与导入词书",
                                fontSize = 13.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestore = null
                        applyRestore(data, RestoreMode.MERGE_LATEST, restoreExtras)
                    },
                ) {
                    Text("智能合并", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            pendingRestore = null
                            applyRestore(data, RestoreMode.OVERWRITE, restoreExtras)
                        },
                    ) {
                        Text("覆盖恢复", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { pendingRestore = null }) {
                        Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("清空学习记录", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = "将清空已学进度、学习统计与搜索历史，生词本、自建单词本及导入词书将保留。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        scope.launch {
                            withContext(NonCancellable) {
                                container.coordinator.resetAllProgress()
                            }
                            Toast.makeText(context, "已清空学习记录", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text(
                        text = "确认清空",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

@Composable
private fun <T> SegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    )
                    .bounceClickable(pressedScale = 0.96f) { onSelect(value) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ButtonToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .bounceClickable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
        )
    }
}

@Composable
private fun CompactActionPill(
    label: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .bounceClickable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun MinimalSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    formatValue: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    var localValue by remember(value) { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = formatValue(localValue),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = localValue,
            onValueChange = { localValue = it },
            onValueChangeFinished = { onChange(localValue) },
            valueRange = range,
        )
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean,
    grantedLabel: String,
    pendingLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .bounceClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (granted) grantedLabel else pendingLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (granted) GrantedGreen else MaterialTheme.colorScheme.primary,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .bounceClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun EditNicknameDialog(
    initialNickname: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(initialNickname) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    fun submit() {
        onSave(draft.trim().ifEmpty { "背单词" }.take(20))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("修改昵称", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 20) draft = it },
                singleLine = true,
                placeholder = { Text("输入昵称", fontSize = 14.sp) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )
        },
        confirmButton = {
            TextButton(onClick = ::submit) {
                Text("保存", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
