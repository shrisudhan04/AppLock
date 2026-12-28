package com.strictfocus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

internal fun canHear(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** How loud a piece of sound is, 0 to 1. */
internal fun loudness(sound: ShortArray, count: Int): Float {
    if (count <= 0) return 0f
    var sum = 0.0
    for (i in 0 until count) sum += sound[i].toDouble() * sound[i]
    return (sqrt(sum / count) / Short.MAX_VALUE).toFloat()
}

private const val BLOWING = 0.12f

/** Listens only while the page is open, and only for how loud it is; nothing is kept. */
@SuppressLint("MissingPermission")
@Composable
private fun Breath(onBlow: (Float) -> Unit) {
    val tell by rememberUpdatedState(onBlow)
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            val rate = 16_000
            val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (size <= 0) return@withContext
            val ears = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
            }.getOrNull() ?: return@withContext
            try {
                if (ears.state != AudioRecord.STATE_INITIALIZED) return@withContext
                ears.startRecording()
                val sound = ShortArray(1_600) // a tenth of a second
                while (currentCoroutineContext().isActive) {
                    val count = ears.read(sound, 0, sound.size)
                    if (count <= 0) break
                    val loud = loudness(sound, count)
                    if (loud > BLOWING) withContext(Dispatchers.Main) { tell(loud) }
                }
            } finally {
                runCatching { ears.stop() }
                ears.release()
            }
        }
    }
}

/** Clouds cover the sky; blown away, or wiped with a finger, the way is free. */
@Composable
internal fun BlowClouds(isDark: Boolean, onDone: () -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val hears = remember { canHear(context) }
    var gone by remember { mutableFloatStateOf(0f) }
    val touch = LocalHapticFeedback.current
    var done by remember { mutableStateOf(false) }
    fun clear(by: Float) {
        if (done) return
        gone = (gone + by).coerceAtMost(1f)
        if (gone >= 1f) {
            done = true
            touch.performHapticFeedback(HapticFeedbackType.LongPress)
            onDone()
        }
    }
    if (hears) Breath { loud -> clear(loud * 0.25f) }
    val sky = skyOf(isDark, Hour.Calm)
    val cloud = if (isDark) Color(0xFF8A86B0) else Color.White
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(
            Modifier.fillMaxSize().padding(top = statusHeight() + 22.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LockText(if (hears) "Blow the clouds away" else "Wipe the clouds away", mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start)
            LockText(if (hears) "Blow gently at the phone, or wipe with your finger." else "Sweep over them with your finger.", mutedColor(isDark), 15, align = TextAlign.Start)
            Canvas(
                Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "Clouds" }.pointerInput(Unit) {
                    detectDragGestures { change, by ->
                        change.consume()
                        clear(by.getDistance() / (size.width * 8f))
                    }
                }
            ) {
                air(sky)
                drawCircle(sky.sun, size.width * 0.16f, Offset(size.width / 2, size.height * 0.42f))
                listOf(0.18f to 0.2f, 0.66f to 0.28f, 0.34f to 0.4f, 0.72f to 0.5f, 0.26f to 0.6f, 0.58f to 0.72f, 0.3f to 0.84f).forEachIndexed { i, (x, y) ->
                    // They drift off to their own side as they are blown.
                    val way = if (i % 2 == 0) -1f else 1f
                    val at = Offset(size.width * (x + way * gone * 0.9f), size.height * y)
                    val w = size.width * 0.5f
                    drawRoundRect(cloud, at - Offset(w / 2, 0f), Size(w, w * 0.26f), CornerRadius(w * 0.13f), alpha = 0.95f)
                    drawCircle(cloud, w * 0.2f, at + Offset(-w * 0.12f, 0f), alpha = 0.95f)
                    drawCircle(cloud, w * 0.25f, at + Offset(w * 0.12f, -w * 0.02f), alpha = 0.95f)
                }
            }
            OneButton(isDark, "Go back", ButtonKind.Primary, Modifier.fillMaxWidth().height(56.dp), onClick = onLeave)
        }
    }
}
