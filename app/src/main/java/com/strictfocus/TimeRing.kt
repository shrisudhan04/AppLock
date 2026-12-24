package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The ring moves in these steps; the exact time can be any minute. */
internal const val RING_STEP = 5
internal const val RING_MAX = 23 * 60 + 55

internal fun ringMinutes(raw: Float) = ((raw / RING_STEP).roundToInt() * RING_STEP).coerceIn(RING_STEP, RING_MAX)

/** The full hours that lie under the arc, and how much of the circle the arc fills. A whole hour is a full circle, not an empty one. */
internal fun lapsOf(minutes: Float): Pair<Int, Float> {
    val laps = (kotlin.math.ceil(minutes / 60f).toInt() - 1).coerceAtLeast(0)
    return laps to minutes / 60f - laps
}

/** From one angle to another the short way round, also past the top. */
internal fun turnBetween(from: Float, to: Float): Float = ((to - from) % 360f + 540f) % 360f - 180f

/** Tapped at [angle] degrees from the top: that minute of the hour the ring is in. */
internal fun tappedMinutes(minutes: Int, angle: Float): Int {
    val inHour = ((angle / 6f / RING_STEP).roundToInt() * RING_STEP).let { if (it % 60 == 0) 60 else it }
    return ringMinutes((lapsOf(minutes.toFloat()).first * 60 + inHour).toFloat())
}

/**
 * How long, set by turning. Once around is an hour, and every further turn adds one. Only the ring itself takes the
 * finger, so the page can still be scrolled from beside it. A tap on the number opens the exact time.
 */
@Composable
internal fun TimeRing(isDark: Boolean, minutes: Int, until: String, modifier: Modifier = Modifier, onExact: () -> Unit, onMinutes: (Int) -> Unit) {
    val touch = LocalHapticFeedback.current
    val now by rememberUpdatedState(minutes)
    val set by rememberUpdatedState(onMinutes)
    val grow = rememberGrow()
    val rest = remember { Animatable(minutes.toFloat()) }
    var raw by remember { mutableFloatStateOf(minutes.toFloat()) }
    var holding by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) } // let go, but not yet back on a step
    LaunchedEffect(minutes, holding) {
        if (holding) return@LaunchedEffect
        if (held) {
            rest.snapTo(raw)
            held = false
        }
        rest.animateTo(minutes.toFloat(), tween(420, easing = DaybookEase))
    }
    val knob by animateFloatAsState(if (holding) 1.25f else 1f, tween(160, easing = DaybookEase), label = "knob")
    val change = { to: Int ->
        if (to != now) {
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            set(to)
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, 232.dp)
        Box(
            Modifier.size(size).semantics {
                contentDescription = "How long"
                stateDescription = formatDuration(minutes * 60_000L)
                progressBarRangeInfo = ProgressBarRangeInfo(minutes.toFloat(), RING_STEP.toFloat()..RING_MAX.toFloat(), RING_MAX / RING_STEP - 2)
                setProgress { change(ringMinutes(it)); true }
            }.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val middle = Offset(this.size.width / 2f, this.size.height / 2f)
                    fun angle(at: Offset) = (at - middle).let { Math.toDegrees(atan2(it.x, -it.y).toDouble()).toFloat() }
                    val out = (down.position - middle).getDistance() / middle.x
                    if (out < 0.66f || out > 1.08f) return@awaitEachGesture
                    down.consume()
                    var last = angle(down.position)
                    var way = 0f
                    try {
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            finger.consume()
                            if (!finger.pressed) {
                                if (!holding) change(tappedMinutes(now, (last + 360f) % 360f))
                                break
                            }
                            val to = angle(finger.position)
                            val by = turnBetween(last, to)
                            last = to
                            // Near the middle the smallest move would be half a turn.
                            if ((finger.position - middle).getDistance() < middle.x * 0.2f) continue
                            way += by
                            if (!holding) {
                                if (abs(way) < 3f) continue
                                raw = now.toFloat()
                                held = true
                                holding = true
                            }
                            raw = (raw + by / 6f).coerceIn(RING_STEP.toFloat(), RING_MAX.toFloat())
                            change(ringMinutes(raw))
                        }
                    } finally {
                        holding = false
                    }
                }
            }, contentAlignment = Alignment.Center
        ) {
            val face = surfaceColor(isDark)
            val empty = raisedColor(isDark)
            val under = toneLine(isDark, Tone.Blue)
            val full = accentColor(isDark)
            val mark = strongLineColor(isDark)
            Canvas(Modifier.fillMaxSize()) {
                val wide = 17.dp.toPx()
                val round = this.size.minDimension / 2 - 14.dp.toPx()
                val (laps, part) = lapsOf(if (holding || held) raw else rest.value)
                fun at(turn: Float, far: Float) = center + Offset(sin(turn * 2 * PI.toFloat()), -cos(turn * 2 * PI.toFloat())) * far
                drawCircle(face, round)
                drawCircle(if (laps > 0) under else empty, round, style = Stroke(wide))
                repeat(12) { drawLine(mark, at(it / 12f, round - 20.dp.toPx()), at(it / 12f, round - (if (it % 3 == 0) 27 else 24).dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round) }
                val shown = part * grow.value
                drawArc(
                    full, -90f, 360f * shown, false, center - Offset(round, round), Size(round * 2, round * 2), style = Stroke(wide, cap = StrokeCap.Round)
                )
                drawCircle(full, 13.dp.toPx() * knob, at(shown, round))
                drawCircle(face, 8.dp.toPx() * knob, at(shown, round))
            }
            Column(
                Modifier.size(size * 0.56f).clip(CircleShape).clickable(onClickLabel = "Set the exact time", onClick = onExact),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                LockText(formatDuration(minutes * 60_000L), mainTextColor(isDark), 30, HeadingWeight, font = DisplayFont)
                Text("until $until", color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, textAlign = TextAlign.Center)
                Icon(Lucide.Sliders, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.padding(top = 6.dp).size(14.dp))
            }
        }
    }
}

/** The usual lengths, and any other to the minute. */
@Composable
internal fun LengthDialog(isDark: Boolean, minutes: Int, onMinutes: (Int) -> Unit, onClose: () -> Unit) =
    OneDialog(isDark, "How long", onClose, footer = { OneButton(isDark, "Done", ButtonKind.Primary, onClick = onClose) }) {
        listOf(25 to "25 min", 50 to "50 min", 90 to "90 min", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours").chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (length, label) -> FilterButton(isDark, label, minutes == length, tone = Tone.Teal, modifier = Modifier.weight(1f), side = 0.dp) { onMinutes(length) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours", minutes / 60L, 23, Modifier.weight(1f)) { onMinutes(maxOf(1, it.toInt() * 60 + minutes % 60)) }
            NumberField(isDark, "Minutes", minutes % 60L, 59, Modifier.weight(1f)) { onMinutes(maxOf(1, minutes / 60 * 60 + it.toInt())) }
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
    modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).border(1.dp, toneLine(isDark, Tone.Blue), RoundedCornerShape(9.dp)), Alignment.Center
) { content() }

/** Under the list of apps: back to the timer. */
@Composable
internal fun ChooseBar(isDark: Boolean, names: List<String>, onDone: () -> Unit) = Surface(color = surfaceColor(isDark)) {
    Column {
        HorizontalDivider(color = lineColor(isDark))
        OneButton(
            isDark, if (names.isEmpty()) "Done" else "Done, ${appCount(names)}", ButtonKind.Primary,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), onClick = onDone
        )
    }
}

/** Always at the bottom of the first page: the start. */
@Composable
internal fun StartBar(isDark: Boolean, names: List<String>, adding: Boolean, onStart: () -> Unit) = Surface(color = surfaceColor(isDark)) {
    Column {
        HorizontalDivider(color = lineColor(isDark))
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            SlideToStart(
                isDark, when {
                    names.isEmpty() -> "Add apps to block"
                    adding -> "Slide to also block ${appCount(names)}"
                    else -> "Slide to block ${appCount(names)}"
                }, enabled = names.isNotEmpty(), onStart = onStart
            )
        }
    }
}
