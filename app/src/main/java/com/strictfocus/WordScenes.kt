package com.strictfocus

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * One small drawing for every kind of word. It shows what kind it is, never the answer.
 */

private const val TURN = 2 * PI.toFloat()

/** Up and down once between [from] and [to] of the round, 0 the rest of the time. */
private fun hop(t: Float, from: Float, to: Float) = if (t < from || t > to) 0f else sin((t - from) / (to - from) * PI.toFloat())

private val clockTime = Regex("(\\d{1,2})[:.](\\d{2})")

/** The hour and minute on a card about the time. */
internal fun timeOn(front: String): Pair<Int, Int>? =
    clockTime.find(front)?.destructured?.let { (h, m) -> h.toInt() to m.toInt() }?.takeIf { it.first in 0..24 && it.second in 0..59 }

@Composable
internal fun WordScene(isDark: Boolean, card: WordCard, modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "word").animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing), RepeatMode.Restart), label = "word")
    val grow = rememberGrow()
    val time = remember(card.front) { timeOn(card.front) ?: (10 to 10) }
    val c = Tone.entries.associateWith { toneColor(isDark, it) }
    val ground = raisedColor(isDark)
    val line = strongLineColor(isDark)
    val inside = surfaceColor(isDark)
    val dark = mainTextColor(isDark)
    fun of(tone: Tone) = c.getValue(tone)
    Canvas(modifier) {
        val h = size.height
        val x = size.width / 2
        val floor = h * 0.86f
        if (card.category in setOf("Nouns", "Verbs", "Prepositions")) drawLine(line, Offset(x - h * 1.05f, floor), Offset(x + h * 1.05f, floor), h * 0.025f, StrokeCap.Round)
        when (card.category) {
            "Nouns" -> things(of(Tone.Red), of(Tone.Green), of(Tone.Blue), of(Tone.Amber), of(Tone.Purple), inside, t, x, floor)
            "Verbs" -> {
                // A ball that never stops: verbs are what happens.
                val way = if (t < 0.5f) t * 2 else 2 - t * 2
                val high = abs(sin(t * TURN * 1.5f))
                val r = h * 0.13f
                val at = Offset(x + (way - 0.5f) * h * 1.7f, floor - r - high * h * 0.5f)
                drawOval(ground, Offset(at.x - r * (1.2f - high * 0.5f), floor - h * 0.02f), Size(r * (2.4f - high), h * 0.05f))
                drawCircle(of(Tone.Orange), r, at)
                rotate(t * 1080f * if (t < 0.5f) 1f else -1f, at) { drawArc(inside, 20f, 120f, false, at - Offset(r, r) * 0.55f, Size(r, r) * 1.1f, style = Stroke(r * 0.2f, cap = StrokeCap.Round)) }
            }
            "Patterns" -> {
                // Every ending falls into the box of its article.
                val wide = h * 0.42f
                listOf(Tone.Blue, Tone.Red, Tone.Green).forEachIndexed { i, tone ->
                    val left = x + (i - 1) * wide * 1.35f - wide / 2
                    drawRoundRect(toneSoft(isDark, tone), Offset(left, h * 0.5f), Size(wide, h * 0.4f), CornerRadius(h * 0.07f))
                    drawRoundRect(of(tone), Offset(left, h * 0.5f), Size(wide, h * 0.4f), CornerRadius(h * 0.07f), Stroke(h * 0.025f))
                    val turn = t * 3 - i
                    if (turn in 0f..1f) {
                        val down = DaybookEase.transform((turn / 0.55f).coerceAtMost(1f))
                        val side = h * 0.2f
                        drawRoundRect(
                            of(tone), Offset(left + (wide - side) / 2, h * (0.02f + 0.58f * down)), Size(side, side), CornerRadius(side * 0.25f),
                            alpha = minOf(turn * 8f, (1f - turn) * 5f, 1f)
                        )
                    }
                }
            }
            "Prepositions" -> {
                // On, beside, in front of: the ball changes its place around the box.
                val box = h * 0.42f
                drawRoundRect(of(Tone.Teal), Offset(x - box / 2, floor - box), Size(box, box), CornerRadius(h * 0.06f))
                drawLine(inside, Offset(x - box * 0.18f, floor - box * 0.72f), Offset(x + box * 0.18f, floor - box * 0.72f), h * 0.035f, StrokeCap.Round)
                val r = h * 0.11f
                val places = listOf(Offset(x, floor - box - r), Offset(x + box * 0.95f, floor - r), Offset(x, floor - r), Offset(x - box * 0.95f, floor - r))
                val step = t * places.size
                val i = step.toInt() % places.size
                val part = DaybookEase.transform(((step - i - 0.55f) / 0.45f).coerceIn(0f, 1f))
                val to = places[(i + 1) % places.size]
                val at = places[i] + (to - places[i]) * part - Offset(0f, sin(part * PI.toFloat()) * h * 0.12f)
                drawCircle(inside, r * 1.18f, at)
                drawCircle(of(Tone.Amber), r, at)
            }
            "Time" -> {
                // The clock shows the time on the card.
                val r = h * 0.44f
                val at = Offset(x, h / 2)
                drawCircle(toneSoft(isDark, Tone.Pink), r, at)
                drawCircle(of(Tone.Pink), r, at, style = Stroke(h * 0.045f))
                repeat(12) { i ->
                    val way = Offset(sin(i * TURN / 12), -cos(i * TURN / 12))
                    drawLine(of(Tone.Pink), at + way * (r * 0.8f), at + way * (r * if (i % 3 == 0) 0.68f else 0.74f), h * 0.02f, StrokeCap.Round)
                }
                fun hand(part: Float, long: Float, thick: Float, color: Color) {
                    val a = part * TURN * grow.value
                    drawLine(color, at, at + Offset(sin(a), -cos(a)) * (r * long), h * thick, StrokeCap.Round)
                }
                hand((time.first % 12 + time.second / 60f) / 12f, 0.4f, 0.055f, dark)
                hand(time.second / 60f, 0.62f, 0.04f, dark)
                drawCircle(dark, h * 0.045f, at)
                val a = t * TURN
                drawCircle(of(Tone.Amber), h * 0.03f, at + Offset(sin(a), -cos(a)) * r)
            }
            "Adverbs" -> listOf(1f, 2f, 3f).forEachIndexed { i, speed ->
                // The same way, slowly, quickly and very quickly.
                val y = h * (0.24f + 0.26f * i)
                val left = x - h * 0.95f
                val long = h * 1.9f
                drawLine(line, Offset(left, y), Offset(left + long, y), h * 0.02f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(h * 0.05f, h * 0.08f)))
                val way = (t * speed) % 1f
                val at = Offset(left + long * way, y)
                val seen = minOf(way * 8f, (1f - way) * 8f, 1f)
                val color = of(listOf(Tone.Green, Tone.Teal, Tone.Blue)[i])
                drawLine(color, Offset(maxOf(left, at.x - h * 0.13f * speed), y), at, h * 0.05f, StrokeCap.Round, alpha = 0.35f * seen)
                drawCircle(color, h * 0.075f, at, alpha = seen)
            }
            "Adjectives" -> listOf(0.12f to Tone.Amber, 0.2f to Tone.Pink, 0.3f to Tone.Purple).forEachIndexed { i, (r, tone) ->
                // Small, bigger, biggest.
                val at = Offset(x + h * listOf(-0.78f, -0.2f, 0.58f)[i], h * 0.44f + sin((t + i * 0.3f) * TURN) * h * 0.04f)
                val now = r * (0.9f + 0.1f * grow.value + 0.16f * hop(t, i * 0.3f, i * 0.3f + 0.3f)) * h
                drawLine(line, at + Offset(0f, now), Offset(at.x + h * 0.02f, h * 0.98f), h * 0.018f, StrokeCap.Round)
                drawOval(of(tone), at - Offset(now * 0.9f, now), Size(now * 1.8f, now * 2))
                drawOval(inside, at - Offset(now * 0.5f, now * 0.65f), Size(now * 0.35f, now * 0.5f), alpha = 0.55f)
            }
            else -> {
                drawRoundRect(toneSoft(isDark, Tone.Blue), Offset(x - h * 0.6f, h * 0.12f), Size(h * 1.2f, h * 0.6f), CornerRadius(h * 0.2f))
                drawPath(Path().apply { moveTo(x - h * 0.3f, h * 0.68f); lineTo(x - h * 0.34f, h * 0.94f); lineTo(x - h * 0.05f, h * 0.7f); close() }, toneSoft(isDark, Tone.Blue))
                repeat(3) { i -> drawCircle(of(Tone.Blue), h * 0.06f, Offset(x + (i - 1) * h * 0.28f, h * 0.42f - hop(t, i * 0.12f, i * 0.12f + 0.25f) * h * 0.1f)) }
            }
        }
    }
}

/** An apple, a house and a book: things that have a name. They hop one after another. */
private fun DrawScope.things(apple: Color, leaf: Color, house: Color, roof: Color, book: Color, inside: Color, t: Float, x: Float, floor: Float) {
    val h = size.height
    fun up(i: Int) = hop(t, i * 0.2f, i * 0.2f + 0.18f) * h * 0.12f
    val r = h * 0.17f
    val a = Offset(x - h * 0.72f, floor - r - up(0))
    drawCircle(apple, r * 0.86f, a - Offset(r * 0.28f, 0f))
    drawCircle(apple, r * 0.86f, a + Offset(r * 0.28f, 0f))
    drawLine(leaf, a - Offset(0f, r * 0.7f), a - Offset(-r * 0.15f, r * 1.3f), h * 0.03f, StrokeCap.Round)
    drawOval(leaf, a + Offset(r * 0.15f, -r * 1.45f), Size(r * 0.75f, r * 0.4f))

    val b = floor - up(1)
    drawRect(house, Offset(x - h * 0.2f, b - h * 0.34f), Size(h * 0.4f, h * 0.34f))
    drawPath(Path().apply { moveTo(x - h * 0.28f, b - h * 0.32f); lineTo(x, b - h * 0.62f); lineTo(x + h * 0.28f, b - h * 0.32f); close() }, roof)
    drawRoundRect(inside, Offset(x - h * 0.055f, b - h * 0.2f), Size(h * 0.11f, h * 0.2f), CornerRadius(h * 0.02f))

    val d = floor - up(2)
    drawRoundRect(book, Offset(x + h * 0.52f, d - h * 0.46f), Size(h * 0.36f, h * 0.46f), CornerRadius(h * 0.04f))
    drawRect(inside, Offset(x + h * 0.59f, d - h * 0.46f), Size(h * 0.02f, h * 0.46f), alpha = 0.6f)
    drawLine(inside, Offset(x + h * 0.68f, d - h * 0.32f), Offset(x + h * 0.8f, d - h * 0.32f), h * 0.03f, StrokeCap.Round)
    drawLine(inside, Offset(x + h * 0.68f, d - h * 0.23f), Offset(x + h * 0.76f, d - h * 0.23f), h * 0.03f, StrokeCap.Round)
}

/** The words of today, put down like a fan: all of them rest. */
@Composable
internal fun CardsDone(isDark: Boolean, modifier: Modifier) {
    val open = rememberGrow()
    val breath by rememberInfiniteTransition(label = "rest").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "rest")
    val tones = listOf(Tone.Purple, Tone.Orange, Tone.Green)
    Canvas(modifier) {
        val h = size.height
        val wide = h * 0.52f
        val high = h * 0.72f
        val foot = Offset(size.width / 2, h * 1.05f)
        tones.forEachIndexed { i, tone ->
            rotate((listOf(-20f, 20f, 0f)[i]) * open.value * (0.94f + 0.06f * breath), foot) {
                val at = Offset(foot.x - wide / 2, h * 0.14f)
                drawRoundRect(toneSoft(isDark, tone), at, Size(wide, high), CornerRadius(h * 0.08f))
                drawRoundRect(toneColor(isDark, tone), at, Size(wide, high), CornerRadius(h * 0.08f), Stroke(h * 0.025f))
            }
        }
        // The tick draws itself on the card in front.
        val c = Offset(size.width / 2, h * 0.5f)
        val a = c + Offset(-h * 0.11f, 0.01f * h)
        val b = c + Offset(-h * 0.03f, 0.09f * h)
        val d = c + Offset(h * 0.12f, -0.09f * h)
        val part = ((open.value - 0.4f) / 0.6f).coerceIn(0f, 1f)
        val color = toneColor(isDark, Tone.Green)
        if (part > 0f) drawLine(color, a, a + (b - a) * (part * 2.5f).coerceAtMost(1f), h * 0.05f, StrokeCap.Round)
        if (part > 0.4f) drawLine(color, b, b + (d - b) * ((part - 0.4f) / 0.6f), h * 0.05f, StrokeCap.Round)
    }
}
