package com.strictfocus

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlin.math.sqrt

/** The playful parts, each with its own switch, and how often an urge was let go. */
object Play {
    enum class Part(val key: String, val title: String, val why: String) {
        Bubble("bubble", "Urge bubble", "Leaving a blocked app, it rises as a bubble. Flick it away."),
        Catch("catch", "Catch to open", "After a pause, put three falling words in their baskets."),
        Blow("blow", "Clouds to open", "After a pause, blow or wipe the clouds away."),
        Shake("shake", "Shake for a task", "Shake the phone on the block screen for something to do."),
        Tilt("tilt", "Living sky", "The sky moves as you tilt the phone, with clouds to pop.")
    }

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_play", Context.MODE_PRIVATE)

    fun isOn(context: Context, part: Part) = prefs(context).getBoolean(part.key, true)
    fun set(context: Context, part: Part, on: Boolean) = prefs(context).edit().putBoolean(part.key, on).apply()

    fun beaten(context: Context, now: Long = System.currentTimeMillis()): Int = prefs(context).getInt("urges_${dayKey(now)}", 0)
    fun beatenAll(context: Context): Int = prefs(context).getInt("urges", 0)

    fun beat(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit().putInt("urges_${dayKey(now)}", beaten(context, now) + 1).putInt("urges", beatenAll(context) + 1).apply()
    }
}

/** Reads the pull of the earth while the page is in front. */
@Composable
private fun Gravity(on: Boolean, onValue: (x: Float, y: Float, z: Float) -> Unit) {
    if (!on) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val give by rememberUpdatedState(onValue)
    LaunchedEffect(owner) {
        val manager = context.getSystemService(SensorManager::class.java) ?: return@LaunchedEffect
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) = give(event.values[0], event.values[1], event.values[2])
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            try {
                awaitCancellation()
            } finally {
                manager.unregisterListener(listener)
            }
        }
    }
}

/** How far the phone is tipped from the way it was held, -1 to 1 each way. A new way of holding it becomes the middle. */
@Composable
internal fun rememberTilt(on: Boolean): State<Offset> {
    val tilt = remember { mutableStateOf(Offset.Zero) }
    val rest = remember { floatArrayOf(Float.NaN, 0f) }
    Gravity(on) { x, y, _ ->
        if (rest[0].isNaN()) { rest[0] = x; rest[1] = y }
        rest[0] += (x - rest[0]) * 0.01f
        rest[1] += (y - rest[1]) * 0.01f
        val to = Offset(((rest[0] - x) / 3f).coerceIn(-1f, 1f), ((y - rest[1]) / 3f).coerceIn(-1f, 1f))
        val next = tilt.value + (to - tilt.value) * 0.2f
        // A phone that lies still doesn't draw the sky again and again.
        if ((next - tilt.value).getDistance() > 0.004f) tilt.value = next
    }
    return tilt
}

/** A real shake, not a step or a knock: two hard moves close to each other. */
internal class Shake(private val hard: Float = 2.2f * SensorManager.GRAVITY_EARTH) {
    private var first = 0L
    private var last = -10_000L

    fun feed(x: Float, y: Float, z: Float, now: Long): Boolean {
        if (sqrt(x * x + y * y + z * z) < hard || now - last < 1_200L) return false
        if (now - first !in 80L..600L) {
            if (now - first > 600L) first = now
            return false
        }
        last = now
        first = 0L
        return true
    }
}

@Composable
internal fun OnShake(on: Boolean, onShake: () -> Unit) {
    val shake = remember { Shake() }
    val tell by rememberUpdatedState(onShake)
    Gravity(on) { x, y, z -> if (shake.feed(x, y, z, android.os.SystemClock.uptimeMillis())) tell() }
}
