package io.github.wordbar.ui.dicts

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.data.WordRepository
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun DictsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.coordinator.settings.collectAsState()
    val stats by remember { container.wordRepository.observeStatsSummary(7) }
        .collectAsState(initial = null)

    var dicts by remember { mutableStateOf<List<DictMeta>>(emptyList()) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<WordEntry>>(emptyList()) }

    LaunchedEffect(reloadTick, stats?.knownCount) {
        dicts = withContext(Dispatchers.IO) { container.wordRepository.getAllDicts() }
    }

    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        searchResults = if (q.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { container.wordRepository.searchWords(q, limit = 40) }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("无法读取文件内容")
                    val displayName = queryFileName(context, uri)
                    val bookName = displayName.substringBeforeLast('.').ifBlank { "自定义词库" }
                    val key = WordRepository.CUSTOM_BOOK_PREFIX + UUID.randomUUID().toString().take(8)
                    val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                    val parsed = if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                        DictImporterExporter.parseWordBookJson(text, key)
                    } else {
                        DictImporterExporter.parseWordBookCsv(text, key)
                    }
                    if (parsed.isEmpty()) error("未解析到有效词条（支持 JSON / CSV / TXT）")
                    container.wordRepository.saveCustomBook(key, bookName, parsed)
                    Pair(bookName, parsed.size)
                }
            }
            result.onSuccess { (name, count) ->
                reloadTick++
                Toast.makeText(context, "已导入「$name」（$count 词）", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "导入失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("词库管理", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("导入词书")
                }
            }
        }

        // Search box
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text("搜索英文单词或中文释义...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空")
                        }
                    }
                },
            )
        }

        if (searchQuery.isNotBlank()) {
            if (searchResults.isEmpty()) {
                item {
                    Text(
                        text = "未找到匹配「$searchQuery」的词条",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            } else {
                items(searchResults, key = { it.id }) { word ->
                    SearchWordRow(
                        word = word,
                        onSpeak = {
                            if (!settings.hidePron) {
                                container.speechEngine.speak(word.word, settings.accent, settings.duckAudio)
                            }
                        },
                    )
                }
            }
        } else {
            // Virtual review collections
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "专项复习集",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = settings.dictKey == VirtualDictKeys.UNKNOWN,
                            onClick = { scope.launch { container.coordinator.switchDict(VirtualDictKeys.UNKNOWN) } },
                            label = { Text("不熟悉 (${stats?.unknownCount ?: 0})") },
                        )
                        FilterChip(
                            selected = settings.dictKey == VirtualDictKeys.FAVORITES,
                            onClick = { scope.launch { container.coordinator.switchDict(VirtualDictKeys.FAVORITES) } },
                            label = { Text("收藏夹 (${stats?.favoriteCount ?: 0})") },
                        )
                        FilterChip(
                            selected = settings.dictKey == VirtualDictKeys.KNOWN,
                            onClick = { scope.launch { container.coordinator.switchDict(VirtualDictKeys.KNOWN) } },
                            label = { Text("已认识 (${stats?.knownCount ?: 0})") },
                        )
                    }
                }
            }

            // 2-column dict grid rendered as paired rows
            item {
                Text(
                    text = "内置与自定义词库（共 ${dicts.sumOf { it.totalCount }} 词）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val rows = dicts.chunked(2)
            items(rows) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (meta in pair) {
                        DictCard(
                            meta = meta,
                            selected = settings.dictKey == meta.key,
                            onSelect = { scope.launch { container.coordinator.switchDict(meta.key) } },
                            onDelete = if (meta.isCustom) {
                                {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { container.wordRepository.deleteCustomBook(meta.key) }
                                        if (settings.dictKey == meta.key) {
                                            container.coordinator.switchDict("CET4")
                                        }
                                        reloadTick++
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DictCard(
    meta: DictMeta,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val ratio = if (meta.totalCount > 0) (meta.knownCount.toFloat() / meta.totalCount).coerceIn(0f, 1f) else 0f
    Card(
        modifier = modifier.clickable(onClick = onSelect),
        shape = RoundedCornerShape(16.dp),
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = meta.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "已选中",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                } else if (onDelete != null) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onDelete),
                    )
                }
            }
            Text(
                text = "${meta.totalCount} 词 · 已认识 ${meta.knownCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.5.sp,
            )
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun SearchWordRow(word: WordEntry, onSpeak: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSpeak)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word.word, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    val ph = word.primaryPhonetic()
                    if (ph.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "/$ph/",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = word.summaryTrans(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "发音",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun queryFileName(context: android.content.Context, uri: Uri): String {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) {
            return cursor.getString(idx) ?: "自定义词库"
        }
    }
    return uri.lastPathSegment ?: "自定义词库"
}
