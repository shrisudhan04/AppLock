package com.strictfocus

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * Daybook's movements (its src/styles/motion.css). All of them run once, except the soft beat and the
 * breathing ring. Android's "Remove animations" setting switches them all off.
 */

/** Daybook's --ease. */
val DaybookEase = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)

/** When the open page was shown: what is scrolled to later doesn't slide in. */
val LocalPageShownAt = compositionLocalOf { 0L }

/** Cards and rows slide in one after another when a page opens. */
@Composable
fun Modifier.slideIn(order: Int): Modifier {
    val shownAt = LocalPageShownAt.current
    val move = remember(shownAt) { Animatable(if (SystemClock.uptimeMillis() - shownAt < 400L) 0f else 1f) }
    LaunchedEffect(move) { move.animateTo(1f, tween(320, order.coerceIn(0, 5) * 50, DaybookEase)) }
    return graphicsLayer {
        alpha = move.value
        translationY = (1f - move.value) * 10.dp.toPx()
    }
}

/** 0 to 1 when it appears: bars fill or grow with it. */
@Composable
fun rememberGrow(order: Int = 0): Animatable<Float, AnimationVector1D> {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(600, 120 + order * 50, DaybookEase)) }
    return grow
}

/** 0 to 1 every time [value] changes, and 1 at first. */
@Composable
fun rememberChange(value: Any, millis: Int): Animatable<Float, AnimationVector1D> {
    val first = remember { booleanArrayOf(true) }
    val change = remember(value) { Animatable(if (first[0]) 1f else 0f).also { first[0] = false } }
    LaunchedEffect(change) { if (change.value < 1f) change.animateTo(1f, tween(millis, easing = DaybookEase)) }
    return change
}

/** A short hop in size when [value] changes. */
@Composable
fun Modifier.pop(value: Any): Modifier {
    val change = rememberChange(value, 350)
    return graphicsLayer {
        val size = 1f + 0.22f * sin(change.value * PI.toFloat())
        scaleX = size
        scaleY = size
    }
}

/** Gives way a little under the finger. */
@Composable
fun Modifier.pressed(source: InteractionSource): Modifier {
    val isPressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (isPressed) 0.97f else 1f, tween(140, easing = DaybookEase), label = "press")
    return graphicsLayer { scaleX = size; scaleY = size }
}

/** A dot that beats softly while something is running. */
@Composable
fun BeatDot(color: Color) {
    val beat by rememberInfiniteTransition(label = "beat").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_000)), label = "beat"
    )
    Canvas(Modifier.size(8.dp)) {
        drawCircle(color.copy(alpha = 0.5f * (1f - beat)), size.minDimension / 2 * (1f + 1.2f * beat))
        drawCircle(color)
    }
}

/** As slow as a calm breath: four seconds in, four seconds out. */
@Composable
fun Modifier.breathing(): Modifier {
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        1f, 1.035f, infiniteRepeatable(tween(4_000), RepeatMode.Reverse), label = "breath"
    )
    return graphicsLayer { scaleX = breath; scaleY = breath }
}

/** A lock that closes: the shackle drops into the body, and the whole lock nods. */
@Composable
fun ClosingLock(color: Color, modifier: Modifier) {
    val shut = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        shut.animateTo(1f, keyframes {
            durationMillis = 620
            0f at 180
            1f at 480 using DaybookEase
        })
    }
    Canvas(modifier) {
        val w = size.width
        val line = w * 0.1f
        val lift = (1f - shut.value) * w * 0.14f
        rotate((1f - shut.value) * -14f, Offset(w * 0.5f, w * 0.7f)) {
            val top = w * 0.12f - lift
            drawArc(
                color, 180f, 180f, false, Offset(w * 0.28f, top), Size(w * 0.44f, w * 0.44f), style = Stroke(line, cap = StrokeCap.Round)
            )
            drawLine(color, Offset(w * 0.28f, top + w * 0.22f), Offset(w * 0.28f, w * 0.5f - lift * 0.2f), line, StrokeCap.Round)
            drawLine(color, Offset(w * 0.72f, top + w * 0.22f), Offset(w * 0.72f, w * 0.5f - lift), line, StrokeCap.Round)
        }
        drawRoundRect(color, Offset(w * 0.16f, w * 0.46f), Size(w * 0.68f, w * 0.48f), CornerRadius(w * 0.1f))
    }
}

private class Piece(random: Random) {
    val angle = -PI.toFloat() / 2 + (random.nextFloat() - 0.5f) * 2.4f
    val speed = 0.55f + random.nextFloat() * 0.75f
    val turn = random.nextFloat() * 720f - 360f
    val wide = 5f + random.nextFloat() * 5f
    val color = random.nextInt(4)
}

/** Thrown up once from the middle, when a timer or all rounds are done. */
@Composable
fun Confetti(isDark: Boolean, modifier: Modifier) {
    val pieces = remember { Random(7).let { random -> List(46) { Piece(random) } } }
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) { time.animateTo(1f, tween(1_700, easing = LinearEasing)) }
    val colors = listOf(accentColor(isDark), accentTextColor(isDark), successColor(isDark), warningColor(isDark))
    Canvas(modifier) {
        val t = time.value
        if (t >= 1f) return@Canvas
        pieces.forEach { piece ->
            val far = piece.speed * t * size.height
            val at = Offset(
                size.width / 2 + cos(piece.angle) * far * 1.5f,
                size.height * 0.6f + sin(piece.angle) * far * 1.5f + t * t * size.height * 1.5f
            )
            val wide = piece.wide.dp.toPx()
            rotate(piece.turn * t, at) {
                drawRoundRect(
                    colors[piece.color], at - Offset(wide / 2, wide / 4), Size(wide, wide / 2), CornerRadius(wide / 8),
                    alpha = ((1f - t) * 2.5f).coerceAtMost(1f)
                )
            }
        }
    }
}
