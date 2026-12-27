package com.strictfocus

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val green = if (isDark) Color(0xFF7DBB8D) else Color(0xFF9CCFA6)
    val pot = if (isDark) Color(0xFFD58F6E) else Color(0xFFFBC7AE)
    val rim = if (isDark) Color(0xFFE5A587) else Color(0xFFF5B396)
    val soil = warningColor(isDark)
    val petal = toneFill(isDark, Tone.Pink)
    val middle = sunColor(isDark)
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

/** The young moon over the hills: nothing is blocked. */
@Composable
fun NightScene(isDark: Boolean, modifier: Modifier) {
    val twinkle by rememberInfiniteTransition(label = "night").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "stars")
    val rise = rememberGrow()
    val sky = skyOf(isDark, Hour.Night)
    val ground = backgroundColor(isDark)
    Canvas(modifier.clip(RoundedCornerShape(24.dp))) {
        val w = size.width
        val h = size.height
        drawRect(sky.air)
        moon(sky, Offset(w * 0.72f, h * (0.62f - 0.28f * rise.value)), h * 0.13f, listOf(0.14f to 0.24f, 0.3f to 0.38f, 0.44f to 0.16f, 0.9f to 0.2f, 0.54f to 0.42f).map { (x, y) -> Offset(w * x, h * y) }, twinkle)
        land(sky, ground, h * 0.97f, h / 130f)
    }
}

/** A glass that looks along a few rows and finds nothing. */
@Composable
fun SearchScene(isDark: Boolean, modifier: Modifier) {
    val look by rememberInfiniteTransition(label = "look").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_800, easing = DaybookEase), RepeatMode.Reverse), label = "look"
    )
    val row = raisedColor(isDark)
    val glass = mutedColor(isDark)
    val inside = mainButtonColor(isDark)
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
