package io.github.wordbar.ui.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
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
import io.github.wordbar.engine.TtsAvailability
import io.github.wordbar.model.Accent
import io.github.wordbar.model.WordEntry
import io.github.wordbar.ui.components.AnimatedStarButton
import io.github.wordbar.ui.components.WordbookPickerSheet
import io.github.wordbar.ui.components.bounceClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Minimalist word definition page showing only back/star controls, word title, phonetics, and meanings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordDetailScreen(
    wordLower: String,
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val normalizedLower = remember(wordLower) { wordLower.trim().lowercase() }

    val favoriteLowers by remember(container) {
        container.wordRepository.observeDefaultFavoriteLowers()
    }.collectAsState(initial = emptySet())
    val settings by container.coordinator.settings.collectAsState()

    var wordEntry by remember(normalizedLower) { mutableStateOf<WordEntry?>(null) }
    var isLoading by remember(normalizedLower) { mutableStateOf(true) }
    var showWordbookPicker by remember { mutableStateOf(false) }

    LaunchedEffect(normalizedLower) {
        isLoading = true
        wordEntry = if (normalizedLower.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                container.wordRepository.getWordByLower(normalizedLower)
            }
        }
        isLoading = false
    }

    fun speakWord(text: String, accentOverride: Accent? = null) {
        if (settings.hidePron) return
        when (container.speechEngine.availability.value) {
            TtsAvailability.MISSING_ENGLISH_VOICE -> {
                Toast.makeText(context, "缺少英文语音包，请到设置页安装", Toast.LENGTH_SHORT).show()
            }
            TtsAvailability.UNAVAILABLE -> {
                Toast.makeText(context, "当前设备暂不支持系统语音引擎", Toast.LENGTH_SHORT).show()
            }
            TtsAvailability.INITIALIZING, TtsAvailability.READY -> {
                container.coordinator.speakText(text, accentOverride)
            }
        }
    }

    val isStarred = normalizedLower.isNotEmpty() && normalizedLower in favoriteLowers

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
            Spacer(modifier = Modifier.weight(1f))
            if (normalizedLower.isNotEmpty()) {
                AnimatedStarButton(
                    isStarred = isStarred,
                    onClick = {
                        container.appScope.launch {
                            container.coordinator.toggleFavorite(normalizedLower)
                        }
                    },
                    onLongClick = { showWordbookPicker = true },
                    iconSize = 24.dp,
                )
            }
        }

        val entry = wordEntry
        if (!isLoading && entry == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (normalizedLower.isNotEmpty()) {
                    Text(
                        text = normalizedLower,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "未找到该词条",
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (entry != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(
                    text = entry.word,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    lineHeight = 38.sp,
                    modifier = if (!settings.hidePron) {
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .bounceClickable(pressedScale = 0.99f) {
                                speakWord(entry.word)
                            }
                            .padding(vertical = 2.dp)
                    } else {
                        Modifier
                    },
                )

                if (!settings.hidePron) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DetailPhoneticChip(
                            badgeText = "美",
                            phonetic = entry.usPhonetic,
                            onClick = { speakWord(entry.word, Accent.US) },
                        )
                        DetailPhoneticChip(
                            badgeText = "英",
                            phonetic = entry.ukPhonetic,
                            onClick = { speakWord(entry.word, Accent.UK) },
                        )
                    }
                }

                if (entry.trans.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(22.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        entry.trans.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (item.pos.isNotBlank()) {
                                    val posLabel = if (item.pos.endsWith(".")) {
                                        item.pos
                                    } else {
                                        "${item.pos}."
                                    }
                                    Text(
                                        text = posLabel,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        lineHeight = 24.sp,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                                Text(
                                    text = item.tran,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    lineHeight = 24.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWordbookPicker && normalizedLower.isNotEmpty()) {
        WordbookPickerSheet(
            wordLower = wordEntry?.wordLower ?: normalizedLower,
            displayWord = wordEntry?.word ?: normalizedLower,
            container = container,
            onDismiss = { showWordbookPicker = false },
        )
    }
}

@Composable
private fun DetailPhoneticChip(
    badgeText: String,
    phonetic: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .bounceClickable(pressedScale = 0.95f, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = badgeText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = "${badgeText}音朗读",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
        }
        if (phonetic.isNotBlank()) {
            Text(
                text = "/$phonetic/",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
