package io.github.wordbar.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.di.AppContainer
import io.github.wordbar.engine.TtsAvailability
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.ThemePreset
import io.github.wordbar.system.PermissionHelper
import io.github.wordbar.ui.theme.ThemePalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(container: AppContainer) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings by container.coordinator.settings.collectAsState()
    val ttsState by container.speechEngine.availability.collectAsState()
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        container.speechEngine.warmUp()
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                container.speechEngine.recheckAvailability()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun update(transform: (DisplaySettings) -> DisplaySettings) {
        scope.launch { container.coordinator.updateSettings(transform) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("偏好设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        // 1. Display mode
        SettingsGroupCard("展示模式") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.displayMode == DisplayMode.SCROLL,
                    onClick = { update { it.copy(displayMode = DisplayMode.SCROLL) } },
                    label = { Text("跑马灯滚动") },
                )
                FilterChip(
                    selected = settings.displayMode == DisplayMode.FLASH,
                    onClick = { update { it.copy(displayMode = DisplayMode.FLASH) } },
                    label = { Text("定时静止切换") },
                )
            }
            if (settings.displayMode == DisplayMode.SCROLL) {
                SliderRow(
                    label = "滚动速度",
                    valueText = "${settings.scrollSpeedDp} dp/s",
                    value = settings.scrollSpeedDp.toFloat(),
                    range = 20f..140f,
                    onChange = { v -> update { it.copy(scrollSpeedDp = v.roundToInt()) } },
                )
            } else {
                SliderRow(
                    label = "停留秒数",
                    valueText = "${settings.staySec} 秒",
                    value = settings.staySec.toFloat(),
                    range = 2f..60f,
                    onChange = { v -> update { it.copy(staySec = v.roundToInt()) } },
                )
            }
        }

        // 2. Learning strategy
        SettingsGroupCard("学习策略") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.playOrder == PlayOrder.RAND,
                    onClick = { update { it.copy(playOrder = PlayOrder.RAND) } },
                    label = { Text("随机乱序") },
                )
                FilterChip(
                    selected = settings.playOrder == PlayOrder.SEQ,
                    onClick = { update { it.copy(playOrder = PlayOrder.SEQ) } },
                    label = { Text("词书顺序") },
                )
            }
            SwitchRow("跳过已认识的词", "下一轮自动跳过标记为认识的词汇", settings.skipKnown) { on ->
                update { it.copy(skipKnown = on) }
            }
            SwitchRow("不熟悉词短期加权回流", "标记不熟悉后在前方 3–8 词内高频复现", settings.boostUnknown) { on ->
                update { it.copy(boostUnknown = on) }
            }
            SliderRow(
                label = "每日目标",
                valueText = "${settings.dailyGoal} 次",
                value = settings.dailyGoal.toFloat(),
                range = 10f..500f,
                onChange = { v -> update { it.copy(dailyGoal = (v / 10f).roundToInt() * 10) } },
            )
        }

        // 3. Pronunciation / TTS
        SettingsGroupCard("发音设置") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.accent == Accent.US,
                    onClick = { update { it.copy(accent = Accent.US) } },
                    label = { Text("美式发音 (US)") },
                )
                FilterChip(
                    selected = settings.accent == Accent.UK,
                    onClick = { update { it.copy(accent = Accent.UK) } },
                    label = { Text("英式发音 (UK)") },
                )
            }
            SwitchRow("切词自动发音", "每次切换新单词时自动朗读", settings.autoSpeak) { on ->
                update { it.copy(autoSpeak = on) }
            }
            SwitchRow("单击悬浮条时同步朗读", "点击词条展开详情卡前先朗读一遍", settings.tapToSpeak) { on ->
                update { it.copy(tapToSpeak = on) }
            }
            SwitchRow("朗读时压低背景音乐", "听歌时短暂降低音量，绝不中断播放", settings.duckAudio) { on ->
                update { it.copy(duckAudio = on) }
            }
            SwitchRow("隐藏音标并静音", "工作或静音场合下不显示音标且禁用发音", settings.hidePron) { on ->
                update { it.copy(hidePron = on) }
            }
            val ttsDesc = when (ttsState) {
                TtsAvailability.READY -> "离线 TTS 引擎状态：可用"
                TtsAvailability.INITIALIZING -> "离线 TTS 引擎状态：初始化中..."
                TtsAvailability.MISSING_ENGLISH_VOICE -> "未检测到英文语音包，建议前往系统安装"
                TtsAvailability.UNAVAILABLE -> "当前设备未启用系统 TTS 引擎"
            }
            Text(ttsDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (ttsState == TtsAvailability.MISSING_ENGLISH_VOICE || ttsState == TtsAvailability.UNAVAILABLE) {
                OutlinedButton(
                    onClick = { runCatching { context.startActivity(PermissionHelper.installTtsDataIntent()) } },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("安装系统英文语音包", fontSize = 12.sp)
                }
            }
        }

        // 4. Appearance & customizable buttons
        SettingsGroupCard("外观与按钮定制") {
            Text("主题配色", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ThemePreset.entries.forEach { preset ->
                    val pal = ThemePalette.resolve(preset, context)
                    val selected = settings.themePreset == preset
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { update { it.copy(themePreset = preset) } },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(pal.start, pal.end)))
                                .then(
                                    if (selected) {
                                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(pal.label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            SliderRow(
                label = "词条字号",
                valueText = "${settings.fontSizeSp} sp",
                value = settings.fontSizeSp.toFloat(),
                range = 12f..22f,
                onChange = { v -> update { it.copy(fontSizeSp = v.roundToInt()) } },
            )
            SliderRow(
                label = "背景不透明度",
                valueText = "${(settings.barOpacity * 100).roundToInt()}%",
                value = settings.barOpacity,
                range = 0.50f..1.00f,
                onChange = { v -> update { it.copy(barOpacity = v) } },
            )
            SliderRow(
                label = "悬浮条宽度比例",
                valueText = "${(settings.barWidthFraction * 100).roundToInt()}%",
                value = settings.barWidthFraction,
                range = 0.60f..0.98f,
                onChange = { v -> update { it.copy(barWidthFraction = v) } },
            )

            Text("悬浮条快捷按钮", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val b = settings.barButtons
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(b.showPrev, { update { it.copy(barButtons = b.copy(showPrev = !b.showPrev)) } }, { Text("上一个") })
                FilterChip(b.showPause, { update { it.copy(barButtons = b.copy(showPause = !b.showPause)) } }, { Text("暂停") })
                FilterChip(b.showNext, { update { it.copy(barButtons = b.copy(showNext = !b.showNext)) } }, { Text("下一个") })
                FilterChip(b.showKnown, { update { it.copy(barButtons = b.copy(showKnown = !b.showKnown)) } }, { Text("认识") })
                FilterChip(b.showUnknown, { update { it.copy(barButtons = b.copy(showUnknown = !b.showUnknown)) } }, { Text("不熟悉") })
                FilterChip(b.showFavorite, { update { it.copy(barButtons = b.copy(showFavorite = !b.showFavorite)) } }, { Text("收藏") })
                FilterChip(b.showSettings, { update { it.copy(barButtons = b.copy(showSettings = !b.showSettings)) } }, { Text("设置") })
                FilterChip(b.showDock, { update { it.copy(barButtons = b.copy(showDock = !b.showDock)) } }, { Text("收边") })
            }
        }

        // 5. System behavior & open source info
        SettingsGroupCard("行为与关于") {
            SwitchRow("横屏自动收边耳标", "全屏看视频或玩游戏时自动缩为边缘耳标，切回竖屏自动展开", settings.autoDockLandscape) { on ->
                update { it.copy(autoDockLandscape = on) }
            }
            SwitchRow("开机后发送恢复提醒", "重启手机后通过通知栏一键拉起悬浮条（适配 Android 15+）", settings.bootReminder) { on ->
                update { it.copy(bootReminder = on) }
            }
            OutlinedButton(
                onClick = { showResetDialog = true },
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("清空全部学习进度与统计", color = Color(0xFFE5484D))
            }
            Text(
                text = "WordBar Android v1.0.0 · MIT License\n灵感借鉴自 jonesli/desktop-word-helper，纯本地离线运行，不收集任何个人数据。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("确认清空学习记录？") },
            text = { Text("将清除所有已认识/不熟悉/收藏标记及打卡统计，自定义词库会保留。此操作不可恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        scope.launch {
                            container.coordinator.resetAllProgress()
                            Toast.makeText(context, "已清空全部学习进度", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("确认清空", color = Color(0xFFE5484D))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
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
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    var localValue by remember(value) { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }
    val displayText = if (localValue == value) valueText else {
        if (range.endInclusive <= 1.0f) "${(localValue * 100).roundToInt()}%" else "${localValue.roundToInt()}"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(displayText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = localValue,
            onValueChange = { localValue = it },
            onValueChangeFinished = { onChange(localValue) },
            valueRange = range,
        )
    }
}
