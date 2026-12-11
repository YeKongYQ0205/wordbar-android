package io.github.wordbar.overlay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplayMode
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.overlay.GestureOutcome
import io.github.wordbar.overlay.OverlayGeometry
import io.github.wordbar.ui.theme.ThemePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun FloatingBarContent(
    snapshot: PlaybackSnapshot,
    settings: DisplaySettings,
    isExpanded: Boolean,
    isScreenInteractive: Boolean,
    onTapBar: () -> Unit,
    onLongPressBar: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrev: () -> Unit,
    onDragStart: () -> Pair<Int, Int>,
    onDragTo: (Int, Int) -> Unit,
    onDragEnd: () -> Unit,
    onPrev: () -> Unit,
    onTogglePause: () -> Unit,
    onNext: () -> Unit,
    onMarkKnown: () -> Unit,
    onMarkUnknown: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenSettings: () -> Unit,
    onDockToEdge: () -> Unit,
    onToastConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    onReadRawTouch: (() -> Pair<Float, Float>)? = null,
    autoAdvance: Boolean = true,
    onAutoAdvanceNext: (() -> Unit)? = null,
    onSpeak: (() -> Unit)? = null,
    onUndoMark: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val viewConfig = LocalViewConfiguration.current
    val gestureScope = rememberCoroutineScope()

    val palette = remember(settings.themePreset) { ThemePalette.resolve(settings.themePreset, context) }
    val alpha = settings.barOpacity.coerceIn(0.5f, 1.0f)
    val gradient = remember(palette, alpha) {
        Brush.linearGradient(
            colors = listOf(
                palette.start.copy(alpha = alpha),
                palette.end.copy(alpha = alpha),
            ),
        )
    }

    val wordId = snapshot.currentWord?.id ?: -1L
    var transPeeked by remember(wordId, settings.hideTrans) { mutableStateOf(false) }

    val latestAutoNext by rememberUpdatedState(onAutoAdvanceNext ?: onNext)
    val latestOnTap by rememberUpdatedState(onTapBar)
    val latestOnLongPress by rememberUpdatedState(onLongPressBar)
    val latestOnSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestOnSwipePrev by rememberUpdatedState(onSwipePrev)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestReadRawTouch by rememberUpdatedState(onReadRawTouch)
    val latestOnDragTo by rememberUpdatedState(onDragTo)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnSpeak by rememberUpdatedState(onSpeak)
    val latestLockPosition by rememberUpdatedState(settings.lockPosition)
    val latestHideTrans by rememberUpdatedState(settings.hideTrans)
    val latestTapToSpeak by rememberUpdatedState(settings.tapToSpeak)
    val latestIsExpanded by rememberUpdatedState(isExpanded)

    // Brief toast auto-dismiss (give slightly more time when Undo is actionable)
    val toastShowsUndo = snapshot.canUndoMark && onUndoMark != null &&
        snapshot.toastMessage?.contains("已标记") == true
    LaunchedEffect(snapshot.toastMessage, toastShowsUndo) {
        if (snapshot.toastMessage != null) {
            delay(if (toastShowsUndo) 2000L else 850L)
            onToastConsumed()
        }
    }

    // Flash mode timer (freezes accurately when paused, expanded, hidden, or in preview mode)
    var remainingFlashMs by remember(wordId, settings.displayMode, settings.staySec) {
        mutableLongStateOf(settings.staySec * 1000L)
    }
    LaunchedEffect(
        wordId,
        settings.displayMode,
        settings.staySec,
        snapshot.isPaused,
        isExpanded,
        isScreenInteractive,
        autoAdvance,
    ) {
        if (!autoAdvance || settings.displayMode != DisplayMode.FLASH || wordId < 0L) return@LaunchedEffect
        if (snapshot.isPaused || isExpanded || !isScreenInteractive) return@LaunchedEffect
        val tickMs = 200L
        while (remainingFlashMs > 0L) {
            delay(tickMs)
            remainingFlashMs -= tickMs
        }
        remainingFlashMs = settings.staySec * 1000L
        latestAutoNext()
    }

    val swipeThresholdPx = with(density) { 48.dp.toPx() }
    val handleWidthPx = with(density) { 42.dp.toPx() }
    val barHeightDp = (settings.fontSizeSp * 2.1f + 13f).coerceIn(44f, 62f).dp

    val progressFraction = if (snapshot.dailyGoal > 0) {
        (snapshot.todayShown.toFloat() / snapshot.dailyGoal.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeightDp)
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(barHeightDp / 2), clip = false)
            .clip(RoundedCornerShape(barHeightDp / 2))
            .background(gradient),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Draggable/tappable logo + text region (uses absolute screen coords for zero-drift dragging)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        val touchSlop = viewConfig.touchSlop
                        val loc = IntArray(2)
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val readRaw: (Float, Float) -> Pair<Float, Float> = { localX, localY ->
                                val rawReader = latestReadRawTouch
                                if (rawReader != null) {
                                    rawReader()
                                } else {
                                    hostView.getLocationOnScreen(loc)
                                    Pair(loc[0] + localX, loc[1] + localY)
                                }
                            }
                            val (downRawX, downRawY) = readRaw(down.position.x, down.position.y)
                            val (startWinX, startWinY) = latestOnDragStart()
                            val downTime = System.currentTimeMillis()
                            val startedOnHandle = down.position.x <= handleWidthPx
                            var dragging = false
                            var longPressed = false
                            var lastRawDx = 0f
                            var lastRawDy = 0f

                            val longPressJob = gestureScope.launch {
                                delay(450L)
                                if (!dragging && kotlin.math.hypot(lastRawDx.toDouble(), lastRawDy.toDouble()) <= touchSlop) {
                                    longPressed = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestOnLongPress()
                                }
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val (curRawX, curRawY) = readRaw(change.position.x, change.position.y)
                                    val rawDx = curRawX - downRawX
                                    val rawDy = curRawY - downRawY
                                    lastRawDx = rawDx
                                    lastRawDy = rawDy

                                    if (!change.pressed) {
                                        longPressJob.cancel()
                                        change.consume()
                                        if (!longPressed) {
                                            val duration = System.currentTimeMillis() - downTime
                                            when (
                                                OverlayGeometry.classifyPointerRelease(
                                                    dxPx = rawDx,
                                                    dyPx = rawDy,
                                                    durationMs = duration,
                                                    touchSlopPx = touchSlop,
                                                    swipeThresholdPx = swipeThresholdPx,
                                                    wasDragging = dragging,
                                                )
                                            ) {
                                                GestureOutcome.TAP -> {
                                                    if (latestHideTrans && !transPeeked && !latestIsExpanded) {
                                                        transPeeked = true
                                                        if (latestTapToSpeak) latestOnSpeak?.invoke()
                                                    } else {
                                                        latestOnTap()
                                                    }
                                                }
                                                GestureOutcome.SWIPE_NEXT -> {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    latestOnSwipeNext()
                                                }
                                                GestureOutcome.SWIPE_PREV -> {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    latestOnSwipePrev()
                                                }
                                                GestureOutcome.DRAG_END -> {
                                                    if (dragging) latestOnDragEnd()
                                                }
                                            }
                                        }
                                        break
                                    }

                                    val elapsed = System.currentTimeMillis() - downTime
                                    if (!dragging && !longPressed) {
                                        if (kotlin.math.hypot(rawDx.toDouble(), rawDy.toDouble()) > touchSlop) {
                                            longPressJob.cancel()
                                        }
                                        if (
                                            OverlayGeometry.shouldEnterDrag(
                                                dxPx = rawDx,
                                                dyPx = rawDy,
                                                elapsedMs = elapsed,
                                                touchSlopPx = touchSlop,
                                                startedOnHandle = startedOnHandle,
                                                lockPosition = latestLockPosition,
                                            )
                                        ) {
                                            dragging = true
                                            change.consume()
                                            val (tx, ty) = OverlayGeometry.computeDragPosition(
                                                startWinX, startWinY, downRawX, downRawY, curRawX, curRawY,
                                            )
                                            latestOnDragTo(tx, ty)
                                        }
                                    } else if (dragging) {
                                        change.consume()
                                        val (tx, ty) = OverlayGeometry.computeDragPosition(
                                            startWinX, startWinY, downRawX, downRawY, curRawX, curRawY,
                                        )
                                        latestOnDragTo(tx, ty)
                                    }
                                }
                            } finally {
                                longPressJob.cancel()
                            }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (settings.lockPosition) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "已锁定位置",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Text(
                            text = "Aa",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // Always keep word text mounted so transient toast overlays never reset marquee scroll position
                    val word = snapshot.currentWord
                    if (word == null) {
                        Text(
                            text = "当前词库为空，请在词库页选择或导入",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        val maskTrans = settings.hideTrans && !transPeeked && !isExpanded
                        val displayAnnotated = remember(word.id, settings.hidePron, settings.accent, maskTrans) {
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) {
                                    append(word.word)
                                }
                                val ph = word.primaryPhonetic(preferUk = settings.accent == Accent.UK)
                                if (!settings.hidePron && ph.isNotBlank()) {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.78f))) {
                                        append("  /$ph/")
                                    }
                                }
                                if (maskTrans) {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.65f))) {
                                        append("  · 点按揭晓释义")
                                    }
                                } else {
                                    val tr = word.summaryTrans()
                                    if (tr.isNotBlank()) {
                                        withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.95f))) {
                                            append("  $tr")
                                        }
                                    }
                                }
                            }
                        }

                        if (settings.displayMode == DisplayMode.FLASH) {
                            FlashWordText(
                                text = displayAnnotated,
                                wordKey = word.id,
                                fontSizeSp = settings.fontSizeSp,
                                running = !snapshot.isPaused && !isExpanded && isScreenInteractive,
                            )
                        } else {
                            MarqueeWordText(
                                text = displayAnnotated,
                                wordKey = word.id,
                                fontSizeSp = settings.fontSizeSp,
                                speedDpPerSec = settings.scrollSpeedDp,
                                running = !snapshot.isPaused && !isExpanded && isScreenInteractive,
                                onCycleCompleted = {
                                    if (autoAdvance) {
                                        latestAutoNext()
                                    }
                                },
                            )
                        }
                    }

                    // Overlay toast pill without unmounting underlying marquee
                    val toast = snapshot.toastMessage
                    if (toast != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.start.copy(alpha = 0.96f))
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = toast,
                                color = Color.White,
                                fontSize = (settings.fontSizeSp - 1).coerceAtLeast(12).sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (toastShowsUndo) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "撤回",
                                    color = Color(0xFFFFE082),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.18f))
                                        .clickable { onUndoMark?.invoke() }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            val btns = settings.barButtons
            Row(
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (btns.showPrev) {
                    BarIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一个", onClick = onPrev)
                }
                if (btns.showPause) {
                    BarIconButton(
                        icon = if (snapshot.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        desc = if (snapshot.isPaused) "继续" else "暂停",
                        onClick = onTogglePause,
                    )
                }
                if (btns.showNext) {
                    BarIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一个", onClick = onNext)
                }
                if (btns.showSpeak && !settings.hidePron && onSpeak != null) {
                    BarIconButton(Icons.AutoMirrored.Rounded.VolumeUp, "朗读", onClick = onSpeak)
                }
                if (btns.showKnown) {
                    BarIconButton(
                        icon = Icons.Rounded.Check,
                        desc = "认识",
                        tint = Color(0xFFA7F3D0),
                        onClick = onMarkKnown,
                    )
                }
                if (btns.showUnknown) {
                    BarIconButton(
                        icon = Icons.Rounded.Close,
                        desc = "不熟悉",
                        tint = Color(0xFFFECACA),
                        onClick = onMarkUnknown,
                    )
                }
                if (btns.showFavorite) {
                    val isFav = snapshot.currentProgress?.isFavorite == true
                    BarIconButton(
                        icon = if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        desc = "收藏",
                        tint = if (isFav) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.85f),
                        onClick = onToggleFavorite,
                    )
                }
                if (btns.showSettings) {
                    BarIconButton(Icons.Rounded.Settings, "设置", onClick = onOpenSettings)
                }
                if (btns.showDock) {
                    BarIconButton(Icons.Rounded.Dock, "收边隐藏", onClick = onDockToEdge)
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White.copy(alpha = 0.20f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progressFraction)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.88f)),
            )
        }
    }
}

/**
 * Pure GPU-layer marquee: reads offsetPx inside placeWithLayer's GraphicsLayerScope so Compose
 * never runs layout/measure passes per frame (dramatically lower CPU/battery usage at 60-120Hz).
 */
@Composable
private fun MarqueeWordText(
    text: AnnotatedString,
    wordKey: Long,
    fontSizeSp: Int,
    speedDpPerSec: Int,
    running: Boolean,
    onCycleCompleted: () -> Unit,
) {
    val density = LocalDensity.current
    val speedPxPerSec = with(density) { speedDpPerSec.dp.toPx() }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var textWidthPx by remember { mutableIntStateOf(0) }
    var offsetPx by remember(wordKey) { mutableFloatStateOf(Float.NaN) }
    val latestCompleted by rememberUpdatedState(onCycleCompleted)

    LaunchedEffect(wordKey, viewportWidthPx, textWidthPx, running, speedPxPerSec) {
        if (viewportWidthPx <= 0 || textWidthPx <= 0) return@LaunchedEffect
        if (!running) {
            // Keep word visible from left edge whenever paused or rendered as a static preview
            if (offsetPx.isNaN() || offsetPx >= viewportWidthPx.toFloat() || offsetPx <= -textWidthPx.toFloat()) {
                offsetPx = 0f
            }
            return@LaunchedEffect
        }
        if (offsetPx.isNaN()) {
            offsetPx = viewportWidthPx.toFloat()
        }

        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                    offsetPx -= speedPxPerSec * dt
                    if (offsetPx < -textWidthPx.toFloat()) {
                        offsetPx = viewportWidthPx.toFloat()
                        latestCompleted()
                    }
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .onSizeChanged { viewportWidthPx = it.width },
        contentAlignment = Alignment.CenterStart,
    ) {
        Layout(
            content = {
                Text(
                    text = text,
                    fontSize = fontSizeSp.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            },
        ) { measurables, constraints ->
            val placeable = measurables.first().measure(
                Constraints(maxWidth = Constraints.Infinity, maxHeight = constraints.maxHeight),
            )
            if (textWidthPx != placeable.width) {
                textWidthPx = placeable.width
            }
            layout(constraints.maxWidth, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    translationX = if (offsetPx.isNaN()) 0f else offsetPx
                }
            }
        }
    }
}

/**
 * Static centered text in FLASH mode when it fits; gently glides overflowing meanings via GPU layer
 * so long translations are readable without ellipsis truncation.
 */
@Composable
private fun FlashWordText(
    text: AnnotatedString,
    wordKey: Long,
    fontSizeSp: Int,
    running: Boolean,
) {
    val density = LocalDensity.current
    val glideSpeedPx = with(density) { 36.dp.toPx() }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var textWidthPx by remember { mutableIntStateOf(0) }
    var offsetPx by remember(wordKey, text) { mutableFloatStateOf(0f) }

    val overflowPx = (textWidthPx - viewportWidthPx).coerceAtLeast(0)

    LaunchedEffect(wordKey, text, overflowPx, running) {
        offsetPx = 0f
        if (overflowPx <= 0 || !running) return@LaunchedEffect
        while (true) {
            delay(1200L)
            var lastNanos = 0L
            while (offsetPx > -overflowPx.toFloat()) {
                withFrameNanos { nanos ->
                    if (lastNanos != 0L) {
                        val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                        offsetPx = (offsetPx - glideSpeedPx * dt).coerceAtLeast(-overflowPx.toFloat())
                    }
                    lastNanos = nanos
                }
            }
            delay(1000L)
            offsetPx = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .onSizeChanged { viewportWidthPx = it.width },
        contentAlignment = if (overflowPx > 0) Alignment.CenterStart else Alignment.Center,
    ) {
        Layout(
            content = {
                Text(
                    text = text,
                    fontSize = fontSizeSp.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            },
        ) { measurables, constraints ->
            val placeable = measurables.first().measure(
                Constraints(maxWidth = Constraints.Infinity, maxHeight = constraints.maxHeight),
            )
            if (textWidthPx != placeable.width) {
                textWidthPx = placeable.width
            }
            val layoutWidth = if (placeable.width <= constraints.maxWidth) {
                placeable.width
            } else {
                constraints.maxWidth
            }
            layout(layoutWidth, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    translationX = offsetPx
                }
            }
        }
    }
}

@Composable
private fun BarIconButton(
    icon: ImageVector,
    desc: String,
    tint: Color = Color.White.copy(alpha = 0.88f),
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 15.dp, color = Color.White),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}
