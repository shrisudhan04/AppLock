package com.strictfocus

import androidx.compose.ui.unit.em
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Set from outside it goes in these steps; the exact time can be any minute. */
internal const val SUN_STEP = 5
internal const val SUN_MAX = 23 * 60 + 55

internal fun sunMinutes(raw: Float) = ((raw / SUN_STEP).roundToInt() * SUN_STEP).coerceIn(SUN_STEP, SUN_MAX)

/** The lengths to choose from. Up to two hours, which is what a block usually is, take most of the way. */
internal val STOPS = (5..120 step 5) + (150..240 step 30) + (300..720 step 60) + (840..1320 step 120) + SUN_MAX

private const val LOW = 18f
private const val HIGH = 128f
private const val END = 166f

private fun stopDegrees(i: Int): Float {
    val usual = STOPS.indexOf(120)
    return if (i <= usual) LOW + (HIGH - LOW) * i / usual else HIGH + (END - HIGH) * (i - usual) / (STOPS.lastIndex - usual)
}

/** On the block screen: the higher the sun, the longer it is until it is down. */
internal fun sunDegrees(minutes: Float): Float {
    if (minutes <= STOPS.first()) return LOW * (minutes / STOPS.first()).coerceAtLeast(0f)
    val next = STOPS.indexOfFirst { it >= minutes }
    if (next < 0) return END
    val part = (minutes - STOPS[next - 1]) / (STOPS[next] - STOPS[next - 1])
    return stopDegrees(next - 1) + (stopDegrees(next) - stopDegrees(next - 1)) * part
}

/** The stop that is nearest to [degrees]. */
internal fun minutesAt(degrees: Float): Int = STOPS[STOPS.indices.minBy { abs(stopDegrees(it) - degrees) }]

/** The minute of the day, by the phone's own clock. */
internal fun minuteOfDay(): Int = Calendar.getInstance().run { get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE) }

/**
 * The top of the first page: the sun or the moon where it stands at this time of day ([minute] counts from midnight),
 * and under the hills how long to block. A tap on the number opens the exact time.
 */
@Composable
internal fun SunDial(
    isDark: Boolean, minute: Int, minutes: Int, until: String, modifier: Modifier = Modifier, onExact: () -> Unit, onNew: (() -> Unit)? = null, onPulled: ((Int) -> Unit)? = null, facts: List<String> = emptyList(), onMinutes: (Int) -> Unit
) = Column(modifier) {
    val rise = rememberGrow()
    val time = skyTime(minute)
    var pull by remember { mutableFloatStateOf(0f) } // how far the finger has drawn the sun down, in pixels
    val pulled = with(LocalDensity.current) { pulledMinutes(pull.toDp().value) }
    val sky = rememberSky(skyOf(isDark, if (pull == 0f) time.hour else if (pulled == null) Hour.Evening else Hour.Dusk))
    val context = androidx.compose.ui.platform.LocalContext.current
    val living = remember { Play.isOn(context, Play.Part.Tilt) }
    val tilt = rememberTilt(living)
    val touch = LocalHapticFeedback.current
    val give by rememberUpdatedState(onPulled)
    val now by rememberUpdatedState(time.degrees)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val screen = LocalConfiguration.current.screenHeightDp.dp
        val step = sunStep(maxWidth, screen * 0.44f)
        val large = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val narrow = maxWidth < 360.dp
        SunScene(
            // It comes up on the left and goes to its place.
            isDark, sky, step, { 180f - (180f - time.degrees) * rise.value },
            Modifier.fillMaxWidth().height(statusHeight() + 96.dp * large + (if (screen > 760.dp) 34.dp else 8.dp) + step * 131).pointerInput(step) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (give == null) return@awaitEachGesture
                    val one = step.toPx()
                    val area = androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat())
                    val sun = onWay(sunCenter(area, one), sunFar(one), sunFar(one), now)
                    if ((down.position - sun).getDistance() > 40.dp.toPx()) return@awaitEachGesture
                    down.consume()
                    var last: Int? = null
                    try {
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            finger.consume()
                            pull = (finger.position.y - down.position.y).coerceAtLeast(0f)
                            val minutes = pulledMinutes(pull.toDp().value)
                            if (minutes != last) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            last = minutes
                            if (!finger.pressed) {
                                if (minutes != null) give?.invoke(minutes)
                                break
                            }
                        }
                    } finally {
                        pull = 0f
                    }
                }
            }, time.isNight, drop = { pull }, tilt = { tilt.value }
        ) {
            Column(
                Modifier.padding(start = 12.dp, end = 60.dp, top = statusHeight() + 14.dp).clip(RoundedCornerShape(22.dp))
                    .clickable(onClickLabel = "Set the exact time", onClick = onExact).padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                BigText(formatDuration((pulled ?: minutes) * 60_000L), mainTextColor(isDark), if (narrow) 48 else 60)
                Text(
                    if (pull == 0f) "until $until" else if (pulled == null) "Pull further to block" else "Let go to block",
                    color = mutedColor(isDark), fontSize = 15.sp, fontFamily = UiFont
                )
            }
            if (onNew != null) OneIconButton(
                isDark, Lucide.Plus, "New block", Modifier.align(Alignment.TopEnd).padding(top = statusHeight() + 18.dp, end = 14.dp).size(44.dp), 22.dp, mainTextColor(isDark), onNew
            )
            if (living && pull == 0f) SkyClouds(isDark, facts) { tilt.value }
        }
    }
    LengthSlider(isDark, minutes, Modifier.padding(horizontal = 20.dp), onMinutes)
}

/** So far down the sun has to be pulled, in dp, before letting go starts a block, and so far for the longest one. */
private const val PULL_LEAST = 64f
private const val PULL_MOST = 240f

/** The length for a pull of so many dp; null while letting go would do nothing. */
internal fun pulledMinutes(down: Float): Int? = if (down < PULL_LEAST) null else sliderMinutes((down - PULL_LEAST) / (PULL_MOST - PULL_LEAST))

/** Two clouds; a tap pops one and tells something about the day. It comes back after a while. */
@Composable
private fun BoxScope.SkyClouds(isDark: Boolean, facts: List<String>, tilt: () -> Offset) {
    if (facts.isEmpty()) return
    var told by remember { mutableIntStateOf(0) }
    val color = if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
    listOf(Alignment.TopEnd to (-34), Alignment.CenterStart to 8).forEachIndexed { i, (place, x) ->
        var popped by remember { mutableStateOf(false) }
        LaunchedEffect(popped) {
            if (popped) {
                kotlinx.coroutines.delay(20_000)
                popped = false
            }
        }
        val size by animateFloatAsState(if (popped) 1.5f else 1f, tween(180), label = "pop")
        val seen by animateFloatAsState(if (popped) 0f else 1f, tween(180), label = "cloud")
        androidx.compose.foundation.Canvas(
            Modifier.align(place).offset(x = x.dp, y = if (i == 0) statusHeight() + 76.dp else 14.dp)
                .offset { val lean = tilt(); androidx.compose.ui.unit.IntOffset((lean.x * (18 + 8 * i).dp.toPx()).toInt(), (lean.y * 10.dp.toPx()).toInt()) }
                .size(58.dp, 34.dp).semantics { contentDescription = "Cloud" }
                .clickable(enabled = !popped, interactionSource = null, indication = null) {
                    popped = true
                    Toasts.show(facts[told++ % facts.size])
                }
        ) {
            val w = this.size.width
            val h = this.size.height
            val puff = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, h * 0.5f, w, h, h * 0.25f, h * 0.25f))
                addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.34f, h * 0.52f), h * 0.42f))
                addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.62f, h * 0.5f), h * 0.5f))
            }
            if (seen > 0f) scale(size) { drawPath(puff, color, alpha = seen) }
        }
    }
}

private val SLIDER_KNOB = 28.dp

/** How far along the slider so many minutes are, 0 to 1. */
internal fun sliderPart(minutes: Int): Float = ((sunDegrees(minutes.toFloat()) - LOW) / (END - LOW)).coerceIn(0f, 1f)
internal fun sliderMinutes(part: Float): Int = minutesAt(LOW + (END - LOW) * part.coerceIn(0f, 1f))

/** How long, by moving the knob or tapping beside it. A finger that goes up or down still scrolls the page. */
@Composable
internal fun LengthSlider(isDark: Boolean, minutes: Int, modifier: Modifier = Modifier, onMinutes: (Int) -> Unit) {
    val touch = LocalHapticFeedback.current
    val now by rememberUpdatedState(minutes)
    val set by rememberUpdatedState(onMinutes)
    val rest = remember { Animatable(sliderPart(minutes)) }
    var pulled by remember { mutableFloatStateOf(0f) } // where the finger has it
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(minutes, holding) {
        if (holding) return@LaunchedEffect
        rest.animateTo(sliderPart(minutes), tween(260, easing = DaybookEase))
    }
    val scope = rememberCoroutineScope()
    val grown by animateFloatAsState(if (holding) 1.14f else 1f, tween(160, easing = DaybookEase), label = "knob")
    val change = { to: Int ->
        if (to != now) {
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            set(to)
        }
    }
    val full = sunColor(isDark)
    val empty = fieldColor(isDark)
    Box(
        // The phone's own "back" swipe starts at the same edge.
        modifier.fillMaxWidth().height(48.dp).systemGestureExclusion().semantics {
            contentDescription = "How long"
            stateDescription = formatDuration(minutes * 60_000L)
            progressBarRangeInfo = ProgressBarRangeInfo(minutes.toFloat(), SUN_STEP.toFloat()..SUN_MAX.toFloat(), SUN_MAX / SUN_STEP - 2)
            setProgress { change(sunMinutes(it)); true }
        }.pointerInput(Unit) {
            val half = SLIDER_KNOB.toPx() / 2
            fun part(x: Float) = ((x - half) / (size.width - 2 * half)).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                var over = 0f
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { finger, by -> finger.consume(); over = by }
                if (first == null) {
                    // Lifted where it came down: a tap. Otherwise the page took it to scroll.
                    val last = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (last != null && !last.pressed && !last.isConsumed) change(sliderMinutes(part(down.position.x)))
                    return@awaitEachGesture
                }
                // Taken at its edge, the knob doesn't jump under the finger.
                val from = part(down.position.x)
                val by = (rest.value - from).takeIf { abs(it) * (size.width - 2 * half) < 24.dp.toPx() } ?: 0f
                fun move(x: Float) {
                    pulled = (part(x) + by).coerceIn(0f, 1f)
                    change(sliderMinutes(pulled))
                }
                try {
                    move(first.position.x)
                    holding = true
                    horizontalDrag(first.id) { it.consume(); move(it.position.x) }
                } finally {
                    val end = pulled
                    scope.launch { rest.snapTo(end); holding = false } // let go: from there to its stop
                }
            }
        }.drawBehind {
            val half = SLIDER_KNOB.toPx() / 2
            val x = half + (size.width - 2 * half) * if (holding) pulled else rest.value
            val line = 8.dp.toPx()
            drawLine(empty, Offset(line / 2, center.y), Offset(size.width - line / 2, center.y), line, StrokeCap.Round)
            drawLine(full, Offset(line / 2, center.y), Offset(x, center.y), line, StrokeCap.Round)
            drawCircle(full, half * grown, Offset(x, center.y))
        }
    )
}

/** The one number a page is about, thin and large. It never gets wider than its place. */
@Composable
internal fun BigText(text: String, color: Color, size: Int, modifier: Modifier = Modifier) = Text(
    text, modifier, color = color, fontSize = (size * (1.15f / LocalDensity.current.fontScale).coerceAtMost(1f)).sp, lineHeight = 1.1.em, letterSpacing = (-0.03).em, fontWeight = NumberWeight, fontFamily = UiFont, maxLines = 1,
    softWrap = false, style = LocalTextStyle.current.copy(fontFeatureSettings = "lnum")
)

/** The usual lengths, and any other to the minute. */
@Composable
internal fun LengthDialog(isDark: Boolean, minutes: Int, onMinutes: (Int) -> Unit, onClose: () -> Unit) =
    OneDialog(isDark, "How long", onClose, footer = { OneButton(isDark, "Done", ButtonKind.Primary, onClick = onClose) }) {
        WindDial(isDark, minutes, onMinutes)
        listOf(25 to "25 min", 50 to "50 min", 90 to "90 min", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours").chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (length, label) -> FilterButton(isDark, label, minutes == length, modifier = Modifier.weight(1f), side = 0.dp) { onMinutes(length) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours", minutes / 60L, 23, Modifier.weight(1f)) { onMinutes(maxOf(1, it.toInt() * 60 + minutes % 60)) }
            NumberField(isDark, "Minutes", minutes % 60L, 59, Modifier.weight(1f)) { onMinutes(maxOf(1, minutes / 60 * 60 + it.toInt())) }
        }
    }

/** The length after the finger went round by [degrees]: a step for every 30, one turn is an hour. */
internal fun wound(minutes: Int, degrees: Float): Int = (minutes + (degrees / 30f).toInt() * SUN_STEP).coerceIn(SUN_STEP, SUN_MAX)

/** Wound like a watch: round to the right for longer, to the left for shorter. */
@Composable
internal fun WindDial(isDark: Boolean, minutes: Int, onMinutes: (Int) -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    val now by rememberUpdatedState(minutes)
    val set by rememberUpdatedState(onMinutes)
    var turned by remember { mutableFloatStateOf(0f) }
    val touch = LocalHapticFeedback.current
    val face = fieldColor(isDark)
    val hand = sunColor(isDark)
    androidx.compose.foundation.Canvas(
        Modifier.size(150.dp).semantics { contentDescription = "Wind the clock" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                fun angle(at: Offset) = Math.toDegrees(kotlin.math.atan2((at.y - size.height / 2f).toDouble(), (at.x - size.width / 2f).toDouble())).toFloat()
                var last = angle(down.position)
                var kept = 0f
                while (true) {
                    val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    finger.consume()
                    if (!finger.pressed) break
                    val here = angle(finger.position)
                    val by = (here - last + 540f) % 360f - 180f
                    last = here
                    kept += by
                    turned += by
                    val next = wound(now, kept)
                    if (kotlin.math.abs(kept) >= 30f) {
                        kept %= 30f
                        if (next != now) { touch.performHapticFeedback(HapticFeedbackType.TextHandleMove); set(next) }
                    }
                }
            }
        }
    ) {
        val r = size.width / 2
        drawCircle(face, r)
        repeat(12) { i ->
            val a = Math.toRadians(i * 30.0)
            drawCircle(hand, 2.5.dp.toPx(), center + Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * (r * 0.86f))
        }
        val a = Math.toRadians(turned - 90.0)
        drawLine(hand, center, center + Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * (r * 0.68f), 6.dp.toPx(), StrokeCap.Round)
        drawCircle(hand, 10.dp.toPx())
    }
}

/** What will be blocked, as small icons. A tap on any of them, or on the plus, opens the list. */
@Composable
internal fun ChosenApps(isDark: Boolean, names: List<String>, labels: Map<String, String>, onChoose: () -> Unit) {
    if (names.isEmpty()) return Box(Modifier.fillMaxWidth(), Alignment.Center) {
        OneButton(isDark, "Add apps", ButtonKind.Secondary, icon = Lucide.Plus, onClick = onChoose)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = ((maxWidth + 8.dp) / 44.dp).toInt().coerceIn(3, 7) - 1 // one place is for the plus
        val shown = if (names.size <= room) names else names.take(room - 1)
        Row(
            Modifier.fillMaxWidth().clickable(interactionSource = null, indication = null, onClickLabel = "Choose apps", onClick = onChoose),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
        ) {
            shown.forEach { name -> key(name) { Box(Modifier.semantics { contentDescription = labels[name] ?: name }) { IconTile(isDark, labels[name] ?: name, name) } } }
            if (names.size > shown.size) Tile(isDark) {
                Text("+${names.size - shown.size}", color = accentTextColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)
            }
            Tile(isDark, Modifier.semantics { contentDescription = "Add or remove apps" }) {
                Icon(Lucide.Plus, contentDescription = null, tint = accentTextColor(isDark), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun Tile(isDark: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(
    modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(fieldColor(isDark)), Alignment.Center
) { content() }

/** Under the list of apps: back to the sun. */
@Composable
internal fun ChooseBar(isDark: Boolean, names: List<String>, onDone: () -> Unit) = OneButton(
    isDark, if (names.isEmpty()) "Done" else "Done, ${appCount(names)}", ButtonKind.Primary,
    Modifier.fillMaxWidth().background(backgroundColor(isDark)).padding(horizontal = 20.dp, vertical = 8.dp).height(56.dp), onClick = onDone
)

/** Always at the bottom of the first page: the start. */
@Composable
internal fun StartBar(isDark: Boolean, names: List<String>, adding: Boolean, onStart: () -> Unit) = Box(
    Modifier.background(backgroundColor(isDark)).padding(horizontal = 20.dp, vertical = 8.dp)
) {
    SlideToStart(
        isDark, when {
            names.isEmpty() -> "Add apps to block"
            adding -> "Slide to also block ${appCount(names)}"
            else -> "Slide to block ${appCount(names)}"
        }, enabled = names.isNotEmpty(), onStart = onStart
    )
}
