package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.max

/**
 * Экран кардиомонитора: пульс семисегментными цифрами,
 * мигающий значок сердца, бегущая пульсовая волна (PLETH) и строка состояния.
 */
class MonitorView(context: Context) : View(context) {

    companion object {
        val HR_GREEN = Color.rgb(57, 255, 106)
        val PLETH_CYAN = Color.rgb(64, 224, 255)
        val ALARM_YELLOW = Color.rgb(255, 214, 0)
        val ALARM_RED = Color.rgb(255, 64, 64)
        private const val SWEEP_MS = 5000L
        private const val SLOTS = 400
        private const val GAP = 14
    }

    // ---------- Состояние ----------
    private var bpm: Int = 0
    var statusText: String = "ГОТОВ К ИЗМЕРЕНИЮ"
        private set
    private var statusColor: Int = HR_GREEN
    private var statusBlink = false
    var timerText: String = ""
        set(value) {
            field = value
            invalidate()
        }
    private var beatTime = -10_000L

    // Бегущая волна: значения по «слотам» экрана, NaN = пусто
    private val slots = FloatArray(SLOTS) { Float.NaN }
    private var lastSlot = -1
    private var lastValue = 0f
    private var scale = 1f

    // ---------- Краски ----------
    private val gridPaint = Paint().apply { color = Color.argb(40, 57, 255, 106); strokeWidth = 1f }
    private val segOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HR_GREEN }
    private val segOff = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(22, 57, 255, 106) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PLETH_CYAN
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PLETH_CYAN }
    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint().apply { color = Color.argb(70, 57, 255, 106); strokeWidth = 2f }
    private val path = Path()
    private val seg = Path()

    // ---------- Управление ----------

    private var signalLevel = 0
    private val barPaint = Paint()

    /** Сила сигнала от 0 до 5. */
    fun setSignalLevel(level: Int) {
        val l = level.coerceIn(0, 5)
        if (l != signalLevel) {
            signalLevel = l
            invalidate()
        }
    }

    fun setBpm(value: Int) {
        bpm = value
        invalidate()
    }

    fun setStatus(text: String, color: Int = HR_GREEN, blink: Boolean = false) {
        statusText = text
        statusColor = color
        statusBlink = blink
        invalidate()
    }

    fun beat() {
        beatTime = SystemClock.elapsedRealtime()
        invalidate()
    }

    fun clearTrace() {
        slots.fill(Float.NaN)
        lastSlot = -1
        scale = 1f
        invalidate()
    }

    /** Новое значение пульсовой волны. */
    fun addSample(timeMs: Long, value: Float) {
        // Автомасштаб: медленно подстраиваемся под амплитуду
        scale = max(scale * 0.995f, abs(value))
        val v = if (scale > 1e-6f) value / scale else 0f

        val slot = ((timeMs % SWEEP_MS) * SLOTS / SWEEP_MS).toInt()
        if (lastSlot < 0) {
            slots[slot] = v
        } else {
            var steps = slot - lastSlot
            if (steps < 0) steps += SLOTS
            if (steps > SLOTS / 2) steps = 1
            for (i in 1..steps) {
                val s = (lastSlot + i) % SLOTS
                slots[s] = lastValue + (v - lastValue) * i / steps
            }
        }
        // Пустой промежуток перед курсором, как у монитора
        for (i in 1..GAP) slots[(slot + i) % SLOTS] = Float.NaN
        lastSlot = slot
        lastValue = v
        invalidate()
    }

    // ---------- Отрисовка ----------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        val pad = 12 * d
        val now = SystemClock.elapsedRealtime()

        canvas.drawColor(Color.rgb(4, 10, 6))

        // Сетка
        val step = 16 * d
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, gridPaint); x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w, y, gridPaint); y += step
        }

        val topH = h * 0.46f
        val traceTop = topH + 6 * d
        val traceBottom = h - 30 * d

        // --- Верх: HR и цифры ---
        labelPaint.color = HR_GREEN
        labelPaint.textSize = 18 * d
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("HR", pad, pad + 16 * d, labelPaint)
        labelPaint.textSize = 12 * d
        labelPaint.color = Color.argb(170, 57, 255, 106)
        canvas.drawText("уд/мин", pad, pad + 34 * d, labelPaint)
        canvas.drawText("200", pad, pad + 58 * d, labelPaint)
        canvas.drawText(" 40", pad, pad + 74 * d, labelPaint)

        // Мигающее сердце
        val sinceBeat = now - beatTime
        val flash = sinceBeat < 220
        heartPaint.color = if (flash) ALARM_RED else Color.argb(50, 255, 64, 64)
        drawSmallHeart(canvas, w - pad - 11 * d, pad + 12 * d, 11 * d)

        // Семисегментные цифры
        val digitH = topH - 2 * pad
        val digitW = digitH * 0.52f
        val gapW = digitW * 0.22f
        val totalW = digitW * 3 + gapW * 2
        val dx0 = w - pad - 28 * d - totalW
        val text = if (bpm in 1..999) bpm.toString().padStart(3, ' ') else "---"
        canvas.save()
        val skew = 0.08f
        canvas.translate(skew * (pad + digitH), 0f)
        canvas.skew(-skew, 0f)
        for (i in 0 until 3) {
            drawDigit(canvas, text[i], dx0 + i * (digitW + gapW), pad, digitW, digitH)
        }
        canvas.restore()

        canvas.drawLine(0f, topH, w, topH, dividerPaint)

        // --- Волна PLETH ---
        labelPaint.color = PLETH_CYAN
        labelPaint.textSize = 13 * d
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("PLETH", pad, traceTop + 14 * d, labelPaint)

        // Сила сигнала: 5 полосок, как на пульсоксиметре
        val barW = 5 * d
        val barGap = 3 * d
        val barsRight = w - pad
        val barsBottom = traceTop + 16 * d
        for (i in 0 until 5) {
            val bh = (4 + i * 3) * d
            val bx = barsRight - (5 - i) * (barW + barGap) + barGap
            barPaint.color = if (i < signalLevel) PLETH_CYAN else Color.argb(45, 64, 224, 255)
            canvas.drawRect(bx, barsBottom - bh, bx + barW, barsBottom, barPaint)
        }

        tracePaint.strokeWidth = 2.6f * d
        val midY = (traceTop + traceBottom) / 2 + 6 * d
        val amp = (traceBottom - traceTop) / 2 - 6 * d
        path.reset()
        var drawing = false
        for (i in 0 until SLOTS) {
            val v = slots[i]
            if (v.isNaN()) {
                drawing = false
                continue
            }
            val px = i * w / (SLOTS - 1)
            val py = midY - v.coerceIn(-1.2f, 1.2f) * amp
            if (!drawing) {
                path.moveTo(px, py); drawing = true
            } else path.lineTo(px, py)
        }
        canvas.drawPath(path, tracePaint)
        if (lastSlot >= 0) {
            val cx = lastSlot * w / (SLOTS - 1)
            val cy = midY - lastValue.coerceIn(-1.2f, 1.2f) * amp
            canvas.drawCircle(cx, cy, 3.5f * d, cursorPaint)
        }

        canvas.drawLine(0f, h - 26 * d, w, h - 26 * d, dividerPaint)

        // --- Строка состояния ---
        val blinkOff = statusBlink && (now / 500) % 2 == 1L
        labelPaint.textSize = 13 * d
        labelPaint.textAlign = Paint.Align.LEFT
        labelPaint.color = if (blinkOff) Color.argb(60, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)) else statusColor
        canvas.drawText(statusText, pad, h - 8 * d, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        labelPaint.color = HR_GREEN
        canvas.drawText(timerText, w - pad, h - 8 * d, labelPaint)

        if (flash || statusBlink) postInvalidateDelayed(if (flash) 16 else 250)
    }

    private fun drawSmallHeart(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        seg.reset()
        seg.moveTo(cx, cy + r)
        seg.cubicTo(cx - r * 1.6f, cy - r * 0.1f, cx - r * 0.8f, cy - r * 1.4f, cx, cy - r * 0.5f)
        seg.cubicTo(cx + r * 0.8f, cy - r * 1.4f, cx + r * 1.6f, cy - r * 0.1f, cx, cy + r)
        seg.close()
        canvas.drawPath(seg, heartPaint)
    }

    // Сегменты: a b c d e f g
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
        val rects = arrayOf(
            floatArrayOf(x + ht + g, y + ht, x + w - ht - g, y + ht, 0f),               // a
            floatArrayOf(x + w - ht, y + ht + g, x + w - ht, midY - g, 1f),             // b
            floatArrayOf(x + w - ht, midY + g, x + w - ht, y + h - ht - g, 1f),         // c
            floatArrayOf(x + ht + g, y + h - ht, x + w - ht - g, y + h - ht, 0f),       // d
            floatArrayOf(x + ht, midY + g, x + ht, y + h - ht - g, 1f),                 // e
            floatArrayOf(x + ht, y + ht + g, x + ht, midY - g, 1f),                     // f
            floatArrayOf(x + ht + g, midY, x + w - ht - g, midY, 0f)                    // g
        )
        for (i in 0 until 7) {
            val r = rects[i]
            segmentPath(r[0], r[1], r[2], r[3], r[4] > 0.5f, ht)
            canvas.drawPath(seg, if (m and (1 shl i) != 0) segOn else segOff)
        }
    }

    private fun segmentPath(x1: Float, y1: Float, x2: Float, y2: Float, vertical: Boolean, ht: Float) {
        seg.reset()
        if (!vertical) {
            seg.moveTo(x1, y1)
            seg.lineTo(x1 + ht, y1 - ht)
            seg.lineTo(x2 - ht, y2 - ht)
            seg.lineTo(x2, y2)
            seg.lineTo(x2 - ht, y2 + ht)
            seg.lineTo(x1 + ht, y1 + ht)
        } else {
            seg.moveTo(x1, y1)
            seg.lineTo(x1 + ht, y1 + ht)
            seg.lineTo(x2 + ht, y2 - ht)
            seg.lineTo(x2, y2)
            seg.lineTo(x2 - ht, y2 - ht)
            seg.lineTo(x1 - ht, y1 + ht)
        }
        seg.close()
    }
}
