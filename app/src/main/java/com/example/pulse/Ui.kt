package com.example.pulse

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

object Palette {
    val BG = Color.rgb(16, 16, 22)
    val CARD = Color.rgb(32, 32, 42)
    val RED = Color.rgb(255, 77, 90)
    val PINK = Color.rgb(216, 27, 96)
    val TEAL = Color.rgb(38, 198, 218)
    val GREEN = Color.rgb(102, 220, 120)
    val ORANGE = Color.rgb(255, 170, 60)
    val GRAY = Color.rgb(150, 150, 160)
    val TEXT = Color.WHITE
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Обрезать содержимое вида по скруглённым углам. */
fun android.view.View.roundClip(radiusPx: Float) {
    outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    clipToOutline = true
}

fun roundedBg(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }
