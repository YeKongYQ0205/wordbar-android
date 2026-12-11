package io.github.wordbar.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.Accent
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.WordListScaffold
import io.github.wordbar.ui.components.WordbookPickerSheet
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays all learned words grouped by learned date descending, with optional multi-date filtering.
 */
@Composable
fun AllLearnedScreen(
    container: AppContainer,
    selectedDates: Set<String>,
    onOpenDateFilter: () -> Unit,
    onClearDateFilter: () -> Unit,
    onBack: () -> Unit,
    onNavigateToWordDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val settings by container.coordinator.settings.collectAsState()
    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())
    val totalLearnedSignal by remember(container) {
        container.wordRepository.observeLearnedWordCount()
    }.collectAsState(initial = 0)

    val today = rememberCurrentLocalDate()
    var learnedPairs by remember { mutableStateOf<List<Pair<String, WordEntry>>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var pickerTarget by remember { mutableStateOf<WordEntry?>(null) }

    LaunchedEffect(container, selectedDates, totalLearnedSignal) {
        isLoading = true
        learnedPairs = withContext(Dispatchers.IO) {
            val targetDates = if (selectedDates.isEmpty()) {
                container.wordRepository.getLearnedDateCounts()
                    .mapTo(LinkedHashSet()) { it.dateKey }
            } else {
                selectedDates
            }
            if (targetDates.isEmpty()) {
                emptyList()
            } else {
                container.wordRepository.getLearnedWordsByDates(targetDates)
            }
        }
        isLoading = false
    }

    val sections = remember(learnedPairs, today) {
        buildLearnedDateSections(pairs = learnedPairs, today = today)
    }

    WordListScaffold(
        title = "全部已学",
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
        subHeaderTrailing = {
            if (selectedDates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .bounceClickable(pressedScale = 0.94f, onClick = onOpenDateFilter)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "按日期筛选",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .bounceClickable(pressedScale = 0.94f, onClick = onOpenDateFilter)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "已选 ${selectedDates.size} 天",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .bounceClickable(pressedScale = 0.90f, onClick = onClearDateFilter),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除日期筛选",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
        emptyText = when {
            isLoading -> ""
            selectedDates.isNotEmpty() -> "所选日期暂无已学单词"
            else -> "暂无已学单词"
        },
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
