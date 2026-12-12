package io.github.wordbar.overlay

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class DockSide {
    LEFT,
    RIGHT,
}

enum class GestureOutcome {
    TAP,
    SWIPE_NEXT,
    SWIPE_PREV,
    DRAG_END,
}

object OverlayGeometry {

    fun shouldEnterDrag(
        dxPx: Float,
        dyPx: Float,
        elapsedMs: Long,
        touchSlopPx: Float,
        startedOnHandle: Boolean,
        lockPosition: Boolean = false,
    ): Boolean {
        if (lockPosition) return false
        val dist = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
        if (dist <= touchSlopPx) return false
        if (startedOnHandle) return true
        val fastHorizontalSwipeCandidate = abs(dxPx) > abs(dyPx) * 1.8f && elapsedMs < 220L
        return !fastHorizontalSwipeCandidate
    }

    fun classifyPointerRelease(
        dxPx: Float,
        dyPx: Float,
        durationMs: Long,
        touchSlopPx: Float,
        swipeThresholdPx: Float,
        wasDragging: Boolean,
    ): GestureOutcome {
        if (wasDragging) return GestureOutcome.DRAG_END
        val dist = hypot(dxPx.toDouble(), dyPx.toDouble()).toFloat()
        if (dist <= touchSlopPx) return GestureOutcome.TAP
        if (abs(dxPx) >= swipeThresholdPx && abs(dxPx) > abs(dyPx) * 1.6f && durationMs < 450L) {
            return if (dxPx < 0f) GestureOutcome.SWIPE_NEXT else GestureOutcome.SWIPE_PREV
        }
        return GestureOutcome.DRAG_END
    }

    fun detectEdgeDock(
        windowX: Int,
        windowWidth: Int,
        screenWidth: Int,
        edgeThresholdPx: Int,
    ): DockSide? {
        if (screenWidth <= 0) return null
        if (windowX <= edgeThresholdPx) return DockSide.LEFT
        val rightGap = screenWidth - (windowX + windowWidth)
        if (rightGap <= edgeThresholdPx) return DockSide.RIGHT
        return null
    }

    /**
     * Pointer- and overshoot-aware edge dock detection.
     * Avoids accidental docking when a wide floating bar (e.g., 90%-98% width) is dragged vertically.
     */
    fun detectEdgeDockByPointer(
        rawPointerX: Float,
        rawTargetX: Int,
        safeLeft: Int,
        safeRight: Int,
        windowWidth: Int,
        pointerEdgeThresholdPx: Int,
        overshootThresholdPx: Int,
    ): DockSide? {
        val safeWidth = safeRight - safeLeft
        if (safeWidth <= 0) return null
        if (rawPointerX <= safeLeft + pointerEdgeThresholdPx || rawTargetX <= safeLeft - overshootThresholdPx) {
            return DockSide.LEFT
        }
        if (rawPointerX >= safeRight - pointerEdgeThresholdPx || (rawTargetX + windowWidth) >= safeRight + overshootThresholdPx) {
            return DockSide.RIGHT
        }
        return null
    }

    fun clampBounds(
        x: Int,
        y: Int,
        windowWidth: Int,
        windowHeight: Int,
        safeLeft: Int,
        safeTop: Int,
        safeRight: Int,
        safeBottom: Int,
    ): Pair<Int, Int> {
        val maxX = (safeRight - windowWidth).coerceAtLeast(safeLeft)
        val maxY = (safeBottom - windowHeight).coerceAtLeast(safeTop)
        return Pair(x.coerceIn(safeLeft, maxX), y.coerceIn(safeTop, maxY))
    }

    data class PanelSpace(val above: Boolean, val heightPx: Int)

    fun panelSpace(barTopY: Int, barHeight: Int, safeTop: Int, safeBottom: Int): PanelSpace {
        val above = (barTopY - safeTop).coerceAtLeast(0)
        val below = (safeBottom - barTopY - barHeight).coerceAtLeast(0)
        return PanelSpace(above > below, maxOf(above, below))
    }

    fun computeDragPosition(
        startWindowX: Int,
        startWindowY: Int,
        downRawX: Float,
        downRawY: Float,
        currentRawX: Float,
        currentRawY: Float,
    ): Pair<Int, Int> {
        val targetX = startWindowX + (currentRawX - downRawX).roundToInt()
        val targetY = startWindowY + (currentRawY - downRawY).roundToInt()
        return Pair(targetX, targetY)
    }

    fun computeSafeBarWidth(
        safeWidth: Int,
        widthFraction: Float,
        minWidthPx: Int,
    ): Int {
        val usable = safeWidth.coerceAtLeast(1)
        val clampedMin = minWidthPx.coerceAtMost(usable)
        return (usable * widthFraction.coerceIn(0.60f, 0.98f)).roundToInt().coerceIn(clampedMin, usable)
    }

    fun computeDockX(
        side: DockSide,
        safeLeft: Int,
        safeRight: Int,
        pillWidth: Int,
    ): Int {
        return when (side) {
            DockSide.LEFT -> safeLeft
            DockSide.RIGHT -> (safeRight - pillWidth).coerceAtLeast(safeLeft)
        }
    }
}
