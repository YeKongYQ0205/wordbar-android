package io.github.wordbar.overlay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.overlay.DockSide
import io.github.wordbar.ui.theme.ThemePalette
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun EdgeDockPill(
    side: DockSide,
    settings: DisplaySettings,
    onTapRestore: () -> Unit,
    onDragVertically: (Int) -> Unit,
    onDragEnd: () -> Unit,
) {
    val context = LocalContext.current
    val viewConfig = LocalViewConfiguration.current
    val palette = remember(settings.themePreset) { ThemePalette.resolve(settings.themePreset, context) }
    val latestRestore by rememberUpdatedState(onTapRestore)
    val latestDrag by rememberUpdatedState(onDragVertically)
    val latestEnd by rememberUpdatedState(onDragEnd)

    val shape = if (side == DockSide.LEFT) {
        RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    }

    Box(
        modifier = Modifier
            .width(28.dp)
            .height(48.dp)
            .shadow(4.dp, shape, clip = false)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        palette.start.copy(alpha = (settings.barOpacity * 0.85f).coerceIn(0.45f, 0.9f)),
                        palette.end.copy(alpha = (settings.barOpacity * 0.85f).coerceIn(0.45f, 0.9f)),
                    ),
                ),
            )
            .pointerInput(Unit) {
                val slop = viewConfig.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startY = down.position.y
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            if (moved) latestEnd() else latestRestore()
                            break
                        }
                        val dy = change.position.y - startY
                        if (!moved && abs(dy) > slop) {
                            moved = true
                        }
                        if (moved && dy != 0f) {
                            change.consume()
                            latestDrag(dy.roundToInt())
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Aa",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
