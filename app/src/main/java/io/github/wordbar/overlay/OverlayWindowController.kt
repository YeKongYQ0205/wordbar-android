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
)

class OverlayWindowController(
    context: Context,
    private val onOutsideTouchWhenExpanded: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = appContext.resources.displayMetrics.density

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
    private var savedBarY: Int = (48 * density).roundToInt()
    private var currentWidthFraction: Float = 0.86f
    private var lastAppliedBarYBeforeExpand: Int = savedBarY

    fun attach(
        initialXFraction: Float,
        initialYPx: Int,
        widthFraction: Float,
        content: @Composable () -> Unit,
    ) {
        if (isAttached) return
        currentWidthFraction = widthFraction.coerceIn(0.60f, 0.98f)
        val safe = computeSafeArea()
        val barWidth = computeBarWidthPx(safe.screenWidth, currentWidthFraction)
        val barHeightEstimate = dpToPx(46)
        val desiredX = ((safe.screenWidth - barWidth) * initialXFraction.coerceIn(0f, 1f)).roundToInt()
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
        currentMode = OverlayDisplayMode.BAR
        expandUpward = false

        val owner = OverlayLifecycleOwner()
        val container = OutsideTouchContainer(appContext) {
            if (currentMode == OverlayDisplayMode.EXPANDED) {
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
        isAttached = false
    }

    fun setVisible(visible: Boolean) {
        rootContainer?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun isVisible(): Boolean = isAttached && rootContainer?.visibility == View.VISIBLE

    fun updateWidthFraction(widthFraction: Float) {
        val clampedFrac = widthFraction.coerceIn(0.60f, 0.98f)
        if (clampedFrac == currentWidthFraction) return
        currentWidthFraction = clampedFrac
        if (!isAttached || currentMode == OverlayDisplayMode.EDGE_DOCKED) return
        val safe = computeSafeArea()
        val newWidth = computeBarWidthPx(safe.screenWidth, currentWidthFraction)
        val params = layoutParams ?: return
        val (nx, ny) = OverlayGeometry.clampBounds(
            x = params.x,
            y = params.y,
            windowWidth = newWidth,
            windowHeight = dpToPx(46),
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
        val barWidth = computeBarWidthPx(safe.screenWidth, currentWidthFraction)
        val barHeight = dpToPx(46)
        val cardEstimate = dpToPx(310)

        when (mode) {
            OverlayDisplayMode.BAR -> {
                val targetY = if (currentMode == OverlayDisplayMode.EXPANDED) {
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
                params.width = barWidth
                params.x = cx
                params.y = cy
                params.flags = baseFlags(watchOutside = false)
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
                    windowHeight = barHeight + dpToPx(240),
                    safeLeft = safe.left,
                    safeTop = safe.top,
                    safeRight = safe.right,
                    safeBottom = safe.bottom,
                )
                params.width = barWidth
                params.x = cx
                params.y = cy
                params.flags = baseFlags(watchOutside = true)
            }

            OverlayDisplayMode.EDGE_DOCKED -> {
                dockSide = side
                val pillWidth = dpToPx(28)
                val pillHeight = dpToPx(48)
                val pillX = if (side == DockSide.LEFT) 0 else (safe.screenWidth - pillWidth).coerceAtLeast(0)
                val (_, cy) = OverlayGeometry.clampBounds(
                    x = pillX,
                    y = savedBarY,
                    windowWidth = pillWidth,
                    windowHeight = pillHeight,
                    safeLeft = 0,
                    safeTop = safe.top,
                    safeRight = safe.screenWidth,
                    safeBottom = safe.bottom,
                )
                savedBarY = cy
                expandUpward = false
                params.width = pillWidth
                params.x = pillX
                params.y = cy
                params.flags = baseFlags(watchOutside = false)
            }
        }
        currentMode = mode
        applyParams()
    }

    fun dragBy(dxPx: Int, dyPx: Int) {
        if (!isAttached) return
        val params = layoutParams ?: return
        val safe = computeSafeArea()
        if (currentMode == OverlayDisplayMode.EDGE_DOCKED) {
            val pillHeight = dpToPx(48)
            val (_, ny) = OverlayGeometry.clampBounds(
                x = params.x,
                y = params.y + dyPx,
                windowWidth = params.width,
                windowHeight = pillHeight,
                safeLeft = 0,
                safeTop = safe.top,
                safeRight = safe.screenWidth,
                safeBottom = safe.bottom,
            )
            params.y = ny
            savedBarY = ny
            applyParams()
            return
        }

        val (nx, ny) = OverlayGeometry.clampBounds(
            x = params.x + dxPx,
            y = params.y + dyPx,
            windowWidth = params.width,
            windowHeight = dpToPx(46),
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        params.x = nx
        params.y = ny
        savedBarX = nx
        savedBarY = ny
        applyParams()
    }

    /** Called on drag release. Returns (xFraction, yPx, dockedSideOrNull). */
    fun finishDrag(): Triple<Float, Int, DockSide?> {
        val params = layoutParams ?: return Triple(0.5f, savedBarY, null)
        val safe = computeSafeArea()
        if (currentMode == OverlayDisplayMode.EDGE_DOCKED) {
            return Triple(currentXFraction(safe), savedBarY, dockSide)
        }
        val edgeThreshold = dpToPx(18)
        val detected = OverlayGeometry.detectEdgeDock(
            windowX = params.x,
            windowWidth = params.width,
            screenWidth = safe.screenWidth,
            edgeThresholdPx = edgeThreshold,
        )
        if (detected != null) {
            // Keep a sensible non-edge savedBarX so restoring from dock returns neatly inside screen
            val barWidth = computeBarWidthPx(safe.screenWidth, currentWidthFraction)
            savedBarX = ((safe.screenWidth - barWidth) / 2).coerceAtLeast(safe.left)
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
        val barWidth = computeBarWidthPx(safe.screenWidth, currentWidthFraction)
        val span = (safe.screenWidth - barWidth).coerceAtLeast(1)
        return (savedBarX.toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun computeBarWidthPx(screenWidth: Int, fraction: Float): Int {
        val minW = dpToPx(240)
        val target = (screenWidth * fraction).roundToInt()
        return target.coerceIn(minW.coerceAtMost(screenWidth), screenWidth)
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
                right = bounds.width() - insets.right,
                bottom = bounds.height() - insets.bottom - dpToPx(4),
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
