package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Small drawings in the app's own colours, so they fit both themes. They move slowly or once; Android's
 * "Remove animations" setting keeps them still.
 */

/** A leaf that starts at [at] and points to [angle] degrees (0 = right). */
private fun DrawScope.leaf(color: Color, vein: Color, at: Offset, angle: Float, long: Float) = rotate(angle, at) {
    if (long < 1f) return@rotate
    val leaf = Path().apply {
        moveTo(at.x, at.y)
        quadraticTo(at.x + long * 0.4f, at.y - long * 0.42f, at.x + long, at.y)
        quadraticTo(at.x + long * 0.4f, at.y + long * 0.42f, at.x, at.y)
    }
    drawPath(leaf, color)
    drawLine(vein, at + Offset(long * 0.12f, 0f), at + Offset(long * 0.74f, 0f), long * 0.045f, StrokeCap.Round)
}

/** What the plant is called at a part of the day's goal. */
internal fun plantText(part: Float): String = when {
    part <= 0f -> "A seed. It grows with your focus today."
    part < 0.35f -> "It has sprouted."
    part < 0.7f -> "New leaves are coming."
    part < 1f -> "Almost in bloom."
    else -> "In bloom. You reached today's goal."
}

/** Grows with the day's goal, from a seed to a flower. [shake] makes it sway: change it on a tap. */
@Composable
fun Plant(isDark: Boolean, part: Float, modifier: Modifier, shake: Int = 0) {
    val grow = rememberGrow()
    val full by animateFloatAsState(part.coerceIn(0f, 1f), tween(900, easing = DaybookEase), label = "plant")
    val wind by rememberInfiniteTransition(label = "wind").animateFloat(
        -1f, 1f, infiniteRepeatable(tween(3_200), RepeatMode.Reverse), label = "wind"
    )
    val touch = remember { Animatable(0f) }
    LaunchedEffect(shake) {
        if (shake == 0) return@LaunchedEffect
        touch.snapTo(1f)
        touch.animateTo(0f, tween(1_100))
    }
    val green = successColor(isDark)
    val pot = accentColor(isDark)
    val rim = accentTextColor(isDark)
    val soil = warningColor(isDark)
    val petal = sectionColor(isDark, 3)
    val middle = warningColor(isDark)
    val light = surfaceColor(isDark)
    Canvas(modifier) {
        val w = size.minDimension
        val left = (size.width - w) / 2
        val ground = size.height - w * 0.3f
        val x = left + w / 2
        val now = full * grow.value
        // The pot.
        drawPath(Path().apply {
            moveTo(x - w * 0.2f, ground)
            lineTo(x + w * 0.2f, ground)
            lineTo(x + w * 0.145f, ground + w * 0.27f)
            lineTo(x - w * 0.145f, ground + w * 0.27f)
            close()
        }, pot)
        drawRoundRect(rim, Offset(x - w * 0.24f, ground - w * 0.035f), Size(w * 0.48f, w * 0.085f), CornerRadius(w * 0.03f))
        if (now <= 0.01f) {
            drawOval(soil, Offset(x - w * 0.05f, ground - w * 0.085f), Size(w * 0.1f, w * 0.06f))
            return@Canvas
        }
        val lean = wind * 1.6f + touch.value * sin(touch.value * 5f * PI.toFloat()) * 13f
        rotate(lean, Offset(x, ground)) {
            val high = w * (0.12f + 0.42f * now)
            val top = Offset(x, ground - w * 0.03f - high)
            drawLine(green, Offset(x, ground - w * 0.03f), top, w * 0.032f, StrokeCap.Round)
            // Each pair of leaves unfolds in its own part of the way.
            listOf(-0.12f to 0.3f, 0.3f to 0.55f, 0.55f to 0.8f).forEachIndexed { i, (from, height) ->
                val open = ((now - from) / 0.25f).coerceIn(0f, 1f)
                val at = Offset(x, ground - w * 0.03f - high * height)
                val long = w * (0.23f - 0.03f * i) * open
                leaf(green, light, at, -28f, long)
                leaf(green, light, at, 208f, long)
            }
            val bloom = ((now - 0.85f) / 0.15f).coerceIn(0f, 1f)
            if (bloom > 0f) {
                repeat(6) { i ->
                    val turn = i * PI.toFloat() / 3
                    drawCircle(petal, w * 0.062f * bloom, top + Offset(cos(turn), sin(turn)) * (w * 0.075f * bloom))
                }
                drawCircle(middle, w * 0.05f * bloom, top)
            } else drawCircle(green, w * 0.03f, top)
        }
    }
}

/** The moon over sleeping hills: nothing is blocked. */
@Composable
fun NightScene(isDark: Boolean, modifier: Modifier) {
    val slow = rememberInfiniteTransition(label = "night")
    val twinkle by slow.animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "stars")
    val rise = rememberGrow()
    val sky = accentSoftColor(isDark)
    val moon = accentColor(isDark)
    val far = raisedColor(isDark)
    val near = strongLineColor(isDark)
    val star = accentTextColor(isDark)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(sky, cornerRadius = CornerRadius(16.dp.toPx()))
        val at = Offset(w * 0.68f, h * (0.62f - 0.26f * rise.value))
        drawCircle(moon, h * 0.15f, at)
        drawCircle(sky, h * 0.13f, at + Offset(-h * 0.075f, -h * 0.035f))
        listOf(0.14f to 0.24f, 0.3f to 0.38f, 0.44f to 0.16f, 0.86f to 0.2f, 0.54f to 0.42f).forEachIndexed { i, (x, y) ->
            drawCircle(star, h * 0.014f, Offset(w * x, h * y), alpha = if (i % 2 == 0) 0.35f + 0.65f * twinkle else 1f - 0.65f * twinkle)
        }
        hills(far, 0.7f, 0f)
        hills(near, 0.82f, 0.4f)
    }
}

/** One line of hills, from [top] of the height down, cut to the panel's round corners. */
private fun DrawScope.hills(color: Color, top: Float, shift: Float) {
    val round = 16.dp.toPx()
    val w = size.width
    val h = size.height
    drawPath(Path().apply {
        moveTo(0f, h * top)
        cubicTo(w * (0.18f + shift * 0.2f), h * (top - 0.16f), w * (0.3f + shift * 0.2f), h * (top - 0.1f), w * 0.5f, h * (top + 0.02f))
        cubicTo(w * (0.65f - shift * 0.15f), h * (top + 0.11f), w * (0.78f - shift * 0.1f), h * (top - 0.12f), w, h * (top - 0.02f))
        lineTo(w, h - round)
        quadraticTo(w, h, w - round, h)
        lineTo(round, h)
        quadraticTo(0f, h, 0f, h - round)
        close()
    }, color)
}

/** Hills along the bottom of a whole screen, behind its text. The moon goes over them while [part] runs from 0 to 1. */
@Composable
fun NightBehind(isDark: Boolean, part: Float, modifier: Modifier) {
    val far = raisedColor(isDark)
    val near = accentSoftColor(isDark)
    val moon = accentSoftColor(isDark)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val round = part.coerceIn(0f, 1f)
        drawCircle(moon, w * 0.055f, Offset(w * (0.1f + 0.8f * round), h * (0.745f - 0.035f * sin(round * PI.toFloat()))))
        listOf(Triple(far, 0.79f, 0.03f), Triple(near, 0.85f, -0.025f)).forEach { (color, top, wave) ->
            drawPath(Path().apply {
                moveTo(0f, h * top)
                cubicTo(w * 0.25f, h * (top - wave), w * 0.35f, h * (top - wave), w * 0.55f, h * top)
                cubicTo(w * 0.75f, h * (top + wave), w * 0.85f, h * (top + wave), w, h * (top - wave))
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }, color)
        }
    }
}

/** A glass that looks along a few rows and finds nothing. */
@Composable
fun SearchScene(isDark: Boolean, modifier: Modifier) {
    val look by rememberInfiniteTransition(label = "look").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_800, easing = DaybookEase), RepeatMode.Reverse), label = "look"
    )
    val row = raisedColor(isDark)
    val glass = accentColor(isDark)
    val inside = accentSoftColor(isDark)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        repeat(3) { i ->
            val y = h * (0.14f + 0.28f * i)
            drawRoundRect(row, Offset(w * 0.1f, y), Size(h * 0.18f, h * 0.18f), CornerRadius(h * 0.05f))
            drawRoundRect(row, Offset(w * 0.1f + h * 0.26f, y + h * 0.05f), Size(w * (0.5f - 0.08f * i), h * 0.08f), CornerRadius(h * 0.04f))
        }
        val at = Offset(w * (0.32f + 0.36f * look), h * (0.38f + 0.12f * sin(look * PI.toFloat() * 2)))
        drawLine(glass, at + Offset(h * 0.15f, h * 0.15f), at + Offset(h * 0.3f, h * 0.3f), h * 0.075f, StrokeCap.Round)
        drawCircle(inside, h * 0.2f, at, alpha = 0.85f)
        drawCircle(glass, h * 0.2f, at, style = Stroke(h * 0.05f))
    }
}

/** Circles that open and close with the breath; [breath] is 0 (out) to 1 (in). */
@Composable
fun BreathRings(isDark: Boolean, breath: () -> Float, modifier: Modifier) {
    val color = accentColor(isDark)
    Canvas(modifier) {
        val most = size.minDimension / 2
        for (i in 3 downTo 1) drawCircle(color, most * (0.62f + 0.13f * i * breath()), alpha = 0.05f + 0.03f * (3 - i))
    }
}

/** A medal with waves around it; grey until it is earned. */
fun DrawScope.medal(color: Color, inside: Color) {
    val r = size.minDimension / 2
    val edge = Path()
    val steps = 96
    for (i in 0..steps) {
        val a = 2 * PI.toFloat() * i / steps
        val far = r * (0.94f + 0.055f * cos(a * 12))
        val p = Offset(center.x + cos(a) * far, center.y + sin(a) * far)
        if (i == 0) edge.moveTo(p.x, p.y) else edge.lineTo(p.x, p.y)
    }
    edge.close()
    drawPath(edge, color)
    drawCircle(inside, r * 0.74f, style = Stroke(r * 0.05f))
}

/** A row that scrolls sideways. Where there is more, it fades out instead of being cut off. */
@Composable
fun Modifier.sideScroll(state: ScrollState = rememberScrollState()): Modifier = this
    .graphicsLayer { compositingStrategy = if (state.maxValue > 0 && state.maxValue != Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val most = state.maxValue
        if (most <= 0 || most == Int.MAX_VALUE) return@drawWithContent
        val fade = 28.dp.toPx()
        val before = (state.value / fade).coerceIn(0f, 1f)
        val after = ((most - state.value) / fade).coerceIn(0f, 1f)
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        val left = if (rtl) after else before
        val right = if (rtl) before else after
        if (left > 0f) drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1f - left), Color.Black), 0f, fade), size = Size(fade, size.height), blendMode = BlendMode.DstIn
        )
        if (right > 0f) drawRect(
            Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - right)), size.width - fade, size.width),
            Offset(size.width - fade, 0f), Size(fade, size.height), blendMode = BlendMode.DstIn
        )
    }
    .horizontalScroll(state)
