package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Простой график пульсовой волны. */
class PulseGraphView(context: Context) : View(context) {
    private var data = DoubleArray(0)
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 80, 90)
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeJoin = Paint.Join.ROUND
    }

    fun setData(values: DoubleArray) {
        data = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(30, 30, 36))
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
        val pad = h * 0.1f
        path.reset()
        for (i in data.indices) {
            val x = i * w / (data.size - 1)
            val y = (h - pad - (data[i] - min) / range * (h - 2 * pad)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, paint)
    }
}
