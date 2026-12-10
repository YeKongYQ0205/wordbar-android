package io.github.wordbar.ui.stats

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.DailyStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun StatsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by container.coordinator.snapshot.collectAsState()

    var rangeDays by remember { mutableIntStateOf(7) }
    val summary by remember(rangeDays) { container.wordRepository.observeStatsSummary(rangeDays) }
        .collectAsState(initial = null)
    var selectedBarIndex by remember(rangeDays) { mutableIntStateOf(-1) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val progress = container.wordRepository.getAllProgress()
                    val daily = container.wordRepository.getAllDailyStats()
                    val payload = DictImporterExporter.exportBackupJson(progress, daily)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) }
                }
            }
            if (ok.isSuccess) {
                Toast.makeText(context, "学习进度已导出", Toast.LENGTH_SHORT).show()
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
                    val (progress, daily) = DictImporterExporter.parseBackupJson(raw)
                    container.wordRepository.restoreLearningData(progress, daily)
                    Pair(progress.size, daily.size)
                }
            }
            res.onSuccess { (pCount, dCount) ->
                container.coordinator.refreshAfterExternalDataChange()
                Toast.makeText(context, "已恢复 $pCount 条词进度与 $dCount 天记录", Toast.LENGTH_SHORT).show()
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
            "累计展示" to "${s?.totalShown ?: 0} 次",
            "收藏词数" to "${s?.favoriteCount ?: 0} 词",
            "接触词汇" to "${s?.touchedCount ?: 0} 词",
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "展示趋势",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rangeDays == 7,
                            onClick = { rangeDays = 7 },
                            label = { Text("近 7 天") },
                        )
                        FilterChip(
                            selected = rangeDays == 30,
                            onClick = { rangeDays = 30 },
                            label = { Text("近 30 天") },
                        )
                    }
                }

                val days = s?.days.orEmpty()
                if (days.isNotEmpty()) {
                    val activeIdx = selectedBarIndex.takeIf { it in days.indices } ?: (days.lastIndex)
                    val activeDay = days[activeIdx]
                    Text(
                        text = "${activeDay.dateKey}：展示 ${activeDay.shownCount} 次 · 标记 ${activeDay.markedCount} 次",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )

                    StudyBarChart(
                        days = days,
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
                Text("数据备份与 PC 端迁移", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "支持导出 JSON 备份，或直接导入 PC 端 desktop-word-helper 的 config.json 进度记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("wordbar-backup-${LocalDate.now()}.json") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("导出备份")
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
}

@Composable
private fun StudyBarChart(
    days: List<DailyStat>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val maxVal = (days.maxOfOrNull { it.shownCount } ?: 0).coerceAtLeast(1)
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
    val baseLine = MaterialTheme.colorScheme.surfaceVariant

    Column {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
                .pointerInput(days.size) {
                    detectTapGestures { offset ->
                        if (days.isNotEmpty() && size.width > 0) {
                            val idx = ((offset.x / size.width) * days.size).toInt().coerceIn(0, days.lastIndex)
                            onSelect(idx)
                        }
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

            days.forEachIndexed { idx, day ->
                val ratio = day.shownCount.toFloat() / maxVal.toFloat()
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
