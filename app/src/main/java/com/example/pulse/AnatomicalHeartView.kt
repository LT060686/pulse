package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Реалистичное анатомическое сердце (вид спереди), которое сокращается при каждом ударе:
 * сначала предсердия, затем желудочки сжимаются к основанию и слегка закручиваются,
 * аорта расширяется от выброса крови. Рисунок задан в координатах 200 x 220.
 */
class AnatomicalHeartView(context: Context) : View(context) {

    private class Layer(val group: Int, val path: Path, val paint: Paint, val baseWidth: Float)

    private companion object {
        const val G_VESSEL = 0
        const val G_AORTA = 1
        const val G_ATRIUM_L = 2
        const val G_VENT = 3
        const val G_ATRIUM_R = 4
    }

    private val layers = ArrayList<Layer>()
    private val ventPath: Path = PathParser.createPathFromPathData("M54,100 C44,128 52,166 86,190 C100,200 114,208 124,208 C132,206 140,194 150,176 C166,146 170,118 160,94 C150,88 138,94 124,90 C106,85 80,88 54,100 Z")
    private val systolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    private fun add(group: Int, d: String, stroke: Boolean, width: Float, shader: Shader?, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
            this.shader = shader
        }
        layers.add(Layer(group, PathParser.createPathFromPathData(d), paint, width))
    }

    init {
        add(0, "M55,80 L55,14", true, 17f, LinearGradient(46f, 0f, 64f, 0f, intArrayOf(Color.argb(255, 58, 69, 144), Color.argb(255, 108, 120, 200), Color.argb(255, 46, 56, 120)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(0, "M126,62 C138,56 156,58 174,65", true, 15f, LinearGradient(0f, 52f, 0f, 72f, intArrayOf(Color.argb(255, 138, 130, 208), Color.argb(255, 74, 66, 150)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(0, "M124,64 C110,58 88,60 68,65", true, 15f, LinearGradient(0f, 52f, 0f, 72f, intArrayOf(Color.argb(255, 138, 130, 208), Color.argb(255, 74, 66, 150)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(1, "M97,98 C90,60 96,32 120,28 C142,25 153,38 151,66", true, 23f, LinearGradient(90f, 20f, 160f, 80f, intArrayOf(Color.argb(255, 226, 112, 122), Color.argb(255, 194, 64, 80), Color.argb(255, 142, 34, 50)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(1, "M105,33 L100,7 M121,27 L122,4 M137,31 L144,9", true, 8.5f, LinearGradient(100f, 0f, 145f, 30f, intArrayOf(Color.argb(255, 226, 112, 122), Color.argb(255, 178, 56, 72)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(1, "M93,88 C88,58 96,36 117,32", true, 6f, null, Color.argb(115, 255, 196, 196))
        add(1, "M126,31 C138,30 146,38 147,52", true, 3.5f, null, Color.argb(89, 255, 196, 196))
        add(0, "M121,98 C120,82 122,70 126,61", true, 21f, LinearGradient(110f, 0f, 135f, 0f, intArrayOf(Color.argb(255, 90, 82, 168), Color.argb(255, 154, 146, 222), Color.argb(255, 70, 62, 142)), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(2, "M148,98 C149,85 161,77 172,82 C180,86 180,97 172,102 C166,106 156,106 148,102 Z", false, 0f, RadialGradient(160f, 86f, 22f, intArrayOf(Color.argb(255, 194, 80, 90), Color.argb(255, 122, 34, 48)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M54,100 C44,128 52,166 86,190 C100,200 114,208 124,208 C132,206 140,194 150,176 C166,146 170,118 160,94 C150,88 138,94 124,90 C106,85 80,88 54,100 Z", false, 0f, RadialGradient(88f, 118f, 112f, intArrayOf(Color.argb(255, 216, 92, 88), Color.argb(255, 178, 58, 60), Color.argb(255, 106, 26, 32)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M54,100 C44,128 52,166 86,190 C100,200 114,208 124,208 C132,206 140,194 150,176 C166,146 170,118 160,94 C150,88 138,94 124,90 C106,85 80,88 54,100 Z", false, 0f, LinearGradient(112f, 0f, 168f, 0f, intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(140, 32, 0, 8)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M54,100 C44,128 52,166 86,190 C100,200 114,208 124,208 C132,206 140,194 150,176 C166,146 170,118 160,94 C150,88 138,94 124,90 C106,85 80,88 54,100 Z", false, 0f, LinearGradient(0f, 150f, 0f, 210f, intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(89, 32, 0, 8)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M54,101 C70,92 92,86 110,88 C122,89 130,93 140,92 C150,90 156,90 161,94 C156,98 150,97 140,99 C128,101 118,96 106,96 C88,96 70,100 56,107 Z", false, 0f, LinearGradient(0f, 86f, 0f, 106f, intArrayOf(Color.argb(242, 235, 203, 124), Color.argb(242, 184, 142, 68)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M105,93 C102,124 108,160 122,203 C124,206 127,206 128,203 C118,160 114,124 118,93 Z", false, 0f, LinearGradient(104f, 0f, 120f, 0f, intArrayOf(Color.argb(230, 184, 142, 68), Color.argb(242, 232, 200, 120), Color.argb(230, 184, 142, 68)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(3, "M114,96 C112,124 117,160 126,200", true, 1.6f, null, Color.argb(255, 76, 63, 142))
        add(3, "M110,95 C107,124 113,160 124,203", true, 2.2f, null, Color.argb(255, 176, 27, 43))
        add(3, "M110,118 C121,124 136,126 151,119", true, 2.0f, null, Color.argb(255, 176, 27, 43))
        add(3, "M112,144 C123,150 136,152 147,147", true, 1.8f, null, Color.argb(255, 176, 27, 43))
        add(3, "M117,170 C125,174 133,173 140,168", true, 1.5f, null, Color.argb(255, 176, 27, 43))
        add(3, "M108,108 C98,116 90,126 84,140", true, 1.6f, null, Color.argb(255, 176, 27, 43))
        add(3, "M110,134 C101,141 93,150 89,162", true, 1.4f, null, Color.argb(255, 176, 27, 43))
        add(3, "M96,95 C80,95 67,99 61,107 C53,123 55,150 67,170 C76,182 87,190 99,196", true, 2.6f, null, Color.argb(255, 176, 27, 43))
        add(3, "M58,130 C68,136 76,138 86,136", true, 1.5f, null, Color.argb(255, 176, 27, 43))
        add(3, "M70,112 C62,132 66,158 82,174 C76,150 76,128 86,110 Z", false, 0f, null, Color.argb(33, 255, 255, 255))
        add(3, "M132,104 C142,104 150,112 151,122 C144,114 138,110 132,104 Z", false, 0f, null, Color.argb(26, 255, 255, 255))
        add(4, "M58,106 C38,106 27,90 31,73 C34,58 48,51 61,57 C69,46 84,48 89,59 C92,72 86,93 76,104 C70,108 64,108 58,106 Z", false, 0f, RadialGradient(54f, 70f, 40f, intArrayOf(Color.argb(255, 200, 86, 96), Color.argb(255, 154, 46, 58), Color.argb(255, 94, 22, 34)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(4, "M58,106 C38,106 27,90 31,73 C34,58 48,51 61,57 C69,46 84,48 89,59 C92,72 86,93 76,104 C70,108 64,108 58,106 Z", false, 0f, LinearGradient(0f, 60f, 0f, 110f, intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(89, 32, 0, 8)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP), Color.WHITE)
        add(4, "M40,72 C42,63 50,58 57,61 C50,64 45,68 40,72 Z", false, 0f, null, Color.argb(36, 255, 255, 255))
    }

    private var beatTime = -10_000L

    /** Запустить одно сокращение. */
    fun beat() {
        beatTime = SystemClock.elapsedRealtime()
        invalidate()
    }

    /** Плавный «горб» от 0 до 1 и обратно на отрезке [a, b] с вершиной в peak. */
    private fun bump(t: Float, a: Float, peak: Float, b: Float): Float = when {
        t <= a || t >= b -> 0f
        t < peak -> sin((t - a) / (peak - a) * PI / 2).toFloat()
        else -> sin((1 - (t - peak) / (b - peak)) * PI / 2).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = (SystemClock.elapsedRealtime() - beatTime).toFloat()
        val atria = bump(t, 0f, 70f, 170f)      // систола предсердий
        val vent = bump(t, 90f, 240f, 560f)     // систола желудочков

        val k = min(width / 200f, height / 220f)
        canvas.save()
        canvas.translate((width - 200f * k) / 2, (height - 220f * k) / 2)
        canvas.scale(k, k)

        var current = -1
        for (layer in layers) {
            if (layer.group != current) {
                if (current != -1) {
                    if (current == G_VENT) canvas.drawPath(ventPath, systolePaint)
                    canvas.restore()
                }
                current = layer.group
                canvas.save()
                when (current) {
                    G_ATRIUM_R -> {
                        val s = 1f - 0.12f * atria
                        canvas.scale(s, s, 60f, 82f)
                    }
                    G_ATRIUM_L -> {
                        val s = 1f - 0.14f * atria
                        canvas.scale(s, s, 162f, 92f)
                    }
                    G_VENT -> {
                        canvas.rotate(-2.5f * vent, 108f, 94f)
                        canvas.scale(1f - 0.07f * vent, 1f - 0.09f * vent, 108f, 94f)
                        systolePaint.alpha = (34 * vent).toInt()
                    }
                }
            }
            if (layer.group == G_AORTA && layer.paint.style == Paint.Style.STROKE) {
                layer.paint.strokeWidth = layer.baseWidth * (1f + 0.10f * vent)
            }
            canvas.drawPath(layer.path, layer.paint)
        }
        if (current != -1) {
            if (current == G_VENT) canvas.drawPath(ventPath, systolePaint)
            canvas.restore()
        }

        canvas.restore()
        if (t < 600f) postInvalidateOnAnimation()
    }
}
