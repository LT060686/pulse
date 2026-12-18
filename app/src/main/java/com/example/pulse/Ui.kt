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

fun roundedBg(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }
