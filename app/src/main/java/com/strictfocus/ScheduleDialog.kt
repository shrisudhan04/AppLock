package com.strictfocus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.text.DateFormatSymbols
import kotlin.math.PI
import kotlin.math.sin

private const val DAY = 24 * 60
private val DAY_CHOICES = listOf("Every day" to (1..7).toSet(), "Mon to Fri" to setOf(2, 3, 4, 5, 6), "Sat and Sun" to setOf(7, 1))

/** Minutes from the start to the end; an end at or before the start is on the next day. */
internal fun lengthOf(start: Int, end: Int): Int = if (end > start) end - start else end - start + DAY

/** The parts of one day, midnight to midnight, that are blocked. */
internal fun partsOf(start: Float, end: Float): List<Pair<Float, Float>> =
    if (end > start) listOf(start to end) else listOf(0f to end, start to DAY.toFloat()).filter { it.second > it.first }

private fun skyAt(minutes: Int): Hour = when (minutes / 60) {
    in 5..10 -> Hour.Morning
    in 11..16 -> Hour.Noon
    in 17..18 -> Hour.Evening
    else -> Hour.Night
}

/** A weekly schedule: when, on which days, and for which apps. */
@Composable
internal fun PlanDialog(isDark: Boolean, plan: WeeklyPlan, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(plan) }
    var picking by remember { mutableIntStateOf(0) } // 1 = start, 2 = end
    val title = if (isNew) "New schedule" else "Edit schedule"
    val tooLate = {
        Toasts.show("This schedule just started, so it can't be changed now.", isError = true)
        onClose()
    }
    EditDialog(
        isDark, title, draft, onClose,
        onSave = {
            when {
                draft.days.isEmpty() -> "Pick at least one day."
                draft.packages.isEmpty() -> "Choose at least one app."
                else -> {
                    if (Plans.savePlan(draft.copy(name = draft.name.trim().ifEmpty { "Focus" }))) onClose() else tooLate()
                    null
                }
            }
        },
        onDelete = if (isNew) null else ({ if (Plans.removePlan(plan.id)) onClose() else tooLate() }),
        header = { ScheduleSky(isDark, title, draft, onClose) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val ends = if (draft.end <= draft.start) "Ends the next day" else "Ends"
            // Side by side the times don't fit when the text is large.
            if (LocalDensity.current.fontScale > 1.2f) {
                TimeTile(isDark, "Starts", draft.start, Modifier.fillMaxWidth()) { picking = 1 }
                TimeTile(isDark, ends, draft.end, Modifier.fillMaxWidth()) { picking = 2 }
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeTile(isDark, "Starts", draft.start, Modifier.weight(1f)) { picking = 1 }
                TimeTile(isDark, ends, draft.end, Modifier.weight(1f)) { picking = 2 }
            }
            DayBar(isDark, draft.start, draft.end)
        }
        DayChoice(isDark, draft.days) { draft = draft.copy(days = it) }
        OneField(isDark, draft.name, "Name, such as Work or Sleep", "Name") { draft = draft.copy(name = it.take(40)) }
        AppsButton(isDark, apps, draft.packages, icons = true) { draft = draft.copy(packages = it) }
        val until = draft.runningUntil(FocusClock.now())
        val ink = if (until != null) warningColor(isDark) else mutedColor(isDark)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Lucide.Lock, contentDescription = null, tint = ink, modifier = Modifier.padding(top = 1.dp).size(15.dp))
            Note(isDark, if (until != null) "This starts right away and can't be stopped until ${formatTime(until)}." else "Once it starts, it can't be stopped early.", ink)
        }
    }
    if (picking != 0) ClockPicker(
        FocusClock.now().let { withTime(it, (if (picking == 1) draft.start else draft.end) / 60, (if (picking == 1) draft.start else draft.end) % 60) },
        onPick = { hour, minute ->
            draft = if (picking == 1) draft.copy(start = hour * 60 + minute) else draft.copy(end = hour * 60 + minute)
        },
        onDismiss = { picking = 0 }
    )
}

/** The sky at the time it starts: the sun as high as it stands then, or the moon. */
@Composable
private fun ScheduleSky(isDark: Boolean, title: String, plan: WeeklyPlan, onClose: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val hour = skyAt(plan.start)
    val sky = rememberSky(skyOf(isDark, hour))
    val ground = surfaceColor(isDark)
    val high by animateFloatAsState(
        if (hour == Hour.Night) 1f else sin(((plan.start / 60f - 5) / 14f).coerceIn(0.06f, 0.94f) * PI.toFloat()), tween(600, easing = DaybookEase), label = "sun"
    )
    val step = landStep(maxWidth)
    Box(Modifier.fillMaxWidth().clipToBounds().drawBehind {
        val one = step.toPx()
        drawRect(sky.air)
        val at = Offset(size.width - 58 * one, size.height - (30 + 32 * high) * one)
        if (hour == Hour.Night) moon(sky, at, 14 * one, listOf(at + Offset(-34 * one, -12 * one), at + Offset(-24 * one, 14 * one), at + Offset(28 * one, 10 * one)), 0.5f)
        else drawCircle(sky.sun, 15 * one, at)
        land(sky, ground, size.height, one)
    }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = step * 78, top = 22.dp, bottom = step * HILLS)) {
            Text(title, color = mainTextColor(isDark), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont, modifier = Modifier.semantics { heading() })
            Text(
                hoursText(lengthOf(plan.start, plan.end)), color = mainTextColor(isDark), fontSize = 40.sp, lineHeight = 1.2.em, letterSpacing = (-0.02).em,
                fontWeight = NumberWeight, fontFamily = UiFont
            )
            Note(isDark, if (plan.days.isEmpty()) "No day yet" else if (plan.days.size == 1) DateFormatSymbols.getInstance().weekdays[plan.days.first()] else describeDays(plan.days))
        }
        OneIconButton(isDark, Lucide.X, "Close", Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp), onClick = onClose)
    }
}

@Composable
private fun TimeTile(isDark: Boolean, label: String, minutes: Int, modifier: Modifier, onClick: () -> Unit) =
    TapSurface(onClick, modifier, shape = RoundedCornerShape(18.dp), color = fieldColor(isDark)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
            Note(isDark, label)
            Text(
                clock(minutes), color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.25.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = UiFont,
                maxLines = 1
            )
        }
    }

/** One day from midnight to midnight, with the blocked part in the color of the sun. */
@Composable
private fun DayBar(isDark: Boolean, start: Int, end: Int) = Column(
    Modifier.semantics(mergeDescendants = true) { contentDescription = "Blocked from ${clock(start)} to ${clock(end)}" }, verticalArrangement = Arrangement.spacedBy(6.dp)
) {
    val from by animateFloatAsState(start.toFloat(), tween(300, easing = DaybookEase), label = "from")
    val to by animateFloatAsState(end.toFloat(), tween(300, easing = DaybookEase), label = "to")
    val rest = fieldColor(isDark)
    val sun = sunColor(isDark)
    val line = lineColor(isDark)
    Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).drawBehind {
        drawRect(rest)
        for (quarter in 1..3) drawRect(line, Offset(size.width * quarter / 4, 0f), Size(1.dp.toPx(), size.height))
        partsOf(from, to).forEach { (a, b) ->
            // Even a few minutes can be seen.
            val wide = ((b - a) / DAY * size.width).coerceAtLeast(6.dp.toPx())
            drawRoundRect(sun, Offset((a / DAY * size.width).coerceAtMost(size.width - wide), 0f), Size(wide, size.height), CornerRadius(size.height / 2))
        }
    })
    Row {
        listOf(0, 6, 12, 18).forEach { Text(hourName(it), color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont, maxLines = 1, modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun DayChoice(isDark: Boolean, days: Set<Int>, onChange: (Set<Int>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val names = DateFormatSymbols.getInstance()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        weekDays().forEach { day ->
            val on = day in days
            TapSurface(
                onClick = { onChange(if (on) days - day else days + day) },
                modifier = Modifier.weight(1f).aspectRatio(1f).semantics {
                    contentDescription = names.weekdays[day]
                    toggleableState = if (on) ToggleableState.On else ToggleableState.Off
                },
                shape = CircleShape, color = if (on) mainButtonColor(isDark) else fieldColor(isDark)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        names.shortWeekdays[day].take(2), color = if (on) onSunColor(isDark) else mutedColor(isDark),
                        fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1
                    )
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DAY_CHOICES.forEach { (label, choice) -> FilterButton(isDark, label, days == choice) { onChange(choice) } }
    }
}
