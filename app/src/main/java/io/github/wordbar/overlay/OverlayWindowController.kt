package io.github.wordbar.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import kotlin.math.roundToInt

enum class OverlayDisplayMode {
    BAR,
    QUICK_MENU,
    EXPANDED,
    EDGE_DOCKED,
}

data class SafeAreaBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val screenWidth: Int,
    val screenHeight: Int,
) {
    val safeWidth: Int get() = (right - left).coerceAtLeast(1)
}

class OverlayWindowController(
    context: Context,
    private val onOutsideTouchWhenExpanded: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density: Float get() = appContext.resources.displayMetrics.density

    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var rootContainer: OutsideTouchContainer? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    var isAttached: Boolean = false
        private set

    var currentMode: OverlayDisplayMode = OverlayDisplayMode.BAR
        private set

    var dockSide: DockSide = DockSide.RIGHT
        private set

    var expandUpward: Boolean = false
        private set

    private var savedBarX: Int = 0
    private var savedBarY: Int = (48 * appContext.resources.displayMetrics.density).roundToInt()
    private var currentWidthFraction: Float = 0.86f
    private var lastAppliedBarYBeforeExpand: Int = savedBarY
    private var lastMeasuredBarHeight: Int = dpToPx(46)
    private var lastAppliedMeasuredHeight: Int = 0
    private var lastUnclampedDragTargetX: Int = 0

    fun attach(
        initialXFraction: Float,
        initialYPx: Int,
        widthFraction: Float,
        content: @Composable () -> Unit,
    ) {
        if (isAttached) return
        currentWidthFraction = widthFraction.coerceIn(0.60f, 0.98f)
        val safe = computeSafeArea()
        val barWidth = computeBarWidthPx(safe, currentWidthFraction)
        val barHeightEstimate = dpToPx(46)
        val desiredX = safe.left + ((safe.safeWidth - barWidth) * initialXFraction.coerceIn(0f, 1f)).roundToInt()
        val (clampedX, clampedY) = OverlayGeometry.clampBounds(
            x = desiredX,
            y = initialYPx,
            windowWidth = barWidth,
            windowHeight = barHeightEstimate,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        savedBarX = clampedX
        savedBarY = clampedY
        lastUnclampedDragTargetX = clampedX
        currentMode = OverlayDisplayMode.BAR
        expandUpward = false

        val owner = OverlayLifecycleOwner()
        val container = OutsideTouchContainer(appContext) {
            if (currentMode == OverlayDisplayMode.EXPANDED || currentMode == OverlayDisplayMode.QUICK_MENU) {
                onOutsideTouchWhenExpanded()
            }
        }
        val composeView = ComposeView(appContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent(content)
        }
        container.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        container.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val measuredHeight = (bottom - top).coerceAtLeast(0)
            if (measuredHeight <= 0 || measuredHeight == lastAppliedMeasuredHeight) return@addOnLayoutChangeListener
            lastAppliedMeasuredHeight = measuredHeight
            if (currentMode == OverlayDisplayMode.BAR) {
                lastMeasuredBarHeight = measuredHeight
            }
            if (currentMode == OverlayDisplayMode.EXPANDED || currentMode == OverlayDisplayMode.QUICK_MENU) {
                repositionForMeasuredExpandedHeight(measuredHeight)
            }
        }
        owner.attachToView(container)
        owner.onCreate()

        val params = createBaseParams(
            width = barWidth,
            x = savedBarX,
            y = savedBarY,
            watchOutside = false,
        )

        windowManager.addView(container, params)
        lifecycleOwner = owner
        rootContainer = container
        layoutParams = params
        isAttached = true
    }

    fun detach() {
        if (!isAttached) return
        val container = rootContainer
        runCatching {
            if (container != null && container.isAttachedToWindow) {
                windowManager.removeViewImmediate(container)
            }
        }
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        rootContainer = null
        layoutParams = null
        lastAppliedMeasuredHeight = 0
        isAttached = false
    }

    fun setVisible(visible: Boolean) {
        rootContainer?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun isVisible(): Boolean = isAttached && rootContainer?.visibility == View.VISIBLE

    fun currentPosition(): Pair<Int, Int> {
        val params = layoutParams ?: return Pair(savedBarX, savedBarY)
        return Pair(params.x, params.y)
    }

    fun currentRawTouch(): Pair<Float, Float> {
        val c = rootContainer ?: return Pair(0f, 0f)
        return Pair(c.lastRawX, c.lastRawY)
    }

    fun updateWidthFraction(widthFraction: Float) {
        val clampedFrac = widthFraction.coerceIn(0.60f, 0.98f)
        if (clampedFrac == currentWidthFraction) return
        currentWidthFraction = clampedFrac
        if (!isAttached || currentMode == OverlayDisplayMode.EDGE_DOCKED) return
        val safe = computeSafeArea()
        val newWidth = computeBarWidthPx(safe, currentWidthFraction)
        val params = layoutParams ?: return
        val (nx, ny) = OverlayGeometry.clampBounds(
            x = params.x,
            y = params.y,
            windowWidth = newWidth,
            windowHeight = lastMeasuredBarHeight,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        params.width = newWidth
        params.x = nx
        params.y = ny
        savedBarX = nx
        if (currentMode == OverlayDisplayMode.BAR) savedBarY = ny
        applyParams()
    }

    fun setMode(mode: OverlayDisplayMode, side: DockSide = dockSide) {
        if (!isAttached) return
        val params = layoutParams ?: return
        val safe = computeSafeArea()
        val barWidth = computeBarWidthPx(safe, currentWidthFraction)
        val barHeight = lastMeasuredBarHeight
        val cardEstimate = dpToPx(330)
        val quickMenuEstimate = dpToPx(72)

        when (mode) {
            OverlayDisplayMode.BAR -> {
                val targetY = if (currentMode == OverlayDisplayMode.EXPANDED || currentMode == OverlayDisplayMode.QUICK_MENU) {
                    lastAppliedBarYBeforeExpand
                } else {
                    savedBarY
                }
                val (cx, cy) = OverlayGeometry.clampBounds(
                    x = savedBarX,
                    y = targetY,
                    windowWidth = barWidth,
                    windowHeight = barHeight,
                    safeLeft = safe.left,
                    safeTop = safe.top,
                    safeRight = safe.right,
                    safeBottom = safe.bottom,
                )
                savedBarX = cx
                savedBarY = cy
                expandUpward = false
                lastAppliedMeasuredHeight = 0
                params.width = barWidth
                params.x = cx
                params.y = cy
                params.flags = baseFlags(watchOutside = false)
            }

            OverlayDisplayMode.QUICK_MENU -> {
                if (currentMode == OverlayDisplayMode.BAR) {
                    lastAppliedBarYBeforeExpand = savedBarY
                }
                expandUpward = OverlayGeometry.shouldExpandUpward(
                    barTopY = savedBarY,
                    barHeight = barHeight,
                    estimatedCardHeight = quickMenuEstimate,
                    safeBottom = safe.bottom,
                )
                val targetY = if (expandUpward) {
                    (savedBarY - quickMenuEstimate).coerceAtLeast(safe.top)
                } else {
                    savedBarY
                }
                val (cx, cy) = OverlayGeometry.clampBounds(
                    x = savedBarX,
                    y = targetY,
                    windowWidth = barWidth,
                    windowHeight = barHeight + quickMenuEstimate,
                    safeLeft = safe.left,
                    safeTop = safe.top,
                    safeRight = safe.right,
                    safeBottom = safe.bottom,
                )
                lastAppliedMeasuredHeight = 0
                params.width = barWidth
                params.x = cx
                params.y = cy
                params.flags = baseFlags(watchOutside = true)
            }

            OverlayDisplayMode.EXPANDED -> {
                if (currentMode == OverlayDisplayMode.BAR) {
                    lastAppliedBarYBeforeExpand = savedBarY
                }
                expandUpward = OverlayGeometry.shouldExpandUpward(
                    barTopY = savedBarY,
                    barHeight = barHeight,
                    estimatedCardHeight = cardEstimate,
                    safeBottom = safe.bottom,
                )
                val targetY = if (expandUpward) {
                    (savedBarY - cardEstimate).coerceAtLeast(safe.top)
                } else {
                    savedBarY
                }
                val (cx, cy) = OverlayGeometry.clampBounds(
                    x = savedBarX,
                    y = targetY,
                    windowWidth = barWidth,
                    windowHeight = barHeight + cardEstimate,
                    safeLeft = safe.left,
                    safeTop = safe.top,
                    safeRight = safe.right,
                    safeBottom = safe.bottom,
                )
                lastAppliedMeasuredHeight = 0
                params.width = barWidth
                params.x = cx
                params.y = cy
                params.flags = baseFlags(watchOutside = true)
            }

            OverlayDisplayMode.EDGE_DOCKED -> {
                dockSide = side
                val pillWidth = dpToPx(28)
                val pillHeight = dpToPx(48)
                val pillX = OverlayGeometry.computeDockX(
                    side = side,
                    safeLeft = safe.left,
                    safeRight = safe.right,
                    pillWidth = pillWidth,
                )
                val (_, cy) = OverlayGeometry.clampBounds(
                    x = pillX,
                    y = savedBarY,
                    windowWidth = pillWidth,
                    windowHeight = pillHeight,
                    safeLeft = safe.left,
                    safeTop = safe.top,
                    safeRight = safe.right,
                    safeBottom = safe.bottom,
                )
                savedBarY = cy
                expandUpward = false
                lastAppliedMeasuredHeight = 0
                params.width = pillWidth
                params.x = pillX
                params.y = cy
                params.flags = baseFlags(watchOutside = false)
            }
        }
        currentMode = mode
        applyParams()
    }

    private fun repositionForMeasuredExpandedHeight(measuredHeight: Int) {
        val params = layoutParams ?: return
        val safe = computeSafeArea()
        val desiredY = if (expandUpward) {
            val anchorBottom = lastAppliedBarYBeforeExpand + lastMeasuredBarHeight
            anchorBottom - measuredHeight
        } else {
            lastAppliedBarYBeforeExpand
        }
        val (cx, cy) = OverlayGeometry.clampBounds(
            x = params.x,
            y = desiredY,
            windowWidth = params.width,
            windowHeight = measuredHeight,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        if (cx != params.x || cy != params.y) {
            params.x = cx
            params.y = cy
            applyParams()
        }
    }

    /** Moves the overlay to absolute target coordinates (computed from raw screen touch coords), avoiding local-delta drift. */
    fun dragTo(targetX: Int, targetY: Int) {
        if (!isAttached) return
        val params = layoutParams ?: return
        val safe = computeSafeArea()
        lastUnclampedDragTargetX = targetX
        if (currentMode == OverlayDisplayMode.EDGE_DOCKED) {
            val pillHeight = dpToPx(48)
            val (_, ny) = OverlayGeometry.clampBounds(
                x = params.x,
                y = targetY,
                windowWidth = params.width,
                windowHeight = pillHeight,
                safeLeft = safe.left,
                safeTop = safe.top,
                safeRight = safe.right,
                safeBottom = safe.bottom,
            )
            if (params.y != ny) {
                params.y = ny
                savedBarY = ny
                applyParams()
            }
            return
        }

        val currentHeight = if ((currentMode == OverlayDisplayMode.EXPANDED || currentMode == OverlayDisplayMode.QUICK_MENU) && lastAppliedMeasuredHeight > 0) {
            lastAppliedMeasuredHeight
        } else {
            lastMeasuredBarHeight
        }
        val (nx, ny) = OverlayGeometry.clampBounds(
            x = targetX,
            y = targetY,
            windowWidth = params.width,
            windowHeight = currentHeight,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        if (params.x != nx || params.y != ny) {
            params.x = nx
            params.y = ny
            savedBarX = nx
            if (currentMode == OverlayDisplayMode.BAR) savedBarY = ny
            applyParams()
        }
    }

    /** Called on drag release. Returns (xFraction, yPx, dockedSideOrNull). */
    fun finishDrag(): Triple<Float, Int, DockSide?> {
        val params = layoutParams ?: return Triple(0.5f, savedBarY, null)
        val safe = computeSafeArea()
        if (currentMode == OverlayDisplayMode.EDGE_DOCKED) {
            return Triple(currentXFraction(safe), savedBarY, dockSide)
        }
        val rawX = rootContainer?.lastRawX ?: (params.x + params.width / 2f)
        val detected = OverlayGeometry.detectEdgeDockByPointer(
            rawPointerX = rawX,
            rawTargetX = lastUnclampedDragTargetX,
            safeLeft = safe.left,
            safeRight = safe.right,
            windowWidth = params.width,
            pointerEdgeThresholdPx = dpToPx(20),
            overshootThresholdPx = dpToPx(36),
        )
        if (detected != null) {
            val barWidth = computeBarWidthPx(safe, currentWidthFraction)
            savedBarX = safe.left + ((safe.safeWidth - barWidth) / 2).coerceAtLeast(0)
            setMode(OverlayDisplayMode.EDGE_DOCKED, detected)
            return Triple(0.5f, savedBarY, detected)
        }
        return Triple(currentXFraction(safe), savedBarY, null)
    }

    fun reclampForDisplayChange() {
        if (!isAttached) return
        setMode(currentMode, dockSide)
    }

    private fun currentXFraction(safe: SafeAreaBounds): Float {
        val barWidth = computeBarWidthPx(safe, currentWidthFraction)
        val span = (safe.safeWidth - barWidth).coerceAtLeast(1)
        return ((savedBarX - safe.left).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun computeBarWidthPx(safe: SafeAreaBounds, fraction: Float): Int {
        return OverlayGeometry.computeSafeBarWidth(
            safeWidth = safe.safeWidth,
            widthFraction = fraction,
            minWidthPx = dpToPx(240),
        )
    }

    private fun computeSafeArea(): SafeAreaBounds {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return SafeAreaBounds(
                left = insets.left,
                top = insets.top + dpToPx(4),
                right = (bounds.width() - insets.right).coerceAtLeast(insets.left + 1),
                bottom = (bounds.height() - insets.bottom - dpToPx(4)).coerceAtLeast(insets.top + dpToPx(60)),
                screenWidth = bounds.width(),
                screenHeight = bounds.height(),
            )
        } else {
            val dm = appContext.resources.displayMetrics
            val statusBar = dpToPx(28)
            val navBar = dpToPx(48)
            return SafeAreaBounds(
                left = 0,
                top = statusBar,
                right = dm.widthPixels,
                bottom = (dm.heightPixels - navBar).coerceAtLeast(statusBar + dpToPx(120)),
                screenWidth = dm.widthPixels,
                screenHeight = dm.heightPixels,
            )
        }
    }

    private fun createBaseParams(
        width: Int,
        x: Int,
        y: Int,
        watchOutside: Boolean,
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            baseFlags(watchOutside),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun baseFlags(watchOutside: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (watchOutside) {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        return flags
    }

    private fun applyParams() {
        val container = rootContainer ?: return
        val params = layoutParams ?: return
        if (container.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(container, params) }
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * density).roundToInt()

    private class OutsideTouchContainer(
        context: Context,
        private val onOutsideTouch: () -> Unit,
    ) : FrameLayout(context) {
        @Volatile
        var lastRawX: Float = 0f
            private set

        @Volatile
        var lastRawY: Float = 0f
            private set

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked != MotionEvent.ACTION_OUTSIDE) {
                lastRawX = ev.rawX
                lastRawY = ev.rawY
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun performClick(): Boolean = super.performClick()

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                performClick()
                onOutsideTouch()
                return true
            }
            return super.onTouchEvent(event)
        }
    }
}
