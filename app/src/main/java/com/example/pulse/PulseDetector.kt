package com.example.pulse

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Итог замера: пульс и признак, что сигнал был достаточно ровным. */
data class PulseResult(val bpm: Int, val reliable: Boolean)

/**
 * Находит пульс по изменению яркости пальца на камере.
 * С каждым ударом сердца в палец приходит кровь, и он чуть темнеет.
 *
 * Запись делится на непрерывные куски (сегменты). Когда палец убрали
 * или он дёрнулся, начинается новый кусок. Интервалы между ударами
 * считаются только внутри кусков, поэтому разрывы не портят результат.
 */
class PulseDetector {

    private class Segment {
        val t = ArrayList<Long>()
        val v = ArrayList<Double>()
    }

    private val segments = ArrayList<Segment>()
    private val maxKeepMs = 60_000L
    private val minGapMs = 333L       // не чаще 180 ударов в минуту
    private val maxGapMs = 1500L      // не реже 40 ударов в минуту
    private var lastBeat = 0L

    @Synchronized
    fun reset() {
        segments.clear()
        lastBeat = 0L
    }

    /** Разрыв записи: следующее значение начнёт новый кусок. */
    @Synchronized
    fun markGap() {
        if (segments.isNotEmpty() && segments.last().t.isNotEmpty()) segments.add(Segment())
    }

    @Synchronized
    fun add(timeMs: Long, value: Double) {
        if (segments.isEmpty()) segments.add(Segment())
        val s = segments.last()
        s.t.add(timeMs)
        s.v.add(value)
        // Старые данные отбрасываем
        while (segments.size > 1 && timeMs - segments[0].t.lastOrNull().orZero() > maxKeepMs) {
            segments.removeAt(0)
        }
    }

    private fun Long?.orZero(): Long = this ?: 0L

    /** Размах пульсовой волны за последние 3 с (для индикатора силы сигнала). */
    @Synchronized
    fun amplitude(): Double {
        val s = segments.lastOrNull() ?: return 0.0
        val sig = filtered(s)
        if (sig.isEmpty()) return 0.0
        val n = sig.size
        var sq = 0.0
        var count = 0
        for (i in n - 1 downTo 0) {
            if (s.t[n - 1] - s.t[i] > 3000) break
            sq += sig[i] * sig[i]
            count++
        }
        return sqrt(sq / max(1, count))
    }

    /** true один раз на каждый новый найденный удар. */
    @Synchronized
    fun pollBeat(): Boolean {
        val s = segments.lastOrNull() ?: return false
        val n = s.t.size
        if (n < 20 || s.t[n - 1] - s.t[0] < 1500) return false
        val peaks = findPeaks(s, filtered(s))
        if (peaks.isEmpty()) return false
        val p = peaks.last()
        if (p > lastBeat + minGapMs - 30 && s.t[n - 1] - p < 400) {
            lastBeat = p
            return true
        }
        return false
    }

    /** Все интервалы между ударами внутри непрерывных кусков. */
    private fun intervals(): List<Long> {
        val result = ArrayList<Long>()
        for (s in segments) {
            val n = s.t.size
            if (n < 20 || s.t[n - 1] - s.t[0] < 1500) continue
            val peaks = findPeaks(s, filtered(s))
            for (i in 1 until peaks.size) {
                val d = peaks[i] - peaks[i - 1]
                if (d in minGapMs..maxGapMs) result.add(d)
            }
        }
        return result
    }

    /** Убирает интервалы, сильно отличающиеся от медианы (пропущенные или лишние удары). */
    private fun clean(list: List<Long>): List<Long> {
        if (list.isEmpty()) return list
        val sorted = list.sorted()
        val median = sorted[sorted.size / 2].toDouble()
        return list.filter { abs(it - median) <= median * 0.22 }
    }

    /** Текущий пульс во время замера, или 0, если данных пока мало. */
    @Synchronized
    fun bpm(): Int {
        val good = clean(intervals())
        if (good.size < 3) return 0
        return (60_000.0 / good.average()).roundToInt()
    }

    /** Итог замера с оценкой надёжности. */
    @Synchronized
    fun result(): PulseResult {
        val all = intervals()
        val good = clean(all)
        if (good.size < 5) return PulseResult(0, false)
        val bpm = (60_000.0 / good.average()).roundToInt()
        val share = good.size.toDouble() / all.size
        return PulseResult(bpm, share >= 0.6 && good.size >= 8)
    }

    private fun findPeaks(s: Segment, sig: DoubleArray): List<Long> {
        val n = sig.size
        if (n < 3 || n != s.t.size) return emptyList()
        var sq = 0.0
        for (v in sig) sq += v * v
        val std = sqrt(sq / n)
        if (std <= 0.0) return emptyList()

        val peakTimes = ArrayList<Long>()
        val peakValues = ArrayList<Double>()
        for (i in 1 until n - 1) {
            val v = sig[i]
            if (v <= 0.3 * std) continue
            if (v <= sig[i - 1] || v < sig[i + 1]) continue
            if (peakTimes.isNotEmpty() && s.t[i] - peakTimes.last() < minGapMs) {
                if (v > peakValues.last()) {
                    peakTimes[peakTimes.size - 1] = s.t[i]
                    peakValues[peakValues.size - 1] = v
                }
            } else {
                peakTimes.add(s.t[i])
                peakValues.add(v)
            }
        }
        return peakTimes
    }

    private fun filtered(s: Segment): DoubleArray {
        val n = s.v.size
        if (n < 10) return DoubleArray(0)
        val durationMs = max(1L, s.t[n - 1] - s.t[0])
        val fps = (n - 1) * 1000.0 / durationMs
        val raw = s.v.toDoubleArray()
        val smooth = movingAverage(raw, max(1, (fps * 0.05).roundToInt()))
        val trend = movingAverage(smooth, max(2, (fps * 0.75).roundToInt()))
        return DoubleArray(n) { smooth[it] - trend[it] }
    }

    private fun movingAverage(src: DoubleArray, radius: Int): DoubleArray {
        val n = src.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + src[i]
        return DoubleArray(n) { i ->
            val a = max(0, i - radius)
            val b = minOf(n - 1, i + radius)
            (prefix[b + 1] - prefix[a]) / (b - a + 1)
        }
    }
}
