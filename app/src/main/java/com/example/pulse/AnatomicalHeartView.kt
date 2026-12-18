package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Анатомическое сердце, которое сокращается при каждом ударе:
 * сначала предсердия, затем желудочки, аорта расширяется от выброса крови.
 * Рисунок задан в координатах 200 x 220.
 */
class AnatomicalHeartView(context: Context) : View(context) {

    private fun p(d: String): Path = PathParser.createPathFromPathData(d)

    private val vena = p("M46,72 L46,16 C46,10 62,10 62,16 L62,70 Z")
    private val pulmBranches = p("M124,58 C136,52 152,54 168,60 M123,59 C112,54 86,56 70,60")
    private val aorta = p("M92,92 C88,52 96,28 120,26 C140,25 150,36 150,62")
    private val aortaBranches = p("M104,32 L100,8 M120,26 L121,6 M136,30 L142,10")
    private val pulmTrunk = p("M114,100 C113,82 116,68 124,58")
    private val rightAtrium = p("M60,102 C40,100 32,82 40,66 C48,52 66,52 74,62 C80,72 78,94 70,102 Z")
    private val leftAuricle = p("M148,94 C158,84 174,86 174,97 C174,106 162,110 152,107 Z")
    private val ventricles = p(
        "M58,98 C48,130 62,170 100,192 C112,199 122,206 128,205 C134,203 140,190 148,172 " +
            "C162,140 166,115 156,96 C146,90 132,96 118,92 C100,88 76,90 58,98 Z"
    )
    private val groove = p("M104,98 C108,130 116,170 126,200")
    private val coronary = p(
        "M104,98 C108,130 116,170 126,200 M106,122 C96,129 86,133 74,132 " +
            "M110,146 C122,149 133,146 144,137 M113,162 C102,170 94,172 84,169"
    )
    private val highlight = p("M74,110 C66,132 72,160 88,174 C80,150 80,128 90,108 Z")

    private fun fill(shader: Shader? = null, color: Int = Color.WHITE) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
            this.shader = shader
        }

    private fun stroke(width: Float, shader: Shader? = null, color: Int = Color.WHITE) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
            this.shader = shader
        }

    private fun lg(x0: Float, y0: Float, x1: Float, y1: Float, c0: Int, c1: Int) =
        LinearGradient(x0, y0, x1, y1, c0, c1, Shader.TileMode.CLAMP)

    private val ventPaint = fill(lg(60f, 90f, 140f, 205f, Color.rgb(224, 71, 90), Color.rgb(126, 14, 36)))
    private val atriumPaint = fill(lg(40f, 55f, 75f, 100f, Color.rgb(200, 52, 74), Color.rgb(110, 16, 32)))
    private val auriclePaint = fill(color = Color.rgb(184, 48, 74))
    private val venaPaint = fill(color = Color.rgb(74, 88, 176))
    private val aortaShader = lg(90f, 20f, 150f, 80f, Color.rgb(240, 96, 112), Color.rgb(160, 24, 48))
    private val aortaPaint = stroke(20f, aortaShader)
    private val aortaBranchPaint = stroke(8f, aortaShader)
    private val pulmShader = lg(70f, 50f, 170f, 100f, Color.rgb(111, 130, 224), Color.rgb(52, 68, 154))
    private val pulmPaint = stroke(16f, pulmShader)
    private val pulmTrunkPaint = stroke(18f, pulmShader)
    private val groovePaint = stroke(5f, color = Color.rgb(94, 8, 24))
    private val coronaryPaint = stroke(2.2f, color = Color.rgb(255, 154, 140))
    private val highlightPaint = fill(color = Color.argb(40, 255, 255, 255))

    private var beatTime = -10_000L

    /** Запустить одно сокращение. */
    fun beat() {
        beatTime = SystemClock.elapsedRealtime()
        invalidate()
    }

    /** Плавный «горб» от 0 до 1 и обратно на отрезке [a, b]. */
    private fun bump(t: Float, a: Float, peak: Float, b: Float): Float = when {
        t <= a || t >= b -> 0f
        t < peak -> sin((t - a) / (peak - a) * PI / 2).toFloat()
        else -> sin((1 - (t - peak) / (b - peak)) * PI / 2).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = (SystemClock.elapsedRealtime() - beatTime).toFloat()
        val atria = bump(t, 0f, 70f, 180f)          // систола предсердий
        val vent = bump(t, 90f, 230f, 560f)         // систола желудочков
        val animating = t < 600f

        val k = min(width / 200f, height / 220f)
        canvas.save()
        canvas.translate((width - 200f * k) / 2, (height - 220f * k) / 2)
        canvas.scale(k, k)

        // Сосуды
        canvas.drawPath(vena, venaPaint)
        canvas.drawPath(pulmBranches, pulmPaint)
        aortaPaint.strokeWidth = 20f * (1f + 0.12f * vent)
        aortaBranchPaint.strokeWidth = 8f * (1f + 0.15f * vent)
        canvas.drawPath(aorta, aortaPaint)
        canvas.drawPath(aortaBranches, aortaBranchPaint)
        canvas.drawPath(pulmTrunk, pulmTrunkPaint)

        // Предсердия
        val sa = 1f - 0.12f * atria
        canvas.save()
        canvas.scale(sa, sa, 58f, 80f)
        canvas.drawPath(rightAtrium, atriumPaint)
        canvas.restore()
        canvas.save()
        canvas.scale(sa, sa, 160f, 97f)
        canvas.drawPath(leftAuricle, auriclePaint)
        canvas.restore()

        // Желудочки: сжимаются к основанию сердца
        canvas.save()
        canvas.scale(1f - 0.08f * vent, 1f - 0.10f * vent, 106f, 94f)
        canvas.drawPath(ventricles, ventPaint)
        canvas.drawPath(groove, groovePaint)
        canvas.drawPath(coronary, coronaryPaint)
        canvas.drawPath(highlight, highlightPaint)
        canvas.restore()

        canvas.restore()
        if (animating) postInvalidateOnAnimation()
    }
}
