package com.example.pulse

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Measurement(val time: Long, val bpm: Int, val tag: String)

/** Хранит дневник замеров в памяти телефона. */
object DiaryStore {
    private const val PREFS = "diary"
    private const val KEY = "entries"

    const val NO_TAG = "Без метки"
    const val TAG_BEFORE = "До дыхания"
    const val TAG_AFTER = "После дыхания"

    val TAGS = listOf(
        "Утро", "День", "Вечер", "Перед сном", "В покое", "После тренировки", "После кофе", "Стресс", NO_TAG
    )

    val ALL_TAGS = TAGS + listOf(TAG_BEFORE, TAG_AFTER)

    fun load(context: Context): List<Measurement> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        val result = ArrayList<Measurement>()
        try {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                result.add(Measurement(o.getLong("t"), o.getInt("bpm"), o.optString("tag", NO_TAG)))
            }
        } catch (_: Exception) {
        }
        result.sortBy { it.time }
        return result
    }

    fun add(context: Context, m: Measurement) {
        val list = load(context).toMutableList()
        list.add(m)
        save(context, list)
    }

    fun delete(context: Context, time: Long) {
        save(context, load(context).filter { it.time != time })
    }

    private fun save(context: Context, list: List<Measurement>) {
        val arr = JSONArray()
        for (m in list) {
            arr.put(JSONObject().apply {
                put("t", m.time)
                put("bpm", m.bpm)
                put("tag", m.tag)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }
}
