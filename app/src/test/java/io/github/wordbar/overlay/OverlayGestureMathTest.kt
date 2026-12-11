package io.github.wordbar.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGestureMathTest {

    @Test
    fun smallMovementClassifiesAsTap() {
        val outcome = OverlayGeometry.classifyPointerRelease(
            dxPx = 5f,
            dyPx = -4f,
            durationMs = 110L,
            touchSlopPx = 16f,
            swipeThresholdPx = 120f,
            wasDragging = false,
        )
        assertEquals(GestureOutcome.TAP, outcome)
    }

    @Test
    fun fastHorizontalSwipesClassifyAsNextAndPrev() {
        val next = OverlayGeometry.classifyPointerRelease(
            dxPx = -150f,
            dyPx = 18f,
            durationMs = 160L,
            touchSlopPx = 16f,
            swipeThresholdPx = 120f,
            wasDragging = false,
        )
        assertEquals(GestureOutcome.SWIPE_NEXT, next)

        val prev = OverlayGeometry.classifyPointerRelease(
            dxPx = 160f,
            dyPx = -12f,
            durationMs = 140L,
            touchSlopPx = 16f,
            swipeThresholdPx = 120f,
            wasDragging = false,
        )
        assertEquals(GestureOutcome.SWIPE_PREV, prev)
    }

    @Test
    fun verticalMovementOrDragHandleEntersDragMode() {
        assertTrue(
            OverlayGeometry.shouldEnterDrag(
                dxPx = 6f,
                dyPx = 30f,
                elapsedMs = 80L,
                touchSlopPx = 16f,
                startedOnHandle = false,
            ),
        )
        assertTrue(
            OverlayGeometry.shouldEnterDrag(
                dxPx = 25f,
                dyPx = 2f,
                elapsedMs = 50L,
                touchSlopPx = 16f,
                startedOnHandle = true,
            ),
        )
        assertFalse(
            OverlayGeometry.shouldEnterDrag(
                dxPx = 60f,
                dyPx = 5f,
                elapsedMs = 90L,
                touchSlopPx = 16f,
                startedOnHandle = false,
            ),
        )
    }

    @Test
    fun edgeDockDetectsLeftRightAndCenterCorrectly() {
        assertEquals(
            DockSide.LEFT,
            OverlayGeometry.detectEdgeDock(windowX = 10, windowWidth = 800, screenWidth = 1080, edgeThresholdPx = 48),
        )
        assertEquals(
            DockSide.RIGHT,
            OverlayGeometry.detectEdgeDock(windowX = 260, windowWidth = 800, screenWidth = 1080, edgeThresholdPx = 48),
        )
        assertNull(
            OverlayGeometry.detectEdgeDock(windowX = 140, windowWidth = 800, screenWidth = 1080, edgeThresholdPx = 48),
        )
    }

    @Test
    fun clampBoundsKeepsOverlayInsideSafeArea() {
        val (x1, y1) = OverlayGeometry.clampBounds(
            x = -200,
            y = -50,
            windowWidth = 800,
            windowHeight = 120,
            safeLeft = 0,
            safeTop = 96,
            safeRight = 1080,
            safeBottom = 2280,
        )
        assertEquals(0, x1)
        assertEquals(96, y1)

        val (x2, y2) = OverlayGeometry.clampBounds(
            x = 900,
            y = 2500,
            windowWidth = 800,
            windowHeight = 120,
            safeLeft = 0,
            safeTop = 96,
            safeRight = 1080,
            safeBottom = 2280,
        )
        assertEquals(280, x2)
        assertEquals(2160, y2)
    }

    @Test
    fun cardExpandsUpwardWhenBarNearBottom() {
        assertFalse(
            OverlayGeometry.shouldExpandUpward(
                barTopY = 200,
                barHeight = 120,
                estimatedCardHeight = 760,
                safeBottom = 2280,
            ),
        )
        assertTrue(
            OverlayGeometry.shouldExpandUpward(
                barTopY = 1700,
                barHeight = 120,
                estimatedCardHeight = 760,
                safeBottom = 2280,
            ),
        )
    }

    @Test
    fun absoluteDragPositionTracksRawDeltaWithoutCumulativeDrift() {
        val (x1, y1) = OverlayGeometry.computeDragPosition(
            startWindowX = 100,
            startWindowY = 200,
            downRawX = 500f,
            downRawY = 240f,
            currentRawX = 560f,
            currentRawY = 310f,
        )
        assertEquals(160, x1)
        assertEquals(270, y1)

        // Repeated calls with same raw coordinate remain idempotent (zero runaway drift)
        val (x2, y2) = OverlayGeometry.computeDragPosition(
            startWindowX = 100,
            startWindowY = 200,
            downRawX = 500f,
            downRawY = 240f,
            currentRawX = 560f,
            currentRawY = 310f,
        )
        assertEquals(160, x2)
        assertEquals(270, y2)
    }

    @Test
    fun safeBarWidthAndDockXRespectLandscapeCutoutInsets() {
        // Landscape screen 2400px with 120px left cutout and 80px right nav bar => safe width 2200px
        val barWidth = OverlayGeometry.computeSafeBarWidth(
            safeWidth = 2200,
            widthFraction = 0.98f,
            minWidthPx = 480,
        )
        assertTrue("Bar width ($barWidth) must fit within safeWidth 2200", barWidth <= 2200)
        assertEquals(2156, barWidth)

        assertEquals(
            120,
            OverlayGeometry.computeDockX(DockSide.LEFT, safeLeft = 120, safeRight = 2320, pillWidth = 56),
        )
        assertEquals(
            2264,
            OverlayGeometry.computeDockX(DockSide.RIGHT, safeLeft = 120, safeRight = 2320, pillWidth = 56),
        )
    }

    @Test
    fun wideBarVerticalDragDoesNotAccidentallyEdgeDock() {
        // 1080px screen, 98% width bar = 1058px (only 11px margin on each side!)
        // Dragging vertically with finger near screen center must NOT dock
        assertNull(
            OverlayGeometry.detectEdgeDockByPointer(
                rawPointerX = 540f,
                rawTargetX = 11,
                safeLeft = 0,
                safeRight = 1080,
                windowWidth = 1058,
                pointerEdgeThresholdPx = 60,
                overshootThresholdPx = 100,
            ),
        )
        // Dragging finger deliberately to left edge DOES dock left
        assertEquals(
            DockSide.LEFT,
            OverlayGeometry.detectEdgeDockByPointer(
                rawPointerX = 30f,
                rawTargetX = 0,
                safeLeft = 0,
                safeRight = 1080,
                windowWidth = 1058,
                pointerEdgeThresholdPx = 60,
                overshootThresholdPx = 100,
            ),
        )
        // Overshooting past right edge DOES dock right
        assertEquals(
            DockSide.RIGHT,
            OverlayGeometry.detectEdgeDockByPointer(
                rawPointerX = 920f,
                rawTargetX = 140,
                safeLeft = 0,
                safeRight = 1080,
                windowWidth = 1058,
                pointerEdgeThresholdPx = 60,
                overshootThresholdPx = 100,
            ),
        )
    }

    @Test
    fun lockPositionPreventsEnteringDragMode() {
        assertFalse(
            OverlayGeometry.shouldEnterDrag(
                dxPx = 5f,
                dyPx = 80f,
                elapsedMs = 150L,
                touchSlopPx = 16f,
                startedOnHandle = true,
                lockPosition = true,
            ),
        )
    }
}
