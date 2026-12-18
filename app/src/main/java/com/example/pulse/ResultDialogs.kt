package com.example.pulse

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Окна результата в стиле прибора. */
object ResultDialogs {

    /** Метки с картинками для окна выбора. Первая часть — то, что сохраняется в дневник. */
    private val TAG_ICONS = mapOf(
        "Утро" to "🌅",
        "День" to "☀️",
        "Вечер" to "🌆",
        "Перед сном" to "🌙",
        "В покое" to "😌",
        "После тренировки" to "🏃",
        "После кофе" to "☕",
        "Стресс" to "😣"
    )

    private fun newDialog(activity: Activity): Dialog =
        Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

    /** Корпус окна: серая рамка, внутри тёмный экран. */
    private fun panel(activity: Activity): LinearLayout {
        val d = activity.resources.displayMetrics.density
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(6, 12, 8))
                cornerRadius = 22 * d
                setStroke((6 * d).toInt(), Color.rgb(54, 56, 64))
            }
            setPadding((22 * d).toInt(), (20 * d).toInt(), (22 * d).toInt(), (20 * d).toInt())
        }
    }

    private fun monoText(activity: Activity, text: String, sizeSp: Float, color: Int, bold: Boolean = true) =
        TextView(activity).apply {
            this.text = text
            textSize = sizeSp
            gravity = Gravity.CENTER
            setTextColor(color)
            typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
            letterSpacing = 0.08f
        }

    private fun button(activity: Activity, text: String, fill: Int, textColor: Int, onClick: () -> Unit) =
        TextView(activity).apply {
            val d = resources.displayMetrics.density
            this.text = text
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(textColor)
            background = GradientDrawable().apply {
                setColor(fill)
                cornerRadius = 14 * d
            }
            setPadding(0, (14 * d).toInt(), 0, (14 * d).toInt())
            setOnClickListener { onClick() }
        }

    private fun lp(w: Int, h: Int, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = top }

    /** Пояснение к цифре без диагнозов. */
    private fun comment(bpm: Int): Pair<String, Int> = when {
        bpm < 60 -> "Ниже 60. Так бывает у тренированных людей\nи в состоянии глубокого покоя" to MonitorView.PLETH_CYAN
        bpm <= 100 -> "В обычном диапазоне для покоя\n(60–100 уд/мин)" to MonitorView.HR_GREEN
        else -> "Выше 100. После нагрузки, кофе или волнения\nэто обычно. В покое — повторите замер" to MonitorView.ALARM_YELLOW
    }

    /** Окно результата: большие цифры, пояснение, «Сохранить» / «Не сохранять». */
    fun showResult(activity: Activity, bpm: Int, onSave: () -> Unit, onDiscard: () -> Unit) {
        val d = activity.resources.displayMetrics.density
        val dialog = newDialog(activity)
        val root = panel(activity)

        root.addView(monoText(activity, "РЕЗУЛЬТАТ ЗАМЕРА", 14f, MonitorView.HR_GREEN))
        root.addView(monoText(
            activity, SimpleDateFormat("d MMMM, HH:mm", Locale("ru")).format(Date()),
            12f, Color.argb(160, 57, 255, 106), bold = false
        ), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (2 * d).toInt()))

        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(monoText(activity, "HR", 16f, MonitorView.HR_GREEN), lp(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val digits = SevenSegmentView(activity).apply { text = bpm.toString() }
        row.addView(digits, LinearLayout.LayoutParams((190 * d).toInt(), (110 * d).toInt()).apply {
            leftMargin = (8 * d).toInt()
        })
        root.addView(row, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (14 * d).toInt()))
        root.addView(monoText(activity, "уд/мин", 14f, Color.argb(190, 57, 255, 106), bold = false))

        val (text, color) = comment(bpm)
        root.addView(TextView(activity).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(color)
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (14 * d).toInt()))

        root.addView(button(activity, "💾  Сохранить в дневник", Color.rgb(30, 150, 70), Color.WHITE) {
            dialog.dismiss()
            onSave()
        }, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (20 * d).toInt()))
        root.addView(button(activity, "Не сохранять", Color.rgb(44, 46, 54), Color.LTGRAY) {
            dialog.dismiss()
            onDiscard()
        }, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (10 * d).toInt()))

        dialog.setContentView(root)
        dialog.setOnCancelListener { onDiscard() }
        dialog.show()
        dialog.window?.setLayout((320 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** Окно выбора метки: когда и в каком состоянии сделан замер. */
    fun chooseTag(activity: Activity, bpm: Int, onChosen: (String) -> Unit) {
        val d = activity.resources.displayMetrics.density
        val dialog = newDialog(activity)
        val root = panel(activity)

        root.addView(monoText(activity, "ЧТО ЭТО ЗА ЗАМЕР?", 15f, MonitorView.HR_GREEN))
        root.addView(monoText(activity, "$bpm уд/мин", 13f, Color.argb(170, 57, 255, 106), bold = false),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (2 * d).toInt()))

        val tags = DiaryStore.TAGS.filter { it != DiaryStore.NO_TAG }
        var row: LinearLayout? = null
        tags.forEachIndexed { i, tag ->
            if (i % 2 == 0) {
                val newRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                row = newRow
                root.addView(newRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (10 * d).toInt()))
            }
            val icon = TAG_ICONS[tag] ?: "•"
            val chip = button(activity, "$icon  $tag", Color.rgb(30, 34, 40), Color.WHITE) {
                dialog.dismiss()
                onChosen(tag)
            }.apply {
                textSize = 15f
                (background as GradientDrawable).setStroke((1 * d).toInt(), Color.argb(90, 57, 255, 106))
            }
            row?.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % 2 == 0) rightMargin = (5 * d).toInt() else leftMargin = (5 * d).toInt()
            })
        }

        root.addView(button(activity, "Без метки", Color.rgb(44, 46, 54), Color.LTGRAY) {
            dialog.dismiss()
            onChosen(DiaryStore.NO_TAG)
        }, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (16 * d).toInt()))

        dialog.setContentView(root)
        dialog.setOnCancelListener { onChosen(DiaryStore.NO_TAG) }
        dialog.show()
        dialog.window?.setLayout((330 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** Итог дыхательного упражнения: пульс до и после. */
    fun showBreathResult(activity: Activity, before: Int, after: Int) {
        val d = activity.resources.displayMetrics.density
        val dialog = newDialog(activity)
        val root = panel(activity)

        root.addView(monoText(activity, "ДЫХАТЕЛЬНОЕ УПРАЖНЕНИЕ", 14f, MonitorView.PLETH_CYAN))

        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun column(title: String, value: Int, color: Int): LinearLayout =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(monoText(activity, title, 13f, color))
                addView(SevenSegmentView(activity).apply {
                    text = value.toString()
                    this.color = color
                }, LinearLayout.LayoutParams((120 * d).toInt(), (72 * d).toInt()).apply { topMargin = (6 * d).toInt() })
            }
        row.addView(column("ДО", before, MonitorView.ALARM_YELLOW), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(column("ПОСЛЕ", after, MonitorView.HR_GREEN), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (16 * d).toInt()))
        root.addView(monoText(activity, "уд/мин", 13f, Color.argb(170, 57, 255, 106), bold = false))

        val diff = after - before
        val (text, color) = when {
            diff < 0 -> "▼ Пульс снизился на ${-diff}\nДыхание помогло успокоиться 👍" to MonitorView.HR_GREEN
            diff == 0 -> "Пульс не изменился" to Color.LTGRAY
            else -> "▲ Пульс вырос на $diff\nПопробуйте дышать медленнее и спокойнее" to MonitorView.ALARM_YELLOW
        }
        root.addView(TextView(activity).apply {
            this.text = text
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(color)
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (14 * d).toInt()))

        root.addView(monoText(activity, "Сохранено в дневник", 12f, Color.argb(150, 57, 255, 106), bold = false),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, (10 * d).toInt()))

        root.addView(button(activity, "Отлично", Color.rgb(30, 150, 70), Color.WHITE) { dialog.dismiss() },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, (18 * d).toInt()))

        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout((330 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
