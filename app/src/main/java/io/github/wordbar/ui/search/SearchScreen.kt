package io.github.wordbar.ui.search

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.AnimatedStarButton
import io.github.wordbar.ui.components.WordbookPickerSheet
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SearchPickerTarget(
    val wordLower: String,
    val displayWord: String,
)

/**
 * Full-screen word search page with search history, 150ms debounced suggestions, and favorite toggles.
 */
@Composable
fun SearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onNavigateToWordDetail: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())

    val history by remember(container) {
        container.wordRepository.observeSearchHistory()
    }.collectAsState(initial = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<WordEntry>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearchedOnce by remember { mutableStateOf(false) }
    var pickerTarget by remember { mutableStateOf<SearchPickerTarget?>(null) }

    LaunchedEffect(Unit) {
        if (query.isEmpty()) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val trimmedQuery = query.trim()

    LaunchedEffect(trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            searchResults = emptyList()
            isSearching = false
            hasSearchedOnce = false
            return@LaunchedEffect
        }
        isSearching = true
        delay(150L)
        val hits = withContext(Dispatchers.IO) {
            container.wordRepository.searchWords(trimmedQuery, dictKey = null, limit = 50)
        }
        searchResults = hits
        isSearching = false
        hasSearchedOnce = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                            .focusRequester(focusRequester),
                        decorationBox = { innerTextField ->
                            if (query.isEmpty()) {
                                Text(
                                    text = "输入要查询的英文或中文",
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
                                focusRequester.requestFocus()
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

            Text(
                text = "取消",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .bounceClickable(pressedScale = 0.94f) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onBack()
                    }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }

        if (trimmedQuery.isEmpty()) {
            if (history.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "搜索历史",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "清空",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .bounceClickable(pressedScale = 0.94f) {
                                container.appScope.launch {
                                    container.wordRepository.clearSearchHistory()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(
                        items = history,
                        key = { (item, _) -> "hist_${item.wordLower}" },
                    ) { (item, entry) ->
                        val wordLower = entry?.wordLower ?: item.wordLower
                        val displayWord = entry?.word ?: item.displayWord
                        val meaning = entry?.summaryTrans().orEmpty()
                        SearchWordRow(
                            word = displayWord,
                            meaning = meaning,
                            isStarred = wordLower in favoriteLowers,
                            onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                if (entry != null) {
                                    container.appScope.launch {
                                        container.wordRepository.recordSearchHistory(entry)
                                    }
                                }
                                onNavigateToWordDetail(wordLower)
                            },
                            onToggleStar = {
                                container.appScope.launch {
                                    container.coordinator.toggleFavorite(wordLower)
                                }
                            },
                            onLongPressStar = {
                                pickerTarget = SearchPickerTarget(
                                    wordLower = wordLower,
                                    displayWord = displayWord,
                                )
                            },
                        )
                    }
                }
            }
        } else {
            if (hasSearchedOnce && searchResults.isEmpty() && !isSearching) {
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
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(
                        items = searchResults,
                        key = { word -> "res_${word.wordLower}" },
                    ) { word ->
                        SearchWordRow(
                            word = word.word,
                            meaning = word.summaryTrans(),
                            isStarred = word.wordLower in favoriteLowers,
                            onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                container.appScope.launch {
                                    container.wordRepository.recordSearchHistory(word)
                                }
                                onNavigateToWordDetail(word.wordLower)
                            },
                            onToggleStar = {
                                container.appScope.launch {
                                    container.coordinator.toggleFavorite(word.wordLower)
                                }
                            },
                            onLongPressStar = {
                                pickerTarget = SearchPickerTarget(
                                    wordLower = word.wordLower,
                                    displayWord = word.word,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    pickerTarget?.let { target ->
        WordbookPickerSheet(
            wordLower = target.wordLower,
            displayWord = target.displayWord,
            container = container,
            onDismiss = { pickerTarget = null },
        )
    }
}

@Composable
private fun SearchWordRow(
    word: String,
    meaning: String,
    isStarred: Boolean,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onLongPressStar: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .bounceClickable(pressedScale = 0.985f, onClick = onClick)
            .padding(start = 20.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = word,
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
        Spacer(modifier = Modifier.width(8.dp))
        AnimatedStarButton(
            isStarred = isStarred,
            onClick = onToggleStar,
            onLongClick = onLongPressStar,
        )
    }
}
