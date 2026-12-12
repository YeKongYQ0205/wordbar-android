package io.github.wordbar.ui.stats

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HistoryToggleOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.data.WordRepository
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.ActiveBookProgress
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.StatsSummary
import io.github.wordbar.ui.components.BounceSurface
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class ChartMetric {
    LEARNED,
    REVIEWED,
}

private val StatBlueTint = Color(0xFF3A95EC)
private val StatTealTint = Color(0xFF14B8A6)
private val StatCoralTint = Color(0xFFE06D53)
private val StatAmberTint = Color(0xFFD4921D)

internal fun formatMinutesCount(seconds: Int): Int {
    if (seconds <= 0) return 0
    return ((seconds.toLong() + 30L) / 60L).coerceAtLeast(1L).toInt()
}

internal fun formatMinutes(seconds: Int): String = "${formatMinutesCount(seconds)} 分钟"

/**
 * Tab 3 screen displaying active dictionary progress with switcher sheet, 2x3 study stats, and 7/30-day bar chart.
 */
@Composable
fun StatsScreen(container: AppContainer) {
    val snapshot by container.coordinator.snapshot.collectAsState()
    val settings by container.coordinator.settings.collectAsState()

    val observedBook by remember(container, settings.dictKey) {
        container.wordRepository.observeActiveBookProgress(settings.dictKey)
    }.collectAsState(initial = null)
    val activeBook = observedBook ?: ActiveBookProgress(
        dictKey = snapshot.dictKey,
        dictName = snapshot.dictName,
        totalCount = snapshot.activeBookTotalCount,
        learnedCount = snapshot.activeBookLearnedCount,
    )

    var rangeDays by rememberSaveable { mutableIntStateOf(7) }
    var chartMetric by rememberSaveable { mutableStateOf(ChartMetric.LEARNED) }
    var summary by remember(container) { mutableStateOf<StatsSummary?>(null) }
    LaunchedEffect(container, rangeDays) {
        container.wordRepository.observeStatsSummary(rangeDays).collect {
            summary = it
        }
    }
    var selectedBarIndex by remember(rangeDays) { mutableIntStateOf(-1) }
    var showDictPicker by rememberSaveable { mutableStateOf(false) }

    val rawProgress = if (activeBook.totalCount > 0) {
        (activeBook.learnedCount.toFloat() / activeBook.totalCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 280),
        label = "stats_book_progress",
    )

    val cardShape = RoundedCornerShape(20.dp)
    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: Active dictionary card + switcher button
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "在学词书",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BounceSurface(
                    onClick = { showDictPicker = true },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = null,
                    pressedScale = 0.94f,
                ) {
                    Text(
                        text = "换本词书",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = cardShape,
                color = MaterialTheme.colorScheme.surface,
                border = cardBorder,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = activeBook.dictName,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(rawProgress * 100f).roundToInt()}%",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    RoundedProgressTrack(
                        progress = animatedProgress,
                        heightDp = 6,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "已学习 ${activeBook.learnedCount}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "总词数 ${activeBook.totalCount}",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Section 2: Minimalist 2x3 stats overview card
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "统计",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = cardShape,
                color = MaterialTheme.colorScheme.surface,
                border = cardBorder,
            ) {
                val s = summary
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatMetricCell(
                            icon = Icons.Rounded.AutoStories,
                            iconTint = StatBlueTint,
                            label = "今日学习",
                            value = (s?.todayLearned ?: 0).toString(),
                            unit = "词",
                            modifier = Modifier.weight(1f),
                        )
                        StatMetricCell(
                            icon = Icons.Rounded.Replay,
                            iconTint = StatTealTint,
                            label = "今日回顾",
                            value = (s?.todayReviewed ?: 0).toString(),
                            unit = "词",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        StatMetricCell(
                            icon = Icons.AutoMirrored.Rounded.TrendingUp,
                            iconTint = StatCoralTint,
                            label = "累计已学",
                            value = (s?.totalLearnedWords ?: 0).toString(),
                            unit = "词",
                            modifier = Modifier.weight(1f),
                        )
                        StatMetricCell(
                            icon = Icons.Rounded.LocalFireDepartment,
                            iconTint = StatAmberTint,
                            label = "连续学习",
                            value = (s?.streakDays ?: 0).toString(),
                            unit = "天",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val todaySec = s?.todayStudySeconds ?: 0
                        val totalSec = s?.totalStudySeconds ?: 0
                        StatMetricCell(
                            icon = Icons.Rounded.Schedule,
                            iconTint = StatAmberTint,
                            label = "今日时长",
                            value = formatMinutesCount(todaySec).toString(),
                            unit = "分钟",
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "今日时长 ${formatMinutes(todaySec)}"
                                },
                        )
                        StatMetricCell(
                            icon = Icons.Rounded.HistoryToggleOff,
                            iconTint = StatCoralTint,
                            label = "累计时长",
                            value = formatMinutesCount(totalSec).toString(),
                            unit = "分钟",
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "累计时长 ${formatMinutes(totalSec)}"
                                },
                        )
                    }
                }
            }
        }

        // Section 3: Interactive 7 / 30 day Canvas bar chart card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = cardShape,
            color = MaterialTheme.colorScheme.surface,
            border = cardBorder,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChartTogglePill(
                            label = "学习",
                            selected = chartMetric == ChartMetric.LEARNED,
                            onClick = { chartMetric = ChartMetric.LEARNED },
                        )
                        ChartTogglePill(
                            label = "回顾",
                            selected = chartMetric == ChartMetric.REVIEWED,
                            onClick = { chartMetric = ChartMetric.REVIEWED },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChartTogglePill(
                            label = "7天",
                            selected = rangeDays == 7,
                            onClick = { rangeDays = 7 },
                        )
                        ChartTogglePill(
                            label = "30天",
                            selected = rangeDays == 30,
                            onClick = { rangeDays = 30 },
                        )
                    }
                }

                val days = summary?.days.orEmpty()
                if (days.isNotEmpty()) {
                    val activeIdx = selectedBarIndex.takeIf { it in days.indices } ?: days.lastIndex
                    val activeDay = days[activeIdx]
                    Text(
                        text = "${activeDay.dateKey}  学习 ${activeDay.learnedCount} · 回顾 ${activeDay.reviewedCount}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    StudyBarChart(
                        days = days,
                        metric = chartMetric,
                        selectedIndex = activeIdx,
                        onSelect = { selectedBarIndex = it },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showDictPicker) {
        DictPickerSheet(
            container = container,
            activeDictKey = settings.dictKey,
            onDismiss = { showDictPicker = false },
        )
    }
}

@Composable
private fun StatMetricCell(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = unit,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
    }
}

@Composable
private fun ChartTogglePill(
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
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .bounceClickable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
        )
    }
}

@Composable
private fun RoundedProgressTrack(
    progress: Float,
    heightDp: Int,
    modifier: Modifier = Modifier,
) {
    val corner = RoundedCornerShape((heightDp / 2f).dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(corner)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(corner)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun StudyBarChart(
    days: List<DailyStat>,
    metric: ChartMetric,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val values = days.map { if (metric == ChartMetric.LEARNED) it.learnedCount else it.reviewedCount }
    val maxVal = maxOf(values.maxOrNull() ?: 0, 1)
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val zeroMuted = MaterialTheme.colorScheme.surfaceVariant
    val baseLine = MaterialTheme.colorScheme.outlineVariant

    fun selectAtX(x: Float, width: Int) {
        if (days.isNotEmpty() && width > 0) {
            val idx = ((x / width) * days.size).toInt().coerceIn(0, days.lastIndex)
            onSelect(idx)
        }
    }

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
                .pointerInput(days.size) {
                    detectTapGestures { offset -> selectAtX(offset.x, size.width) }
                }
                .pointerInput(days.size) {
                    detectHorizontalDragGestures { change, _ ->
                        selectAtX(change.position.x, size.width)
                    }
                },
        ) {
            val count = days.size
            val slotW = size.width / count
            val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 24.dp.toPx())
            val chartH = size.height - 6.dp.toPx()

            drawLine(
                color = baseLine,
                start = Offset(0f, chartH),
                end = Offset(size.width, chartH),
                strokeWidth = 1.dp.toPx(),
            )

            values.forEachIndexed { idx, value ->
                val ratio = value.toFloat() / maxVal.toFloat()
                val h = if (value > 0) {
                    (chartH * ratio).coerceAtLeast(5.dp.toPx())
                } else {
                    3.dp.toPx()
                }
                val left = idx * slotW + (slotW - barW) / 2f
                val top = chartH - h
                val barColor = when {
                    idx == selectedIndex -> primary
                    value > 0 -> muted
                    else -> zeroMuted
                }
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(left, top),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        if (days.size <= 7) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                days.forEach { d ->
                    Text(
                        text = d.dateKey.takeLast(5).replace('-', '/'),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = days.first().dateKey.takeLast(5).replace('-', '/'),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = days[days.size / 2].dateKey.takeLast(5).replace('-', '/'),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = days.last().dateKey.takeLast(5).replace('-', '/'),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DictPickerSheet(
    container: AppContainer,
    activeDictKey: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var dicts by remember { mutableStateOf<List<DictMeta>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var isImporting by remember { mutableStateOf(false) }
    var isSwitching by remember { mutableStateOf(false) }
    var renamingBook by remember { mutableStateOf<DictMeta?>(null) }
    var deletingBook by remember { mutableStateOf<DictMeta?>(null) }

    LaunchedEffect(refreshTick) {
        dicts = withContext(Dispatchers.IO) {
            container.wordRepository.getAllDicts()
        }
    }

    val importDictLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null || isImporting) return@rememberLauncherForActivityResult
        isImporting = true
        scope.launch {
            try {
                val outcome = withContext(NonCancellable + Dispatchers.IO) {
                    runCatching {
                        val fileName = queryDisplayName(context, uri)
                        val raw = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader()
                            ?.use { it.readText() }
                            ?: error("无法读取词书文件")
                        val dictKey = WordRepository.CUSTOM_BOOK_PREFIX + System.currentTimeMillis()
                        val trimmed = raw.removePrefix("\uFEFF").trimStart()
                        val isJson = fileName.endsWith(".json", ignoreCase = true) ||
                            trimmed.startsWith("[") ||
                            trimmed.startsWith("{")
                        val words = if (isJson) {
                            DictImporterExporter.parseWordBookJson(raw, dictKey)
                        } else {
                            DictImporterExporter.parseWordBookCsv(raw, dictKey)
                        }
                        if (words.isEmpty()) error("未解析到有效词条")
                        val bookName = stripBookFileExtension(fileName).ifBlank { "导入词书" }
                        container.wordRepository.saveCustomBook(dictKey, bookName, words)
                        bookName to words.size
                    }
                }
                outcome.onSuccess { (name, count) ->
                    refreshTick++
                    Toast.makeText(context, "已导入「$name」（$count 词）", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "导入失败：${err.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                isImporting = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outlineVariant)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "选择词书",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "完成",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .bounceClickable(onClick = onDismiss)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                dicts.forEach { meta ->
                    val selected = meta.key == activeDictKey
                    DictPickerRow(
                        meta = meta,
                        selected = selected,
                        onSelect = {
                            if (meta.key == activeDictKey) {
                                onDismiss()
                                return@DictPickerRow
                            }
                            if (isSwitching) return@DictPickerRow
                            isSwitching = true
                            scope.launch {
                                try {
                                    withContext(NonCancellable) {
                                        container.coordinator.switchDict(meta.key)
                                    }
                                    onDismiss()
                                } finally {
                                    isSwitching = false
                                }
                            }
                        },
                        onRename = if (meta.isCustom) {
                            { renamingBook = meta }
                        } else {
                            null
                        },
                        onDelete = if (meta.isCustom) {
                            { deletingBook = meta }
                        } else {
                            null
                        },
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .bounceClickable(enabled = !isImporting, pressedScale = 0.98f) {
                        importDictLauncher.launch(
                            arrayOf(
                                "application/json",
                                "text/csv",
                                "text/tab-separated-values",
                                "text/plain",
                                "*/*",
                            ),
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (isImporting) "正在导入词书..." else "导入本地词书（JSON / CSV）",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    renamingBook?.let { target ->
        RenameCustomDictDialog(
            initialName = target.name,
            onDismiss = { renamingBook = null },
            onConfirm = { newName ->
                renamingBook = null
                scope.launch {
                    withContext(NonCancellable + Dispatchers.IO) {
                        container.wordRepository.renameCustomBook(target.key, newName)
                        if (target.key == activeDictKey) {
                            container.coordinator.refreshAfterExternalDataChange()
                        }
                    }
                    refreshTick++
                }
            },
        )
    }

    deletingBook?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingBook = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "删除「${target.name}」？",
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = {
                Text(
                    text = "将删除该本地导入词书（${target.totalCount} 词），已学记录将保留。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingBook = null
                        scope.launch {
                            withContext(NonCancellable + Dispatchers.IO) {
                                container.wordRepository.deleteCustomBook(target.key)
                                if (target.key == activeDictKey) {
                                    container.coordinator.refreshAfterExternalDataChange()
                                }
                            }
                            refreshTick++
                        }
                    },
                ) {
                    Text(
                        text = "删除",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBook = null }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }
}

@Composable
private fun DictPickerRow(
    meta: DictMeta,
    selected: Boolean,
    onSelect: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val progress = if (meta.totalCount > 0) {
        (meta.learnedCount.toFloat() / meta.totalCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val rowBg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .bounceClickable(pressedScale = 0.985f, onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = meta.name,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoundedProgressTrack(
                    progress = progress,
                    heightDp = 4,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${meta.learnedCount} / ${meta.totalCount}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (onRename != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .bounceClickable(pressedScale = 0.88f, onClick = onRename),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "重命名词书",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .bounceClickable(pressedScale = 0.88f, onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除词书",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (selected) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "当前在学",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun RenameCustomDictDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) {
            onConfirm(trimmed)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("重命名词书", fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("输入词书名称", fontSize = 14.sp) },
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
            TextButton(
                onClick = ::submit,
                enabled = name.trim().isNotEmpty(),
            ) {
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

private fun queryDisplayName(context: Context, uri: Uri): String {
    val cursor = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
    }.getOrNull()
    cursor?.use {
        if (it.moveToFirst()) {
            val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) {
                val found = it.getString(idx)
                if (!found.isNullOrBlank()) return found
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/').orEmpty()
}

private fun stripBookFileExtension(fileName: String): String {
    val trimmed = fileName.trim()
    val dot = trimmed.lastIndexOf('.')
    return if (dot > 0) trimmed.substring(0, dot).trim() else trimmed
}
