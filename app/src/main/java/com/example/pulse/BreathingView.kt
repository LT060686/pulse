package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/** Круг для дыхания: вдох 4 с (растёт), выдох 6 с (сжимается). */
class BreathingView(context: Context) : View(context) {

    companion object {
        const val INHALE_MS = 4000L
        const val EXHALE_MS = 6000L
        const val CYCLE_MS = INHALE_MS + EXHALE_MS
    }

    private var running = false
    private var startTime = 0L
    private var cycles = 6
    private var onDone: (() -> Unit)? = null

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(70, 38, 198, 218)
        strokeWidth = context.dp(2).toFloat()
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 38, 198, 218)
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 255, 255)
    }
    private val phasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = context.dp(30).toFloat()
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 255, 255, 255)
        textAlign = Paint.Align.CENTER
        textSize = context.dp(18).toFloat()
    }

    fun start(cycleCount: Int, done: () -> Unit) {
        cycles = cycleCount
        onDone = done
        startTime = SystemClock.elapsedRealtime()
        running = true
        invalidate()
    }

    fun stop() {
        running = false
        onDone = null
    }

    private fun ease(x: Float): Float = ((1 - cos(PI * x)) / 2).toFloat()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!running) return

        val elapsed = SystemClock.elapsedRealtime() - startTime
        if (elapsed >= cycles * CYCLE_MS) {
            running = false
            val cb = onDone
            onDone = null
            post { cb?.invoke() }
            return
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        val rMax = min(w, h) / 2 - context.dp(6)
        val rMin = rMax * 0.38f

        val t = elapsed % CYCLE_MS
        val inhale = t < INHALE_MS
        val k = if (inhale) ease(t.toFloat() / INHALE_MS)
        else 1f - ease((t - INHALE_MS).toFloat() / EXHALE_MS)
        val r = rMin + (rMax - rMin) * k
        val secondsLeft = if (inhale) ((INHALE_MS - t) / 1000 + 1) else ((CYCLE_MS - t) / 1000 + 1)
        val cycle = (elapsed / CYCLE_MS + 1).toInt()

        canvas.drawCircle(cx, cy, rMax, ringPaint)
        canvas.drawCircle(cx, cy, r, fillPaint)
        canvas.drawCircle(cx, cy, r * 0.55f, innerPaint)

        canvas.drawText(if (inhale) "Вдох" else "Выдох", cx, cy, phasePaint)
        canvas.drawText("$secondsLeft", cx, cy + phasePaint.textSize, smallPaint)
        canvas.drawText("Цикл $cycle из $cycles", cx, h - context.dp(4), smallPaint)

        postInvalidateOnAnimation()
    }
}
