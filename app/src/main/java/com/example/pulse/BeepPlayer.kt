package com.example.pulse

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Короткий чистый «пик» как у кардиомонитора. */
class BeepPlayer(frequency: Double = 960.0, durationMs: Int = 90) {

    private val sampleRate = 44100
    private var track: AudioTrack? = null

    init {
        val n = sampleRate * durationMs / 1000
        val fade = sampleRate * 6 / 1000 // 6 мс плавного начала и конца, без щелчков
        val data = ShortArray(n) { i ->
            val env = min(1.0, min(i.toDouble() / fade, (n - i).toDouble() / fade))
            (sin(2 * PI * frequency * i / sampleRate) * env * 0.55 * Short.MAX_VALUE).toInt().toShort()
        }
        track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(n * 2)
                .build()
                .also { it.write(data, 0, n) }
        } catch (_: Exception) {
            null
        }
    }

    fun play() {
        val t = track ?: return
        try {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        } catch (_: Exception) {
        }
    }

    fun release() {
        track?.release()
        track = null
    }
}
