package com.strictfocus

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** A short happy sound for a right answer, one of a few so it stays a surprise. Made here, so there is no sound file. */
object Cheer {
    private const val RATE = 22_050

    /** Each tune as note pitches; the last note rings on. */
    private val TUNES = listOf(
        listOf(523.3, 659.3, 784.0, 1046.5), // up the chord
        listOf(784.0, 784.0, 784.0, 1046.5), // ta-ta-ta-daa
        listOf(659.3, 1318.5, 1046.5, 1568.0) // a little jump
    )

    internal fun samples(tune: Int): ShortArray {
        val notes = TUNES[tune]
        val short = RATE * 9 / 100
        val long = RATE * 45 / 100
        val out = ShortArray(short * (notes.size - 1) + long)
        notes.forEachIndexed { n, pitch ->
            val length = if (n == notes.lastIndex) long else short
            for (i in 0 until length) {
                val t = i.toDouble() / RATE
                // A quick start and a soft end, with a brighter note above.
                val loud = minOf(1.0, i / 120.0) * minOf(1.0, (length - i) / 400.0) * exp(-t * 4)
                val wave = sin(2 * PI * pitch * t) + 0.25 * sin(4 * PI * pitch * t)
                out[n * short + i] = (wave * loud * 9_000).toInt().toShort()
            }
        }
        return out
    }

    fun tunes() = TUNES.size

    /** Silent when the phone is on silent or vibrate. */
    fun play(context: Context) {
        if (context.getSystemService(AudioManager::class.java)?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        runCatching {
            val sound = samples((0 until TUNES.size).random())
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(sound.size * 2)
                .build()
            track.write(sound, 0, sound.size)
            track.play()
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { track.release() } }, sound.size * 1000L / RATE + 300)
        }
    }
}
