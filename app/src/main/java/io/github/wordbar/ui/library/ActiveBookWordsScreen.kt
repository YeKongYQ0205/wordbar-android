package io.github.wordbar.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.Accent
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.WordListScaffold
import io.github.wordbar.ui.components.WordListSection
import io.github.wordbar.ui.components.WordbookPickerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays all words in the currently active dictionary sorted alphabetically A–Z.
 */
@Composable
fun ActiveBookWordsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onNavigateToWordDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val settings by container.coordinator.settings.collectAsState()
    val snapshot by container.coordinator.snapshot.collectAsState()

    val activeBookProgress by remember(container, settings.dictKey) {
        container.wordRepository.observeActiveBookProgress(settings.dictKey)
    }.collectAsState(initial = null)
    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())

    val effectiveDictKey = activeBookProgress?.dictKey ?: settings.dictKey
    val title = activeBookProgress?.dictName?.takeIf { it.isNotBlank() }
        ?: snapshot.dictName.ifBlank { "在学词书" }

    var words by remember { mutableStateOf<List<WordEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var pickerTarget by remember { mutableStateOf<WordEntry?>(null) }

    LaunchedEffect(container, effectiveDictKey) {
        isLoading = true
        words = withContext(Dispatchers.IO) {
            container.wordRepository.getActiveBookWordsAlphabetical(effectiveDictKey)
        }
        isLoading = false
    }

    val sections = remember(words) {
        if (words.isEmpty()) emptyList() else listOf(WordListSection(headerTitle = null, words = words))
    }

    WordListScaffold(
        title = title,
        sections = sections,
        favoriteLowers = favoriteLowers,
        preferUk = settings.accent == Accent.UK,
        hidePron = settings.hidePron,
        onBack = onBack,
        onSpeak = { entry ->
            speakLibraryWord(context, container, settings.hidePron, entry.word)
        },
        onStarClick = { entry ->
            container.appScope.launch {
                container.coordinator.toggleFavorite(entry.wordLower)
            }
        },
        onStarLongClick = { entry ->
            pickerTarget = entry
        },
        onOpenDetail = { entry ->
            onNavigateToWordDetail(entry.wordLower)
        },
        emptyText = if (isLoading) "" else "当前词书暂无单词",
    )

    pickerTarget?.let { target ->
        WordbookPickerSheet(
            wordLower = target.wordLower,
            displayWord = target.word,
            container = container,
            onDismiss = { pickerTarget = null },
        )
    }
}
