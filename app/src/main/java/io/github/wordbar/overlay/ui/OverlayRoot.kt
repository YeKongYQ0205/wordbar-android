package io.github.wordbar.overlay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.overlay.DockSide
import io.github.wordbar.overlay.OverlayDisplayMode

@Composable
fun OverlayRoot(
    snapshot: PlaybackSnapshot,
    settings: DisplaySettings,
    mode: OverlayDisplayMode,
    dockSide: DockSide,
    expandUpward: Boolean,
    isScreenInteractive: Boolean,
    onTapBar: () -> Unit,
    onLongPressBar: () -> Unit,
    onDismissQuickMenu: () -> Unit,
    onSwitchDisplayMode: () -> Unit,
    onToggleHideTrans: () -> Unit,
    onToggleLockPosition: () -> Unit,
    onAutoAdvanceNext: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrev: () -> Unit,
    onDragStart: () -> Pair<Int, Int>,
    onReadRawTouch: () -> Pair<Float, Float>,
    onDragTo: (Int, Int) -> Unit,
    onDragEnd: () -> Unit,
    onTapRestoreFromDock: () -> Unit,
    onPrev: () -> Unit,
    onTogglePause: () -> Unit,
    onNext: () -> Unit,
    onSpeak: (Accent?) -> Unit,
    onSpeakText: (String) -> Unit,
    onMarkKnown: () -> Unit,
    onMarkUnknown: () -> Unit,
    onResetMastery: () -> Unit,
    onUndoMark: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSettings: () -> Unit,
    onDockToEdge: () -> Unit,
    onToastConsumed: () -> Unit,
) {
    if (mode == OverlayDisplayMode.EDGE_DOCKED) {
        EdgeDockPill(
            side = dockSide,
            settings = settings,
            onTapRestore = onTapRestoreFromDock,
            onDragStart = onDragStart,
            onReadRawTouch = onReadRawTouch,
            onDragToY = { ty -> onDragTo(0, ty) },
            onDragEnd = onDragEnd,
        )
        return
    }

    val isExpanded = mode == OverlayDisplayMode.EXPANDED
    val isQuickMenu = mode == OverlayDisplayMode.QUICK_MENU

    Column(modifier = Modifier.fillMaxWidth()) {
        if (isExpanded && expandUpward) {
            WordDetailCard(
                snapshot = snapshot,
                settings = settings,
                onSpeak = { accent -> onSpeak(accent) },
                onSpeakText = onSpeakText,
                onPrev = onPrev,
                onNext = onNext,
                onMarkKnown = onMarkKnown,
                onMarkUnknown = onMarkUnknown,
                onResetMastery = onResetMastery,
                onUndoMark = onUndoMark,
                onToggleFavorite = onToggleFavorite,
                onOpenSettings = onOpenSettings,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (isQuickMenu && expandUpward) {
            QuickActionRow(
                isPaused = snapshot.isPaused,
                displayMode = settings.displayMode,
                hideTrans = settings.hideTrans,
                lockPosition = settings.lockPosition,
                onTogglePause = {
                    onTogglePause()
                    onDismissQuickMenu()
                },
                onSwitchMode = {
                    onSwitchDisplayMode()
                    onDismissQuickMenu()
                },
                onToggleHideTrans = {
                    onToggleHideTrans()
                    onDismissQuickMenu()
                },
                onToggleLock = {
                    onToggleLockPosition()
                    onDismissQuickMenu()
                },
                onDock = {
                    onDismissQuickMenu()
                    onDockToEdge()
                },
                onSettings = {
                    onDismissQuickMenu()
                    onOpenSettings()
                },
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        FloatingBarContent(
            snapshot = snapshot,
            settings = settings,
            isExpanded = isExpanded || isQuickMenu,
            isScreenInteractive = isScreenInteractive,
            autoAdvance = true,
            onAutoAdvanceNext = onAutoAdvanceNext,
            onTapBar = onTapBar,
            onLongPressBar = onLongPressBar,
            onSwipeNext = onSwipeNext,
            onSwipePrev = onSwipePrev,
            onDragStart = onDragStart,
            onReadRawTouch = onReadRawTouch,
            onDragTo = onDragTo,
            onDragEnd = onDragEnd,
            onPrev = onPrev,
            onTogglePause = onTogglePause,
            onNext = onNext,
            onSpeak = { onSpeak(null) },
            onMarkKnown = onMarkKnown,
            onMarkUnknown = onMarkUnknown,
            onUndoMark = onUndoMark,
            onToggleFavorite = onToggleFavorite,
            onOpenSettings = onOpenSettings,
            onDockToEdge = onDockToEdge,
            onToastConsumed = onToastConsumed,
        )

        if (isQuickMenu && !expandUpward) {
            Spacer(modifier = Modifier.height(6.dp))
            QuickActionRow(
                isPaused = snapshot.isPaused,
                displayMode = settings.displayMode,
                hideTrans = settings.hideTrans,
                lockPosition = settings.lockPosition,
                onTogglePause = {
                    onTogglePause()
                    onDismissQuickMenu()
                },
                onSwitchMode = {
                    onSwitchDisplayMode()
                    onDismissQuickMenu()
                },
                onToggleHideTrans = {
                    onToggleHideTrans()
                    onDismissQuickMenu()
                },
                onToggleLock = {
                    onToggleLockPosition()
                    onDismissQuickMenu()
                },
                onDock = {
                    onDismissQuickMenu()
                    onDockToEdge()
                },
                onSettings = {
                    onDismissQuickMenu()
                    onOpenSettings()
                },
            )
        }

        if (isExpanded && !expandUpward) {
            Spacer(modifier = Modifier.height(8.dp))
            WordDetailCard(
                snapshot = snapshot,
                settings = settings,
                onSpeak = { accent -> onSpeak(accent) },
                onSpeakText = onSpeakText,
                onPrev = onPrev,
                onNext = onNext,
                onMarkKnown = onMarkKnown,
                onMarkUnknown = onMarkUnknown,
                onResetMastery = onResetMastery,
                onUndoMark = onUndoMark,
                onToggleFavorite = onToggleFavorite,
                onOpenSettings = onOpenSettings,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickActionRow(
    isPaused: Boolean,
    displayMode: DisplayMode,
    hideTrans: Boolean,
    lockPosition: Boolean,
    onTogglePause: () -> Unit,
    onSwitchMode: () -> Unit,
    onToggleHideTrans: () -> Unit,
    onToggleLock: () -> Unit,
    onDock: () -> Unit,
    onSettings: () -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xEE1E222C))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        QuickChip(if (isPaused) "继续" else "暂停", onTogglePause)
        QuickChip(if (displayMode == DisplayMode.SCROLL) "切定时" else "切滚动", onSwitchMode)
        QuickChip(if (hideTrans) "显释义" else "遮释义", onToggleHideTrans)
        QuickChip(if (lockPosition) "解锁位置" else "锁定位置", onToggleLock)
        QuickChip("收边", onDock)
        QuickChip("设置", onSettings)
    }
}

@Composable
private fun QuickChip(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color(0xFFEEF1F6),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}
