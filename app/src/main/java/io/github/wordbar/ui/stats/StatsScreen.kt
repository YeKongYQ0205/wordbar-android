package io.github.wordbar.ui.stats

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.data.FullBackupData
import io.github.wordbar.data.RestoreMode
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.DailyStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class ChartMetric {
    SHOWN,
    MARKED,
}

@Composable
fun StatsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by container.coordinator.snapshot.collectAsState()
    val settings by container.coordinator.settings.collectAsState()

    var rangeDays by remember { mutableIntStateOf(7) }
    var chartMetric by remember { mutableStateOf(ChartMetric.SHOWN) }
    val summary by remember(rangeDays) { container.wordRepository.observeStatsSummary(rangeDays) }
        .collectAsState(initial = null)
    var selectedBarIndex by remember(rangeDays) { mutableIntStateOf(-1) }
    var pendingRestore by remember { mutableStateOf<FullBackupData?>(null) }
    var restoreSettingsAndBooks by remember { mutableStateOf(true) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val progress = container.wordRepository.getAllProgress()
                    val daily = container.wordRepository.getAllDailyStats()
                    val customBooks = container.wordRepository.getAllCustomBookBundles()
                    val curSettings = container.settingsRepository.getCurrent()
                    val payload = DictImporterExporter.exportFullBackupJson(
                        progress = progress,
                        dailyStats = daily,
                        settings = curSettings,
                        customBooks = customBooks,
                    )
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: error("无法打开目标文件进行写入")
                    out.bufferedWriter().use { it.write(payload) }
                }
            }
            if (ok.isSuccess) {
                Toast.makeText(context, "完整学习备份（含进度、设置与自定义词库）已导出", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "导出失败：${ok.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("无法读取备份文件")
                    DictImporterExporter.parseFullBackupJson(raw)
                }
            }
            res.onSuccess { parsed ->
                restoreSettingsAndBooks = true
                pendingRestore = parsed
            }.onFailure { err ->
                Toast.makeText(context, "解析备份失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun applyRestore(data: FullBackupData, mode: RestoreMode, includeExtras: Boolean) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    container.wordRepository.restoreLearningData(data.progress, data.dailyStats, mode)
                    if (includeExtras) {
                        for (book in data.customBooks) {
                            container.wordRepository.saveCustomBook(book.dictKey, book.name, book.words)
                        }
                        data.settings?.let { restoredCfg ->
                            container.settingsRepository.update { restoredCfg }
                        }
                    }
                }
            }
            res.onSuccess {
                container.coordinator.refreshAfterExternalDataChange()
                val modeLabel = if (mode == RestoreMode.MERGE_LATEST) "智能合并" else "覆盖恢复"
                Toast.makeText(
                    context,
                    "$modeLabel 完成：${data.progress.size} 条词进度，${data.dailyStats.size} 天记录",
                    Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { err ->
                Toast.makeText(context, "恢复失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("学习统计", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        val s = summary
        val metrics = listOf(
            "连续打卡" to "${s?.streakDays ?: 0} 天",
            "今日展示" to "${s?.todayShown ?: 0} 次",
            "已认识" to "${s?.knownCount ?: 0} 词",
            "不熟悉" to "${s?.unknownCount ?: 0} 词",
            "今日待复习" to "${s?.dueCount ?: 0} 词",
            "收藏词数" to "${s?.favoriteCount ?: 0} 词",
            "累计展示" to "${s?.totalShown ?: 0} 次",
            "当前词库" to snapshot.dictName,
        )

        metrics.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { (label, value) ->
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                        ) {
                            Text(
                                text = value,
                                style = if (value.length > 5) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.titleLarge
                                },
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Bar chart card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (chartMetric == ChartMetric.SHOWN) "展示趋势" else "标记趋势",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = rangeDays == 7,
                            onClick = { rangeDays = 7 },
                            label = { Text("7 天") },
                        )
                        FilterChip(
                            selected = rangeDays == 30,
                            onClick = { rangeDays = 30 },
                            label = { Text("30 天") },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = chartMetric == ChartMetric.SHOWN,
                        onClick = { chartMetric = ChartMetric.SHOWN },
                        label = { Text("展示次数") },
                    )
                    FilterChip(
                        selected = chartMetric == ChartMetric.MARKED,
                        onClick = { chartMetric = ChartMetric.MARKED },
                        label = { Text("标记次数") },
                    )
                }

                val days = s?.days.orEmpty()
                if (days.isNotEmpty()) {
                    val activeIdx = selectedBarIndex.takeIf { it in days.indices } ?: (days.lastIndex)
                    val activeDay = days[activeIdx]
                    Text(
                        text = "${activeDay.dateKey}：展示 ${activeDay.shownCount} 次 · 标记 ${activeDay.markedCount} 次（点按或左右滑动查看）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )

                    StudyBarChart(
                        days = days,
                        metric = chartMetric,
                        dailyGoal = if (chartMetric == ChartMetric.SHOWN) settings.dailyGoal else null,
                        selectedIndex = activeIdx,
                        onSelect = { selectedBarIndex = it },
                    )
                }
            }
        }

        // Backup & migration card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("完整数据备份与 PC 端迁移", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "支持导出完整 JSON 备份（含词进度、打卡统计、偏好设置与自定义词库），或导入 PC 端 desktop-word-helper 的 config.json 进行智能合并。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("wordbar-backup-${LocalDate.now()}.json") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导出完整备份")
                    }
                    OutlinedButton(
                        onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导入 / 迁移")
                    }
                }
            }
        }
    }

    pendingRestore?.let { data ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("确认恢复备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "解析到 ${data.progress.size} 条词进度、${data.dailyStats.size} 天打卡记录" +
                            (if (data.customBooks.isNotEmpty()) "、${data.customBooks.size} 本自定义词库" else "") +
                            (if (data.settings != null) "及偏好设置。" else "。"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "「智能合并」会保留两端更新时间更晚的词进度与每日较大统计值；「覆盖恢复」会先清空本地记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (data.settings != null || data.customBooks.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = restoreSettingsAndBooks,
                                onCheckedChange = { restoreSettingsAndBooks = it },
                            )
                            Text("同时恢复偏好设置与自定义词库", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestore = null
                        applyRestore(data, RestoreMode.MERGE_LATEST, restoreSettingsAndBooks)
                    },
                ) {
                    Text("智能合并")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            pendingRestore = null
                            applyRestore(data, RestoreMode.OVERWRITE, restoreSettingsAndBooks)
                        },
                    ) {
                        Text("覆盖恢复", color = Color(0xFFE5484D))
                    }
                    TextButton(onClick = { pendingRestore = null }) { Text("取消") }
                }
            },
        )
    }
}

@Composable
private fun StudyBarChart(
    days: List<DailyStat>,
    metric: ChartMetric,
    dailyGoal: Int?,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val values = days.map { if (metric == ChartMetric.SHOWN) it.shownCount else it.markedCount }
    val rawMax = values.maxOrNull() ?: 0
    val goalForScale = if (dailyGoal != null && dailyGoal > 0 && rawMax > 0) dailyGoal else 0
    val maxVal = maxOf(rawMax, goalForScale, 1)
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
    val baseLine = MaterialTheme.colorScheme.surfaceVariant
    val goalLineColor = Color(0xFFF2711C).copy(alpha = 0.72f)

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
                .height(148.dp)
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
            val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 26.dp.toPx())
            val chartH = size.height - 6.dp.toPx()

            drawLine(
                color = baseLine,
                start = Offset(0f, chartH),
                end = Offset(size.width, chartH),
                strokeWidth = 1.dp.toPx(),
            )

            // Daily goal dashed reference line
            if (dailyGoal != null && dailyGoal > 0 && rawMax > 0) {
                val goalY = chartH - (chartH * (dailyGoal.toFloat() / maxVal.toFloat())).coerceIn(0f, chartH)
                drawLine(
                    color = goalLineColor,
                    start = Offset(0f, goalY),
                    end = Offset(size.width, goalY),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                )
            }

            values.forEachIndexed { idx, value ->
                val ratio = value.toFloat() / maxVal.toFloat()
                val h = (chartH * ratio).coerceAtLeast(3.dp.toPx())
                val left = idx * slotW + (slotW - barW) / 2f
                val top = chartH - h
                drawRoundRect(
                    color = if (idx == selectedIndex) primary else muted,
                    topLeft = Offset(left, top),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            }
        }

        if (dailyGoal != null && dailyGoal > 0 && rawMax > 0) {
            Text(
                text = "虚线为每日目标（$dailyGoal 次）",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (days.size <= 7) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                days.forEach { d ->
                    Text(
                        text = d.dateKey.takeLast(5).replace('-', '/'),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(days.first().dateKey.takeLast(5), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(days[days.size / 2].dateKey.takeLast(5), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(days.last().dateKey.takeLast(5), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
