package com.strictfocus

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

/** Where the time on the phone goes. Opened from the Today page and the widget. */
class ScreenTimeActivity : ComponentActivity() {
    private var isDark by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readTheme()
        val app = intent.getStringExtra(APP)
        setContent {
            StrictFocusTheme(isDark) {
                Box(Modifier.fillMaxSize()) {
                    ScreenTimePage(isDark, app, ::finish)
                    ToastHost(isDark, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        readTheme()
    }

    private fun readTheme() {
        isDark = Look.isDark(this)
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { isDark }
        enableEdgeToEdge(bars, bars)
        paintWindow(isDark)
    }

    companion object {
        private const val APP = "app"

        /** All apps, or only [app]. */
        fun intent(context: Context, app: String? = null): Intent = Intent(context, ScreenTimeActivity::class.java).putExtra(APP, app)
    }
}

internal fun useText(millis: Long): String = hoursText((millis / 60_000L).toInt())
internal fun opensText(times: Int): String = if (times == 1) "opened once" else "opened $times times"
private fun dayName(day: Long): String = SimpleDateFormat("EEEE", Locale.getDefault()).format(day)
internal fun hourName(hour: Int): String = clock((hour % 24) * 60).replace(":00", "")

/** "35 min less than yesterday by now" */
internal fun againstYesterday(today: DayUse, yesterday: DayUse?, now: Long): String? {
    if (yesterday == null) return null
    val more = ((today.total - yesterday.until(now - midnight(now))) / 60_000L).toInt()
    return if (abs(more) < 5) "About as much as yesterday by now" else hoursText(abs(more)) + if (more > 0) " more than yesterday by now" else " less than yesterday by now"
}

/** Keeps the times up to date while the page is in sight. */
@Composable
internal fun KeepScreenTime() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                runCatching { ScreenTime.refresh(context) }
                ScreenWidget.update(context)
                delay(30_000)
            }
        }
    }
}

/** A thin bar: how much of the whole it is. */
@Composable
internal fun UseBar(isDark: Boolean, part: Float, full: Boolean = false) {
    val grow = rememberGrow()
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((part * grow.value).coerceIn(0f, 1f)).clip(CircleShape).background(if (full) dangerColor(isDark) else sunColor(isDark)))
    }
}

/** An app with its time. */
@Composable
private fun UseRow(isDark: Boolean, label: String, name: String, time: Long, most: Long, note: String?, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Show the app", onClick = onClick).heightIn(min = 52.dp).padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    IconTile(isDark, label, name)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { RowTitle(isDark, label) }
            Note(isDark, useText(time), mainTextColor(isDark))
        }
        UseBar(isDark, time.toFloat() / most.coerceAtLeast(1L))
        if (note != null) Note(isDark, note)
    }
}

/** Days as bars; a tap chooses one of them, and another tap lets it go. */
@Composable
private fun DayBars(isDark: Boolean, days: List<Pair<Long, Long?>>, chosen: Long?, onChoose: (Long?) -> Unit) = Row(
    Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom
) {
    val most = days.maxOf { it.second ?: 0L }.coerceAtLeast(10 * 60_000L) // a few seconds aren't a full bar
    days.forEachIndexed { i, (day, time) ->
        val grow = rememberGrow(i)
        val on = chosen == day
        Column(
            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).selectable(on, enabled = time != null, role = Role.Button) { onChoose(if (on) null else day) }
                .semantics(mergeDescendants = true) { contentDescription = "${dayName(day)}, ${time?.let(::useText) ?: "not known"}" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                if (on) useText(time ?: 0L) else "", color = mainTextColor(isDark), fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                modifier = Modifier.wrapContentWidth(unbounded = true)
            )
            Box(Modifier.padding(top = 4.dp).weight(1f).fillMaxWidth(0.68f), contentAlignment = Alignment.BottomCenter) {
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(((time ?: 0L).toFloat() / most * grow.value).coerceIn(0.06f, 1f)).clip(RoundedCornerShape(8.dp))
                        .background(if (time == null || time == 0L) raisedColor(isDark) else if (chosen == null || on) sunColor(isDark) else sunColor(isDark).copy(alpha = 0.4f))
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(SimpleDateFormat("EE", Locale.getDefault()).format(day).take(1), color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont)
        }
    }
}

/** The day from midnight to midnight. */
@Composable
private fun HourBars(isDark: Boolean, hours: List<Int>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val most = hours.max().coerceAtLeast(300)
    val busiest = ScreenFacts.busiest(hours)
    val grow = rememberGrow()
    Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        hours.forEachIndexed { hour, seconds ->
            Box(
                Modifier.weight(1f).height((56f * seconds / most * grow.value).coerceAtLeast(3f).dp).clip(RoundedCornerShape(4.dp))
                    .background(if (seconds == 0) raisedColor(isDark) else if (hour == busiest) sunColor(isDark) else sunColor(isDark).copy(alpha = 0.4f))
            )
        }
    }
    Row {
        listOf(0, 6, 12, 18).forEach { Text(hourName(it), color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont, maxLines = 1, modifier = Modifier.weight(1f)) }
    }
}

/** The part on the Today page. */
@Composable
internal fun ScreenTimeCard(
    isDark: Boolean, hasAccess: Boolean, today: DayUse?, yesterday: DayUse?, goal: Int, labels: Map<String, String>, now: Long, onOpen: (String?) -> Unit
) = TimerCard(isDark) {
    val context = LocalContext.current
    CardTitle(isDark, "Screen time", Lucide.Smartphone, Tone.Pink)
    Spacer(Modifier.height(10.dp))
    if (!hasAccess) {
        Note(isDark, "Turn on Usage access to see how long you use each app. It stays on this phone.")
        OneButton(isDark, "Turn on", ButtonKind.Secondary, Modifier.padding(top = 12.dp)) { openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        return@TimerCard
    }
    if (today == null) return@TimerCard Note(isDark, "Reading the times")
    Text(
        useText(today.total) + if (goal > 0) " of ${hoursText(goal)}" else "", color = mainTextColor(isDark), fontSize = 26.sp, lineHeight = 1.2.em, letterSpacing = (-0.02).em,
        fontWeight = NumberWeight, fontFamily = UiFont
    )
    val over = goal > 0 && today.total >= goal * 60_000L
    if (over) Note(isDark, "Your goal for today is used up.", dangerColor(isDark))
    againstYesterday(today, yesterday, now)?.let { Note(isDark, it) }
    if (goal > 0) Box(Modifier.padding(top = 10.dp)) { UseBar(isDark, today.total / (goal * 60_000f), over) }
    val top = today.most().take(3)
    if (top.isNotEmpty()) Spacer(Modifier.height(6.dp))
    top.forEach { (name, use) -> key(name) { UseRow(isDark, labels[name] ?: remember(name) { appName(context, name) }, name, use.time, top.first().second.time, null) { onOpen(name) } } }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(null) }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.weight(1f)) { RowTitle(isDark, "All apps") }
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
    }
}

private fun LazyListScope.piece(key: String, content: @Composable () -> Unit) =
    item(key = key, contentType = key) { Box(Modifier.padding(horizontal = 20.dp).padding(bottom = 18.dp)) { content() } }

/** All apps, and one of them when it was tapped. */
@Composable
internal fun ScreenTimePage(isDark: Boolean, first: String? = null, onDone: () -> Unit) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(first) }
    var isWeek by rememberSaveable { mutableStateOf(false) }
    var chosenDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val today by ScreenTime.today.collectAsState()
    val days by ScreenTime.days.collectAsState()
    val list = rememberLazyListState()
    val apps by produceState<List<InstalledApp>?>(null) { value = loadInstalledApps(context) }
    val labels = remember(apps) { apps.orEmpty().associate { it.packageName to it.label } }
    val week = remember(today, days) { ScreenTime.week() }
    KeepScreenTime()
    val back = { if (open != null && first == null) open = null else onDone() }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                val name = open
                if (name != null) key(name) { AppUsePage(isDark, name, labels[name] ?: appName(context, name), week, apps) }
                else AllApps(isDark, labels, week, days, list, isWeek, { isWeek = it; chosenDay = null }, chosenDay, { chosenDay = it }) { open = it }
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp)) {
                OneButton(isDark, if (open != null && first == null) "Back" else "Done", ButtonKind.Secondary, Modifier.fillMaxWidth()) { back() }
            }
        }
    }
}

/** The sun sinks while the day's goal is used up. */
private fun sunLeft(total: Long, goal: Int): Float = if (goal <= 0) 0.85f else (1f - total / (goal * 60_000f)).coerceIn(0f, 1f)
internal fun hourLeft(left: Float): Hour = if (left > 0.5f) Hour.Morning else if (left > 0.2f) Hour.Evening else Hour.Dusk

@Composable
private fun AllApps(
    isDark: Boolean, labels: Map<String, String>, week: List<Pair<Long, DayUse?>>, days: Map<String, DayUse>, list: androidx.compose.foundation.lazy.LazyListState,
    isWeek: Boolean, onWeek: (Boolean) -> Unit, chosenDay: Long?, onDay: (Long?) -> Unit, onOpen: (String) -> Unit
) {
    val context = LocalContext.current
    val rules by ScreenTime.rules.collectAsState()
    val hasWords = Flashcards.cards.collectAsState().value.isNotEmpty()
    val today = week.last().second
    val known = week.mapNotNull { it.second }
    val picked = if (isWeek) week.find { it.first == chosenDay }?.second else null
    val shown = if (!isWeek) today else picked ?: remember(known) { ScreenFacts.together(known) }
    // What was open for a moment only isn't worth a line.
    val rows = remember(shown) { shown?.most().orEmpty() }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
        item(key = "header") {
            val total = today?.total ?: 0L
            val left = sunLeft(total, rules.goal)
            SkyHeader(
                isDark, hourLeft(left), if (hasUsageAccess(context)) useText(total) else "Screen time", when {
                    !hasUsageAccess(context) -> "See where your time goes"
                    rules.goal <= 0 -> "on your phone today"
                    left <= 0f -> "today, your goal was ${hoursText(rules.goal)}"
                    else -> "of ${hoursText(rules.goal)} today"
                }, big = true, sunny = left
            )
            Spacer(Modifier.height(12.dp))
        }
        if (!hasUsageAccess(context)) piece("access") {
            EmptyState(isDark, Lucide.Smartphone, "Usage access is off", "With it Fokus can see how long each app is open. The times stay on this phone.") {
                OneButton(isDark, "Turn on", ButtonKind.Primary, Modifier.padding(top = 8.dp)) { openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            }
        } else {
            piece("range") { Segmented(isDark, listOf(Segment(false, "Today"), Segment(true, "Last 7 days")), isWeek, fill = true, onChange = onWeek) }
            if (isWeek) piece("week") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Today isn't over, so it would pull the average down.
                    val average = ScreenFacts.average(week.dropLast(1).map { it.second })
                    Text(
                        if (picked != null) "${dayName(picked.day)}: ${useText(picked.total)}" else if (average != null) "${useText(average)} a day" else "Only today is known so far",
                        color = mainTextColor(isDark), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont
                    )
                    DayBars(isDark, week.map { (day, use) -> day to use?.total }, chosenDay, onDay)
                    val won = remember(days) { ScreenFacts.wonBack(days.values) { FocusStatsStore.minutesOn(context, it) } }
                    Row(
                        Modifier.fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Lucide.Sprout, contentDescription = null, tint = mutedColor(isDark), modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            RowTitle(isDark, "Time won back")
                            Note(isDark, wonText(won))
                        }
                    }
                }
            }
            if (rows.isEmpty()) piece("empty") { EmptyState(isDark, Lucide.Smartphone, "Nothing yet", "Apps show here after a minute.") }
            else {
                val most = rows.first().second.time
                itemsIndexed(rows, key = { _, row -> row.first }, contentType = { _, _ -> "app" }) { i, (name, use) ->
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        if (i > 0) HorizontalDivider(color = lineColor(isDark))
                        UseRow(isDark, labels[name] ?: remember(name) { appName(context, name) }, name, use.time, most, opensText(use.opens).replaceFirstChar { it.uppercase() }) { onOpen(name) }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(18.dp)) }
            }
            val top = today?.most()?.firstOrNull()
            if (!isWeek && hasWords && top != null && top.second.time >= 10 * 60_000L) piece("words") {
                Row(
                    Modifier.fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        RowTitle(isDark, "Words instead?")
                        Note(
                            isDark, "You spent ${useText(top.second.time)} in ${labels[top.first] ?: appName(context, top.first)} today. " +
                                    "That's time for about ${ScreenFacts.wordsIn(top.second.time)} German words."
                        )
                    }
                    OneButton(isDark, "Practise", ButtonKind.Primary) { context.startActivity(WordsActivity.intent(context)) }
                }
            }
            piece("rules") { RulesCard(isDark, rules) }
            piece("about") { Note(isDark, "The home screen and Fokus itself don't count. The times stay on this phone.") }
        }
    }
    TopCover(isDark, list)
    }
}

internal fun wonText(won: Long?): String {
    val minutes = ((won ?: 0L) / 60_000L).toInt()
    return when {
        won == null -> "Shows after two days with a block and two without one."
        minutes >= 5 -> "On days with a block you use your phone ${hoursText(minutes)} less."
        minutes <= -5 -> "On days with a block you use your phone ${hoursText(-minutes)} more."
        else -> "Days with and without a block are about the same so far."
    }
}

/** The goal of the day and the reminder. */
@Composable
private fun RulesCard(isDark: Boolean, rules: ScreenRules) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    CardTitle(isDark, "Goal and reminder", Lucide.Sun, Tone.Amber)
    Spacer(Modifier.height(2.dp))
    FieldLabel(isDark, "Goal a day")
    Segmented(isDark, ScreenTime.GOALS.map { Segment(it, if (it == 0) "Off" else "${it / 60}h") }, rules.goal, fill = true) { ScreenTime.setRules(rules.copy(goal = it)) }
    Note(isDark, "The sun on this page sinks while you use it up. Nothing is blocked.")
    Spacer(Modifier.height(4.dp))
    FieldLabel(isDark, "Remind me in the same app after")
    Segmented(isDark, ScreenTime.REMINDERS.map { Segment(it, if (it == 0) "Off" else "$it min") }, rules.remind, fill = true) {
        ScreenTime.setRules(rules.copy(remind = it))
        if (it > 0 && Build.VERSION.SDK_INT >= 33 && !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) allow.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Note(isDark, if (rules.remind == 0) "A quiet notification, without blocking the app." else "A quiet notification. You can turn it off for single apps on their page.")
}

@Composable
private fun AppUsePage(isDark: Boolean, name: String, label: String, week: List<Pair<Long, DayUse?>>, apps: List<InstalledApp>?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plans by Plans.data.collectAsState()
    val rules by ScreenTime.rules.collectAsState()
    val locks by StrictLockManager.rules.collectAsState()
    val now = rememberNow()
    val blockedUntil = remember(locks, now) { StrictLockManager.blockedUntil(name) }
    var chosenDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    var limiting by remember { mutableStateOf<Int?>(null) }
    val today = week.last().second?.apps?.get(name)
    val full = week.dropLast(1).map { it.second } // today isn't over
    val limit = plans.limits[name]
    val suggestion = remember(week) { ScreenFacts.limitFor(full, name) }
    // The settings, the phone and the like can't be blocked.
    val canBlock = apps?.any { it.packageName == name } == true
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = 8.dp)) {
        item(key = "header") {
            SkyHeader(isDark, Hour.Calm, label, if (today == null) "Not opened today" else "${useText(today.time)} today, ${opensText(today.opens)}")
            Spacer(Modifier.height(12.dp))
        }
        if (canBlock) piece("actions") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (blockedUntil != null) Note(isDark, "Blocked until ${formatTime(blockedUntil)}", successColor(isDark))
                val blockButton = @Composable { modifier: Modifier -> if (blockedUntil == null) OneButton(isDark, "Block now", ButtonKind.Primary, modifier, icon = Lucide.Lock) { blocking = true } }
                val limitButton = @Composable { modifier: Modifier ->
                    OneButton(isDark, if (limit == null) "Set a limit" else "Change limit", ButtonKind.Secondary, modifier, icon = Lucide.Hourglass) { limiting = limit ?: suggestion ?: 30 }
                }
                // Side by side they are cut off when the text is large.
                if (LocalDensity.current.fontScale > 1.2f) {
                    blockButton(Modifier.fillMaxWidth())
                    limitButton(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    blockButton(Modifier.weight(1f))
                    limitButton(Modifier.weight(1f))
                }
                if (limit != null) Note(isDark, "Limit: ${hoursText(limit)} a day")
                else if (suggestion != null) Row(
                    Modifier.fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Lucide.Lightbulb, contentDescription = null, tint = mutedColor(isDark), modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f)) { Note(isDark, "You use $label about ${useText(ScreenFacts.average(full, name)!!)} a day.", mainTextColor(isDark)) }
                    OneButton(isDark, "Try ${hoursText(suggestion)}", ButtonKind.Ghost, small = true, tone = Tone.Blue) { limiting = suggestion }
                }
            }
        }
        val chosen = week.find { it.first == chosenDay }
        val shown = if (chosen != null) listOf(chosen.second) else week.map { it.second }
        val use = ScreenFacts.together(shown).apps[name]
        piece("week") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardTitle(isDark, chosen?.let { dayName(it.first) } ?: "Last 7 days", Lucide.ChartColumn, Tone.Blue)
                DayBars(isDark, week.map { (day, all) -> day to all?.let { it.apps[name]?.time ?: 0L } }, chosenDay) { chosenDay = it }
            }
        }
        piece("hours") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardTitle(isDark, "Busiest hours", Lucide.Clock, Tone.Orange)
                val hours = use?.hours ?: List(24) { 0 }
                HourBars(isDark, hours)
                Note(isDark, ScreenFacts.busiest(hours)?.let { "Most between ${hourName(it)} and ${hourName(it + 1)}" } ?: "Hardly used")
            }
        }
        piece("numbers") {
            Column {
                val known = shown.filterNotNull()
                if (chosen == null) ScreenFacts.average(full, name)?.let {
                    NumberRow(isDark, "A day", useText(it))
                    HorizontalDivider(color = lineColor(isDark))
                }
                NumberRow(isDark, "Longest without a break", useText(use?.longest ?: 0L))
                HorizontalDivider(color = lineColor(isDark))
                val opens = use?.opens ?: 0
                NumberRow(isDark, if (chosen == null) "Opened a day" else "Opened", if (known.isEmpty()) "0" else "${Math.round(opens.toFloat() / known.size)}")
                HorizontalDivider(color = lineColor(isDark))
                if (rules.remind > 0) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            RowTitle(isDark, "Remind me here")
                            Note(isDark, "After ${rules.remind} minutes in one go")
                        }
                        OneSwitch(isDark, name !in rules.quiet, "Remind me here") { ScreenTime.setRules(rules.copy(quiet = if (it) rules.quiet - name else rules.quiet + name)) }
                    }
                    HorizontalDivider(color = lineColor(isDark))
                }
            }
        }
    }
    TopCover(isDark, scroll)
    }
    if (blocking) BlockNowDialog(isDark, label, { blocking = false }) { minutes ->
        blocking = false
        scope.launch { blockNow(context, name, label, minutes) }
    }
    limiting?.let { LimitDialog(isDark, setOf(name), apps.orEmpty(), plans, byOpens = false, first = it) { limiting = null } }
}

@Composable
private fun BlockNowDialog(isDark: Boolean, label: String, onClose: () -> Unit, onStart: (Int) -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(60) }
    OneDialog(isDark, "Block $label", onClose, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onClose)
        OneButton(isDark, "Block for ${hoursText(minutes)}", ButtonKind.Primary) { onStart(minutes) }
    }) {
        listOf(30 to "30 min", 60 to "1 hour", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours", 480 to "8 hours").chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (length, text) -> FilterButton(isDark, text, minutes == length, modifier = Modifier.weight(1f), side = 0.dp) { minutes = length } }
            }
        }
        Note(isDark, "It ends at ${formatTime(FocusClock.now() + minutes * 60_000L)} and can't be stopped early.")
    }
}

private suspend fun blockNow(context: Context, name: String, label: String, minutes: Int) {
    // The phone may have switched it off while this page was open.
    if (!turnOnAccessibility(context)) {
        openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        android.widget.Toast.makeText(context, "Enable Fokus Accessibility Service, then return here.", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val now = FocusClock.now()
    runCatching { StrictLockManager.addRules(context, listOf(name), now, now + minutes * 60_000L) }.onSuccess {
        FocusStatsStore.recordPlannedSession(context, minutes, 1)
        Toasts.show("$label is blocked until ${formatTime(now + minutes * 60_000L)}.")
    }.onFailure { Toasts.show(it.message ?: "Could not start the block.", isError = true) }
}

/** The part of the weekly report about the time on the phone. */
@Composable
internal fun ScreenReport(isDark: Boolean, week: ScreenWeek, labels: Map<String, String>) = Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val context = LocalContext.current
    RowTitle(isDark, "Screen time: ${useText(week.average)} a day")
    week.before?.let { before ->
        val more = ((week.average - before) / 60_000L).toInt()
        Note(isDark, if (abs(more) < 5) "About the same as the week before" else hoursText(abs(more)) + if (more > 0) " more than the week before" else " less than the week before")
    }
    Note(isDark, "Best day: ${dayName(week.best.day)}, ${useText(week.best.total)}")
    week.most.take(3).forEach { (name, time) ->
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val label = labels[name] ?: remember(name) { appName(context, name) }
            IconTile(isDark, label, name)
            Box(Modifier.weight(1f)) { RowTitle(isDark, label) }
            Note(isDark, "${useText(time)} a day")
        }
    }
}
