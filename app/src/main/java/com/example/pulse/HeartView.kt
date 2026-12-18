package com.example.pulse

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/** Сердце, которое бьётся в такт пульсу, с числом внутри. */
class HeartView(context: Context) : View(context) {

    var bpmText: String = "--"
        set(value) {
            field = value
            invalidate()
        }

    private var scale = 1f
    private var glow = 0f
    private var animator: ValueAnimator? = null
    private val path = Path()

    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 255, 255)
        textAlign = Paint.Align.CENTER
    }

    /** Один удар: быстрое расширение и плавный возврат. */
    fun beat() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380
            addUpdateListener {
                val f = it.animatedValue as Float
                val k = if (f < 0.25f) f / 0.25f else (1f - f) / 0.75f
                scale = 1f + 0.16f * k
                glow = k
                invalidate()
            }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val s = min(w, h) * 0.78f
        val top = h / 2f - s / 2
        heartPaint.shader = LinearGradient(
            0f, top, 0f, top + s,
            Color.rgb(255, 107, 107), Palette.PINK, Shader.TileMode.CLAMP
        )
        glowPaint.shader = RadialGradient(
            w / 2f, h / 2f, min(w, h) / 2f,
            Color.argb(120, 255, 77, 90), Color.argb(0, 255, 77, 90), Shader.TileMode.CLAMP
        )
        textPaint.textSize = s * 0.30f
        unitPaint.textSize = s * 0.075f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        val s = min(w, h) * 0.78f

        if (glow > 0f) {
            glowPaint.alpha = (255 * glow).toInt()
            canvas.drawCircle(cx, cy, min(w, h) / 2f, glowPaint)
        }

        canvas.save()
        canvas.scale(scale, scale, cx, cy)

        val l = cx - s / 2
        val t = cy - s / 2
        path.reset()
        path.moveTo(l + s * 0.5f, t + s * 0.92f)
        path.cubicTo(l + s * 0.08f, t + s * 0.62f, l - s * 0.02f, t + s * 0.28f, l + s * 0.22f, t + s * 0.12f)
        path.cubicTo(l + s * 0.36f, t + s * 0.03f, l + s * 0.47f, t + s * 0.10f, l + s * 0.5f, t + s * 0.22f)
        path.cubicTo(l + s * 0.53f, t + s * 0.10f, l + s * 0.64f, t + s * 0.03f, l + s * 0.78f, t + s * 0.12f)
        path.cubicTo(l + s * 1.02f, t + s * 0.28f, l + s * 0.92f, t + s * 0.62f, l + s * 0.5f, t + s * 0.92f)
        path.close()
        canvas.drawPath(path, heartPaint)

        val textY = t + s * 0.52f
        canvas.drawText(bpmText, cx, textY, textPaint)
        canvas.drawText("уд/мин", cx, textY + unitPaint.textSize * 1.6f, unitPaint)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
