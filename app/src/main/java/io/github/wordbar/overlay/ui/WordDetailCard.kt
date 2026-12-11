package io.github.wordbar.overlay.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlaybackSnapshot

@Composable
fun WordDetailCard(
    snapshot: PlaybackSnapshot,
    settings: DisplaySettings,
    onSpeak: (Accent) -> Unit,
    onSpeakText: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onMarkKnown: () -> Unit,
    onMarkUnknown: () -> Unit,
    onResetMastery: () -> Unit,
    onUndoMark: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val word = snapshot.currentWord ?: return
    val progress = snapshot.currentProgress
    val isFav = progress?.isFavorite == true

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制：$label", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(16.dp), clip = false)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xF51E222C))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // Header row: word + copy + mastery badge + index
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = word.word,
                color = Color(0xFFEEF1F6),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "复制单词",
                tint = Color(0xFF98A2B8),
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        val ph = word.primaryPhonetic(settings.accent == Accent.UK)
                        val body = buildString {
                            append(word.word)
                            if (ph.isNotBlank()) append(" /$ph/")
                            val tr = word.summaryTrans()
                            if (tr.isNotBlank()) append(" $tr")
                        }
                        copyToClipboard(word.word, body)
                    }
                    .padding(2.dp),
            )
            if (snapshot.queueTotal > 0) {
                Text(
                    text = "${snapshot.queueIndex}/${snapshot.queueTotal}",
                    color = Color(0xFF8B95AA),
                    fontSize = 11.sp,
                )
            }
        }

        // Mastery status & seen count row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val mastery = progress?.mastery ?: MasteryStatus.NEW
            val (badgeText, badgeBg, badgeFg) = when (mastery) {
                MasteryStatus.KNOWN -> Triple("已认识", Color(0x332EC284), Color(0xFFA7F3D0))
                MasteryStatus.UNKNOWN -> Triple(
                    if ((progress?.unknownStreak ?: 0) > 1) "不熟悉 ×${progress?.unknownStreak}" else "不熟悉",
                    Color(0x33FF6B6B),
                    Color(0xFFFECACA),
                )
                MasteryStatus.NEW -> Triple("新词", Color(0x1FFFFFFF), Color(0xFFBCC5D8))
            }
            Text(
                text = badgeText,
                color = badgeFg,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeBg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            val seen = progress?.seenCount ?: 0
            if (seen > 0) {
                Text(
                    text = "标记/学习 $seen 次",
                    color = Color(0xFF8B95AA),
                    fontSize = 10.5.sp,
                )
            }
            if (mastery != MasteryStatus.NEW) {
                Text(
                    text = "重置",
                    color = Color(0xFF7FB4FF),
                    fontSize = 10.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onResetMastery)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }

        // Phonetics & speak chips (always available even when phonetics are blank, unless hidePron)
        if (!settings.hidePron) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val usLabel = if (word.usPhonetic.isNotBlank()) "US /${word.usPhonetic}/" else "美音"
                val ukLabel = if (word.ukPhonetic.isNotBlank()) "UK /${word.ukPhonetic}/" else "英音"
                PhoneticChip(label = usLabel, onClick = { onSpeak(Accent.US) })
                PhoneticChip(label = ukLabel, onClick = { onSpeak(Accent.UK) })
            }
        }

        // Scrollable definitions + sentences + exams
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 200.dp)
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
                SentenceBlock(
                    en = s.en,
                    sub = s.cn,
                    isExam = false,
                    canSpeak = !settings.hidePron,
                    onSpeak = { onSpeakText(s.en) },
                    onCopy = { copyToClipboard("例句", if (s.cn.isNotBlank()) "${s.en}\n${s.cn}" else s.en) },
                )
            }

            for (ex in word.exams) {
                SentenceBlock(
                    en = ex.en,
                    sub = if (ex.src.isNotBlank()) "真题 · ${ex.src}" else "真题例句",
                    isExam = true,
                    canSpeak = !settings.hidePron,
                    onSpeak = { onSpeakText(ex.en) },
                    onCopy = { copyToClipboard("真题例句", ex.en) },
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

        // Footer: prev/next + undo + stats + settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FooterMiniButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一词", onClick = onPrev)
                FooterMiniButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一词", onClick = onNext)
                if (snapshot.canUndoMark) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x28FFD54F))
                            .clickable(onClick = onUndoMark)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "撤回",
                            tint = Color(0xFFFFE082),
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("撤回", color = Color(0xFFFFE082), fontSize = 11.sp)
                    }
                }
            }
            Text(
                text = "${snapshot.dictName} · ${snapshot.todayShown}/${snapshot.dailyGoal}",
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
private fun FooterMiniButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = Color(0xFFBCC5D8),
            modifier = Modifier.size(16.dp),
        )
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
private fun SentenceBlock(
    en: String,
    sub: String,
    isExam: Boolean,
    canSpeak: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(enabled = canSpeak, onClick = onSpeak)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(if (isExam) Color(0xFF7FB4FF) else Color(0xFF5F8DFF)),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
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
        Spacer(modifier = Modifier.width(6.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (canSpeak) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "朗读例句",
                    tint = Color(0xFF7FB4FF),
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onSpeak),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = "复制例句",
                tint = Color(0xFF8B95AA),
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onCopy),
            )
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
