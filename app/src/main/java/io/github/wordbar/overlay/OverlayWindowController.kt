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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    var panelSpace by mutableStateOf(OverlayGeometry.PanelSpace(false, 0))
        private set

    private var savedBarX: Int = 0
    private var savedBarY: Int = (48 * appContext.resources.displayMetrics.density).roundToInt()
    private var currentWidthFraction: Float = 0.86f
    private var lastMeasuredBarHeight: Int = dpToPx(48)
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
        val barHeightEstimate = dpToPx(48)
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
        owner.attachToView(container)
        owner.onCreate()

        val params = createBaseParams(
            width = barWidth,
            x = savedBarX,
            y = savedBarY,
            watchOutside = false,
        )

        anchorWindow(params, safe, barHeightEstimate)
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

    fun currentPosition(): Pair<Int, Int> {
        val params = layoutParams ?: return Pair(savedBarX, savedBarY)
        return Pair(params.x, savedBarY)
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
        setMode(currentMode)
    }

    fun onBarMeasured(height: Int) {
        if (height <= 0 || height == lastMeasuredBarHeight) return
        lastMeasuredBarHeight = height
        if (isAttached && currentMode != OverlayDisplayMode.EDGE_DOCKED) {
            setMode(currentMode)
        }
    }

    fun setMode(mode: OverlayDisplayMode, side: DockSide = dockSide) {
        val params = layoutParams ?: return
        val safe = computeSafeArea()
        val docked = mode == OverlayDisplayMode.EDGE_DOCKED
        val width = if (docked) dpToPx(28) else computeBarWidthPx(safe, currentWidthFraction)
        val height = if (docked) dpToPx(48) else lastMeasuredBarHeight
        val (x, y) = OverlayGeometry.clampBounds(
            savedBarX, savedBarY, width, height, safe.left, safe.top, safe.right, safe.bottom,
        )
        savedBarY = y
        if (!docked) savedBarX = x
        dockSide = side
        currentMode = mode
        params.width = width
        params.x = if (docked) OverlayGeometry.computeDockX(side, safe.left, safe.right, width) else x
        params.flags = baseFlags(mode == OverlayDisplayMode.EXPANDED || mode == OverlayDisplayMode.QUICK_MENU)
        anchorWindow(params, safe, height)
        applyParams()
    }

    // Keep the same window edge fixed before, during and after Compose measures the panel.
    // savedBarY always refers to the bar's top, never to the top of the combined window.
    private fun anchorWindow(params: WindowManager.LayoutParams, safe: SafeAreaBounds, height: Int) {
        panelSpace = OverlayGeometry.panelSpace(savedBarY, height, safe.top, safe.bottom)
        val above = panelSpace.above && currentMode != OverlayDisplayMode.EDGE_DOCKED
        params.gravity = Gravity.START or (if (above) Gravity.BOTTOM else Gravity.TOP)
        params.y = if (above) safe.screenHeight - savedBarY - height else savedBarY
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

        val (nx, ny) = OverlayGeometry.clampBounds(
            x = targetX,
            y = targetY,
            windowWidth = params.width,
            windowHeight = lastMeasuredBarHeight,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
        )
        if (params.x != nx || savedBarY != ny) {
            params.x = nx
            savedBarX = nx
            savedBarY = ny
            anchorWindow(params, safe, lastMeasuredBarHeight)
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
            @Suppress("DEPRECATION")
            val dm = android.util.DisplayMetrics().also { windowManager.defaultDisplay.getRealMetrics(it) }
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
            // SafeAreaBounds already accounts for bars and cutouts in display coordinates.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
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
