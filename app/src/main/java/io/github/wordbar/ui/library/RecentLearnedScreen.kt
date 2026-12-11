package io.github.wordbar.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.Accent
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.WordListScaffold
import io.github.wordbar.ui.components.WordListSection
import io.github.wordbar.ui.components.WordbookPickerSheet
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class RecentDayOption(
    val offset: Int,
    val label: String,
    val dateKey: String,
)

/**
 * Displays words learned over the last 3 local days (today, yesterday, 2 days ago) with a top-bar day picker.
 */
@Composable
fun RecentLearnedScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onNavigateToWordDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val settings by container.coordinator.settings.collectAsState()
    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())

    val today = rememberCurrentLocalDate()
    val dayOptions = remember(today) {
        val keys = recentThreeDateKeys(today)
        listOf(
            RecentDayOption(offset = 0, label = "今天", dateKey = keys[0]),
            RecentDayOption(offset = 1, label = "昨天", dateKey = keys[1]),
            RecentDayOption(offset = 2, label = "前天", dateKey = keys[2]),
        )
    }
    val dateKeySet = remember(dayOptions) { dayOptions.mapTo(LinkedHashSet()) { it.dateKey } }

    // Observe count as a lightweight reactive trigger if new words are learned while viewing.
    val recentCountSignal by remember(container, dateKeySet) {
        container.wordRepository.observeRecentLearnedCount(dateKeySet)
    }.collectAsState(initial = 0)

    var selectedOffset by rememberSaveable { mutableIntStateOf(0) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var wordsByDate by remember { mutableStateOf<Map<String, List<WordEntry>>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(true) }
    var pickerTarget by remember { mutableStateOf<WordEntry?>(null) }

    LaunchedEffect(container, dateKeySet, recentCountSignal) {
        isLoading = true
        val pairs = withContext(Dispatchers.IO) {
            container.wordRepository.getLearnedWordsByDates(dateKeySet)
        }
        val grouped = LinkedHashMap<String, MutableList<WordEntry>>()
        for ((dateKey, entry) in pairs) {
            grouped.getOrPut(dateKey) { mutableListOf() }.add(entry)
        }
        wordsByDate = grouped
        isLoading = false
    }

    BackHandler(enabled = dropdownExpanded) {
        dropdownExpanded = false
    }

    val activeDay = dayOptions.getOrElse(selectedOffset) { dayOptions.first() }
    val activeWords = remember(wordsByDate, activeDay.dateKey) {
        wordsByDate[activeDay.dateKey].orEmpty()
    }
    val sections = remember(activeWords) {
        if (activeWords.isEmpty()) emptyList() else listOf(WordListSection(headerTitle = null, words = activeWords))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        WordListScaffold(
            title = activeDay.label,
            titleContent = {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .bounceClickable(pressedScale = 0.94f) {
                            dropdownExpanded = !dropdownExpanded
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = activeDay.label,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Icon(
                        imageVector = if (dropdownExpanded) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                        contentDescription = if (dropdownExpanded) "收起日期选择" else "切换日期",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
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
            emptyText = if (isLoading) "" else "${activeDay.label}暂无已学单词",
        )

        if (dropdownExpanded) {
            RecentDayDropdownOverlay(
                options = dayOptions,
                countsByDate = wordsByDate.mapValues { it.value.size },
                selectedOffset = activeDay.offset,
                onSelect = { offset ->
                    selectedOffset = offset
                    dropdownExpanded = false
                },
                onDismiss = { dropdownExpanded = false },
            )
        }
    }

    pickerTarget?.let { target ->
        WordbookPickerSheet(
            wordLower = target.wordLower,
            displayWord = target.word,
            container = container,
            onDismiss = { pickerTarget = null },
        )
    }
}

@Composable
private fun RecentDayDropdownOverlay(
    options: List<RecentDayOption>,
    countsByDate: Map<String, Int>,
    selectedOffset: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Transparent dismiss zone covering status bar + 60.dp top bar so tapping title or icons closes the menu cleanly.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .statusBarsPadding()
                .height(60.dp),
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                options.forEachIndexed { index, option ->
                    val selected = option.offset == selectedOffset
                    val count = countsByDate[option.dateKey] ?: 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .bounceClickable(pressedScale = 0.99f) { onSelect(option.offset) }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${option.label}  ${count}词",
                            fontSize = 16.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (index < options.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
    }
}
