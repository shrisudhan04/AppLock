package com.strictfocus

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.min
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * The sky, the sun and the hills that every page has. Text stands on the plain sky above the hills or on the plain
 * ground below them, never on the hills.
 */

/** The colors of one sky: the air, the hills, the way of the sun, and the sun. The air runs into [airTo], down to the right, and the hills into [hillTo]. */
internal data class Sky(val air: Color, val hill: Color, val way: Color, val sun: Color, val airTo: Color = air, val hillTo: Color = hill)

internal enum class Hour { Morning, Noon, Evening, Dusk, Calm, Night }

/** The sky of the chosen blend. It has its own colors in the morning; the other hours mix them with theirs, so evening stays warm and night violet. */
internal fun skyOf(isDark: Boolean, hour: Hour, blend: Blend = Blend.now): Sky {
    val plain = plainSky(isDark, hour)
    val own = blend.sky(isDark) ?: return plain
    val part = when (hour) {
        Hour.Morning -> return own
        Hour.Noon, Hour.Calm -> 0.35f
        Hour.Evening -> 0.55f
        Hour.Dusk, Hour.Night -> 0.7f
    }
    return Sky(
        lerp(own.air, plain.air, part), lerp(own.hill, plain.hill, part), lerp(own.way, plain.way, part), if (hour == Hour.Night) plain.sun else lerp(own.sun, plain.sun, part),
        lerp(own.airTo, plain.air, part), lerp(own.hillTo, plain.hill, part)
    )
}

/** Every hour in one color. */
internal fun plainSky(isDark: Boolean, hour: Hour): Sky = if (isDark) when (hour) {
    Hour.Morning -> Sky(Color(0xFF262A50), Color(0xFF363C6C), Color(0xFF5E68A6), Color(0xFFFFD98A))
    Hour.Noon -> Sky(Color(0xFF352E47), Color(0xFF4C4160), Color(0xFF7C6C8E), Color(0xFFFFD98A))
    Hour.Evening -> Sky(Color(0xFF3A2C48), Color(0xFF543D5C), Color(0xFF8A6680), Color(0xFFFFBE76))
    Hour.Dusk -> Sky(Color(0xFF38284A), Color(0xFF523A60), Color(0xFF86608A), Color(0xFFF7A58B))
    Hour.Calm -> Sky(Color(0xFF1F3349), Color(0xFF2C485C), Color(0xFF54788A), Color(0xFFFFDB93))
    Hour.Night -> Sky(Color(0xFF28244C), Color(0xFF3A3469), Color(0xFF6A62A0), Color(0xFFF3EEFF))
} else when (hour) {
    Hour.Morning -> Sky(Color(0xFFEAF0FF), Color(0xFFD3DCFB), Color(0xFFB9C4F0), Color(0xFFFFD98A))
    Hour.Noon -> Sky(Color(0xFFFFF6E3), Color(0xFFFFE9BD), Color(0xFFEBCF95), Color(0xFFFFD98A))
    Hour.Evening -> Sky(Color(0xFFFFF1DF), Color(0xFFFBDCC8), Color(0xFFF0C3A4), Color(0xFFFFC27A))
    Hour.Dusk -> Sky(Color(0xFFFFE9E4), Color(0xFFF8D0D6), Color(0xFFEDB4BE), Color(0xFFFFB59C))
    Hour.Calm -> Sky(Color(0xFFE6F4F4), Color(0xFFCFE6E4), Color(0xFFA9CFCC), Color(0xFFFFE3A8))
    Hour.Night -> Sky(Color(0xFFE4E1F7), Color(0xFFCFC9EE), Color(0xFFB4ACE0), Color(0xFFFFFFFF))
}

/** What stands in the sky at a time of day, and where on its way, in the degrees of [onWay]. */
internal class SkyTime(val hour: Hour, val degrees: Float) { val isNight get() = hour == Hour.Night }

/** The sun goes from the left at 6 in the morning over the top at noon to the right at 6 in the evening, and the moon the same way at night. [minute] counts from midnight. */
internal fun skyTime(minute: Int): SkyTime {
    val since = (minute - 6 * 60).mod(24 * 60)
    val hour = when {
        since >= 12 * 60 -> Hour.Night
        since < 10 * 60 -> Hour.Morning // the chosen blend as it is
        since < 11 * 60 -> Hour.Evening
        else -> Hour.Dusk
    }
    return SkyTime(hour, 180f - since % (12 * 60) / 4f)
}

/** What the sky is like with so many minutes to go: a blue day, a warm evening, and dusk just before the sun is down. */
internal fun hourFor(minutes: Int): Hour = if (minutes < 20) Hour.Dusk else if (minutes < 40) Hour.Evening else Hour.Morning

/** Goes over slowly when the sky becomes another one. */
@Composable
internal fun rememberSky(to: Sky): Sky {
    val slow = tween<Color>(600, easing = DaybookEase)
    val air by animateColorAsState(to.air, slow, label = "air")
    val hill by animateColorAsState(to.hill, slow, label = "hill")
    val way by animateColorAsState(to.way, slow, label = "way")
    val sun by animateColorAsState(to.sun, slow, label = "sun")
    val airTo by animateColorAsState(to.airTo, slow, label = "airTo")
    val hillTo by animateColorAsState(to.hillTo, slow, label = "hillTo")
    return Sky(air, hill, way, sun, airTo, hillTo)
}

/** The hills are drawn on a grid as wide as this; one step of it is what [landStep] says. */
private const val GRID = 204f

/** How high the hills reach over the ground, in steps. Room for them is left free of text. */
internal const val HILLS = 52f

internal fun landStep(width: Dp): Dp = min(width / GRID, 2.dp)

/** The air behind everything. */
internal fun DrawScope.air(sky: Sky) =
    drawRect(Brush.linearGradient(listOf(sky.air, sky.airTo), Offset.Zero, Offset(size.width * 0.6f, size.height)))

/** Two lines of hills, and under them the ground from [bottom] on. */
internal fun DrawScope.land(sky: Sky, ground: Color, bottom: Float, step: Float) {
    fun ridge(start: Float, a: Float, b: Float, middle: Float, c: Float, d: Float, end: Float, m: Float, color: Brush) {
        val x = size.width / GRID
        val path = Path()
        path.moveTo(0f, bottom - start * step)
        path.cubicTo(42 * x, bottom - a * step, 85 * x, bottom - b * step, m * x, bottom - middle * step)
        path.cubicTo((2 * m - 85) * x, bottom - c * step, 180 * x, bottom - d * step, size.width, bottom - end * step)
        path.lineTo(size.width, size.height)
        path.lineTo(0f, size.height)
        path.close()
        drawPath(path, color)
    }
    ridge(28f, 50f, 48f, 35f, 22f, 26f, 38f, 120f, Brush.horizontalGradient(listOf(sky.hill, sky.hillTo)))
    ridge(4f, 18f, 17f, 8f, -1f, 3f, 10f, 126f, SolidColor(ground))
}

/** Where the sun stands: 0 is on the right, just before it sets, and 180 on the left. */
internal fun onWay(center: Offset, wide: Float, high: Float, degrees: Float): Offset =
    (degrees / 180f * PI.toFloat()).let { center + Offset(cos(it) * wide, -sin(it) * high) }

/** The dotted way of the sun, from one side to the other. */
internal fun DrawScope.way(sky: Sky, center: Offset, wide: Float, high: Float) {
    val path = Path()
    for (i in 0..60) onWay(center, wide, high, 180f - i * 3f).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) }
    drawPath(
        path, sky.way, style = androidx.compose.ui.graphics.drawscope.Stroke(
            2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 9.dp.toPx()))
        )
    )
}

/** A young moon and its stars. [twinkle] runs from 0 to 1 and back. */
internal fun DrawScope.moon(sky: Sky, at: Offset, r: Float, stars: List<Offset>, twinkle: Float) {
    val full = Path().apply { addOval(Rect(at, r)) }
    val bite = Path().apply { addOval(Rect(at + Offset(r * 0.52f, -r * 0.3f), r * 0.92f)) }
    drawPath(Path.combine(PathOperation.Difference, full, bite), sky.sun)
    stars.forEachIndexed { i, star -> drawCircle(sky.sun, 2.2.dp.toPx(), star, alpha = if (i % 2 == 0) 0.4f + 0.6f * twinkle else 1f - 0.6f * twinkle) }
}

/** How big one step can be, so that the whole way of the sun fits into [high]. */
internal fun sunStep(width: Dp, high: Dp): Dp = min(landStep(width), high / 131f).coerceAtLeast(0.3.dp)

/** The middle of the sun's way, and how far away from it the sun goes. */
internal fun sunCenter(size: Size, step: Float) = Offset(size.width / 2, size.height - 30 * step)
internal fun sunFar(step: Float) = 80 * step

/** The stars around the way, in steps from its middle; the moon passes between them. */
private val STARS = listOf(-92f to -72f, -34f to -40f, -6f to -52f, 30f to -34f, 91f to -78f)

/** The sky with the sun on its way over the hills, or the moon at night; the plain ground begins at its lower edge. [content] is for the sky above the way. */
@Composable
internal fun SunScene(
    isDark: Boolean, sky: Sky, step: Dp, degrees: () -> Float, modifier: Modifier, isNight: Boolean = false, drop: () -> Float = { 0f }, tilt: () -> Offset = { Offset.Zero }, content: @Composable BoxScope.() -> Unit
) {
    val ground = backgroundColor(isDark)
    val twinkle = if (isNight) rememberInfiniteTransition(label = "stars").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "stars") else null
    Box(modifier.clipToBounds().drawBehind {
        val one = step.toPx()
        val center = sunCenter(size, one)
        air(sky)
        way(sky, center, sunFar(one), sunFar(one))
        // The far things move more than the near ones.
        val lean = tilt()
        val at = onWay(center, sunFar(one), sunFar(one), degrees()) + Offset(lean.x * 9 * one, lean.y * 6 * one + drop())
        if (twinkle != null) moon(sky, at, 17 * one, STARS.map { (x, y) -> center + Offset(x, y) * one }, twinkle.value)
        else drawCircle(sky.sun, 21 * one, at)
        // A little wider than the page, so no edge shows when it moves.
        if (lean == Offset.Zero) land(sky, ground, size.height, one)
        else withTransform({ scale(1.08f, 1f, Offset(size.width / 2, size.height)); translate(-lean.x * size.width * 0.025f, 0f) }) { land(sky, ground, size.height, one) }
    }, content = content)
}

/** The sun of the Day sky clock, with dots around it for the time that is left. */
internal fun DrawScope.sunClock(sky: Sky, at: Offset, r: Float, left: Float) {
    drawCircle(sky.sun, r, at)
    val dots = 60
    repeat(dots) { i ->
        val turn = i * 2 * PI.toFloat() / dots
        val on = i < left * dots
        drawCircle(if (on) sky.sun else sky.way, r * if (on) 0.022f else 0.014f, at + Offset(sin(turn), -cos(turn)) * (r * 1.13f))
    }
}

/** The phone's own bar at the top, which the sky goes under. */
@Composable
internal fun statusHeight(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

/** How high a [PageBar] is, below the phone's own bar. */
internal val BAR_HIGH = 44.dp

/** The top of a page: its name in the sky, and the sun that comes up beside it. [sunny] says how high it stands, 0 to 1; [bar] leaves room for a [PageBar]. */
@Composable
internal fun SkyHeader(
    isDark: Boolean, hour: Hour, title: String, text: String? = null, big: Boolean = false, sunny: Float = 1f, ghost: Float? = null, bar: Boolean = false, end: (@Composable BoxScope.() -> Unit)? = null
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val sky = skyOf(isDark, hour)
    val ground = backgroundColor(isDark)
    val rise = rememberGrow()
    val step = landStep(maxWidth)
    val flight = remember { Animatable(0f) }
    LaunchedEffect(Unit) { flight.animateTo(1f, tween(3_200, 250, LinearEasing)) }
    val ink = mutedColor(isDark)
    Box(Modifier.fillMaxWidth().clipToBounds().drawBehind {
        val one = step.toPx()
        air(sky)
        val low = size.height - 24 * one
        val top = size.height - 63 * one
        if (ghost != null) drawCircle(sky.sun, 16.5f * one, Offset(size.width - 42 * one, low + (top - low) * rise.value * ghost.coerceIn(0f, 1f)), alpha = 0.4f)
        drawCircle(sky.sun, 16.5f * one, Offset(size.width - 42 * one, low + (top - low) * rise.value * sunny.coerceIn(0f, 1f)))
        if (hour != Hour.Night) birds(ink, flight.value, one)
        land(sky, ground, size.height, one)
    }) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = step * 62, top = statusHeight() + if (bar) BAR_HIGH + 10.dp else 20.dp, bottom = step * HILLS + 6.dp)
                .heightIn(min = step * 22)
        ) {
            Text(
                title, color = mainTextColor(isDark), fontSize = if (big) 48.sp else 26.sp, lineHeight = 1.15.em, letterSpacing = (-0.02).em,
                fontWeight = if (big) NumberWeight else FontWeight.Normal, fontFamily = UiFont, modifier = Modifier.semantics { heading() }
            )
            if (text != null) Text(
                text, color = mutedColor(isDark), fontSize = 13.sp, lineHeight = 1.4.em, fontFamily = UiFont, modifier = Modifier.padding(top = 3.dp)
            )
        }
        end?.invoke(this)
    }
}

/** Small birds that come in from the right and are gone before they reach the page's name. [flown] is 0 to 1. */
private fun DrawScope.birds(color: Color, flown: Float, one: Float) {
    if (flown <= 0f || flown >= 1f) return
    val seen = (minOf(flown, 1f - flown) * 5f).coerceAtMost(1f) * 0.7f
    listOf(Offset(0f, 0f), Offset(9f, 6f), Offset(15f, -3f)).forEachIndexed { i, place ->
        val x = size.width * (1.05f - 0.5f * flown) + place.x * one
        val y = size.height * 0.34f + (place.y - 8f * flown) * one
        val wing = sin((flown * 9f + i * 0.3f) * 2f * PI.toFloat()) * 1.6f * one
        val wide = 3f * one
        val bird = Path().apply {
            moveTo(x - wide, y - wing)
            quadraticTo(x - wide / 2, y - one, x, y)
            quadraticTo(x + wide / 2, y - one, x + wide, y - wing)
        }
        drawPath(bird, color, alpha = seen, style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Back at the left and [end] at the right, over a [SkyHeader]. The page's name joins them once the header is scrolled away. */
@Composable
internal fun PageBar(isDark: Boolean, title: String, list: androidx.compose.foundation.lazy.LazyListState, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    val away = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.roundToPx() }
    val under = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
    // The bar is covered as soon as the name comes near the arrow, and takes over the name when it is gone.
    val covered by remember(list) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > under } }
    val gone by remember(list) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > away } }
    val cover by androidx.compose.animation.core.animateFloatAsState(if (covered) 1f else 0f, tween(120), label = "bar")
    val name by androidx.compose.animation.core.animateFloatAsState(if (gone) 1f else 0f, tween(200), label = "name")
    val ground = backgroundColor(isDark)
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(ground, alpha = cover) }
            // What lies hidden behind it can't be tapped.
            .then(if (covered) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)
            .padding(start = 10.dp, end = 10.dp, top = statusHeight() + 4.dp).height(BAR_HIGH - 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        OneIconButton(isDark, Lucide.ArrowLeft, "Back", Modifier.size(40.dp), size = 22.dp, tint = mainTextColor(isDark), onClick = onBack)
        Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            if (gone) Text(title, color = mainTextColor(isDark).copy(alpha = name), fontSize = 17.sp, maxLines = 1, fontWeight = LabelWeight, fontFamily = UiFont)
        }
        end()
    }
}

/** What scrolls away goes under the phone's own bar, not through its text. */
@Composable
internal fun TopCover(isDark: Boolean, list: androidx.compose.foundation.lazy.LazyListState) {
    val atTop by androidx.compose.runtime.remember(list) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 8 } }
    val top by animateColorAsState(backgroundColor(isDark).copy(alpha = if (atTop) 0f else 1f), tween(200), label = "top")
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxWidth().height(statusHeight()).background(top))
}
