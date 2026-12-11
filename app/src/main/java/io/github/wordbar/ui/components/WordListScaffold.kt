package io.github.wordbar.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.WordEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Input section for [WordListScaffold], supporting both flat (`headerTitle = null`) and grouped lists.
 */
data class WordListSection(
    val headerTitle: String? = null,
    val words: List<WordEntry>,
)

/**
 * Flattened row item rendered inside [WordListScaffold]'s `LazyColumn`.
 */
sealed interface WordListRow {
    val stableKey: String

    data class Header(
        val title: String,
        override val stableKey: String,
    ) : WordListRow

    data class Word(
        val entry: WordEntry,
        val sectionIndex: Int,
        override val stableKey: String,
    ) : WordListRow
}

/**
 * Result of flattening [WordListSection]s, including exact 0-based `LazyColumn` jump targets.
 */
data class MappedWordList(
    val rows: List<WordListRow>,
    val firstRowIndexByWordLower: Map<String, Int>,
    val totalWordCount: Int,
)

/**
 * Pure-Kotlin mapper converting sectioned word lists into stable `LazyColumn` rows and ranked search suggestions.
 */
object WordListRowMapper {

    fun flatten(sections: List<WordListSection>): MappedWordList {
        val rows = mutableListOf<WordListRow>()
        val firstRowIndexByWordLower = HashMap<String, Int>()
        val usedKeys = HashSet<String>()
        var totalWordCount = 0

        sections.forEachIndexed { sectionIndex, section ->
            if (section.words.isEmpty()) return@forEachIndexed

            val headerTitle = section.headerTitle
            if (!headerTitle.isNullOrBlank()) {
                val headerKey = allocateUniqueKey("hdr_$sectionIndex", usedKeys)
                rows += WordListRow.Header(title = headerTitle, stableKey = headerKey)
            }

            section.words.forEach { entry ->
                val normalizedLower = normalizeWordLower(entry)
                val rowIndex = rows.size
                val wordKey = allocateUniqueKey(
                    baseKey = "w_${sectionIndex}_${entry.id}_$normalizedLower",
                    usedKeys = usedKeys,
                )
                rows += WordListRow.Word(
                    entry = entry,
                    sectionIndex = sectionIndex,
                    stableKey = wordKey,
                )
                if (normalizedLower.isNotEmpty() && !firstRowIndexByWordLower.containsKey(normalizedLower)) {
                    firstRowIndexByWordLower[normalizedLower] = rowIndex
                }
                totalWordCount += 1
            }
        }

        return MappedWordList(
            rows = rows,
            firstRowIndexByWordLower = firstRowIndexByWordLower,
            totalWordCount = totalWordCount,
        )
    }

    fun filterSuggestions(
        sections: List<WordListSection>,
        query: String,
        limit: Int = 50,
    ): List<WordEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || limit <= 0) return emptyList()

        val lower = trimmed.lowercase()
        val seenWordLowers = HashSet<String>()
        val rankedHits = mutableListOf<RankedSuggestion>()

        sections.forEach { section ->
            section.words.forEach { entry ->
                val wordKey = normalizeWordLower(entry)
                if (wordKey.isEmpty() || wordKey in seenWordLowers) return@forEach

                val rank = matchRank(
                    wordLower = wordKey,
                    entry = entry,
                    trimmedQuery = trimmed,
                    lowerQuery = lower,
                )
                if (rank >= 0) {
                    seenWordLowers.add(wordKey)
                    rankedHits += RankedSuggestion(entry = entry, rank = rank)
                }
            }
        }

        return rankedHits
            .sortedBy { it.rank }
            .take(limit)
            .map { it.entry }
    }

    private fun matchRank(
        wordLower: String,
        entry: WordEntry,
        trimmedQuery: String,
        lowerQuery: String,
    ): Int = when {
        wordLower == lowerQuery -> 0
        wordLower.startsWith(lowerQuery) -> 1
        wordLower.contains(lowerQuery) -> 2
        entry.trans.any { it.tran.contains(trimmedQuery, ignoreCase = true) } -> 3
        else -> -1
    }

    private fun allocateUniqueKey(baseKey: String, usedKeys: MutableSet<String>): String {
        if (usedKeys.add(baseKey)) return baseKey
        var suffix = 1
        while (true) {
            val candidate = "${baseKey}_$suffix"
            if (usedKeys.add(candidate)) return candidate
            suffix += 1
        }
    }

    private data class RankedSuggestion(
        val entry: WordEntry,
        val rank: Int,
    )
}

private fun normalizeWordLower(entry: WordEntry): String {
    return entry.wordLower.trim().lowercase().ifEmpty { entry.word.trim().lowercase() }
}

private data class PendingWordJump(
    val targetIndex: Int,
    val nonce: Int,
)

private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

/**
 * Shared minimalist word-list scaffold supporting in-list search jump with 1.2s highlight fade,
 * global definition eye toggle, inline row expansion, pronunciation, star/wordbook actions, and detail navigation.
 */
@Composable
fun WordListScaffold(
    title: String,
    sections: List<WordListSection>,
    favoriteLowers: Set<String>,
    preferUk: Boolean,
    hidePron: Boolean,
    onBack: () -> Unit,
    onSpeak: (WordEntry) -> Unit,
    onStarClick: (WordEntry) -> Unit,
    onStarLongClick: (WordEntry) -> Unit,
    onOpenDetail: (WordEntry) -> Unit,
    modifier: Modifier = Modifier,
    titleContent: (@Composable () -> Unit)? = null,
    subHeaderTrailing: (@Composable () -> Unit)? = null,
    extraTopBarAction: (@Composable () -> Unit)? = null,
    allStarredOverride: Boolean = false,
    emptyText: String = "暂无单词",
) {
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }

    val mapped = remember(sections) { WordListRowMapper.flatten(sections) }

    var showAllDefinitions by rememberSaveable { mutableStateOf(false) }
    var expandedWordLowers by rememberSaveable(stateSaver = StringSetSaver) {
        mutableStateOf(emptySet())
    }
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    var highlightedWordLower by remember { mutableStateOf<String?>(null) }
    var highlightNonce by remember { mutableIntStateOf(0) }
    var pendingJump by remember { mutableStateOf<PendingWordJump?>(null) }

    val trimmedQuery = searchQuery.trim()
    val suggestions = remember(isSearching, sections, trimmedQuery) {
        if (!isSearching || trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            WordListRowMapper.filterSuggestions(sections = sections, query = trimmedQuery)
        }
    }

    fun closeSearch() {
        isSearching = false
        searchQuery = ""
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    fun handleSuggestionClick(word: WordEntry) {
        val wordKey = normalizeWordLower(word)
        closeSearch()
        if (wordKey.isEmpty()) return

        expandedWordLowers = expandedWordLowers + wordKey
        val targetIndex = mapped.firstRowIndexByWordLower[wordKey] ?: return
        val nextNonce = highlightNonce + 1
        highlightNonce = nextNonce
        highlightedWordLower = wordKey
        pendingJump = PendingWordJump(targetIndex = targetIndex, nonce = nextNonce)
    }

    BackHandler(enabled = isSearching) {
        closeSearch()
    }

    LaunchedEffect(isSearching) {
        if (isSearching) {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(pendingJump?.nonce) {
        val jump = pendingJump ?: return@LaunchedEffect
        try {
            if (jump.targetIndex in mapped.rows.indices) {
                listState.animateScrollToItem(jump.targetIndex)
            }
        } catch (_: CancellationException) {
            // User touch/drag interrupts animateScrollToItem via MutatorMutex; rethrow only if this effect was cancelled.
            coroutineContext.ensureActive()
        }
        delay(1200L)
        if (highlightNonce == jump.nonce) {
            highlightedWordLower = null
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            if (!isSearching) {
                WordListNormalTopBar(
                    title = title,
                    titleContent = titleContent,
                    showAllDefinitions = showAllDefinitions,
                    extraTopBarAction = extraTopBarAction,
                    onBack = onBack,
                    onOpenSearch = { isSearching = true },
                    onToggleShowAll = { showAllDefinitions = !showAllDefinitions },
                )
            } else {
                WordListSearchTopBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    focusRequester = searchFocusRequester,
                    onClear = {
                        searchQuery = ""
                        searchFocusRequester.requestFocus()
                        keyboardController?.show()
                    },
                    onCancel = ::closeSearch,
                    onSearchAction = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                )
            }

            WordListSubHeader(
                totalWordCount = mapped.totalWordCount,
                trailing = subHeaderTrailing,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                if (mapped.rows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = emptyText,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(
                            items = mapped.rows,
                            key = { it.stableKey },
                            contentType = { row ->
                                when (row) {
                                    is WordListRow.Header -> "header"
                                    is WordListRow.Word -> "word"
                                }
                            },
                        ) { row ->
                            when (row) {
                                is WordListRow.Header -> {
                                    WordListHeaderRow(title = row.title)
                                }
                                is WordListRow.Word -> {
                                    val entry = row.entry
                                    val wordKey = normalizeWordLower(entry)
                                    val isIndividuallyExpanded = wordKey in expandedWordLowers
                                    val isExpanded = showAllDefinitions || isIndividuallyExpanded
                                    val isHighlighted = highlightedWordLower == wordKey
                                    val isStarred = allStarredOverride || wordKey in favoriteLowers

                                    WordListItemRow(
                                        entry = entry,
                                        isExpanded = isExpanded,
                                        isIndividuallyActive = isIndividuallyExpanded || isHighlighted,
                                        isHighlighted = isHighlighted,
                                        isStarred = isStarred,
                                        preferUk = preferUk,
                                        hidePron = hidePron,
                                        onToggleExpand = {
                                            expandedWordLowers = if (isIndividuallyExpanded) {
                                                expandedWordLowers - wordKey
                                            } else {
                                                expandedWordLowers + wordKey
                                            }
                                        },
                                        onSpeak = { onSpeak(entry) },
                                        onStarClick = { onStarClick(entry) },
                                        onStarLongClick = { onStarLongClick(entry) },
                                        onOpenDetail = { onOpenDetail(entry) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (isSearching && trimmedQuery.isNotEmpty()) {
                    WordListSuggestionsOverlay(
                        suggestions = suggestions,
                        onSelectSuggestion = ::handleSuggestionClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun WordListNormalTopBar(
    title: String,
    titleContent: (@Composable () -> Unit)?,
    showAllDefinitions: Boolean,
    extraTopBarAction: (@Composable () -> Unit)?,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleShowAll: () -> Unit,
) {
    CenteredTopBarLayout(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .height(48.dp),
        leading = {
            Box(
                modifier = Modifier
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
        },
        center = {
            if (titleContent != null) {
                titleContent()
            } else {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                extraTopBarAction?.invoke()
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .bounceClickable(pressedScale = 0.90f, onClick = onOpenSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "搜索词表",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .bounceClickable(pressedScale = 0.90f, onClick = onToggleShowAll),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (showAllDefinitions) {
                            Icons.Rounded.Visibility
                        } else {
                            Icons.Rounded.VisibilityOff
                        },
                        contentDescription = if (showAllDefinitions) "隐藏全部释义" else "显示全部释义",
                        tint = if (showAllDefinitions) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
    )
}

@Composable
private fun CenteredTopBarLayout(
    leading: @Composable () -> Unit,
    center: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            Box(contentAlignment = Alignment.CenterStart) { leading() }
            Box(contentAlignment = Alignment.Center) { center() }
            Box(contentAlignment = Alignment.CenterEnd) { trailing() }
        },
    ) { measurables, constraints ->
        val totalWidth = constraints.maxWidth
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val leadingPlaceable = measurables[0].measure(looseConstraints)
        val trailingPlaceable = measurables[2].measure(looseConstraints)
        val gapPx = 8.dp.roundToPx()
        val maxCenterWidth = (totalWidth - leadingPlaceable.width - trailingPlaceable.width - gapPx * 2)
            .coerceAtLeast(0)
        val centerPlaceable = measurables[1].measure(
            looseConstraints.copy(maxWidth = maxCenterWidth),
        )
        val layoutHeight = maxOf(
            constraints.minHeight,
            leadingPlaceable.height,
            centerPlaceable.height,
            trailingPlaceable.height,
        )

        layout(totalWidth, layoutHeight) {
            leadingPlaceable.placeRelative(
                x = 0,
                y = (layoutHeight - leadingPlaceable.height) / 2,
            )
            trailingPlaceable.placeRelative(
                x = totalWidth - trailingPlaceable.width,
                y = (layoutHeight - trailingPlaceable.height) / 2,
            )
            val minCenterX = leadingPlaceable.width + gapPx
            val maxCenterX = (totalWidth - trailingPlaceable.width - gapPx - centerPlaceable.width)
                .coerceAtLeast(minCenterX)
            val idealCenterX = (totalWidth - centerPlaceable.width) / 2
            centerPlaceable.placeRelative(
                x = idealCenterX.coerceIn(minCenterX, maxCenterX),
                y = (layoutHeight - centerPlaceable.height) / 2,
            )
        }
    }
}

@Composable
private fun WordListSearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onClear: () -> Unit,
    onCancel: () -> Unit,
    onSearchAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    decorationBox = { innerTextField ->
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索词表内单词",
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    },
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .bounceClickable(pressedScale = 0.90f, onClick = onClear),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        Text(
            text = "取消",
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .bounceClickable(pressedScale = 0.94f, onClick = onCancel)
                .padding(horizontal = 6.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun WordListSubHeader(
    totalWordCount: Int,
    trailing: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            )
            Text(
                text = "$totalWordCount 词",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun WordListHeaderRow(
    title: String,
) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun WordListItemRow(
    entry: WordEntry,
    isExpanded: Boolean,
    isIndividuallyActive: Boolean,
    isHighlighted: Boolean,
    isStarred: Boolean,
    preferUk: Boolean,
    hidePron: Boolean,
    onToggleExpand: () -> Unit,
    onSpeak: () -> Unit,
    onStarClick: () -> Unit,
    onStarLongClick: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val bgTarget = when {
        isHighlighted -> MaterialTheme.colorScheme.primaryContainer
        isIndividuallyActive -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    val rowBackground by animateColorAsState(
        targetValue = bgTarget,
        animationSpec = tween(durationMillis = if (isHighlighted) 200 else 320),
        label = "word_list_row_bg",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .bounceClickable(
                pressedScale = 0.99f,
                hapticFeedback = false,
                onClick = onToggleExpand,
            )
            .animateContentSize(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ),
    ) {
        if (!isExpanded) {
            Text(
                text = entry.word,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            )
        } else {
            val phonetic = remember(entry, preferUk) { entry.primaryPhonetic(preferUk) }
            val meaning = remember(entry) { entry.summaryTrans() }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.word,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isIndividuallyActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!hidePron && phonetic.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "/$phonetic/",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hidePron) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .bounceClickable(pressedScale = 0.88f, onClick = onSpeak),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "朗读 ${entry.word}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (meaning.isNotBlank()) {
                        Text(
                            text = meaning,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    AnimatedStarButton(
                        isStarred = isStarred,
                        onClick = onStarClick,
                        onLongClick = onStarLongClick,
                        iconSize = 20.dp,
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .bounceClickable(pressedScale = 0.88f, onClick = onOpenDetail),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "查看释义详情",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun WordListSuggestionsOverlay(
    suggestions: List<WordEntry>,
    onSelectSuggestion: (WordEntry) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        if (suggestions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "未找到相关单词",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(
                    items = suggestions,
                    key = { word -> "sug_${normalizeWordLower(word)}" },
                ) { word ->
                    WordListSuggestionRow(
                        entry = word,
                        onClick = { onSelectSuggestion(word) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WordListSuggestionRow(
    entry: WordEntry,
    onClick: () -> Unit,
) {
    val meaning = remember(entry) { entry.summaryTrans() }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .bounceClickable(pressedScale = 0.985f, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = entry.word,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
            if (meaning.isNotBlank()) {
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = meaning,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline(),
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
    }
}
