package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Пульсовая волна в реальном времени. */
class PulseGraphView(context: Context) : View(context) {
    private var data = DoubleArray(0)
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Palette.RED
        style = Paint.Style.STROKE
        strokeWidth = context.dp(2).toFloat() + 1f
        strokeJoin = Paint.Join.ROUND
    }

    fun setData(values: DoubleArray) {
        data = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (data.size < 2) return
        var min = data[0]
        var max = data[0]
        for (v in data) {
            if (v < min) min = v
            if (v > max) max = v
        }
        val range = if (max - min < 1e-6) 1.0 else max - min
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = h * 0.12f
        path.reset()
        for (i in data.indices) {
            val x = i * w / (data.size - 1)
            val y = (h - pad - (data[i] - min) / range * (h - 2 * pad)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }
}
