package io.github.wordbar.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.Accent
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.ui.components.WordListScaffold
import io.github.wordbar.ui.components.WordListSection
import io.github.wordbar.ui.components.WordbookPickerSheet
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays all words inside a wordbook (default 生词本 or a custom user wordbook).
 */
@Composable
fun WordbookDetailScreen(
    bookId: String,
    container: AppContainer,
    onBack: () -> Unit,
    onNavigateToWordDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val settings by container.coordinator.settings.collectAsState()
    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())
    val wordbooks by remember(container) {
        container.wordRepository.observeWordbooks()
    }.collectAsState(initial = emptyList())
    val wordsState by remember(container, bookId) {
        container.wordRepository.observeWordsInWordbook(bookId)
    }.collectAsState(initial = null)

    val bookMeta = remember(wordbooks, bookId) {
        wordbooks.firstOrNull { it.id == bookId }
    }
    val isDefaultBook = bookId == WordbookIds.DEFAULT_VOCAB || (bookMeta?.isDefault == true)
    val title = bookMeta?.name ?: if (isDefaultBook) WordbookIds.DEFAULT_VOCAB_NAME else "单词本"

    val isLoading = wordsState == null
    val words = wordsState.orEmpty()
    val sections = remember(words) {
        if (words.isEmpty()) emptyList() else listOf(WordListSection(headerTitle = null, words = words))
    }
    val existingWordLowers = remember(words) {
        words.mapTo(HashSet()) { it.wordLower.trim().lowercase() }
    }

    var pickerTarget by remember { mutableStateOf<WordEntry?>(null) }
    var showAddWordSheet by remember { mutableStateOf(false) }

    WordListScaffold(
        title = title,
        sections = sections,
        favoriteLowers = favoriteLowers,
        preferUk = settings.accent == Accent.UK,
        hidePron = settings.hidePron,
        allStarredOverride = !isDefaultBook,
        onBack = onBack,
        onSpeak = { entry ->
            speakLibraryWord(context, container, settings.hidePron, entry.word)
        },
        onStarClick = { entry ->
            if (isDefaultBook) {
                container.appScope.launch {
                    container.coordinator.toggleFavorite(entry.wordLower)
                }
            } else {
                container.appScope.launch(Dispatchers.IO) {
                    container.wordRepository.removeWordFromWordbook(bookId, entry.wordLower)
                }
            }
        },
        onStarLongClick = { entry ->
            pickerTarget = entry
        },
        onOpenDetail = { entry ->
            onNavigateToWordDetail(entry.wordLower)
        },
        extraTopBarAction = if (!isDefaultBook) {
            {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .bounceClickable(pressedScale = 0.90f) { showAddWordSheet = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "添加单词",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        } else {
            null
        },
        emptyText = if (isLoading) "" else "暂无收录单词",
    )

    pickerTarget?.let { target ->
        WordbookPickerSheet(
            wordLower = target.wordLower,
            displayWord = target.word,
            container = container,
            onDismiss = { pickerTarget = null },
        )
    }

    if (showAddWordSheet && !isDefaultBook) {
        AddWordsToWordbookSheet(
            bookId = bookId,
            bookName = title,
            existingWordLowers = existingWordLowers,
            container = container,
            onDismiss = { showAddWordSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddWordsToWordbookSheet(
    bookId: String,
    bookName: String,
    existingWordLowers: Set<String>,
    container: AppContainer,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<WordEntry>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }

    val trimmedQuery = query.trim()

    LaunchedEffect(Unit) {
        searchFocusRequester.requestFocus()
        keyboardController?.show()
    }

    LaunchedEffect(trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            searchResults = emptyList()
            isSearching = false
            hasSearched = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(150L)
        searchResults = withContext(Dispatchers.IO) {
            container.wordRepository.searchWords(trimmedQuery, dictKey = null, limit = 50)
        }
        isSearching = false
        hasSearched = true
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
                .imePadding()
                .padding(bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "添加单词",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = bookName,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "完成",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .bounceClickable {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onDismiss()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.background)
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
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                        decorationBox = { innerTextField ->
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索要添加的英文或中文",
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
                            .bounceClickable(pressedScale = 0.90f) {
                                query = ""
                                searchFocusRequester.requestFocus()
                                keyboardController?.show()
                            },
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

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 380.dp),
            ) {
                when {
                    trimmedQuery.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "输入英文或中文搜索词条",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    hasSearched && searchResults.isEmpty() && !isSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "未找到相关单词",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 6.dp),
                        ) {
                            items(
                                items = searchResults,
                                key = { word -> "add_${word.wordLower}" },
                            ) { word ->
                                val lowerKey = word.wordLower.trim().lowercase()
                                val isAdded = lowerKey in existingWordLowers
                                AddWordSearchRow(
                                    entry = word,
                                    isAdded = isAdded,
                                    onToggle = {
                                        container.appScope.launch(Dispatchers.IO) {
                                            if (isAdded) {
                                                container.wordRepository.removeWordFromWordbook(bookId, lowerKey)
                                            } else {
                                                container.wordRepository.addWordToWordbook(bookId, lowerKey)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddWordSearchRow(
    entry: WordEntry,
    isAdded: Boolean,
    onToggle: () -> Unit,
) {
    val meaning = remember(entry) { entry.summaryTrans() }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .bounceClickable(pressedScale = 0.99f, onClick = onToggle)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.word,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meaning.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = meaning,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isAdded) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isAdded) Icons.Rounded.Check else Icons.Rounded.Add,
                    contentDescription = null,
                    tint = if (isAdded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = if (isAdded) "已添加" else "添加",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isAdded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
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
