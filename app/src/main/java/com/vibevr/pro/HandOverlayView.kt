package com.vibevr.pro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class HandOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var handsPoints: List<List<Pair<Float, Float>>> = emptyList()
    private var cursorX: Float = -1f
    private var cursorY: Float = -1f
    private var isPinching: Boolean = false
    private var isTwoHandResize: Boolean = false

    private val bonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 56, 189, 248)
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }

    private val jointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 34, 197, 94)
        style = Paint.Style.FILL
    }

    private val cursorRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 4f
        style = Paint.Style.STROKE
    }

    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 56, 189, 248)
        style = Paint.Style.FILL
    }

    private val connections = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 17 to 18, 18 to 19, 19 to 20, 0 to 17
    )

    fun updateHands(
        hands: List<List<Pair<Float, Float>>>,
        cx: Float,
        cy: Float,
        pinching: Boolean,
        resizing: Boolean
    ) {
        handsPoints = hands
        cursorX = cx
        cursorY = cy
        isPinching = pinching
        isTwoHandResize = resizing
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        for (hand in handsPoints) {
            if (hand.size < 21) continue
            for ((a, b) in connections) {
                val p1 = hand[a]
                val p2 = hand[b]
                canvas.drawLine(p1.first * w, p1.second * h, p2.first * w, p2.second * h, bonePaint)
            }
            for ((x, y) in hand) {
                canvas.drawCircle(x * w, y * h, 5f, jointPaint)
            }
        }

        if (cursorX in 0f..1f && cursorY in 0f..1f) {
            val px = cursorX * w
            val py = cursorY * h
            cursorFill.color = when {
                isTwoHandResize -> Color.argb(210, 250, 204, 21)
                isPinching -> Color.argb(220, 34, 197, 94)
                else -> Color.argb(170, 56, 189, 248)
            }
            val radius = if (isPinching || isTwoHandResize) 16f else 11f
            canvas.drawCircle(px, py, radius, cursorFill)
            canvas.drawCircle(px, py, radius, cursorRing)
        }
    }
}
