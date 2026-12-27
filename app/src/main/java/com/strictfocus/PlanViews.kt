package com.strictfocus

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.em
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
    var pausing by remember { mutableStateOf(false) }
    var limitApps by remember { mutableStateOf<Set<String>?>(null) }
    var limitOpens by remember { mutableStateOf(false) }
    var addingSite by remember { mutableStateOf(false) }
    val sites by Extras.sites.collectAsState()
    val real = remember(apps) { apps.filter { !Extras.isExtra(it.packageName) } }
    val now = rememberNow()
    val locked = { until: Long ->
        Toasts.show("This is blocking now. You can change it after ${formatTime(until)}.")
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TimerCard(isDark, Modifier.slideIn(0)) {
            CardHead(isDark, "Weekly schedule", "Blocks apps at the same times every week", Lucide.CalendarClock) {
                plan = WeeklyPlan(Plans.newId(), "", emptySet(), setOf(2, 3, 4, 5, 6), 9 * 60, 13 * 60)
            }
            data.weekly.forEachIndexed { i, item ->
                val until = item.runningUntil(now)
                PlanRow(isDark, first = i == 0, onClick = { item.runningUntil(FocusClock.now())?.let(locked) ?: run { plan = item } }) {
                    // The time, what it is, and its switch.
                    val quiet = !item.on && until == null
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                item.name, color = if (quiet) faintColor(isDark) else mainTextColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight,
                                fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).alignByBaseline()
                            )
                            Text(
                                "${clock(item.start)} to ${clock(item.end)}", color = if (quiet) faintColor(isDark) else mainTextColor(isDark), fontSize = 13.sp,
                                fontFamily = UiFont, maxLines = 1, modifier = Modifier.alignByBaseline()
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        DayDots(isDark, item.days, toneOf(i + 1), quiet)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${describeDays(item.days)} · " + if (until != null) "blocking now" else if (item.on) appCount(item.packages) else "off",
                            color = if (until != null) successColor(isDark) else mutedColor(isDark), fontSize = 12.sp, lineHeight = 1.35.em,
                            fontFamily = UiFont
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OneSwitch(
                        isDark, item.on, item.name,
                        onChange = {
                            val next = item.copy(on = it)
                            val running = item.runningUntil(FocusClock.now())
                            when {
                                running != null -> locked(running)
                                // It would block at once: show that first, and let Save decide.
                                next.runningUntil(FocusClock.now()) != null -> plan = next
                                // It started while this page was open.
                                !Plans.savePlan(next) -> item.runningUntil(FocusClock.now())?.let(locked)
                                else -> Unit
                            }
                        }
                    )
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(1)) {
            CardHead(isDark, "Daily limits", "Closes an app when its time or its opens are used up", Lucide.Hourglass) {
                limitOpens = false
                limitApps = emptySet()
            }
            val limited = data.limits.isNotEmpty() || data.opens.isNotEmpty()
            if (limited && !hasUsageAccess) {
                PlanRow(isDark, first = true, onClick = { openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) {
                    Note(isDark, "Turn on Usage access, or the limits can't count. Tap to open it.", warningColor(isDark))
                }
            }
            val used by produceState(emptyMap<String, Long>(), limited, hasUsageAccess) {
                while (limited && hasUsageAccess) {
                    value = withContext(Dispatchers.IO) { runCatching { UsageMeter.today(context) }.getOrDefault(emptyMap()) }
                    delay(5_000)
                }
            }
            // Read again whenever the times above were.
            val opened = remember(used, data.opens) { UsageMeter.opensSoFar() }
            val rows = data.limits.map { Triple(it.key, it.value, false) } + data.opens.map { Triple(it.key, it.value, true) }
            rows.sortedBy { (labels[it.first] ?: appName(context, it.first)).lowercase() }.forEachIndexed { i, (pkg, minutes, byOpens) ->
                val spent = if (byOpens) opened[pkg] ?: 0 else ((used[pkg] ?: 0L) / 60_000L).toInt()
                val full = spent >= minutes
                val grow = key(pkg, byOpens) { rememberGrow() }
                PlanRow(isDark, first = i == 0 && hasUsageAccess, onClick = { limitOpens = byOpens; limitApps = setOf(pkg) }) {
                    IconTile(isDark, labels[pkg] ?: appName(context, pkg), pkg)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { RowTitle(isDark, labels[pkg] ?: appName(context, pkg)) }
                            Note(
                                isDark, if (full) "Used up" else if (byOpens) "$spent of $minutes opens" else "$spent of $minutes min",
                                if (full) dangerColor(isDark) else mutedColor(isDark)
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
                            Box(
                                Modifier.fillMaxWidth((spent.toFloat() / minutes).coerceIn(0f, 1f) * grow.value).fillMaxHeight()
                                    .clip(CircleShape).background(if (full) dangerColor(isDark) else sunColor(isDark))
                            )
                        }
                    }
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(2)) {
            CardHead(isDark, "Pause before opening", "A moment to breathe before a distracting app opens", Lucide.Wind) { pausing = true }
            if (data.pauses.isNotEmpty()) PlanRow(isDark, first = true, onClick = { pausing = true }) {
                Column(Modifier.weight(1f)) {
                    RowTitle(isDark, appCount(data.pauses.size))
                    Text(
                        data.pauses.map { labels[it] ?: appName(context, it) }.sortedBy { it.lowercase() }.joinToString(", "),
                        color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Note(isDark, "${data.pauseSeconds} seconds")
                Spacer(Modifier.width(8.dp))
                Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
            }
        }

        TimerCard(isDark, Modifier.slideIn(3)) {
            CardHead(isDark, "Websites", "Add one, then choose it in any list of apps to block it", Lucide.Globe) { addingSite = true }
            sites.forEachIndexed { i, site ->
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(isDark, site, Extras.nameOf(site))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) { RowTitle(isDark, site) }
                    OneIconButton(isDark, Lucide.X, "Remove $site", tint = faintColor(isDark)) {
                        Extras.setSites(sites - site)
                        Plans.forget(Extras.nameOf(site))
                    }
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(4)) {
            CardHead(isDark, "App groups", "Pick several apps with one tap", Lucide.Folder) { group = AppGroup(Plans.newId(), "", emptySet()) }
            data.groups.forEachIndexed { i, item ->
                PlanRow(isDark, first = i == 0, onClick = { group = item }) {
                    Box(Modifier.weight(1f)) { RowTitle(isDark, item.name) }
                    Note(isDark, appCount(item.packages))
                    Spacer(Modifier.width(8.dp))
                    Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
                }
            }
        }
    }

    plan?.let { PlanDialog(isDark, it, apps, isNew = data.weekly.none { old -> old.id == it.id }) { plan = null } }
    if (pausing) PauseDialog(isDark, data, real) { pausing = false }
    group?.let { GroupDialog(isDark, it, apps, isNew = data.groups.none { old -> old.id == it.id }) { group = null } }
    limitApps?.let { LimitDialog(isDark, it, real, data, limitOpens) { limitApps = null } }
    if (addingSite) SiteDialog(isDark, sites) { addingSite = false }
}

/** The name of an app that isn't in the list: not loaded yet, or removed from the phone. */
internal fun appName(context: android.content.Context, packageName: String): String = Extras.label(packageName) ?: runCatching {
    context.packageManager.run { getApplicationLabel(getApplicationInfo(packageName, 0)).toString() }
}.getOrDefault("Removed app")

internal fun appCount(count: Int) = if (count == 1) "1 app" else "$count apps"

/** "2 apps, 1 website" */
internal fun appCount(names: Collection<String>): String {
    val sites = names.count(Extras::isSite)
    val apps = names.size - sites
    return listOfNotNull(
        if (apps > 0 || sites == 0) appCount(apps) else null, if (sites == 0) null else if (sites == 1) "1 website" else "$sites websites"
    ).joinToString(", ")
}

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
private fun CardHead(isDark: Boolean, title: String, text: String, icon: ImageVector, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardTitle(isDark, title, icon, Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        OneIconButton(isDark, Lucide.Plus, "Add to $title", Modifier.background(fieldColor(isDark), CircleShape), 18.dp, mainTextColor(isDark), onAdd)
    }
    Spacer(Modifier.height(4.dp))
    Note(isDark, text)
    Spacer(Modifier.height(4.dp))
}

/** The week as dots; the days of the schedule have its color. */
@Composable
private fun DayDots(isDark: Boolean, days: Set<Int>, tone: Tone, quiet: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    weekDays().forEach { day ->
        Box(Modifier.size(16.dp).clip(CircleShape).background(if (day !in days) fieldColor(isDark) else if (quiet) raisedColor(isDark) else toneFill(isDark, tone)))
    }
}

/** A flat row of a panel, with a thin line between it and the one before. */
@Composable
private fun PlanRow(isDark: Boolean, first: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    if (!first) HorizontalDivider(color = lineColor(isDark))
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, content = content
    )
}

@Composable
internal fun RowTitle(isDark: Boolean, text: String) = Text(
    text, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont,
    maxLines = 1, overflow = TextOverflow.Ellipsis
)

@Composable
internal fun Note(isDark: Boolean, text: String, color: androidx.compose.ui.graphics.Color = mutedColor(isDark)) =
    Text(text, color = color, fontSize = 13.sp, fontFamily = UiFont)

/** A pop-up with its buttons at the bottom. [onSave] returns what is wrong, or null when it was saved. */
@Composable
internal fun EditDialog(
    isDark: Boolean, title: String, draft: Any, onDismiss: () -> Unit, onSave: () -> String?, onDelete: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    var error by remember(draft) { mutableStateOf<String?>(null) } // gone once something was changed
    OneDialog(isDark, title, onDismiss, error = error, body = content, footer = {
        if (onDelete != null) {
            OneButton(isDark, "Delete", ButtonKind.Danger, onClick = onDelete)
            Spacer(Modifier.weight(1f))
        }
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss)
        OneButton(isDark, "Save", ButtonKind.Primary) { error = onSave() }
    })
}

@Composable
internal fun FieldLabel(isDark: Boolean, text: String) =
    Text(text, color = mutedColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)

@Composable
internal fun NameField(isDark: Boolean, name: String, hint: String, onChange: (String) -> Unit) = Column {
    FieldLabel(isDark, "Name")
    Spacer(Modifier.height(6.dp))
    OneField(isDark, name, hint, "Name") { onChange(it.take(40)) }
}

/** Shows how many apps are chosen, and opens the list. */
@Composable
internal fun AppsButton(
    isDark: Boolean, apps: List<InstalledApp>, chosen: Set<String>, empty: String = "Choose apps",
    blocked: Map<String, Long> = emptyMap(), onChange: (Set<String>) -> Unit
) {
    var choosing by remember { mutableStateOf(false) }
    TapSurface({ choosing = true }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = fieldColor(isDark)) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                RowTitle(isDark, if (chosen.isEmpty()) empty else appCount(chosen))
                if (chosen.isNotEmpty()) {
                    val names = apps.filter { it.packageName in chosen }.joinToString(", ") { it.label }
                    Text(
                        names, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                if (chosen.isEmpty()) "Choose" else "Change", color = mutedColor(isDark),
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
internal fun AppPicker(
    isDark: Boolean, apps: List<InstalledApp>, chosen: Set<String>, blocked: Map<String, Long>,
    onDismiss: () -> Unit, onDone: (Set<String>) -> Unit
) {
    val groups = Plans.data.collectAsState().value.groups
    var picked by remember { mutableStateOf(chosen - blocked.keys) }
    var search by remember { mutableStateOf("") }
    // What was already chosen comes first and stays there while choosing; blocked apps go last.
    val sorted = remember(apps) { apps.sortedBy { if (it.packageName in blocked) 2 else if (it.packageName in chosen) 0 else 1 } }
    val shown = remember(sorted, search) { sorted.filter { it.label.contains(search.trim(), ignoreCase = true) } }
    OneDialog(isDark, "Choose apps", onDismiss, scrolls = false, footer = {
        Box(Modifier.weight(1f)) { Note(isDark, "${picked.size} chosen") }
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss)
        OneButton(isDark, "Done", ButtonKind.Primary) { onDone(picked) }
    }) {
                OneField(isDark, search, "Search apps", "Search apps", icon = Lucide.Search) { search = it }
                if (groups.isNotEmpty()) GroupChips(isDark, groups, apps.map { it.packageName }.toSet() - blocked.keys, picked) { picked = it }
                LazyColumn(Modifier.weight(1f)) {
                    items(shown, key = { it.packageName }) { app ->
                        val until = blocked[app.packageName]
                        if (until != null) {
                            // Already blocked: shown, but it can't be chosen.
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp),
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
                                    Lucide.Lock, contentDescription = null, tint = faintColor(isDark),
                                    modifier = Modifier.padding(horizontal = 2.dp).size(16.dp)
                                )
                            }
                            return@items
                        }
                        val on = app.packageName in picked
                        Row(
                            Modifier.fillMaxWidth().semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off }
                                .clickable { picked = if (on) picked - app.packageName else picked + app.packageName }
                                .heightIn(min = 52.dp).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconTile(isDark, app.label, app.packageName)
                            Spacer(Modifier.width(12.dp))
                            Box(Modifier.weight(1f)) { RowTitle(isDark, app.label) }
                            TickBox(isDark, on)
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
    Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)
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
        Toasts.show("This schedule just started, so it can't be changed now.", isError = true)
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
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val names = DateFormatSymbols.getInstance()
            weekDays().forEach { day ->
                val on = day in draft.days
                TapSurface(
                    onClick = { draft = draft.copy(days = if (on) draft.days - day else draft.days + day) },
                    modifier = Modifier.weight(1f).heightIn(min = 38.dp).semantics {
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
internal fun TimeButton(isDark: Boolean, label: String, minutes: Int, modifier: Modifier, onClick: () -> Unit) = TapSurface(
    onClick, modifier, shape = RoundedCornerShape(18.dp), color = fieldColor(isDark)
) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.Clock, null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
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
private fun SiteDialog(isDark: Boolean, sites: List<String>, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    EditDialog(isDark, "New website", text, onClose, onDelete = null, onSave = {
        val site = Extras.clean(text)
        when (site) {
            null -> "Type a website, like instagram.com."
            in sites -> "This website is already in the list."
            else -> {
                Extras.setSites(sites + site)
                onClose()
                null
            }
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(isDark, "Website")
            OneField(isDark, text, "instagram.com", "Website") { text = it.take(200) }
        }
        Note(isDark, "Blocks all of its pages in Chrome and most other browsers. It needs Accessibility service to be on.")
    }
}

@Composable
private fun PauseDialog(isDark: Boolean, data: PlanData, apps: List<InstalledApp>, onClose: () -> Unit) {
    var chosen by remember { mutableStateOf(data.pauses) }
    var seconds by rememberSaveable { mutableIntStateOf(data.pauseSeconds) }
    EditDialog(
        isDark, "Pause before opening", chosen to seconds, onClose,
        onSave = {
            if (chosen.isEmpty() && data.pauses.isEmpty()) "Choose at least one app."
            else {
                Plans.setPauses(chosen, seconds)
                onClose()
                null
            }
        },
        onDelete = if (data.pauses.isEmpty()) null else ({ Plans.setPauses(emptySet(), seconds); onClose() })
    ) {
        AppsButton(isDark, apps, chosen) { chosen = it }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(isDark, "Wait")
            Segmented(isDark, listOf(5, 10, 20, 30).map { Segment(it, "$it s") }, seconds, fill = true) { seconds = it }
        }
        Note(isDark, "Then you choose: open it for 5, 15 or 30 minutes, or leave it closed. When the time is over, it asks again.")
    }
}

@Composable
internal fun LimitDialog(
    isDark: Boolean, packages: Set<String>, apps: List<InstalledApp>, data: PlanData, byOpens: Boolean, first: Int = 30, used: Long = 0L, onClose: () -> Unit
) {
    val edited = packages.singleOrNull()
    var chosen by remember { mutableStateOf(packages) }
    var minutes by remember { mutableIntStateOf(data.limits[edited] ?: first) }
    var opens by remember { mutableStateOf(byOpens) }
    var times by remember { mutableIntStateOf(data.opens[edited] ?: 5) }
    EditDialog(
        isDark, if (edited != null) "Daily limit" else "New daily limit", listOf(chosen, minutes, opens, times), onClose,
        onSave = {
            when {
                chosen.isEmpty() -> "Choose at least one app."
                !opens && minutes < 1 -> "Set at least 1 minute."
                else -> {
                    if (opens) Plans.setOpens(chosen, times) else Plans.setLimits(chosen, minutes)
                    onClose()
                    null
                }
            }
        },
        onDelete = edited?.takeIf { it in if (byOpens) data.opens else data.limits }?.let { { if (opens) Plans.removeOpens(it) else Plans.removeLimit(it); onClose() } }
    ) {
        if (edited != null) RowTitle(isDark, apps.find { it.packageName == edited }?.label ?: appName(LocalContext.current, edited))
        else {
            AppsButton(isDark, apps, chosen) { chosen = it }
            Segmented(isDark, listOf(Segment(false, "Time"), Segment(true, "Opens")), opens, fill = true) { opens = it }
        }
        if (opens) {
            NumberField(isDark, "Times a day", times.toLong(), 99, Modifier.fillMaxWidth(), min = 1) { times = it.toInt() }
            Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5, 10, 20).forEach { amount -> FilterButton(isDark, "$amount times", times == amount) { times = amount } }
            }
            Note(
                isDark, (if (edited == null && chosen.size > 1) "For each app. " else "") +
                        "The next time after that, the app is blocked until midnight. Coming back within a minute doesn't count, today's opens so far do."
            )
            return@EditDialog
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours a day", minutes / 60L, 23, Modifier.weight(1f)) { minutes = it.toInt() * 60 + minutes % 60 }
            NumberField(isDark, "Minutes a day", minutes % 60L, 59, Modifier.weight(1f)) { minutes = minutes / 60 * 60 + it.toInt() }
        }
        Row(Modifier.sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours").forEach { (amount, label) ->
                FilterButton(isDark, label, minutes == amount) { minutes = amount }
            }
        }
        Note(
            isDark, (if (edited == null && chosen.size > 1) "Each app gets this much time. " else "") +
                    "When it's used up, the app is blocked until midnight. Today's use so far counts too."
        )
        if (minutes in 1..(used / 60_000L).toInt()) Note(isDark, "You already used ${useText(used)} today, so it's blocked until midnight as soon as you save.", warningColor(isDark))
    }
}

/** How the last seven days went, next to the seven before. */
@Composable
fun WeekReportCard(isDark: Boolean, report: WeekReport, labels: Map<String, String>, screen: ScreenWeek? = null) = TimerCard(isDark) {
    CardTitle(isDark, "This week", Lucide.ChartColumn)
    Spacer(Modifier.height(8.dp))
    Note(isDark, "The last 7 days, compared with the 7 before")
    Spacer(Modifier.height(12.dp))
    val tries = report.tries.sum()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Figure(
            isDark, hoursText(report.minutes), "planned focus",
            change(report.minutes, report.minutesBefore, "min"), Modifier.weight(1f)
        )
        Figure(
            isDark, if (tries == 1) "1 time" else "$tries times", "blocked app opened",
            change(tries, report.triesBefore, ""), Modifier.weight(1f)
        )
    }
    if (tries > 0) {
        var chosen by remember(report) { mutableStateOf<Int?>(null) }
        Spacer(Modifier.height(14.dp))
        val most = report.tries.max()
        Row(
            Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            report.tries.forEachIndexed { i, count ->
                val grow = rememberGrow(i)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Show the day") { chosen = i },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom
                ) {
                    if (count > 0) Note(isDark, "$count")
                    Box(
                        Modifier.fillMaxWidth(0.7f).height((40f * count / most * grow.value).coerceAtLeast(3f).dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (count == 0) raisedColor(isDark) else if (chosen == null || chosen == i) sunColor(isDark) else sunColor(isDark).copy(alpha = 0.4f))
                    )
                    Note(isDark, java.text.SimpleDateFormat("EE", java.util.Locale.getDefault()).format(report.days[i]).take(1))
                }
            }
        }
        chosen?.let { i ->
            Spacer(Modifier.height(8.dp))
            val times = report.tries[i]
            Note(
                isDark, java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(report.days[i]) + ": " +
                        if (times == 0) "no blocked app opened" else if (times == 1) "1 time" else "$times times", mainTextColor(isDark)
            )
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
    if (screen != null) ScreenReport(isDark, screen, labels)
}

private fun change(now: Int, before: Int, unit: String): String = when {
    before == 0 -> "None the week before"
    now == before -> "Same as before"
    else -> "${kotlin.math.abs(now - before)} $unit".trim() + if (now > before) " more" else " less"
}

@Composable
private fun Figure(isDark: Boolean, value: String, label: String, change: String, modifier: Modifier) = Surface(
    modifier = modifier, shape = RoundedCornerShape(20.dp), color = fieldColor(isDark)
) {
    Column(Modifier.padding(16.dp)) {
        Text(value, color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = UiFont)
        Note(isDark, label)
        Note(isDark, change)
    }
}

/** The apps that are blocked right now, with when each block ends. */
@Composable
internal fun rememberBlockedNow(): Map<String, Long> {
    val rules by StrictLockManager.rules.collectAsState()
    val now = rememberNow()
    return remember(rules, now) {
        rules.orEmpty().filter { it.isActiveAt(now) }.groupBy { it.packageName }.mapValues { (_, all) -> all.maxOf { it.endMillis } }
    }
}

/** The time, looked at again every few seconds, so what depends on it changes while the page is open. */
@Composable
internal fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(FocusClock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            now = FocusClock.now()
        }
    }
    return now
}
