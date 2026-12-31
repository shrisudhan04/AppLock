package com.strictfocus

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** The square of a day that is done: stronger than the soft tile of the icon. */
private fun squareColor(isDark: Boolean, tone: Tone) = if (isDark) toneFill(true, tone) else lerp(toneFill(false, tone), toneColor(false, tone), 0.35f)

private fun monthName(month: Calendar, year: Boolean = false): String = SimpleDateFormat(if (year) "LLLL yyyy" else "LLLL", Locale.getDefault()).format(month.time)

/** Today, also right after midnight. */
@Composable
private fun rememberToday(): Calendar {
    rememberNow()
    val key = dayKey(System.currentTimeMillis())
    return remember(key) { Calendar.getInstance() }
}

/** Every habit with a small square for each day of this month. */
@Composable
internal fun HabitsCard(isDark: Boolean) = TimerCard(isDark) {
    val data by Habits.data.collectAsState()
    val today = rememberToday()
    val minute = rememberNow() / 60_000
    LaunchedEffect(minute) { Habits.syncFocus() }
    var editing by remember { mutableStateOf<Habit?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    val add = { editing = newHabit(data.habits.size) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardTitle(isDark, "Habits", Lucide.CircleCheck, Tone.Blue, Modifier.weight(1f))
        if (data.habits.isNotEmpty()) OneIconButton(isDark, Lucide.Plus, "New habit", size = 20.dp, tint = mainTextColor(isDark), onClick = add)
    }
    Spacer(Modifier.height(6.dp))
    if (data.habits.isEmpty()) {
        Note(isDark, "Small things you want to do again and again. Each one gets a square for every day of the month.")
        Spacer(Modifier.height(12.dp))
        OneButton(isDark, "New habit", ButtonKind.Primary, icon = Lucide.Plus, onClick = add)
    } else {
        val due = data.due(today)
        val done = due.count { data.isDone(it, dayKey(today.timeInMillis)) }
        Note(isDark, monthName(today) + " · " + if (due.isEmpty()) "nothing due today" else if (done == due.size) "all done today" else "$done of ${due.size} done today")
        data.habits.forEachIndexed { i, habit ->
            key(habit.id) {
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                HabitRow(isDark, data, habit, today, i) { open = habit.id }
            }
        }
    }
    editing?.let { HabitDialog(isDark, it, isNew = data.habits.none { old -> old.id == it.id }) { editing = null } }
    if (editing == null) data.habits.find { it.id == open }?.let { habit ->
        HabitMonthDialog(isDark, data, habit, today, onEdit = { editing = habit }) { open = null }
    }
}

@Composable
private fun HabitRow(isDark: Boolean, data: HabitData, habit: Habit, today: Calendar, order: Int, onOpen: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClickLabel = "Show the month", onClick = onOpen).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
) {
    val month = data.month(habit, today, today)
    val row = data.streak(habit, today)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HabitTile(isDark, habit)
        Column(Modifier.weight(1f)) {
            RowTitle(isDark, habit.name)
            Note(isDark, "${month.done} of ${month.of} ${if (month.of == 1) "day" else "days"}" + if (row > 1) " · $row in a row" else "")
        }
        HabitTick(isDark, habit, data.mark(habit, dayKey(today.timeInMillis)), dayKey(today.timeInMillis))
    }
    MonthSquares(isDark, data, habit, today, order)
}

@Composable
private fun HabitTile(isDark: Boolean, habit: Habit) = Box(Modifier.size(38.dp).clip(ButtonShape).background(toneFill(isDark, habit.tone)), Alignment.Center) {
    Icon(habit.icon.image, contentDescription = null, tint = toneOn(isDark, habit.tone), modifier = Modifier.size(20.dp))
}

/** Today's tick. What is counted fills a ring step by step. */
@Composable
private fun HabitTick(isDark: Boolean, habit: Habit, mark: HabitMark, day: String) {
    val touch = LocalHapticFeedback.current
    val part by animateFloatAsState((mark.count.toFloat() / mark.goal).coerceIn(0f, 1f), tween(260, easing = DaybookEase), label = "part")
    val color = squareColor(isDark, habit.tone)
    val track = strongLineColor(isDark)
    val state = if (mark.done) "done" else if (mark.count > 0) habit.progressText(mark) else "not done"
    TapSurface(
        onClick = {
            if (habit.kind == HabitKind.Focus) Toasts.show("${hoursText(mark.count)} of ${hoursText(mark.goal)} today. It fills itself while your blocks run.")
            else {
                touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                Habits.tap(habit.id, day)
            }
        },
        modifier = Modifier.size(44.dp).semantics { contentDescription = "${habit.name} today: $state" }, shape = CircleShape
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(34.dp)) {
                val wide = 2.5.dp.toPx()
                if (mark.done) drawCircle(color)
                else {
                    val area = Size(size.width - wide, size.height - wide)
                    drawArc(track, 0f, 360f, false, Offset(wide / 2, wide / 2), area, style = Stroke(1.5.dp.toPx()))
                    if (part > 0f) drawArc(color, -90f, 360f * part, false, Offset(wide / 2, wide / 2), area, style = Stroke(wide, cap = StrokeCap.Round))
                }
            }
            if (mark.done) Icon(Lucide.Check, contentDescription = null, tint = toneOn(isDark, habit.tone), modifier = Modifier.size(18.dp))
            else if (habit.kind == HabitKind.Focus) Icon(Lucide.Sun, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(15.dp))
            else if (mark.count > 0) Text("${mark.count}", color = mainTextColor(isDark), fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1)
        }
    }
}

/** Two rows of sixteen: strong is done, half is begun, gray is missed and pale is a day off or still to come. Today has a line around it. */
@Composable
private fun MonthSquares(isDark: Boolean, data: HabitData, habit: Habit, today: Calendar, order: Int) {
    val grow = rememberGrow(order)
    val color = squareColor(isDark, habit.tone)
    val missed = raisedColor(isDark)
    val pale = fieldColor(isDark)
    val line = mainTextColor(isDark)
    val now = dayKey(today.timeInMillis)
    val first = data.start(habit)
    val month = data.month(habit, today, today)
    Canvas(Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "${monthName(today)}: ${month.done} of ${month.of} days done" }) {
        val gap = 4.dp.toPx()
        val wide = (size.width - 15 * gap) / 16
        val high = (size.height - gap) / 2
        val round = CornerRadius(3.5.dp.toPx())
        daysOf(today).forEachIndexed { i, day ->
            val key = dayKey(day.timeInMillis)
            val at = Offset(i % 16 * (wide + gap), i / 16 * (high + gap))
            val mark = data.mark(habit, key)
            val due = key in first..now && day.get(Calendar.DAY_OF_WEEK) in habit.days
            drawRoundRect(if (due) missed else pale, at, Size(wide, high), round)
            if (mark.count > 0) drawRoundRect(color, at, Size(wide, high), round, alpha = (if (mark.done) 1f else 0.2f + 0.35f * mark.count / mark.goal) * grow.value)
            if (key == now) drawRoundRect(line, at, Size(wide, high), round, style = Stroke(1.5.dp.toPx()))
        }
    }
}

/** One habit's months, with a day to look at or to fill in. */
@Composable
private fun HabitMonthDialog(isDark: Boolean, data: HabitData, habit: Habit, today: Calendar, onEdit: () -> Unit, onClose: () -> Unit) {
    val now = dayKey(today.timeInMillis)
    var back by remember { mutableIntStateOf(0) }
    var chosen by remember(now) { mutableStateOf(now) }
    val month = remember(back, now) { (today.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -back) } }
    val sum = data.month(habit, month, today)
    val color = squareColor(isDark, habit.tone)
    OneDialog(isDark, habit.name, onClose, footer = { OneButton(isDark, "Edit habit", ButtonKind.Secondary, Modifier.weight(1f), Lucide.Pencil, onClick = onEdit) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Fact(isDark, "${data.streak(habit, today)}", "in a row", Modifier.weight(1f))
            Fact(isDark, "${data.best(habit, today)}", "best", Modifier.weight(1f))
            Fact(isDark, if (sum.of == 0) "–" else "${sum.done * 100 / sum.of}%", monthName(month), Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(monthName(month, year = true), color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = PanelWeight, fontFamily = UiFont, modifier = Modifier.weight(1f))
            OneIconButton(isDark, Lucide.ChevronLeft, "Month before", size = 20.dp, tint = mainTextColor(isDark)) { back++ }
            if (back > 0) OneIconButton(isDark, Lucide.ChevronRight, "Next month", size = 20.dp, tint = mainTextColor(isDark)) { back-- }
            else Spacer(Modifier.size(36.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val names = java.text.DateFormatSymbols.getInstance().shortWeekdays
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                weekDays().forEach { Text(names[it].take(1), color = faintColor(isDark), fontSize = 12.sp, fontFamily = UiFont, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
            }
            val lead = weekDays().indexOf(month.get(Calendar.DAY_OF_WEEK))
            (List<Calendar?>(lead) { null } + daysOf(month)).chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(7) { d ->
                        val day = week.getOrNull(d)
                        if (day == null) Spacer(Modifier.weight(1f)) else DaySquare(isDark, data, habit, day, now, chosen, color, Modifier.weight(1f)) { chosen = it }
                    }
                }
            }
        }
        DayLine(isDark, data, habit, chosen, now)
    }
}

@Composable
private fun DaySquare(isDark: Boolean, data: HabitData, habit: Habit, day: Calendar, now: String, chosen: String, color: Color, modifier: Modifier, onChoose: (String) -> Unit) {
    val key = dayKey(day.timeInMillis)
    val mark = data.mark(habit, key)
    val due = key in data.start(habit)..now && day.get(Calendar.DAY_OF_WEEK) in habit.days
    val state = if (mark.done) "done" else if (mark.count > 0) habit.amountText(mark.count) else "not done"
    Box(
        modifier.height(38.dp).clip(ButtonShape).background(if (due) raisedColor(isDark) else fieldColor(isDark))
            .background(color.copy(alpha = if (mark.done) 1f else if (mark.count > 0) 0.2f + 0.35f * mark.count / mark.goal else 0f))
            .then(if (key == chosen) Modifier.border(2.dp, mainTextColor(isDark), ButtonShape) else Modifier)
            .clickable(enabled = key <= now) { onChoose(key) }
            .semantics { contentDescription = "${dateText(key)}, $state"; selected = key == chosen },
        contentAlignment = Alignment.Center
    ) {
        Text(
            "${day.get(Calendar.DAY_OF_MONTH)}", color = if (mark.done) toneOn(isDark, habit.tone) else if (key > now) faintColor(isDark).copy(alpha = 0.6f) else mainTextColor(isDark),
            fontSize = 13.sp, fontWeight = if (key == now) LabelWeight else null, fontFamily = UiFont, maxLines = 1
        )
    }
}

private fun dateText(key: String) = dayOf(key)?.let { SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(it.time) }.orEmpty()

/** The chosen day, and its button. */
@Composable
private fun DayLine(isDark: Boolean, data: HabitData, habit: Habit, day: String, now: String) = Row(
    Modifier.fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).heightIn(min = 60.dp).padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
    val mark = data.mark(habit, day)
    Column(Modifier.weight(1f)) {
        RowTitle(isDark, if (day == now) "Today" else dateText(day))
        Note(isDark, if (habit.kind == HabitKind.Tick) if (mark.done) "Done" else "Not done" else habit.progressText(mark))
    }
    when (habit.kind) {
        HabitKind.Tick -> OneButton(isDark, if (mark.done) "Undo" else "Mark done", if (mark.done) ButtonKind.Ghost else ButtonKind.Primary, small = true) {
            Habits.set(habit.id, day, if (mark.done) 0 else mark.goal)
        }
        HabitKind.Count -> {
            val ground = Modifier.background(surfaceColor(isDark), ButtonShape)
            OneIconButton(isDark, Lucide.Minus, "Less", ground, 18.dp, mainTextColor(isDark)) { Habits.set(habit.id, day, mark.count - habit.unit.step) }
            OneIconButton(isDark, Lucide.Plus, "More", ground, 18.dp, mainTextColor(isDark)) { Habits.set(habit.id, day, mark.count + habit.unit.step) }
        }
        HabitKind.Focus -> Unit
    }
}

@Composable
private fun Fact(isDark: Boolean, value: String, label: String, modifier: Modifier) = Column(
    modifier.clip(TileShape).background(fieldColor(isDark)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally
) {
    Text(value, color = mainTextColor(isDark), fontSize = 22.sp, fontWeight = HeadingWeight, fontFamily = UiFont, maxLines = 1)
    Text(label, color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont, maxLines = 1)
}

private val TONES = listOf(Tone.Blue, Tone.Green, Tone.Orange, Tone.Purple, Tone.Pink, Tone.Teal, Tone.Amber)

private fun newHabit(others: Int) = Habit(Plans.newId(), "", HabitIcon.Heart, TONES[others % TONES.size])

/** Ideas for a new habit, each filled in with one tap. */
private val IDEAS = listOf(
    Habit("", "Drink water", HabitIcon.Water, Tone.Blue, HabitKind.Count, 6, HabitUnit.Glasses), Habit("", "Walk", HabitIcon.Walk, Tone.Green, HabitKind.Count, 20, HabitUnit.Minutes),
    Habit("", "Read", HabitIcon.Read, Tone.Orange, HabitKind.Count, 10, HabitUnit.Pages), Habit("", "Sleep early", HabitIcon.Sleep, Tone.Purple),
    Habit("", "Focus", HabitIcon.Focus, Tone.Amber, HabitKind.Focus, 60)
)

/** A new habit, or a changed one. */
@Composable
internal fun HabitDialog(isDark: Boolean, habit: Habit, isNew: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf(habit) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun allowed() = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    var canRemind by remember { mutableStateOf(allowed()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canRemind = allowed() }
    val title = if (isNew) "New habit" else "Edit habit"
    EditDialog(
        isDark, title, draft, onClose,
        onSave = {
            when {
                draft.name.isBlank() -> "Give the habit a name."
                draft.days.isEmpty() -> "Pick at least one day."
                else -> {
                    Habits.save(draft.copy(name = draft.name.trim()))
                    onClose()
                    null
                }
            }
        },
        onDelete = if (isNew) null else ({ deleting = true }),
        header = {
            // The sun is up once it has a name.
            DialogSky(
                isDark, Hour.Morning, if (draft.name.isBlank()) 0.4f else 1f, title, draft.amountText(),
                draft.name.trim().ifEmpty { "No name yet" } + " · " + if (draft.days.isEmpty()) "No day yet" else describeDays(draft.days), onClose
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OneField(isDark, draft.name, "Name of the habit", "Name") { draft = draft.copy(name = it.take(40)) }
            if (isNew) Choices {
                IDEAS.forEach { idea ->
                    FilterButton(isDark, idea.name, draft.name.trim() == idea.name, idea.icon.image) {
                        draft = draft.copy(name = idea.name, icon = idea.icon, tone = idea.tone, kind = idea.kind, amount = idea.amount, unit = idea.unit)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Choices {
                HabitIcon.entries.forEach { icon ->
                    val on = icon == draft.icon
                    TapSurface(
                        { draft = draft.copy(icon = icon) }, Modifier.size(42.dp).semantics { contentDescription = "${icon.label} icon"; selected = on }, shape = ButtonShape,
                        color = if (on) toneFill(isDark, draft.tone) else fieldColor(isDark)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon.image, contentDescription = null, tint = if (on) toneOn(isDark, draft.tone) else mutedColor(isDark), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TONES.forEach { tone ->
                    val on = tone == draft.tone
                    TapSurface(
                        { draft = draft.copy(tone = tone) }, Modifier.weight(1f).height(34.dp).semantics { contentDescription = "${tone.name} color"; selected = on }, shape = ButtonShape,
                        color = toneFill(isDark, tone)
                    ) {
                        Box(contentAlignment = Alignment.Center) { if (on) Icon(Lucide.Check, contentDescription = null, tint = toneOn(isDark, tone), modifier = Modifier.size(17.dp)) }
                    }
                }
            }
        }
        Segmented(isDark, HabitKind.entries.map { Segment(it, it.label) }, draft.kind, fill = true) { kind ->
            if (kind != draft.kind) draft = draft.copy(kind = kind, amount = when (kind) { HabitKind.Tick -> 1; HabitKind.Count -> 5; HabitKind.Focus -> 60 })
        }
        when (draft.kind) {
            HabitKind.Tick -> Unit
            HabitKind.Count -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(isDark, "${draft.unit.label} a day", draft.amount.toLong(), 240, Modifier.fillMaxWidth(), min = 1) { draft = draft.copy(amount = it.toInt()) }
                Choices { HabitUnit.entries.forEach { unit -> FilterButton(isDark, unit.label, draft.unit == unit) { draft = draft.copy(unit = unit) } } }
            }
            HabitKind.Focus -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Choices {
                    listOf(30 to "30 min", 60 to "1 hour", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours").forEach { (amount, label) ->
                        FilterButton(isDark, label, draft.amount == amount) { draft = draft.copy(amount = amount) }
                    }
                }
                IconNote(isDark, Lucide.Sun, "It fills itself with the time your blocks run.")
            }
        }
        DayChoice(isDark, draft.days) { draft = draft.copy(days = it) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    RowTitle(isDark, "Remind me")
                    Note(isDark, "Only while it isn't done")
                }
                OneSwitch(isDark, draft.remind != null, "Remind me") { on ->
                    draft = draft.copy(remind = if (on) 20 * 60 else null)
                    if (on && !canRemind && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            draft.remind?.let { TimeTile(isDark, "Reminder", it, Modifier.fillMaxWidth()) { picking = true } }
            if (draft.remind != null && !canRemind) IconNote(isDark, Lucide.Warning, "Notifications are off for Fokus, so no reminder can come. Turn them on in Settings.", warningColor(isDark))
        }
    }
    if (picking) ClockPicker(
        withTime(FocusClock.now(), (draft.remind ?: 0) / 60, (draft.remind ?: 0) % 60), onPick = { hour, minute -> draft = draft.copy(remind = hour * 60 + minute) }, onDismiss = { picking = false }
    )
    if (deleting) OneDialog(isDark, "Delete ${habit.name}?", { deleting = false }, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost) { deleting = false }
        OneButton(isDark, "Delete", ButtonKind.Danger) { Habits.remove(habit.id); onClose() }
    }) { Note(isDark, "All the days you marked go too. This can't be undone.") }
}
