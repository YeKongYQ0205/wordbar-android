package io.github.wordbar.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircleOutline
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

enum class SettingsPage(val title: String) {
    INDEX("设置"),
    APPEARANCE("外观与主题"),
    PLAYBACK("悬浮条与切词"),
    SPEECH("发音与朗读"),
    SYSTEM("小组件与权限"),
    DATA("数据管理"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    page: SettingsPage,
    onOpenPage: (SettingsPage) -> Unit,
    onBack: () -> Unit,
    onPinWidgetClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settings by container.coordinator.settings.collectAsState()
    val snapshot by container.coordinator.snapshot.collectAsState()
    val ttsState by container.speechEngine.availability.collectAsState()

    var permStatus by remember { mutableStateOf(PermissionHelper.inspect(context)) }
    var showSpeechHelp by remember { mutableStateOf(false) }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<FullBackupData?>(null) }
    var restoreExtras by remember { mutableStateOf(true) }

    DisposableEffect(lifecycleOwner, page) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (page == SettingsPage.SPEECH) container.speechEngine.recheckAvailability()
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
                Text(
                    text = page.title,
                    modifier = Modifier.align(Alignment.Center),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(48.dp)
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
                when (page) {
                    SettingsPage.INDEX -> {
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

                        SettingsGroupCard {
                            SettingsActionRow(
                                icon = Icons.Rounded.Palette,
                                title = SettingsPage.APPEARANCE.title,
                                subtitle = "主题配色、字号、透明度和宽度",
                                onClick = { onOpenPage(SettingsPage.APPEARANCE) },
                            )
                            SettingsDivider()
                            SettingsActionRow(
                                icon = Icons.Rounded.PlayCircleOutline,
                                title = SettingsPage.PLAYBACK.title,
                                subtitle = "切词速度、顺序和手势",
                                onClick = { onOpenPage(SettingsPage.PLAYBACK) },
                            )
                            SettingsDivider()
                            SettingsActionRow(
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                title = SettingsPage.SPEECH.title,
                                subtitle = "英美音、语速和自动朗读",
                                onClick = { onOpenPage(SettingsPage.SPEECH) },
                            )
                            SettingsDivider()
                            SettingsActionRow(
                                icon = Icons.Rounded.Widgets,
                                title = SettingsPage.SYSTEM.title,
                                subtitle = "桌面小组件、悬浮窗和通知",
                                onClick = { onOpenPage(SettingsPage.SYSTEM) },
                            )
                            SettingsDivider()
                            SettingsActionRow(
                                icon = Icons.Rounded.Backup,
                                title = SettingsPage.DATA.title,
                                subtitle = "备份、恢复和清空学习记录",
                                onClick = { onOpenPage(SettingsPage.DATA) },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp, bottom = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "桌面背单词  ${BuildConfig.VERSION_NAME.substringBefore("-")}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SettingsPage.APPEARANCE -> {
                        SettingsGroupCard(title = "界面模式与悬浮条配色") {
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
                                onTogglePause = {},
                                onNext = {},
                                onSpeak = { container.coordinator.speakCurrent() },
                                onToggleFavorite = {},
                                onToastConsumed = {},
                            )
                        }

                        SettingsGroupCard(title = "悬浮条外观") {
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
                        }
                    }
                    SettingsPage.PLAYBACK -> {
                        SettingsGroupCard(title = "切词方式") {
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
                        }
                        SettingsGroupCard(title = "位置与手势") {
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
                            SettingsDivider()
                            SettingsHint("轻点单词查看详情，左右滑动切换单词。")
                            SettingsHint("长按单词，在快捷菜单中选择「关闭悬浮条」。")
                        }
                    }
                    SettingsPage.SPEECH -> {
                        SettingsGroupCard(title = "英文语音") {
                            val speechLabel = when (ttsState) {
                                TtsAvailability.READY -> "英文语音已就绪"
                                TtsAvailability.INITIALIZING -> "正在检测语音服务…"
                                TtsAvailability.MISSING_ENGLISH_VOICE -> "请在语音服务中下载英文语音包"
                                TtsAvailability.UNAVAILABLE -> "请安装或启用支持英文的语音服务"
                            }
                            Text(
                                text = speechLabel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (ttsState == TtsAvailability.READY) {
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
                                } else if (ttsState != TtsAvailability.INITIALIZING) {
                                    CompactActionPill(label = "重新检测", onClick = container.speechEngine::recheckAvailability)
                                }
                                val install = ttsState == TtsAvailability.MISSING_ENGLISH_VOICE
                                CompactActionPill(
                                    label = if (install) "安装英文语音" else "系统语音设置",
                                    onClick = { showSpeechHelp = !PermissionHelper.openSpeechSettings(context, install) },
                                )
                            }
                            if (showSpeechHelp || ttsState == TtsAvailability.UNAVAILABLE ||
                                ttsState == TtsAvailability.MISSING_ENGLISH_VOICE
                            ) {
                                SettingsHint("在系统设置中搜索「文字转语音」，选择语音引擎并下载英语数据。若没有可选引擎，请先从应用商店安装。")
                            }
                        }
                        SettingsGroupCard(title = "朗读偏好") {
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
                        }
                    }
                    SettingsPage.SYSTEM -> {
                        SettingsGroupCard(title = "桌面与后台运行") {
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

                            SettingsHint("如果悬浮条经常消失，可在系统设置中允许应用在后台运行。")
                            SettingsDivider()
                            MinimalSwitchRow(
                                title = "开机恢复提醒",
                                checked = settings.bootReminder,
                                onCheckedChange = { on -> update { it.copy(bootReminder = on) } },
                            )
                        }
                    }
                    SettingsPage.DATA -> {
                        SettingsGroupCard(title = "备份与恢复") {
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
                    }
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
private fun SettingsHint(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingsGroupCard(
    title: String? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(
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
            .heightIn(min = 48.dp)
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
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .bounceClickable(pressedScale = 0.985f, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (subtitle == null) tint else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = tint)
            if (subtitle != null) SettingsHint(subtitle)
        }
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
