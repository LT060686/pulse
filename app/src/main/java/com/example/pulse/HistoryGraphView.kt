package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** График пульса по дням для дневника. */
class HistoryGraphView(context: Context) : View(context) {
    private var data: List<Measurement> = emptyList()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.RED
        style = Paint.Style.STROKE
        strokeWidth = context.dp(3).toFloat()
        strokeJoin = Paint.Join.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.RED }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(50, 255, 255, 255)
        strokeWidth = 2f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.GRAY
        textSize = context.dp(12).toFloat()
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.GRAY
        textSize = context.dp(14).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()

    /** Принимает замеры по времени, показывает последние 30. */
    fun setData(list: List<Measurement>) {
        data = list.takeLast(30)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (data.isEmpty()) {
            canvas.drawText("Пока нет замеров", w / 2, h / 2, emptyPaint)
            return
        }
        var min = data.minOf { it.bpm }
        var max = data.maxOf { it.bpm }
        min = ((min - 5) / 10) * 10
        max = ((max + 14) / 10) * 10
        if (max - min < 20) max = min + 20

        val left = context.dp(36).toFloat()
        val right = w - context.dp(12)
        val top = context.dp(12).toFloat()
        val bottom = h - context.dp(12)

        // Сетка и подписи
        val steps = 4
        for (i in 0..steps) {
            val value = min + (max - min) * i / steps
            val y = bottom - (bottom - top) * i / steps
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(value.toString(), 0f, y + labelPaint.textSize / 3, labelPaint)
        }

        fun xAt(i: Int): Float =
            if (data.size == 1) (left + right) / 2 else left + (right - left) * i / (data.size - 1)

        fun yAt(bpm: Int): Float = bottom - (bottom - top) * (bpm - min) / (max - min).toFloat()

        path.reset()
        for (i in data.indices) {
            val x = xAt(i)
            val y = yAt(data[i].bpm)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
        val r = context.dp(4).toFloat()
        for (i in data.indices) canvas.drawCircle(xAt(i), yAt(data[i].bpm), r, dotPaint)
    }
}
