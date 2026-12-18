package com.example.pulse

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DiaryActivity : AppCompatActivity() {

    private lateinit var chipRow: LinearLayout
    private lateinit var statsText: TextView
    private lateinit var graph: HistoryGraphView
    private lateinit var listContainer: LinearLayout
    private var filter: String? = null
    private val dateFormat = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refresh()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "←"
            textSize = 26f
            setTextColor(Palette.TEXT)
            setPadding(0, 0, dp(16), 0)
            setOnClickListener { finish() }
        }
        header.addView(back)
        header.addView(TextView(this).apply {
            text = "Дневник замеров"
            textSize = 24f
            setTextColor(Palette.TEXT)
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(header)

        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        root.addView(chipScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        statsText = TextView(this).apply {
            textSize = 15f
            setTextColor(Palette.TEXT)
            background = roundedBg(Palette.CARD, dp(14).toFloat())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        root.addView(statsText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        graph = HistoryGraphView(this).apply {
            background = roundedBg(Palette.CARD, dp(14).toFloat())
        }
        root.addView(graph, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(200)
        ).apply { topMargin = dp(12) })

        root.addView(TextView(this).apply {
            text = "Удерживайте запись, чтобы удалить"
            textSize = 12f
            setTextColor(Palette.GRAY)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
    }

    private fun refresh() {
        val all = DiaryStore.load(this)
        val list = if (filter == null) all else all.filter { it.tag == filter }

        // Метки-фильтры
        chipRow.removeAllViews()
        val usedTags = DiaryStore.ALL_TAGS.filter { tag -> all.any { it.tag == tag } }
        for (tag in listOf<String?>(null) + usedTags) {
            val selected = tag == filter
            val chip = TextView(this).apply {
                text = tag ?: "Все"
                textSize = 14f
                setTextColor(Palette.TEXT)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = roundedBg(
                    if (selected) Palette.RED else Palette.CARD, dp(18).toFloat()
                )
                setOnClickListener {
                    filter = tag
                    refresh()
                }
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) })
        }

        // Статистика
        statsText.text = if (list.isEmpty()) {
            "Замеров пока нет. Сделайте первый замер на главном экране."
        } else {
            val avg = list.map { it.bpm }.average().toInt()
            "Замеров: ${list.size}\nСредний: $avg · Мин: ${list.minOf { it.bpm }} · Макс: ${list.maxOf { it.bpm }}"
        }

        graph.setData(list)

        // Список, новые сверху
        listContainer.removeAllViews()
        for (m in list.reversed()) {
            listContainer.addView(makeRow(m), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }
    }

    private fun makeRow(m: Measurement): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(Palette.CARD, dp(12).toFloat())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(this).apply {
            text = dateFormat.format(Date(m.time))
            textSize = 15f
            setTextColor(Palette.TEXT)
        })
        left.addView(TextView(this).apply {
            text = m.tag
            textSize = 13f
            setTextColor(Palette.GRAY)
        })
        row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this).apply {
            text = "${m.bpm}"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Palette.RED)
        })
        row.addView(TextView(this).apply {
            text = " уд/мин"
            textSize = 13f
            setTextColor(Palette.GRAY)
        })
        row.setOnLongClickListener {
            AlertDialog.Builder(this)
                .setTitle("Удалить замер?")
                .setMessage("${dateFormat.format(Date(m.time))}: ${m.bpm} уд/мин")
                .setPositiveButton("Удалить") { _, _ ->
                    DiaryStore.delete(this, m.time)
                    refresh()
                }
                .setNegativeButton("Отмена", null)
                .show()
            true
        }
        return row
    }
}
