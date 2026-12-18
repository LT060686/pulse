package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.min

/** Цифры как на табло прибора: семь сегментов, незажжённые сегменты слегка видны. */
class SevenSegmentView(context: Context, private val digits: Int = 3) : View(context) {

    var text: String = ""
        set(value) {
            field = value
            invalidate()
        }

    var color: Int = MonitorView.HR_GREEN
        set(value) {
            field = value
            onPaint.color = value
            offPaint.color = Color.argb(28, Color.red(value), Color.green(value), Color.blue(value))
            invalidate()
        }

    private val onPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MonitorView.HR_GREEN }
    private val offPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 57, 255, 106) }
    private val seg = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        // Цифра: ширина = 0.52 высоты, промежуток = 0.22 ширины цифры
        val digitH = min(h, w / (digits * 0.52f + (digits - 1) * 0.52f * 0.22f) * 0.97f)
        val digitW = digitH * 0.52f
        val gap = digitW * 0.22f
        val total = digitW * digits + gap * (digits - 1)
        val x0 = (w - total) / 2
        val y0 = (h - digitH) / 2
        val padded = text.padStart(digits, ' ').takeLast(digits)

        canvas.save()
        val skew = 0.08f
        canvas.translate(skew * (y0 + digitH), 0f)
        canvas.skew(-skew, 0f)
        for (i in 0 until digits) {
            drawDigit(canvas, padded[i], x0 + i * (digitW + gap), y0, digitW, digitH)
        }
        canvas.restore()
    }

    private fun mask(c: Char): Int = when (c) {
        '0' -> 0b0111111
        '1' -> 0b0000110
        '2' -> 0b1011011
        '3' -> 0b1001111
        '4' -> 0b1100110
        '5' -> 0b1101101
        '6' -> 0b1111101
        '7' -> 0b0000111
        '8' -> 0b1111111
        '9' -> 0b1101111
        '-' -> 0b1000000
        else -> 0
    }

    private fun drawDigit(canvas: Canvas, c: Char, x: Float, y: Float, w: Float, h: Float) {
        val m = mask(c)
        val t = w * 0.2f
        val g = t * 0.18f
        val ht = t / 2
        val midY = y + h / 2
        val segs = arrayOf(
            floatArrayOf(x + ht + g, y + ht, x + w - ht - g, y + ht, 0f),
            floatArrayOf(x + w - ht, y + ht + g, x + w - ht, midY - g, 1f),
            floatArrayOf(x + w - ht, midY + g, x + w - ht, y + h - ht - g, 1f),
            floatArrayOf(x + ht + g, y + h - ht, x + w - ht - g, y + h - ht, 0f),
            floatArrayOf(x + ht, midY + g, x + ht, y + h - ht - g, 1f),
            floatArrayOf(x + ht, y + ht + g, x + ht, midY - g, 1f),
            floatArrayOf(x + ht + g, midY, x + w - ht - g, midY, 0f)
        )
        for (i in 0 until 7) {
            val s = segs[i]
            seg.reset()
            if (s[4] < 0.5f) {
                seg.moveTo(s[0], s[1])
                seg.lineTo(s[0] + ht, s[1] - ht)
                seg.lineTo(s[2] - ht, s[3] - ht)
                seg.lineTo(s[2], s[3])
                seg.lineTo(s[2] - ht, s[3] + ht)
                seg.lineTo(s[0] + ht, s[1] + ht)
            } else {
                seg.moveTo(s[0], s[1])
                seg.lineTo(s[0] + ht, s[1] + ht)
                seg.lineTo(s[2] + ht, s[3] - ht)
                seg.lineTo(s[2], s[3])
                seg.lineTo(s[2] - ht, s[3] - ht)
                seg.lineTo(s[0] - ht, s[1] + ht)
            }
            seg.close()
            canvas.drawPath(seg, if (m and (1 shl i) != 0) onPaint else offPaint)
        }
    }
}
