package com.strictfocus

import androidx.compose.ui.unit.em
import androidx.compose.animation.animateContentSize
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols
import java.util.Calendar

/** Weekly blocks, daily limits and app groups. */
@Composable
fun PlansTab(isDark: Boolean, apps: List<InstalledApp>, hasUsageAccess: Boolean) {
    val context = LocalContext.current
    val data by Plans.data.collectAsState()
    val labels = remember(apps) { apps.associate { it.packageName to it.label } }
    var plan by remember { mutableStateOf<WeeklyPlan?>(null) }
    var group by remember { mutableStateOf<AppGroup?>(null) }
    var limitApps by remember { mutableStateOf<Set<String>?>(null) }
    val locked = { until: Long ->
        Toast.makeText(context, "This is blocking now. You can change it after ${formatTime(until)}.", Toast.LENGTH_LONG).show()
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TimerCard(isDark, Modifier.slideIn(0)) {
            CardHead(isDark, "Weekly schedule", "Blocks apps at the same times every week") {
                plan = WeeklyPlan(Plans.newId(), "", emptySet(), setOf(2, 3, 4, 5, 6), 9 * 60, 13 * 60)
            }
            data.weekly.forEach { item ->
                val until = item.runningUntil(FocusClock.now())
                PlanRow(isDark, onClick = { if (until != null) locked(until) else plan = item }) {
                    Column(Modifier.weight(1f)) {
                        RowTitle(isDark, item.name)
                        Note(isDark, "${describeDays(item.days)} · ${clock(item.start)} to ${clock(item.end)}")
                        Note(
                            isDark, if (until != null) "Blocking now" else appCount(item.packages.size),
                            if (until != null) successColor(isDark) else mutedColor(isDark)
                        )
                    }
                    Switch(
                        checked = item.on,
                        onCheckedChange = {
                            val next = item.copy(on = it)
                            when {
                                until != null -> locked(until)
                                // It would block at once: show that first, and let Save decide.
                                next.runningUntil(FocusClock.now()) != null -> plan = next
                                else -> Plans.savePlan(next)
                            }
                        },
                        modifier = Modifier.semantics { contentDescription = item.name }
                    )
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(1)) {
            CardHead(isDark, "Daily limits", "Closes an app when its time is used up") { limitApps = emptySet() }
            if (data.limits.isNotEmpty() && !hasUsageAccess) {
                PlanRow(isDark, onClick = { openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
                    Note(isDark, "Turn on Usage access, or the limits can't count. Tap to open it.", warningColor(isDark))
                }
            }
            val used by produceState(emptyMap<String, Long>(), data.limits, hasUsageAccess) {
                while (data.limits.isNotEmpty() && hasUsageAccess) {
                    value = withContext(Dispatchers.IO) { runCatching { UsageMeter.today(context) }.getOrDefault(emptyMap()) }
                    delay(5_000)
                }
            }
            data.limits.toList().sortedBy { (labels[it.first] ?: appName(context, it.first)).lowercase() }.forEach { (pkg, minutes) ->
                val spent = ((used[pkg] ?: 0L) / 60_000L).toInt()
                val full = spent >= minutes
                val grow = key(pkg) { rememberGrow() }
                PlanRow(isDark, onClick = { limitApps = setOf(pkg) }) {
                    IconTile(isDark, labels[pkg] ?: appName(context, pkg), pkg)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { RowTitle(isDark, labels[pkg] ?: appName(context, pkg)) }
                            Note(
                                isDark, if (full) "Used up" else "$spent of $minutes min",
                                if (full) dangerColor(isDark) else mutedColor(isDark)
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
                            Box(
                                Modifier.fillMaxWidth((spent.toFloat() / minutes).coerceIn(0f, 1f) * grow.value).fillMaxHeight()
                                    .clip(CircleShape).background(if (full) dangerColor(isDark) else accentColor(isDark))
                            )
                        }
                    }
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(2)) {
            CardHead(isDark, "App groups", "Pick several apps with one tap") { group = AppGroup(Plans.newId(), "", emptySet()) }
            data.groups.forEach { item ->
                PlanRow(isDark, onClick = { group = item }) {
                    Box(Modifier.weight(1f)) { RowTitle(isDark, item.name) }
                    Note(isDark, appCount(item.packages.size))
                }
            }
        }
    }

    plan?.let { PlanDialog(isDark, it, apps, isNew = data.weekly.none { old -> old.id == it.id }) { plan = null } }
    group?.let { GroupDialog(isDark, it, apps, isNew = data.groups.none { old -> old.id == it.id }) { group = null } }
    limitApps?.let { LimitDialog(isDark, it, apps, data.limits) { limitApps = null } }
}

/** The name of an app that isn't in the list: not loaded yet, or removed from the phone. */
internal fun appName(context: android.content.Context, packageName: String): String = runCatching {
    context.packageManager.run { getApplicationLabel(getApplicationInfo(packageName, 0)).toString() }
}.getOrDefault("Removed app")

internal fun appCount(count: Int) = if (count == 1) "1 app" else "$count apps"

internal fun clock(minutes: Int): String = formatTime(midnight(FocusClock.now()).let { day ->
    Calendar.getInstance().apply {
        timeInMillis = day
        set(Calendar.HOUR_OF_DAY, minutes / 60)
        set(Calendar.MINUTE, minutes % 60)
    }.timeInMillis
})

/** The days of the week in the phone's order. */
private fun weekDays(): List<Int> = (0..6).map { (Calendar.getInstance().firstDayOfWeek - 1 + it) % 7 + 1 }

internal fun describeDays(days: Set<Int>): String = when (days) {
    (1..7).toSet() -> "Every day"
    setOf(2, 3, 4, 5, 6) -> "Monday to Friday"
    else -> weekDays().filter { it in days }.joinToString(", ") { DateFormatSymbols.getInstance().shortWeekdays[it] }
}

@Composable
private fun CardHead(isDark: Boolean, title: String, text: String, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            CardTitle(isDark, title)
            Note(isDark, text)
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            onClick = onAdd, shape = RoundedCornerShape(10.dp), color = accentSoftColor(isDark),
            modifier = Modifier.semantics { contentDescription = "Add to $title" }
        ) {
            Icon(Icons.Filled.Add, null, tint = accentTextColor(isDark), modifier = Modifier.padding(10.dp).size(20.dp))
        }
    }
}

@Composable
private fun PlanRow(isDark: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Spacer(Modifier.height(10.dp))
    Surface(
        onClick = onClick, shape = RoundedCornerShape(10.dp), color = fieldColor(isDark),
        border = BorderStroke(1.dp, lineColor(isDark)), modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, content = content
        )
    }
}

@Composable
internal fun RowTitle(isDark: Boolean, text: String) = Text(
    text, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont,
    maxLines = 1, overflow = TextOverflow.Ellipsis
)

@Composable
internal fun Note(isDark: Boolean, text: String, color: androidx.compose.ui.graphics.Color = mutedColor(isDark)) =
    Text(text, color = color, fontSize = 13.sp, fontFamily = UiFont)

/** A popup with its buttons at the bottom. [onSave] returns what is wrong, or null when it was saved. */
@Composable
internal fun EditDialog(
    isDark: Boolean, title: String, draft: Any, onDismiss: () -> Unit, onSave: () -> String?, onDelete: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    var error by remember(draft) { mutableStateOf<String?>(null) } // gone once something was changed
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 480.dp).imePadding(),
            shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    title, color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
                    fontWeight = HeadingWeight, fontFamily = DisplayFont
                )
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier.weight(1f, fill = false).animateContentSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp), content = content
                )
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Note(isDark, it, dangerColor(isDark))
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onDelete != null) TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Delete", color = dangerColor(isDark), fontFamily = UiFont)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text("Cancel", color = mainTextColor(isDark), fontFamily = UiFont)
                    }
                    Button(onClick = { error = onSave() }, shape = RoundedCornerShape(10.dp)) {
                        Text("Save", fontWeight = LabelWeight, fontFamily = UiFont)
                    }
                }
            }
        }
    }
}

@Composable
internal fun NameField(isDark: Boolean, name: String, hint: String, onChange: (String) -> Unit) = Column {
    Text("Name", color = mainTextColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = name, onValueChange = { onChange(it.take(40)) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Name" },
        placeholder = { Text(hint, color = mutedColor(isDark), fontSize = 15.sp, fontFamily = UiFont) },
        textStyle = LocalTextStyle.current.copy(fontSize = 15.sp),
        shape = RoundedCornerShape(10.dp)
    )
}

/** Shows how many apps are chosen, and opens the list. */
@Composable
internal fun AppsButton(
    isDark: Boolean, apps: List<InstalledApp>, chosen: Set<String>, empty: String = "Choose apps",
    blocked: Map<String, Long> = emptyMap(), onChange: (Set<String>) -> Unit
) {
    var choosing by remember { mutableStateOf(false) }
    Surface(
        onClick = { choosing = true }, shape = RoundedCornerShape(10.dp), color = surfaceColor(isDark),
        border = BorderStroke(1.dp, strongLineColor(isDark)), modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                RowTitle(isDark, if (chosen.isEmpty()) empty else appCount(chosen.size))
                if (chosen.isNotEmpty()) {
                    val names = apps.filter { it.packageName in chosen }.joinToString(", ") { it.label }
                    Text(
                        names, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                if (chosen.isEmpty()) "Choose" else "Change", color = accentTextColor(isDark),
                fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
            )
        }
    }
    if (choosing) AppPicker(isDark, apps, chosen, blocked, onDismiss = { choosing = false }) {
        choosing = false
        onChange(it)
    }
}

@Composable
private fun AppPicker(
    isDark: Boolean, apps: List<InstalledApp>, chosen: Set<String>, blocked: Map<String, Long>,
    onDismiss: () -> Unit, onDone: (Set<String>) -> Unit
) {
    val groups = Plans.data.collectAsState().value.groups
    var picked by remember { mutableStateOf(chosen - blocked.keys) }
    var search by remember { mutableStateOf("") }
    // What was already chosen comes first and stays there while choosing; blocked apps go last.
    val sorted = remember(apps) { apps.sortedBy { if (it.packageName in blocked) 2 else if (it.packageName in chosen) 0 else 1 } }
    val shown = remember(sorted, search) { sorted.filter { it.label.contains(search.trim(), ignoreCase = true) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 480.dp).fillMaxHeight(0.86f).imePadding(),
            shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
        ) {
            Column(Modifier.padding(vertical = 18.dp)) {
                Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Choose apps", color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
                        fontWeight = HeadingWeight, fontFamily = DisplayFont
                    )
                    OutlinedTextField(
                        value = search, onValueChange = { search = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search apps", color = mutedColor(isDark), fontFamily = UiFont) },
                        shape = RoundedCornerShape(10.dp)
                    )
                    if (groups.isNotEmpty()) GroupChips(isDark, groups, apps.map { it.packageName }.toSet() - blocked.keys, picked) { picked = it }
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.packageName }) { app ->
                        val until = blocked[app.packageName]
                        if (until != null) {
                            // Already blocked: shown, but it can't be chosen.
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconTile(isDark, app.label, app.packageName)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        app.label, color = mutedColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                        fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Note(isDark, "Blocked until ${formatTime(until)}", successColor(isDark))
                                }
                                Icon(
                                    Icons.Filled.Lock, contentDescription = null, tint = faintColor(isDark),
                                    modifier = Modifier.padding(12.dp).size(20.dp)
                                )
                            }
                            return@items
                        }
                        val on = app.packageName in picked
                        Row(
                            Modifier.fillMaxWidth().semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off }
                                .clickable { picked = if (on) picked - app.packageName else picked + app.packageName }
                                .padding(horizontal = 18.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconTile(isDark, app.label, app.packageName)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f)) { RowTitle(isDark, app.label) }
                            Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
                HorizontalDivider(color = lineColor(isDark))
                Row(
                    Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) { Note(isDark, "${picked.size} chosen") }
                    TextButton(onClick = onDismiss) { Text("Cancel", color = mainTextColor(isDark), fontFamily = UiFont) }
                    Button(onClick = { onDone(picked) }, shape = RoundedCornerShape(10.dp)) {
                        Text("Done", fontWeight = LabelWeight, fontFamily = UiFont)
                    }
                }
            }
        }
    }
}

/** A tap adds the whole group to the choice, or takes it out again. */
@Composable
internal fun GroupChips(
    isDark: Boolean, groups: List<AppGroup>, available: Set<String>, chosen: Set<String>, onChange: (Set<String>) -> Unit
) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
    groups.forEach { group ->
        val members = group.packages intersect available
        val all = members.isNotEmpty() && chosen.containsAll(members)
        FilterButton(isDark, "${group.name}  ${members.size}", all) { onChange(if (all) chosen - members else chosen + members) }
    }
}

@Composable
private fun PlanDialog(isDark: Boolean, plan: WeeklyPlan, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf(plan) }
    var picking by remember { mutableIntStateOf(0) } // 1 = start, 2 = end
    val tooLate = {
        Toast.makeText(context, "This schedule just started, so it can't be changed now.", Toast.LENGTH_LONG).show()
        onClose()
    }
    EditDialog(
        isDark, if (isNew) "New schedule" else "Edit schedule", draft, onClose,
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
        onDelete = if (isNew) null else ({ if (Plans.removePlan(plan.id)) onClose() else tooLate() })
    ) {
        NameField(isDark, draft.name, "Work, sleep…") { draft = draft.copy(name = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val names = DateFormatSymbols.getInstance()
            weekDays().forEach { day ->
                val on = day in draft.days
                Surface(
                    onClick = { draft = draft.copy(days = if (on) draft.days - day else draft.days + day) },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = names.weekdays[day]
                        toggleableState = if (on) ToggleableState.On else ToggleableState.Off
                    },
                    shape = RoundedCornerShape(10.dp), color = if (on) accentColor(isDark) else surfaceColor(isDark),
                    border = BorderStroke(1.dp, if (on) accentColor(isDark) else strongLineColor(isDark))
                ) {
                    Box(Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                        Text(
                            names.shortWeekdays[day].take(2), color = if (on) onAccentColor(isDark) else mainTextColor(isDark),
                            fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TimeButton(isDark, "From", draft.start, Modifier.weight(1f)) { picking = 1 }
            TimeButton(isDark, "To", draft.end, Modifier.weight(1f)) { picking = 2 }
        }
        AppsButton(isDark, apps, draft.packages) { draft = draft.copy(packages = it) }
        val now = FocusClock.now()
        val until = draft.runningUntil(now)
        Note(
            isDark, when {
                until != null -> "This starts right away and can't be stopped until ${formatTime(until)}."
                draft.end <= draft.start -> "Ends on the next day. Once it starts, it can't be stopped early."
                else -> "Once it starts, it can't be stopped early."
            }, if (until != null) warningColor(isDark) else mutedColor(isDark)
        )
    }
    if (picking != 0) ClockPicker(
        FocusClock.now().let { withTime(it, (if (picking == 1) draft.start else draft.end) / 60, (if (picking == 1) draft.start else draft.end) % 60) },
        onPick = { hour, minute ->
            draft = if (picking == 1) draft.copy(start = hour * 60 + minute) else draft.copy(end = hour * 60 + minute)
        },
        onDismiss = { picking = 0 }
    )
}

@Composable
internal fun TimeButton(isDark: Boolean, label: String, minutes: Int, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick = onClick, modifier = modifier, shape = RoundedCornerShape(10.dp), color = surfaceColor(isDark),
    border = BorderStroke(1.dp, strongLineColor(isDark))
) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Schedule, null, tint = accentColor(isDark), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Note(isDark, label)
            RowTitle(isDark, clock(minutes))
        }
    }
}

@Composable
private fun GroupDialog(isDark: Boolean, group: AppGroup, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(group) }
    EditDialog(
        isDark, if (isNew) "New group" else "Edit group", draft, onClose,
        onSave = {
            when {
                draft.name.isBlank() -> "Give the group a name."
                draft.packages.isEmpty() -> "Choose at least one app."
                else -> {
                    Plans.saveGroup(draft.copy(name = draft.name.trim()))
                    onClose()
                    null
                }
            }
        },
        onDelete = if (isNew) null else ({ Plans.removeGroup(group.id); onClose() })
    ) {
        NameField(isDark, draft.name, "Social, games…") { draft = draft.copy(name = it) }
        AppsButton(isDark, apps, draft.packages) { draft = draft.copy(packages = it) }
        if (!isNew) Note(isDark, "Schedules keep the apps they were saved with.")
    }
}

@Composable
private fun LimitDialog(
    isDark: Boolean, packages: Set<String>, apps: List<InstalledApp>, limits: Map<String, Int>, onClose: () -> Unit
) {
    val edited = packages.singleOrNull()
    var chosen by remember { mutableStateOf(packages) }
    var minutes by rememberSaveable { mutableIntStateOf(limits[edited] ?: 30) }
    EditDialog(
        isDark, if (edited != null) "Daily limit" else "New daily limit", chosen to minutes, onClose,
        onSave = {
            when {
                chosen.isEmpty() -> "Choose at least one app."
                minutes < 1 -> "Set at least 1 minute."
                else -> {
                    Plans.setLimits(chosen, minutes)
                    onClose()
                    null
                }
            }
        },
        onDelete = edited?.let { { Plans.removeLimit(it); onClose() } }
    ) {
        if (edited != null) RowTitle(isDark, apps.find { it.packageName == edited }?.label ?: appName(LocalContext.current, edited))
        else AppsButton(isDark, apps, chosen) { chosen = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours a day", minutes / 60L, 23, Modifier.weight(1f)) { minutes = it.toInt() * 60 + minutes % 60 }
            NumberField(isDark, "Minutes a day", minutes % 60L, 59, Modifier.weight(1f)) { minutes = minutes / 60 * 60 + it.toInt() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours").forEach { (amount, label) ->
                FilterButton(isDark, label, minutes == amount) { minutes = amount }
            }
        }
        Note(
            isDark, (if (edited == null && chosen.size > 1) "Each app gets this much time. " else "") +
                    "When it's used up, the app is blocked until midnight. Today's use so far counts too."
        )
    }
}

/** How the last seven days went, next to the seven before. */
@Composable
fun WeekReportCard(isDark: Boolean, report: WeekReport, labels: Map<String, String>) = TimerCard(isDark) {
    CardTitle(isDark, "This week")
    Note(isDark, "The last 7 days, compared with the 7 before")
    Spacer(Modifier.height(12.dp))
    val tries = report.tries.sum()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Figure(
            isDark, "${report.minutes / 60}h ${report.minutes % 60}m", "planned focus",
            change(report.minutes, report.minutesBefore, "min"), Modifier.weight(1f)
        )
        Figure(
            isDark, if (tries == 1) "1 time" else "$tries times", "blocked app opened",
            change(tries, report.triesBefore, ""), Modifier.weight(1f)
        )
    }
    if (tries > 0) {
        Spacer(Modifier.height(14.dp))
        val most = report.tries.max()
        Row(
            Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            report.tries.forEachIndexed { i, count ->
                val grow = rememberGrow(i)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (count > 0) Note(isDark, "$count")
                    Box(
                        Modifier.fillMaxWidth(0.7f).height((40f * count / most * grow.value).coerceAtLeast(3f).dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (count > 0) accentColor(isDark) else raisedColor(isDark))
                    )
                    Note(isDark, java.text.SimpleDateFormat("EE", java.util.Locale.getDefault()).format(report.days[i]).take(1))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        report.apps.take(3).forEach { (pkg, count) ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(isDark, labels[pkg] ?: appName(LocalContext.current, pkg), pkg)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) { RowTitle(isDark, labels[pkg] ?: appName(LocalContext.current, pkg)) }
                Note(isDark, if (count == 1) "1 time" else "$count times")
            }
        }
    }
}

private fun change(now: Int, before: Int, unit: String): String = when {
    before == 0 -> "First week"
    now == before -> "Same as before"
    else -> "${kotlin.math.abs(now - before)} $unit".trim() + if (now > before) " more" else " less"
}

@Composable
private fun Figure(isDark: Boolean, value: String, label: String, change: String, modifier: Modifier) = Surface(
    modifier = modifier, shape = RoundedCornerShape(10.dp), color = fieldColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
) {
    Column(Modifier.padding(12.dp)) {
        Text(value, color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont)
        Note(isDark, label)
        Note(isDark, change, accentTextColor(isDark))
    }
}

/** The apps that are blocked right now, with when each block ends. */
@Composable
internal fun rememberBlockedNow(): Map<String, Long> {
    val rules by StrictLockManager.rules.collectAsState()
    var now by remember { mutableLongStateOf(FocusClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = FocusClock.now()
        }
    }
    return remember(rules, now) {
        rules.orEmpty().filter { it.isActiveAt(now) }.groupBy { it.packageName }.mapValues { (_, all) -> all.maxOf { it.endMillis } }
    }
}
