package com.example.dron_test

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class RoiOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val handler = Handler(Looper.getMainLooper())

    private val boxPaint = Paint().apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 5f
        isAntiAlias = true
    }

    private val fillPaint = Paint().apply {
        color = Color.argb(35, 255, 255, 0)
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val crossPaint = Paint().apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    private val textPaint = Paint().apply {
        color = Color.YELLOW
        textSize = 34f
        isAntiAlias = true
    }

    private var trackingBox: RectF? = null
    private var selectionBox: RectF? = null
    private var showSelection = false

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    private var roiListener: ((
        centerX: Float,
        centerY: Float,
        previewRect: RectF
    ) -> Unit)? = null

    private val hideSelectionRunnable = Runnable {
        showSelection = false
        selectionBox = null
        invalidate()
    }

    init {
        isClickable = true
        isFocusable = true
        isEnabled = true
    }

    fun setOnTargetTouchListener(
        listener: (
            centerX: Float,
            centerY: Float,
            previewRect: RectF
        ) -> Unit
    ) {
        roiListener = listener
    }

    fun showSelectionBox(rect: RectF) {
        selectionBox = rect
        showSelection = true

        handler.removeCallbacks(hideSelectionRunnable)
        handler.postDelayed(hideSelectionRunnable, 700L)

        invalidate()
    }

    fun setTrackingBox(rect: RectF?) {
        trackingBox = rect
        invalidate()
    }

    fun clearAll() {
        trackingBox = null
        selectionBox = null
        showSelection = false
        handler.removeCallbacks(hideSelectionRunnable)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = System.currentTimeMillis()
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_UP -> {
                val upX = event.x
                val upY = event.y
                val dt = System.currentTimeMillis() - downTime

                val dx = kotlin.math.abs(upX - downX)
                val dy = kotlin.math.abs(upY - downY)

                val isTap = dx < 90f && dy < 90f && dt < 1200L

                if (isTap) {
                    val previewRect = makePreviewRect(upX, upY)
                    showSelectionBox(previewRect)
                    roiListener?.invoke(upX, upY, previewRect)
                }

                parent.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }

        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun makePreviewRect(centerX: Float, centerY: Float): RectF {
        val roiWidth = width * 0.22f
        val roiHeight = height * 0.35f

        var left = centerX - roiWidth / 2f
        var right = centerX + roiWidth / 2f
        var top = centerY - roiHeight / 2f
        var bottom = centerY + roiHeight / 2f

        if (left < 0f) {
            right -= left
            left = 0f
        }

        if (right > width.toFloat()) {
            val overflow = right - width.toFloat()
            left -= overflow
            right = width.toFloat()
        }

        if (top < 0f) {
            bottom -= top
            top = 0f
        }

        if (bottom > height.toFloat()) {
            val overflow = bottom - height.toFloat()
            top -= overflow
            bottom = height.toFloat()
        }

        left = left.coerceIn(0f, width.toFloat())
        right = right.coerceIn(0f, width.toFloat())
        top = top.coerceIn(0f, height.toFloat())
        bottom = bottom.coerceIn(0f, height.toFloat())

        return RectF(
            min(left, right),
            min(top, bottom),
            max(left, right),
            max(top, bottom)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val selected = selectionBox

        if (showSelection && selected != null) {
            canvas.drawRect(selected, fillPaint)
            canvas.drawRect(selected, boxPaint)

            val cx = (selected.left + selected.right) / 2f
            val cy = (selected.top + selected.bottom) / 2f

            canvas.drawLine(cx - 20f, cy, cx + 20f, cy, crossPaint)
            canvas.drawLine(cx, cy - 20f, cx, cy + 20f, crossPaint)

            canvas.drawText(
                "SELECTED",
                selected.left,
                if (selected.top > 42f) selected.top - 10f else selected.bottom + 40f,
                textPaint
            )
        }

        val tracking = trackingBox

        if (tracking != null) {
            canvas.drawRect(tracking, boxPaint)

            val cx = (tracking.left + tracking.right) / 2f
            val cy = (tracking.top + tracking.bottom) / 2f

            canvas.drawLine(cx - 18f, cy, cx + 18f, cy, crossPaint)
            canvas.drawLine(cx, cy - 18f, cx, cy + 18f, crossPaint)

            canvas.drawText(
                "PERSON",
                tracking.left,
                if (tracking.top > 42f) tracking.top - 10f else tracking.bottom + 40f,
                textPaint
            )
        }
    }
}