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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** Set from outside it goes in these steps; the exact time can be any minute. */
internal const val SUN_STEP = 5
internal const val SUN_MAX = 23 * 60 + 55

internal fun sunMinutes(raw: Float) = ((raw / SUN_STEP).roundToInt() * SUN_STEP).coerceIn(SUN_STEP, SUN_MAX)

/** Where the sun can stand. Up to two hours, which is what a block usually is, take most of its way. */
internal val STOPS = (5..120 step 5) + (150..240 step 30) + (300..720 step 60) + (840..1320 step 120) + SUN_MAX

private const val LOW = 18f
private const val HIGH = 128f
private const val END = 166f

private fun stopDegrees(i: Int): Float {
    val usual = STOPS.indexOf(120)
    return if (i <= usual) LOW + (HIGH - LOW) * i / usual else HIGH + (END - HIGH) * (i - usual) / (STOPS.lastIndex - usual)
}

/** The higher the sun, the longer it is until it is down. After noon has passed the other way, it is a long day. */
internal fun sunDegrees(minutes: Float): Float {
    if (minutes <= STOPS.first()) return LOW * (minutes / STOPS.first()).coerceAtLeast(0f)
    val next = STOPS.indexOfFirst { it >= minutes }
    if (next < 0) return END
    val part = (minutes - STOPS[next - 1]) / (STOPS[next] - STOPS[next - 1])
    return stopDegrees(next - 1) + (stopDegrees(next) - stopDegrees(next - 1)) * part
}

/** The stop that is nearest to [degrees]. */
internal fun minutesAt(degrees: Float): Int = STOPS[STOPS.indices.minBy { abs(stopDegrees(it) - degrees) }]

/**
 * How long, set by moving the sun. Only the sun and its way take the finger, so the page can still be scrolled from
 * beside them. A tap on the number opens the exact time.
 */
@Composable
internal fun SunDial(isDark: Boolean, minutes: Int, until: String, modifier: Modifier = Modifier, onExact: () -> Unit, onNew: (() -> Unit)? = null, onMinutes: (Int) -> Unit) {
    val touch = LocalHapticFeedback.current
    val now by rememberUpdatedState(minutes)
    val set by rememberUpdatedState(onMinutes)
    val rise = rememberGrow()
    val rest = remember { Animatable(sunDegrees(minutes.toFloat())) }
    var pulled by remember { mutableFloatStateOf(0f) } // where the finger has it
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(minutes, holding) {
        if (holding) return@LaunchedEffect
        if (pulled > 0f) rest.snapTo(pulled) // let go: from there back to a stop
        pulled = 0f
        rest.animateTo(sunDegrees(minutes.toFloat()), tween(420, easing = DaybookEase))
    }
    val grown by animateFloatAsState(if (holding) 1.12f else 1f, tween(160, easing = DaybookEase), label = "sun")
    val sky = rememberSky(skyOf(isDark, hourFor(minutes)))
    val change = { to: Int ->
        if (to != now) {
            touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            set(to)
        }
    }
    BoxWithConstraints(modifier) {
        val screen = LocalConfiguration.current.screenHeightDp.dp
        val step = sunStep(maxWidth, screen * 0.44f)
        val large = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val narrow = maxWidth < 360.dp
        SunScene(
            isDark, sky, step, { if (pulled > 0f) pulled else rest.value * rise.value },
            Modifier.fillMaxWidth().height(statusHeight() + 116.dp * large + (if (screen > 760.dp) 34.dp else 8.dp) + step * 131).semantics {
                contentDescription = "How long"
                stateDescription = formatDuration(minutes * 60_000L)
                progressBarRangeInfo = ProgressBarRangeInfo(minutes.toFloat(), SUN_STEP.toFloat()..SUN_MAX.toFloat(), SUN_MAX / SUN_STEP - 2)
                setProgress { change(sunMinutes(it)); true }
            }.pointerInput(step) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val one = step.toPx()
                    val center = sunCenter(Size(size.width.toFloat(), size.height.toFloat()), one)
                    val far = sunFar(one)
                    fun angle(at: Offset) = Math.toDegrees(atan2(center.y - at.y, at.x - center.x).toDouble()).toFloat().let { if (it < 0f) (if (at.x < center.x) 180f else 0f) else it }
                    val sun = rest.value
                    val onSun = (down.position - onWay(center, far, far, sun)).getDistance() < 34 * one
                    val beside = abs((down.position - center).getDistance() - far) > 26 * one || down.position.y > center.y + 6 * one
                    if (!onSun && beside) return@awaitEachGesture
                    down.consume()
                    // Taken at its edge, the sun doesn't jump under the finger.
                    val by = if (onSun) sun - angle(down.position) else 0f
                    try {
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            finger.consume()
                            if (!finger.pressed) {
                                if (!holding && !onSun) change(minutesAt(angle(finger.position)))
                                break
                            }
                            if (!holding && (finger.position - down.position).getDistance() < 3.dp.toPx()) continue
                            pulled = (angle(finger.position) + by).coerceIn(LOW, END)
                            holding = true
                            change(minutesAt(pulled))
                        }
                    } finally {
                        holding = false
                    }
                }
            }, { grown }
        ) {
            Column(
                Modifier.padding(start = 12.dp, end = 60.dp, top = statusHeight() + 14.dp).clip(RoundedCornerShape(22.dp))
                    .clickable(onClickLabel = "Set the exact time", onClick = onExact).padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                BigText(formatDuration(minutes * 60_000L), mainTextColor(isDark), if (narrow) 48 else 60)
                Text("until $until", color = mutedColor(isDark), fontSize = 15.sp, fontFamily = UiFont)
                Text("drag the sun", color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont)
            }
            if (onNew != null) OneIconButton(
                isDark, Lucide.Plus, "New block", Modifier.align(Alignment.TopEnd).padding(top = statusHeight() + 18.dp, end = 14.dp).size(44.dp), 22.dp, mainTextColor(isDark), onNew
            )
        }
    }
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
