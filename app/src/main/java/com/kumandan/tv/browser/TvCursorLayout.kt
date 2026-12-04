package com.kumandan.tv.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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

class TvCursorLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var cursorEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) stopTicker()
            invalidate()
        }

    var speedMode: Int = 1 // 0 = Hassas, 1 = Dengeli, 2 = Hızlı

    private val density: Float = resources.displayMetrics.density.coerceAtLeast(1f)

    private var cursorX: Float = -1f
    private var cursorY: Float = -1f
    private var activeDirX: Int = 0
    private var activeDirY: Int = 0
    private var holdSteps: Int = 0
    private var clickPulseAlpha: Int = 0

    private var attachedTargetView: View? = null
    private var allowScrollOnEdges: Boolean = true
    private var onTopEdgeCallback: (() -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B0F17")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7DD3FC")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }

    private fun speedMultiplier(): Float {
        return when (speedMode) {
            0 -> 0.65f
            2 -> 1.45f
            else -> 1.0f
        }
    }

    private val moveRunnable = object : Runnable {
        override fun run() {
            if (!cursorEnabled || (activeDirX == 0 && activeDirY == 0)) return
            holdSteps++
            val mult = speedMultiplier()
            val speed = min(24f * mult * density, (7f + holdSteps * 0.85f) * mult * density)
            stepCursor(activeDirX * speed, activeDirY * speed)
            handler.postDelayed(this, 16L)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (cursorX < 0f || cursorY < 0f)) {
            cursorX = w * 0.5f
            cursorY = h * 0.45f
        } else if (w > 0 && h > 0) {
            cursorX = cursorX.coerceIn(0f, w.toFloat())
            cursorY = cursorY.coerceIn(0f, h.toFloat())
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!cursorEnabled || width == 0 || height == 0) return

        val pad = 6f * density
        val maxW = (width - pad).coerceAtLeast(pad)
        val maxH = (height - pad).coerceAtLeast(pad)
        val x = cursorX.coerceIn(pad, maxW)
        val y = cursorY.coerceIn(pad, maxH)

        if (clickPulseAlpha > 0) {
            ringPaint.alpha = clickPulseAlpha
            canvas.drawCircle(x, y, 22f * density, ringPaint)
            clickPulseAlpha = (clickPulseAlpha - 25).coerceAtLeast(0)
            if (clickPulseAlpha > 0) postInvalidateOnAnimation()
        }

        // Crisp pointer circle + outer ring for high visibility on dark/bright videos
        canvas.drawCircle(x, y, 11f * density, strokePaint)
        canvas.drawCircle(x, y, 9f * density, fillPaint)
    }

    fun placeBelowTopEdge() {
        stopTicker()
        val minMargin = 4f * density
        val targetY = 48f * density
        cursorY = if (height > minMargin * 2) {
            targetY.coerceIn(minMargin, height - minMargin)
        } else {
            targetY
        }
        invalidate()
    }

    fun scrollPage(direction: Int, targetView: View) {
        val h = if (height > 0) height else targetView.height
        val delta = (direction * h * 0.55f).roundToInt()
        if (delta != 0) {
            targetView.scrollBy(0, delta)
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
                dispatchSyntheticClick(targetView)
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
                val initialStep = 10f * speedMultiplier() * density
                stepCursor(dx * initialStep, dy * initialStep)
                handler.removeCallbacks(moveRunnable)
                handler.postDelayed(moveRunnable, 16L)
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
        val edgePad = 4f * density
        val scrollThreshold = 72f * density
        val scrollStep = (24f * density).roundToInt()
        val targetView = attachedTargetView

        val nextX = (cursorX + deltaX).coerceIn(edgePad, (w - edgePad).coerceAtLeast(edgePad))
        var nextY = cursorY + deltaY

        if (deltaY > 0 && nextY > h - scrollThreshold && allowScrollOnEdges && targetView != null) {
            targetView.scrollBy(0, scrollStep)
        } else if (deltaY < 0 && nextY < scrollThreshold && targetView != null) {
            if (allowScrollOnEdges && targetView.scrollY > 0) {
                targetView.scrollBy(0, -scrollStep)
            } else if (nextY <= edgePad) {
                val cb = onTopEdgeCallback
                if (cb != null) {
                    stopTicker()
                    cursorY = (12f * density).coerceIn(edgePad, (h - edgePad).coerceAtLeast(edgePad))
                    invalidate()
                    cb.invoke()
                    return
                }
            }
        }

        nextY = nextY.coerceIn(edgePad, (h - edgePad).coerceAtLeast(edgePad))
        cursorX = nextX
        cursorY = nextY
        invalidate()
    }

    private fun dispatchSyntheticClick(targetView: View) {
        val now = SystemClock.uptimeMillis()
        val x = cursorX.coerceIn(0f, width.toFloat())
        val y = cursorY.coerceIn(0f, height.toFloat())

        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        val up = MotionEvent.obtain(now, now + 45L, MotionEvent.ACTION_UP, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        targetView.dispatchTouchEvent(down)
        targetView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()

        clickPulseAlpha = 230
        invalidate()
    }

    fun stopTicker() {
        activeDirX = 0
        activeDirY = 0
        holdSteps = 0
        handler.removeCallbacks(moveRunnable)
    }

    override fun onDetachedFromWindow() {
        stopTicker()
        super.onDetachedFromWindow()
    }
}
