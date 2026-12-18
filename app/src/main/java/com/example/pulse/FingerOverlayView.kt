package com.example.pulse

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/** Как лежит палец на камере. */
enum class FingerState { OFF, NONE, PARTIAL, DARK, SETTLING, OK }

/**
 * Рамка поверх изображения с камеры: показывает, правильно ли лежит палец.
 * Серая пунктирная — пальца нет, жёлтая — поправьте палец,
 * зелёная дуга заполняется, пока палец лежит ровно, зелёная с галочкой — всё хорошо.
 */
class FingerOverlayView(context: Context) : View(context) {

    private var state = FingerState.OFF
    private var progress = 0f
    private var coverage = 0f

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = MonitorView.HR_GREEN
    }
    private val dash = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    private val labelBg = Paint().apply { color = Color.argb(170, 0, 0, 0) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val barBg = Paint().apply { color = Color.argb(90, 255, 255, 255) }
    private val barFg = Paint()
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = MonitorView.HR_GREEN
    }
    private val arcRect = RectF()
    private val check = Path()

    fun update(newState: FingerState, newProgress: Float, newCoverage: Float) {
        if (newState == state && abs(newProgress - progress) < 0.01f && abs(newCoverage - coverage) < 0.02f) return
        state = newState
        progress = newProgress.coerceIn(0f, 1f)
        coverage = newCoverage.coerceIn(0f, 1f)
        invalidate()
    }

    private fun abs(x: Float) = if (x < 0) -x else x

    private fun stateColor(): Int = when (state) {
        FingerState.OFF, FingerState.NONE -> Color.argb(200, 170, 170, 180)
        FingerState.PARTIAL, FingerState.DARK -> MonitorView.ALARM_YELLOW
        FingerState.SETTLING -> MonitorView.ALARM_YELLOW
        FingerState.OK -> MonitorView.HR_GREEN
    }

    private fun label(): String = when (state) {
        FingerState.OFF -> ""
        FingerState.NONE -> "НЕТ ПАЛЬЦА"
        FingerState.PARTIAL -> "ЗАКРОЙТЕ ВСЁ"
        FingerState.DARK -> "ОСЛАБЬТЕ НАЖИМ"
        FingerState.SETTLING -> "ДЕРЖИТЕ…"
        FingerState.OK -> "ПАЛЕЦ ОК"
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (state == FingerState.OFF) return
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val labelH = 24 * d
        val cx = w / 2
        val cy = (h - labelH) / 2 + 4 * d
        val r = min(w, h - labelH) * 0.36f

        // Кольцо-прицел
        ringPaint.color = stateColor()
        ringPaint.strokeWidth = 3 * d
        ringPaint.pathEffect = if (state == FingerState.NONE) dash else null
        canvas.drawCircle(cx, cy, r, ringPaint)

        // Зелёная дуга, пока палец лежит ровно
        if (state == FingerState.SETTLING) {
            arcPaint.strokeWidth = 5 * d
            arcRect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(arcRect, -90f, 360f * progress, false, arcPaint)
        }

        // Галочка
        if (state == FingerState.OK) {
            checkPaint.strokeWidth = 4 * d
            val s = r * 0.45f
            check.reset()
            check.moveTo(cx - s, cy)
            check.lineTo(cx - s * 0.25f, cy + s * 0.7f)
            check.lineTo(cx + s, cy - s * 0.6f)
            canvas.drawPath(check, checkPaint)
        }

        // Полоска: насколько кадр закрыт пальцем
        val barW = w * 0.6f
        val barX = (w - barW) / 2
        val barY = cy + r + 8 * d
        if (barY + 4 * d < h - labelH) {
            canvas.drawRect(barX, barY, barX + barW, barY + 4 * d, barBg)
            barFg.color = stateColor()
            canvas.drawRect(barX, barY, barX + barW * coverage, barY + 4 * d, barFg)
        }

        // Подпись снизу
        canvas.drawRect(0f, h - labelH, w, h, labelBg)
        labelPaint.color = stateColor()
        labelPaint.textSize = 11 * d
        canvas.drawText(label(), cx, h - labelH / 2 + 4 * d, labelPaint)
    }
}
