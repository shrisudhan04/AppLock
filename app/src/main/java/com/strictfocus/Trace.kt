package com.strictfocus

import android.graphics.Paint
import android.graphics.PathMeasure
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A short word to draw over: a noun with its article if there is one. */
internal fun traceWord(cards: List<WordCard>): WordCard? =
    cards.filter { it.category == "Nouns" && traceText(it).length in 3..18 }.randomOrNull()

internal fun traceText(card: WordCard): String = card.back.substringBefore('(').substringBefore(',').substringBefore('/').trim()

/** How much of the word's [outline] the finger passed within [near]; 0 to 1. */
internal fun traced(outline: List<Offset>, finger: List<Offset>, near: Float): Float {
    if (outline.isEmpty()) return 1f
    val limit = near * near
    return outline.count { point -> finger.any { (it - point).getDistanceSquared() <= limit } }.toFloat() / outline.size
}

private const val ENOUGH = 0.7f

/** Draw over the word to get on. [onDone] comes when enough of it is covered. */
@Composable
internal fun TraceWord(isDark: Boolean, card: WordCard, onDone: () -> Unit, onLeave: () -> Unit) {
    val text = remember(card) { traceText(card) }
    // The article stands on its own line, so the letters stay large.
    val lines = remember(text) { text.split(' ', limit = 2) }
    val strokes = remember(card) { mutableStateListOf<List<Offset>>() }
    var now by remember(card) { mutableStateOf(emptyList<Offset>()) }
    var part by remember(card) { mutableFloatStateOf(0f) }
    val touch = LocalHapticFeedback.current
    val ink = sunColor(isDark)
    val letters = mutedColor(isDark).toArgb()
    val outline = remember(card) { mutableListOf<Offset>() }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) } }
    var laid by remember(card) { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    /** The text size at which the longest line fits, and the points along the letters. */
    fun lay(width: Int, height: Int) {
        if (laid.width == width && laid.height == height) return
        laid = androidx.compose.ui.unit.IntSize(width, height)
        paint.textSize = 100f
        val widest = lines.maxOf { paint.measureText(it) }.coerceAtLeast(1f)
        paint.textSize = minOf(100f * width * 0.9f / widest, height / (lines.size * 1.4f))
        outline.clear()
        lines.forEachIndexed { i, line ->
            val path = android.graphics.Path()
            val x = (width - paint.measureText(line)) / 2
            val y = height / 2f + (i - (lines.size - 1) / 2f) * paint.textSize * 1.3f + paint.textSize * 0.35f
            paint.getTextPath(line, 0, line.length, x, y, path)
            val measure = PathMeasure(path, false)
            val at = FloatArray(2)
            do {
                var far = 0f
                while (far < measure.length) {
                    measure.getPosTan(far, at, null)
                    outline += Offset(at[0], at[1])
                    far += paint.textSize * 0.08f
                }
            } while (measure.nextContour())
        }
    }

    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(
            Modifier.fillMaxSize().padding(top = statusHeight() + 22.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LockText("Trace the word", mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start)
            LockText("${card.front} · ${(part / ENOUGH * 100).toInt().coerceAtMost(100)}%", mutedColor(isDark), 15, align = TextAlign.Start)
            Canvas(
                Modifier.weight(1f).fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).semantics { contentDescription = "Draw over $text" }.pointerInput(card) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        now = listOf(down.position)
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            finger.consume()
                            if (!finger.pressed) break
                            // Points in between, so that a fast finger leaves no gaps.
                            val from = now.last()
                            val steps = ((finger.position - from).getDistance() / 12f).toInt()
                            now = now + (1..steps).map { from + (finger.position - from) * (it / (steps + 1f)) } + finger.position
                        }
                        strokes += now
                        now = emptyList()
                        part = traced(outline, strokes.flatten(), paint.textSize * 0.12f)
                        if (part >= ENOUGH) {
                            touch.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDone()
                        }
                    }
                }
            ) {
                lay(size.width.toInt(), size.height.toInt())
                drawIntoCanvas { canvas ->
                    paint.color = letters
                    paint.alpha = 110
                    lines.forEachIndexed { i, line ->
                        val y = size.height / 2f + (i - (lines.size - 1) / 2f) * paint.textSize * 1.3f + paint.textSize * 0.35f
                        canvas.nativeCanvas.drawText(line, (size.width - paint.measureText(line)) / 2, y, paint)
                    }
                }
                (strokes + listOf(now)).forEach { stroke ->
                    for (i in 1 until stroke.size) drawLine(ink, stroke[i - 1], stroke[i], 10.dp.toPx(), StrokeCap.Round)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OneButton(isDark, "Clear", ButtonKind.Secondary, Modifier.weight(1f).height(56.dp)) { strokes.clear(); part = 0f }
                OneButton(isDark, "Go back", ButtonKind.Primary, Modifier.weight(1f).height(56.dp), onClick = onLeave)
            }
        }
    }
}
