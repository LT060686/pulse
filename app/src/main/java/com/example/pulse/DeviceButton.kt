package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/**
 * Большая круглая объёмная кнопка, как на корпусе прибора:
 * металлическое кольцо, выпуклая кнопка с бликом, тень,
 * при нажатии кнопка «утапливается». Во время замера кольцо светится зелёным.
 */
class DeviceButton(context: Context) : View(context) {

    var label: String = "ИЗМЕРИТЬ"
        set(value) {
            field = value
            invalidate()
        }

    /** Кнопка в режиме «идёт замер»: жёлтая, кольцо подсвечено. */
    var active: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }
    private val textShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(120, 0, 0, 0)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val r = min(width.toFloat(), height.toFloat()) / 2f - 6 * d
        val cy = height / 2f - 2 * d
        val pressed = isPressed
        val press = if (pressed) 3 * d else 0f

        // Тень под корпусом
        shadowPaint.shader = RadialGradient(
            cx, cy + 6 * d, r + 6 * d,
            intArrayOf(Color.argb(150, 0, 0, 0), Color.argb(0, 0, 0, 0)),
            floatArrayOf(0.8f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy + 6 * d, r + 6 * d, shadowPaint)

        // Металлическое кольцо корпуса
        bezelPaint.shader = LinearGradient(
            0f, cy - r, 0f, cy + r,
            intArrayOf(Color.rgb(120, 124, 134), Color.rgb(58, 60, 68), Color.rgb(28, 29, 34)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, bezelPaint)
        bezelInnerPaint.shader = LinearGradient(
            0f, cy - r, 0f, cy + r,
            intArrayOf(Color.rgb(16, 16, 20), Color.rgb(44, 46, 52)),
            null, Shader.TileMode.CLAMP
        )
        val rIn = r * 0.88f
        canvas.drawCircle(cx, cy, rIn, bezelInnerPaint)

        // Светящееся кольцо во время замера
        if (active) {
            val pulse = 0.6f + 0.4f * sin(SystemClock.elapsedRealtime() / 300.0).toFloat()
            glowPaint.strokeWidth = 4 * d
            glowPaint.color = Color.argb((200 * pulse).toInt(), 57, 255, 106)
            canvas.drawCircle(cx, cy, rIn - 2 * d, glowPaint)
            postInvalidateDelayed(40)
        }

        // Сама кнопка
        val rc = rIn - 7 * d
        val ccy = cy + press
        val top = if (active) Color.rgb(255, 196, 70) else Color.rgb(255, 104, 104)
        val mid = if (active) Color.rgb(222, 140, 20) else Color.rgb(214, 34, 52)
        val bottom = if (active) Color.rgb(140, 80, 8) else Color.rgb(120, 12, 26)
        val k = if (pressed) 0.82f else 1f
        capPaint.shader = RadialGradient(
            cx - rc * 0.3f, ccy - rc * 0.45f, rc * 1.5f,
            intArrayOf(dim(top, k), dim(mid, k), dim(bottom, k)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, ccy, rc, capPaint)

        // Ободок кнопки
        rimPaint.strokeWidth = 2 * d
        rimPaint.shader = LinearGradient(
            0f, ccy - rc, 0f, ccy + rc,
            intArrayOf(Color.argb(150, 255, 255, 255), Color.argb(120, 0, 0, 0)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, ccy, rc - d, rimPaint)

        // Блик сверху
        if (!pressed) {
            shinePaint.shader = LinearGradient(
                0f, ccy - rc, 0f, ccy,
                intArrayOf(Color.argb(110, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawOval(cx - rc * 0.68f, ccy - rc * 0.9f, cx + rc * 0.68f, ccy - rc * 0.05f, shinePaint)
        }

        // Надпись
        textPaint.textSize = rc * 0.27f
        textShadow.textSize = textPaint.textSize
        val ty = ccy + textPaint.textSize * 0.35f
        canvas.drawText(label, cx, ty + d * 1.5f, textShadow)
        canvas.drawText(label, cx, ty, textPaint)
    }

    private fun dim(c: Int, k: Float): Int =
        Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())
}
