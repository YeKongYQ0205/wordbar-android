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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.data.DictImporterExporter
import io.github.wordbar.data.WordRepository
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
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

    var inspectedWord by remember { mutableStateOf<WordEntry?>(null) }
    var browsingDict by remember { mutableStateOf<Pair<String, String>?>(null) } // dictKey to title
    var deletingBook by remember { mutableStateOf<DictMeta?>(null) }
    var renamingBook by remember { mutableStateOf<DictMeta?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showImportGuide by remember { mutableStateOf(false) }
    var pendingExportDict by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(reloadTick, stats?.knownCount) {
        dicts = withContext(Dispatchers.IO) { container.wordRepository.getAllDicts() }
    }

    // Debounced search avoids scanning 49k words on every single keystroke
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            searchResults = emptyList()
        } else {
            delay(200L)
            searchResults = withContext(Dispatchers.IO) {
                container.wordRepository.searchWords(q, limit = 50)
            }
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
                    if (parsed.isEmpty()) error("未解析到有效词条（支持 JSON / CSV / TSV / TXT）")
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

    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri: Uri? ->
        val target = pendingExportDict
        pendingExportDict = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val words = container.wordRepository.getWordsForDict(target.first, limit = 50_000, offset = 0)
                    if (words.isEmpty()) error("该词本当前为空")
                    val csv = DictImporterExporter.exportWordsToCsv(words)
                    val out = context.contentResolver.openOutputStream(uri) ?: error("无法写入目标文件")
                    out.bufferedWriter().use { it.write(csv) }
                    words.size
                }
            }
            res.onSuccess { count ->
                Toast.makeText(context, "已导出「${target.second}」（$count 词）", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "导出失败：${err.message}", Toast.LENGTH_LONG).show()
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
                TextButton(onClick = { showImportGuide = true }) {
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
                placeholder = { Text("搜索英文单词、词根子串或中文释义...") },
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
                        preferUk = settings.accent == Accent.UK,
                        onClick = { inspectedWord = word },
                        onSpeak = { container.coordinator.speakText(word.word) },
                    )
                }
            }
        } else {
            // Virtual review collections (FlowRow prevents horizontal clipping on narrow screens)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "专项复习与遗忘曲线",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = settings.dictKey == VirtualDictKeys.DUE_REVIEW,
                            onClick = { scope.launch { container.coordinator.switchDict(VirtualDictKeys.DUE_REVIEW) } },
                            label = { Text("待复习 (${stats?.dueCount ?: 0})") },
                        )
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
                    if (VirtualDictKeys.isVirtual(settings.dictKey)) {
                        val vName = VirtualDictKeys.displayName(settings.dictKey)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { browsingDict = settings.dictKey to vName },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("浏览$vName", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    pendingExportDict = settings.dictKey to vName
                                    exportCsvLauncher.launch("wordbar-${settings.dictKey.removePrefix("@").lowercase()}-${LocalDate.now()}.csv")
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("导出 CSV", fontSize = 12.sp)
                            }
                        }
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
                            onBrowse = { browsingDict = meta.key to meta.name },
                            onRename = if (meta.isCustom) {
                                {
                                    renamingBook = meta
                                    renameText = meta.name
                                }
                            } else {
                                null
                            },
                            onExport = if (meta.isCustom) {
                                {
                                    pendingExportDict = meta.key to meta.name
                                    exportCsvLauncher.launch("${meta.name}.csv")
                                }
                            } else {
                                null
                            },
                            onDelete = if (meta.isCustom) {
                                { deletingBook = meta }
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

    // Import format guide dialog
    if (showImportGuide) {
        AlertDialog(
            onDismissRequest = { showImportGuide = false },
            title = { Text("导入自定义词书") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("支持以下纯文本离线格式：", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text("• JSON：兼容 desktop-word-helper 词书数组（含 word / us / uk / trans / sentences / exam）", style = MaterialTheme.typography.bodySmall)
                    Text("• CSV / TSV / TXT：支持 2–5 列，自动识别逗号或 Tab 分隔（释义内含逗号也安全）", style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "示例：abandon, /əˈbændən/, v. 放弃, He abandoned it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showImportGuide = false
                        importLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
                    },
                ) {
                    Text("选择文件")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportGuide = false }) { Text("取消") }
            },
        )
    }

    // Delete custom book confirmation dialog
    deletingBook?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingBook = null },
            title = { Text("确认删除词库「${target.name}」？") },
            text = { Text("将永久移除该自定义词书中的 ${target.totalCount} 个词条（个人学习记录会保留）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingBook = null
                        scope.launch {
                            withContext(Dispatchers.IO) { container.wordRepository.deleteCustomBook(target.key) }
                            if (settings.dictKey == target.key) {
                                container.coordinator.switchDict("CET4")
                            }
                            reloadTick++
                            Toast.makeText(context, "已删除「${target.name}」", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("确认删除", color = Color(0xFFE5484D))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingBook = null }) { Text("取消") }
            },
        )
    }

    // Rename custom book dialog
    renamingBook?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingBook = null },
            title = { Text("重命名自定义词库") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("词库名称") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextName = renameText.trim()
                        if (nextName.isNotEmpty()) {
                            renamingBook = null
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    container.wordRepository.renameCustomBook(target.key, nextName)
                                }
                                if (settings.dictKey == target.key) {
                                    container.coordinator.refreshAfterExternalDataChange()
                                }
                                reloadTick++
                            }
                        }
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingBook = null }) { Text("取消") }
            },
        )
    }

    // Dictionary / Virtual collection word list browser dialog
    browsingDict?.let { (dictKey, dictTitle) ->
        DictWordListDialog(
            container = container,
            dictKey = dictKey,
            dictTitle = dictTitle,
            preferUk = settings.accent == Accent.UK,
            onDismiss = { browsingDict = null },
            onInspectWord = { w -> inspectedWord = w },
            onJumpWord = { w ->
                scope.launch {
                    container.coordinator.jumpToWord(w)
                    Toast.makeText(context, "已定位到「${w.word}」", Toast.LENGTH_SHORT).show()
                    browsingDict = null
                }
            },
        )
    }

    // Word detail inspector dialog (from search results or word list browser)
    inspectedWord?.let { word ->
        WordInspectorDialog(
            container = container,
            word = word,
            hidePron = settings.hidePron,
            onDismiss = { inspectedWord = null },
            onJumpToBar = {
                scope.launch {
                    container.coordinator.jumpToWord(word)
                    Toast.makeText(context, "悬浮条已定位到「${word.word}」", Toast.LENGTH_SHORT).show()
                    inspectedWord = null
                }
            },
        )
    }
}

@Composable
private fun DictCard(
    meta: DictMeta,
    selected: Boolean,
    onSelect: () -> Unit,
    onBrowse: () -> Unit,
    onRename: (() -> Unit)?,
    onExport: (() -> Unit)?,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "浏览词表",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onBrowse)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onRename != null) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "重命名",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable(onClick = onRename),
                        )
                    }
                    if (onExport != null) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "导出",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable(onClick = onExport),
                        )
                    }
                    if (onDelete != null) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除",
                            tint = Color(0xFFE5484D),
                            modifier = Modifier
                                .size(17.dp)
                                .clickable(onClick = onDelete),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchWordRow(
    word: WordEntry,
    preferUk: Boolean,
    onClick: () -> Unit,
    onSpeak: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word.word, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    val ph = word.primaryPhonetic(preferUk = preferUk)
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
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clickable(onClick = onSpeak),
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

@Composable
private fun DictWordListDialog(
    container: AppContainer,
    dictKey: String,
    dictTitle: String,
    preferUk: Boolean,
    onDismiss: () -> Unit,
    onInspectWord: (WordEntry) -> Unit,
    onJumpWord: (WordEntry) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var words by remember(dictKey) { mutableStateOf<List<WordEntry>>(emptyList()) }
    var progressMap by remember(dictKey) { mutableStateOf<Map<String, WordProgress>>(emptyMap()) }
    var filterQuery by remember(dictKey) { mutableStateOf("") }
    var pageLimit by remember(dictKey) { mutableIntStateOf(120) }
    var hasMore by remember(dictKey) { mutableStateOf(false) }

    suspend fun reload() {
        val (loaded, progress) = withContext(Dispatchers.IO) {
            val w = if (filterQuery.isBlank()) {
                container.wordRepository.getWordsForDict(dictKey, limit = pageLimit + 1, offset = 0)
            } else {
                container.wordRepository.searchWords(filterQuery, dictKey = dictKey, limit = 120)
            }
            val p = container.wordRepository.getAllProgress().associateBy { it.wordLower }
            w to p
        }
        hasMore = filterQuery.isBlank() && loaded.size > pageLimit
        words = if (hasMore) loaded.take(pageLimit) else loaded
        progressMap = progress
    }

    LaunchedEffect(dictKey, pageLimit, filterQuery) {
        if (filterQuery.isNotBlank()) delay(180L)
        reload()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$dictTitle（${words.size}${if (hasMore) "+" else ""} 词）", fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    singleLine = true,
                    placeholder = { Text("在此词本内筛选...") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (words.isEmpty()) {
                    Text(
                        text = "暂无匹配词条",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(words, key = { it.id }) { word ->
                            val prog = progressMap[word.wordLower]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    .clickable { onInspectWord(word) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(word.word, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        val badge = when (prog?.mastery) {
                                            MasteryStatus.KNOWN -> "熟"
                                            MasteryStatus.UNKNOWN -> "生"
                                            else -> null
                                        }
                                        if (badge != null) {
                                            Text(
                                                text = badge,
                                                fontSize = 10.sp,
                                                color = if (prog?.mastery == MasteryStatus.KNOWN) Color(0xFF0FA968) else Color(0xFFE5484D),
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        if (prog?.isFavorite == true) {
                                            Text("★", fontSize = 11.sp, color = Color(0xFFF5A623))
                                        }
                                    }
                                    val ph = word.primaryPhonetic(preferUk)
                                    Text(
                                        text = if (ph.isNotBlank()) "/$ph/ ${word.summaryTrans()}" else word.summaryTrans(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onJumpWord(word) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Rounded.MyLocation, contentDescription = "定位到悬浮条", modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val next = if (prog?.mastery == MasteryStatus.KNOWN) MasteryStatus.NEW else MasteryStatus.KNOWN
                                            container.coordinator.markMastery(word.wordLower, next)
                                            reload()
                                        }
                                    },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "切换认识",
                                        tint = if (prog?.mastery == MasteryStatus.KNOWN) Color(0xFF0FA968) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                        if (hasMore) {
                            item {
                                TextButton(
                                    onClick = { pageLimit += 120 },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("加载更多词条...")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun WordInspectorDialog(
    container: AppContainer,
    word: WordEntry,
    hidePron: Boolean,
    onDismiss: () -> Unit,
    onJumpToBar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var progress by remember(word.wordLower) { mutableStateOf<WordProgress?>(null) }

    LaunchedEffect(word.wordLower) {
        progress = withContext(Dispatchers.IO) { container.wordRepository.getProgress(word.wordLower) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(word.word, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    text = when (progress?.mastery) {
                        MasteryStatus.KNOWN -> "已认识"
                        MasteryStatus.UNKNOWN -> "不熟悉"
                        else -> "未学"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!hidePron) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { container.coordinator.speakText(word.word, Accent.US) },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (word.usPhonetic.isNotBlank()) "US /${word.usPhonetic}/" else "美音 🔊", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { container.coordinator.speakText(word.word, Accent.UK) },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (word.ukPhonetic.isNotBlank()) "UK /${word.ukPhonetic}/" else "英音 🔊", fontSize = 12.sp)
                        }
                    }
                }
                word.trans.forEach { tr ->
                    Row {
                        if (tr.pos.isNotBlank()) {
                            Text(
                                text = "${tr.pos}. ",
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 13.sp,
                            )
                        }
                        Text(tr.tran, fontSize = 14.sp)
                    }
                }
                word.sentences.forEach { s ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .clickable(enabled = !hidePron) { container.coordinator.speakText(s.en) }
                            .padding(8.dp),
                    ) {
                        Text(s.en, fontSize = 12.5.sp)
                        if (s.cn.isNotBlank()) {
                            Text(s.cn, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                word.exams.forEach { ex ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                            .clickable(enabled = !hidePron) { container.coordinator.speakText(ex.en) }
                            .padding(8.dp),
                    ) {
                        Text(ex.en, fontSize = 12.5.sp)
                        if (ex.src.isNotBlank()) {
                            Text("真题 · ${ex.src}", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                // Quick mastery & favorite toggles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = progress?.mastery == MasteryStatus.KNOWN,
                        onClick = {
                            scope.launch {
                                val next = if (progress?.mastery == MasteryStatus.KNOWN) MasteryStatus.NEW else MasteryStatus.KNOWN
                                container.coordinator.markMastery(word.wordLower, next)
                                progress = withContext(Dispatchers.IO) { container.wordRepository.getProgress(word.wordLower) }
                            }
                        },
                        label = { Text("认识") },
                    )
                    FilterChip(
                        selected = progress?.mastery == MasteryStatus.UNKNOWN,
                        onClick = {
                            scope.launch {
                                val next = if (progress?.mastery == MasteryStatus.UNKNOWN) MasteryStatus.NEW else MasteryStatus.UNKNOWN
                                container.coordinator.markMastery(word.wordLower, next)
                                progress = withContext(Dispatchers.IO) { container.wordRepository.getProgress(word.wordLower) }
                            }
                        },
                        label = { Text("不熟悉") },
                    )
                    FilterChip(
                        selected = progress?.isFavorite == true,
                        onClick = {
                            scope.launch {
                                container.coordinator.toggleFavorite(word.wordLower)
                                progress = withContext(Dispatchers.IO) { container.wordRepository.getProgress(word.wordLower) }
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (progress?.isFavorite == true) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("收藏") },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onJumpToBar) { Text("定位到悬浮条") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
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
