package io.github.wordbar.overlay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlaybackSnapshot

@Composable
fun WordDetailCard(
    snapshot: PlaybackSnapshot,
    settings: DisplaySettings,
    onSpeak: (Accent) -> Unit,
    onMarkKnown: () -> Unit,
    onMarkUnknown: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val word = snapshot.currentWord ?: return
    val isFav = snapshot.currentProgress?.isFavorite == true

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(16.dp), clip = false)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xF51E222C))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // Header row: word + index
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = word.word,
                color = Color(0xFFEEF1F6),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (snapshot.queueTotal > 0) {
                Text(
                    text = "${snapshot.queueIndex}/${snapshot.queueTotal}",
                    color = Color(0xFF8B95AA),
                    fontSize = 11.sp,
                )
            }
        }

        // Phonetics chips
        if (!settings.hidePron && (word.usPhonetic.isNotBlank() || word.ukPhonetic.isNotBlank())) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (word.usPhonetic.isNotBlank()) {
                    PhoneticChip(
                        label = "US /${word.usPhonetic}/",
                        onClick = { onSpeak(Accent.US) },
                    )
                }
                if (word.ukPhonetic.isNotBlank()) {
                    PhoneticChip(
                        label = "UK /${word.ukPhonetic}/",
                        onClick = { onSpeak(Accent.UK) },
                    )
                }
            }
        }

        // Scrollable definitions + sentences + exams
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 176.dp)
                .padding(top = 10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (tr in word.trans) {
                Row(verticalAlignment = Alignment.Top) {
                    if (tr.pos.isNotBlank()) {
                        Text(
                            text = "${tr.pos}.",
                            color = Color(0xFF7FB4FF),
                            fontSize = 12.sp,
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 6.dp, top = 1.dp),
                        )
                    }
                    Text(
                        text = tr.tran,
                        color = Color(0xFFE5EAF4),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
            }

            for (s in word.sentences) {
                SentenceBlock(en = s.en, sub = s.cn, isExam = false)
            }

            for (ex in word.exams) {
                SentenceBlock(
                    en = ex.en,
                    sub = if (ex.src.isNotBlank()) "真题 · ${ex.src}" else "真题例句",
                    isExam = true,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Action pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CardActionPill(
                label = "认识",
                icon = Icons.Rounded.Check,
                bg = Color(0x382EC284),
                fg = Color(0xFFA7F3D0),
                onClick = onMarkKnown,
                modifier = Modifier.weight(1f),
            )
            CardActionPill(
                label = "不熟悉",
                icon = Icons.Rounded.Close,
                bg = Color(0x38FF6B6B),
                fg = Color(0xFFFECACA),
                onClick = onMarkUnknown,
                modifier = Modifier.weight(1f),
            )
            CardActionPill(
                label = if (isFav) "已藏" else "收藏",
                icon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                bg = if (isFav) Color(0x40FFD54F) else Color(0x1FFFFFFF),
                fg = if (isFav) Color(0xFFFFE082) else Color(0xFFD5DCE8),
                onClick = onToggleFavorite,
                modifier = Modifier.weight(0.85f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${snapshot.dictName} · 今日 ${snapshot.todayShown}/${snapshot.dailyGoal}",
                color = Color(0xFF7B8499),
                fontSize = 11.sp,
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "设置",
                    tint = Color(0xFF98A2B8),
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text("设置", color = Color(0xFF98A2B8), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun PhoneticChip(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = Color(0xFFBCC5D8), fontSize = 11.5.sp)
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = "发音",
            tint = Color(0xFF7FB4FF),
            modifier = Modifier.size(13.dp),
        )
    }
}

@Composable
private fun SentenceBlock(en: String, sub: String, isExam: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (isExam) Color(0xFF7FB4FF) else Color(0xFF5F8DFF)),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = en,
                color = Color(0xFFDDE4F0),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
            if (sub.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = sub,
                    color = if (isExam) Color(0xFF7FB4FF) else Color(0xFF98A2B8),
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun CardActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(bg)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, color = fg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
    }
}
