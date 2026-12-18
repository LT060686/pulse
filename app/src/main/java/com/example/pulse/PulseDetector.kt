package com.example.pulse

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class SignalQuality { WAITING, GOOD, MOVING, PRESSING }

/**
 * Находит пульс по изменению яркости пальца на камере.
 * С каждым ударом сердца в палец приходит кровь, и он чуть темнеет.
 */
class PulseDetector {
    private val times = ArrayList<Long>()
    private val values = ArrayList<Double>()
    private val windowMs = 10_000L
    private val minGapMs = 333L // не чаще 180 ударов в минуту
    private var lastBeat = 0L
    private var movingUntil = 0L

    @Synchronized
    fun reset() {
        times.clear()
        values.clear()
        lastBeat = 0L
        movingUntil = 0L
    }

    @Synchronized
    fun add(timeMs: Long, value: Double) {
        // Резкий скачок яркости между кадрами означает, что палец сдвинулся
        if (values.isNotEmpty() && abs(value - values.last()) > 6.0) {
            movingUntil = timeMs + 1500
        }
        times.add(timeMs)
        values.add(value)
        while (times.isNotEmpty() && timeMs - times[0] > windowMs) {
            times.removeAt(0)
            values.removeAt(0)
        }
    }

    /** Очищенный сигнал для графика. */
    @Synchronized
    fun signal(): DoubleArray = filtered()

    /** Оценка качества сигнала за последние 3 секунды. */
    @Synchronized
    fun quality(): SignalQuality {
        val n = values.size
        if (n == 0) return SignalQuality.WAITING
        if (times[n - 1] < movingUntil) return SignalQuality.MOVING
        if (n < 20 || times[n - 1] - times[0] < 2500) return SignalQuality.WAITING
        val sig = filtered()
        var sq = 0.0
        var count = 0
        for (i in n - 1 downTo 0) {
            if (times[n - 1] - times[i] > 3000) break
            sq += sig[i] * sig[i]
            count++
        }
        val std = sqrt(sq / max(1, count))
        return when {
            std > 5.0 -> SignalQuality.MOVING
            std < 0.12 -> SignalQuality.PRESSING
            else -> SignalQuality.GOOD
        }
    }

    /** true один раз на каждый новый найденный удар. */
    @Synchronized
    fun pollBeat(): Boolean {
        val n = values.size
        if (n < 20 || times[n - 1] - times[0] < 2000) return false
        val peaks = findPeaks(filtered())
        if (peaks.isEmpty()) return false
        val p = peaks.last()
        if (p > lastBeat + minGapMs - 30 && times[n - 1] - p < 400) {
            lastBeat = p
            return true
        }
        return false
    }

    /** Пульс в ударах в минуту, или 0, если данных пока мало. */
    @Synchronized
    fun bpm(): Int {
        val n = values.size
        if (n < 30 || times[n - 1] - times[0] < 5000) return 0
        val peakTimes = findPeaks(filtered())
        val intervals = ArrayList<Long>()
        for (i in 1 until peakTimes.size) {
            val d = peakTimes[i] - peakTimes[i - 1]
            if (d in minGapMs..1500L) intervals.add(d)
        }
        if (intervals.size < 3) return 0
        intervals.sort()
        val median = intervals[intervals.size / 2]
        return (60_000.0 / median).roundToInt()
    }

    private fun findPeaks(sig: DoubleArray): List<Long> {
        val n = sig.size
        if (n < 3 || n != times.size) return emptyList()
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
            if (peakTimes.isNotEmpty() && times[i] - peakTimes.last() < minGapMs) {
                if (v > peakValues.last()) {
                    peakTimes[peakTimes.size - 1] = times[i]
                    peakValues[peakValues.size - 1] = v
                }
            } else {
                peakTimes.add(times[i])
                peakValues.add(v)
            }
        }
        return peakTimes
    }

    private fun filtered(): DoubleArray {
        val n = values.size
        if (n < 10) return DoubleArray(0)
        val durationMs = max(1L, times[n - 1] - times[0])
        val fps = (n - 1) * 1000.0 / durationMs
        val raw = values.toDoubleArray()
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
