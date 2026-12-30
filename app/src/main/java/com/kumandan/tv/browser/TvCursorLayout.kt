package com.kumandan.tv.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lightweight, precision arrow cursor overlay tuned for classic TV remotes
 * on low-headroom SoCs (MediaTek MT5891 / 2 GB RAM).
 * Uses a calm 30fps tick, throttled edge scrolling, and sticky-key release guards.
 */
class TvCursorLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var cursorEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                stopTicker()
                cancelCursorLongPress()
                overClickableTarget = false
            }
            invalidate()
        }

    var speedMode: Int = 1 // 0 = Hassas, 1 = Dengeli, 2 = Hızlı

    var overClickableTarget: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var onLongPressCenter: (() -> Unit)? = null
    var onCursorMoved: ((xRatio: Float, yRatio: Float) -> Unit)? = null
    var externalJsScroll: ((dyPx: Int) -> Unit)? = null
    var externalScrollYProvider: (() -> Int)? = null

    private val density: Float = resources.displayMetrics.density.coerceAtLeast(1f)

    private var cursorX: Float = -1f
    private var cursorY: Float = -1f
    private var activeDirX: Int = 0
    private var activeDirY: Int = 0
    private var holdSteps: Int = 0
    private var clickPulseAlpha: Int = 0
    private var lastEdgeScrollMs: Long = 0L

    private var centerLongPressFired: Boolean = false
    private var attachedTargetView: View? = null
    private var allowScrollOnEdges: Boolean = true
    private var onTopEdgeCallback: (() -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val arrowPath = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    private val clickableFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4ADE80")
        style = Paint.Style.FILL
    }
    private val clickableHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#86EFAC")
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#070B14")
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }

    private val longPressRunnable = Runnable {
        if (!cursorEnabled) return@Runnable
        centerLongPressFired = true
        onLongPressCenter?.invoke()
    }

    private fun speedMultiplier(): Float {
        return when (speedMode) {
            0 -> 0.65f
            2 -> 1.45f
            else -> 1.0f
        }
    }

    // 33ms (~30fps) avoids starving the Android 9 UI thread while keeping motion crisp and controllable
    private val moveRunnable = object : Runnable {
        override fun run() {
            if (!cursorEnabled || (activeDirX == 0 && activeDirY == 0)) return
            holdSteps++
            val mult = speedMultiplier()
            val rawSpeed = when {
                holdSteps <= 6 -> 4.5f + holdSteps * 0.7f
                holdSteps <= 16 -> 8.7f + (holdSteps - 6) * 1.1f
                else -> 19.7f + (holdSteps - 16) * 0.8f
            }
            val speed = min(30f * mult * density, rawSpeed * mult * density)
            stepCursor(activeDirX * speed, activeDirY * speed)
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (cursorX < 0f || cursorY < 0f)) {
            cursorX = w * 0.5f
            cursorY = h * 0.42f
        } else if (w > 0 && h > 0) {
            cursorX = cursorX.coerceIn(0f, w.toFloat())
            cursorY = cursorY.coerceIn(0f, h.toFloat())
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            stopTicker()
            cancelCursorLongPress()
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE) {
            stopTicker()
            cancelCursorLongPress()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!cursorEnabled || width == 0 || height == 0) return

        val pad = 3f * density
        val maxW = (width - pad).coerceAtLeast(pad)
        val maxH = (height - pad).coerceAtLeast(pad)
        val x = cursorX.coerceIn(pad, maxW)
        val y = cursorY.coerceIn(pad, maxH)

        if (clickPulseAlpha > 0) {
            ringPaint.alpha = clickPulseAlpha
            canvas.drawCircle(x, y, 18f * density, ringPaint)
            clickPulseAlpha = (clickPulseAlpha - 35).coerceAtLeast(0)
            if (clickPulseAlpha > 0) postInvalidateDelayed(33L)
        }

        if (overClickableTarget) {
            canvas.drawCircle(x, y, 10f * density, clickableHaloPaint)
        }

        // Crisp classic arrow pointer whose tip is the exact click coordinate (x, y)
        val s = 1.15f * density
        arrowPath.reset()
        arrowPath.moveTo(x, y)
        arrowPath.lineTo(x, y + 20f * s)
        arrowPath.lineTo(x + 5.2f * s, y + 15.2f * s)
        arrowPath.lineTo(x + 9.2f * s, y + 23f * s)
        arrowPath.lineTo(x + 12.2f * s, y + 21.5f * s)
        arrowPath.lineTo(x + 8.3f * s, y + 14f * s)
        arrowPath.lineTo(x + 14.5f * s, y + 14f * s)
        arrowPath.close()

        canvas.drawPath(arrowPath, if (overClickableTarget) clickableFillPaint else fillPaint)
        canvas.drawPath(arrowPath, strokePaint)
    }

    fun currentRatios(): Pair<Float, Float> {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        return (cursorX / w).coerceIn(0.02f, 0.98f) to (cursorY / h).coerceIn(0.02f, 0.98f)
    }

    fun setCursorByRatio(xRatio: Float, yRatio: Float) {
        if (width <= 0 || height <= 0) return
        val pad = 4f * density
        cursorX = (xRatio.coerceIn(0.02f, 0.98f) * width).coerceIn(pad, (width - pad).coerceAtLeast(pad))
        cursorY = (yRatio.coerceIn(0.02f, 0.98f) * height).coerceIn(pad, (height - pad).coerceAtLeast(pad))
        invalidate()
        notifyMoved()
    }

    fun dispatchTapAtRatio(targetView: View, xRatio: Float, yRatio: Float) {
        val w = width.toFloat().coerceAtLeast(targetView.width.toFloat()).coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(targetView.height.toFloat()).coerceAtLeast(1f)
        val x = (xRatio.coerceIn(0.02f, 0.98f) * w)
        val y = (yRatio.coerceIn(0.02f, 0.98f) * h)
        dispatchTouchAt(targetView, x, y)
    }

    fun placeBelowTopEdge() {
        stopTicker()
        cancelCursorLongPress()
        val minMargin = 4f * density
        val targetY = 52f * density
        cursorY = if (height > minMargin * 2) {
            targetY.coerceIn(minMargin, height - minMargin)
        } else {
            targetY
        }
        invalidate()
        notifyMoved()
    }

    fun scrollPage(direction: Int, targetView: View) {
        val h = if (height > 0) height else targetView.height
        val delta = (direction * h * 0.55f).roundToInt()
        if (delta != 0) {
            targetView.scrollBy(0, delta)
            externalJsScroll?.invoke(delta)
        }
    }

    fun handleDpadKeyEvent(
        event: KeyEvent,
        targetView: View,
        allowScroll: Boolean = true,
        onTopEdgeReached: (() -> Unit)? = null
    ): Boolean {
        if (!cursorEnabled) return false
        attachedTargetView = targetView
        allowScrollOnEdges = allowScroll
        onTopEdgeCallback = onTopEdgeReached

        val keyCode = event.keyCode
        val action = event.action

        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                centerLongPressFired = false
                if (onLongPressCenter != null) {
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 550L)
                }
            } else if (action == KeyEvent.ACTION_UP) {
                cancelCursorLongPress()
                if (!centerLongPressFired) {
                    dispatchSyntheticClick(targetView)
                }
                centerLongPressFired = false
            }
            return true
        }

        val (dx, dy) = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1 to 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1 to 0
            KeyEvent.KEYCODE_DPAD_UP -> 0 to -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 0 to 1
            else -> return false
        }

        if (action == KeyEvent.ACTION_DOWN) {
            if (activeDirX != dx || activeDirY != dy) {
                activeDirX = dx
                activeDirY = dy
                holdSteps = 0
                val tapDp = when (speedMode) {
                    0 -> 6f
                    2 -> 13f
                    else -> 9f
                }
                val initialStep = tapDp * density
                stepCursor(dx * initialStep, dy * initialStep)
                handler.removeCallbacks(moveRunnable)
                handler.postDelayed(moveRunnable, 130L)
            }
            return true
        } else if (action == KeyEvent.ACTION_UP) {
            stopTicker()
            return true
        }

        return false
    }

    private fun stepCursor(deltaX: Float, deltaY: Float) {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val edgePad = 3f * density
        val scrollThreshold = 68f * density
        val scrollStep = (54f * density).roundToInt()
        val targetView = attachedTargetView
        val now = SystemClock.uptimeMillis()

        val nextX = (cursorX + deltaX).coerceIn(edgePad, (w - edgePad).coerceAtLeast(edgePad))
        var nextY = cursorY + deltaY

        if (deltaY > 0 && nextY > h - scrollThreshold && allowScrollOnEdges && targetView != null) {
            if (now - lastEdgeScrollMs >= EDGE_SCROLL_THROTTLE_MS) {
                lastEdgeScrollMs = now
                targetView.scrollBy(0, scrollStep)
                externalJsScroll?.invoke(scrollStep)
            }
        } else if (deltaY < 0 && nextY < scrollThreshold && targetView != null) {
            if (nextY <= edgePad) {
                val currentScrollY = externalScrollYProvider?.invoke() ?: targetView.scrollY
                if (currentScrollY <= 4) {
                    val cb = onTopEdgeCallback
                    if (cb != null) {
                        stopTicker()
                        cursorY = (16f * density).coerceIn(edgePad, (h - edgePad).coerceAtLeast(edgePad))
                        invalidate()
                        cb.invoke()
                        return
                    }
                } else if (allowScrollOnEdges && now - lastEdgeScrollMs >= EDGE_SCROLL_THROTTLE_MS) {
                    lastEdgeScrollMs = now
                    targetView.scrollBy(0, -scrollStep)
                    externalJsScroll?.invoke(-scrollStep)
                }
            } else if (allowScrollOnEdges && now - lastEdgeScrollMs >= EDGE_SCROLL_THROTTLE_MS) {
                lastEdgeScrollMs = now
                targetView.scrollBy(0, -scrollStep)
                externalJsScroll?.invoke(-scrollStep)
            }
        }

        nextY = nextY.coerceIn(edgePad, (h - edgePad).coerceAtLeast(edgePad))
        cursorX = nextX
        cursorY = nextY
        invalidate()
        notifyMoved()
    }

    private fun notifyMoved() {
        val cb = onCursorMoved ?: return
        if (width <= 0 || height <= 0) return
        val (xr, yr) = currentRatios()
        cb.invoke(xr, yr)
    }

    private fun dispatchSyntheticClick(targetView: View) {
        val x = cursorX.coerceIn(0f, width.toFloat())
        val y = cursorY.coerceIn(0f, height.toFloat())
        dispatchTouchAt(targetView, x, y)
    }

    private var pendingUpRunnable: Runnable? = null
    private var pendingUpTarget: View? = null
    private var pendingDownTime: Long = 0L
    private var pendingTapX: Float = 0f
    private var pendingTapY: Float = 0f

    private fun obtainFingerEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1.0f
                size = 0.05f
            }
        )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            0,
            1.0f,
            1.0f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
    }

    private fun cancelPendingTap() {
        val r = pendingUpRunnable ?: return
        handler.removeCallbacks(r)
        pendingUpRunnable = null
        val target = pendingUpTarget
        pendingUpTarget = null
        if (target != null) {
            val cancel = obtainFingerEvent(
                downTime = pendingDownTime,
                eventTime = SystemClock.uptimeMillis(),
                action = MotionEvent.ACTION_CANCEL,
                x = pendingTapX,
                y = pendingTapY
            )
            try {
                target.dispatchTouchEvent(cancel)
            } catch (_: Throwable) {
            } finally {
                cancel.recycle()
            }
        }
    }

    private fun dispatchTouchAt(targetView: View, x: Float, y: Float) {
        cancelPendingTap()
        val downTime = SystemClock.uptimeMillis()
        pendingDownTime = downTime
        pendingTapX = x
        pendingTapY = y
        pendingUpTarget = targetView

        val down = obtainFingerEvent(downTime, downTime, MotionEvent.ACTION_DOWN, x, y)
        try {
            targetView.dispatchTouchEvent(down)
        } finally {
            down.recycle()
        }

        val upRunnable = Runnable {
            pendingUpRunnable = null
            val target = pendingUpTarget ?: return@Runnable
            pendingUpTarget = null
            val upTime = SystemClock.uptimeMillis().coerceAtLeast(downTime + 1L)
            val up = obtainFingerEvent(downTime, upTime, MotionEvent.ACTION_UP, x, y)
            try {
                target.dispatchTouchEvent(up)
            } catch (_: Throwable) {
            } finally {
                up.recycle()
            }
        }
        pendingUpRunnable = upRunnable
        handler.postDelayed(upRunnable, TAP_HOLD_DURATION_MS)

        clickPulseAlpha = 230
        invalidate()
    }

    private fun cancelCursorLongPress() {
        handler.removeCallbacks(longPressRunnable)
    }

    fun stopTicker() {
        activeDirX = 0
        activeDirY = 0
        holdSteps = 0
        handler.removeCallbacks(moveRunnable)
    }

    override fun onDetachedFromWindow() {
        stopTicker()
        cancelCursorLongPress()
        cancelPendingTap()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TICK_INTERVAL_MS = 33L
        private const val EDGE_SCROLL_THROTTLE_MS = 95L
        private const val TAP_HOLD_DURATION_MS = 65L
    }
}
