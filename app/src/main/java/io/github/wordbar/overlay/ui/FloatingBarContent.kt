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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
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
    onReadRawTouch: (() -> Pair<Float, Float>)? = null,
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

    val latestOnNext by rememberUpdatedState(onNext)
    val latestOnTap by rememberUpdatedState(onTapBar)
    val latestOnLongPress by rememberUpdatedState(onLongPressBar)
    val latestOnSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestOnSwipePrev by rememberUpdatedState(onSwipePrev)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestReadRawTouch by rememberUpdatedState(onReadRawTouch)
    val latestOnDragTo by rememberUpdatedState(onDragTo)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    // Brief toast auto-dismiss
    LaunchedEffect(snapshot.toastMessage) {
        if (snapshot.toastMessage != null) {
            delay(700L)
            onToastConsumed()
        }
    }

    // Flash mode timer (freezes accurately when paused, expanded, or screen off)
    val wordId = snapshot.currentWord?.id ?: -1L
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
    ) {
        if (settings.displayMode != DisplayMode.FLASH || wordId < 0L) return@LaunchedEffect
        if (snapshot.isPaused || isExpanded || !isScreenInteractive) return@LaunchedEffect
        val tickMs = 200L
        while (remainingFlashMs > 0L) {
            delay(tickMs)
            remainingFlashMs -= tickMs
        }
        remainingFlashMs = settings.staySec * 1000L
        latestOnNext()
    }

    val swipeThresholdPx = with(density) { 48.dp.toPx() }
    val handleWidthPx = with(density) { 42.dp.toPx() }

    val progressFraction = if (snapshot.dailyGoal > 0) {
        (snapshot.todayShown.toFloat() / snapshot.dailyGoal.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(22.dp), clip = false)
            .clip(RoundedCornerShape(22.dp))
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

                            // Real stationary long-press timer (fires even if no MOVE events arrive)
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
                                                GestureOutcome.TAP -> latestOnTap()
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
                    Text(
                        text = "Aa",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val toast = snapshot.toastMessage
                    if (toast != null) {
                        Text(
                            text = toast,
                            color = Color.White,
                            fontSize = (settings.fontSizeSp - 1).coerceAtLeast(12).sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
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
                            val displayAnnotated = remember(word.id, settings.hidePron, settings.accent) {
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
                                    val tr = word.summaryTrans()
                                    if (tr.isNotBlank()) {
                                        withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = Color.White.copy(alpha = 0.95f))) {
                                            append("  $tr")
                                        }
                                    }
                                }
                            }

                            if (settings.displayMode == DisplayMode.FLASH) {
                                Text(
                                    text = displayAnnotated,
                                    fontSize = settings.fontSizeSp.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            } else {
                                MarqueeWordText(
                                    text = displayAnnotated,
                                    wordKey = word.id,
                                    fontSizeSp = settings.fontSizeSp,
                                    speedDpPerSec = settings.scrollSpeedDp,
                                    running = !snapshot.isPaused && !isExpanded && isScreenInteractive,
                                    onCycleCompleted = { latestOnNext() },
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

@Composable
private fun MarqueeWordText(
    text: androidx.compose.ui.text.AnnotatedString,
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
        if (offsetPx.isNaN()) {
            offsetPx = viewportWidthPx.toFloat()
        }
        if (!running) return@LaunchedEffect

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
        SubcomposeLayout { constraints ->
            val placeable = subcompose("marquee_text") {
                Text(
                    text = text,
                    fontSize = fontSizeSp.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }.first().measure(Constraints(maxWidth = Constraints.Infinity, maxHeight = constraints.maxHeight))

            if (textWidthPx != placeable.width) {
                textWidthPx = placeable.width
            }

            layout(constraints.maxWidth, placeable.height) {
                val tx = if (offsetPx.isNaN()) 0f else offsetPx
                placeable.placeWithLayer(0, 0) {
                    translationX = tx
                }
            }
        }
    }
}

@Composable
private fun BarIconButton(
    icon: ImageVector,
    desc: String,
    tint: Color = Color.White.copy(alpha = 0.85f),
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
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
