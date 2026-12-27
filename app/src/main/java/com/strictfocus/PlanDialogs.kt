package com.strictfocus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The top of a pop-up: what it is about in the sky, with the sun or, at night, the moon. [high] says how high it stands, 0 to 1. */
@Composable
internal fun DialogSky(isDark: Boolean, hour: Hour, high: Float, title: String, big: String, text: String, onClose: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val sky = rememberSky(skyOf(isDark, hour))
    val ground = surfaceColor(isDark)
    val stands by animateFloatAsState(high.coerceIn(0f, 1f), tween(600, easing = DaybookEase), label = "sun")
    val step = landStep(maxWidth)
    val wide = maxWidth - 24.dp - step * 78
    val room = with(LocalDensity.current) { wide.roundToPx() }
    Box(Modifier.fillMaxWidth().clipToBounds().drawBehind {
        val one = step.toPx()
        drawRect(sky.air)
        val at = Offset(size.width - 58 * one, size.height - (30 + 32 * stands) * one)
        if (hour == Hour.Night) moon(sky, at, 14 * one, listOf(at + Offset(-17 * one, -19 * one), at + Offset(-18 * one, 17 * one), at + Offset(28 * one, 10 * one)), 0.5f)
        else drawCircle(sky.sun, 15 * one, at)
        land(sky, ground, size.height, one)
    }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = step * 78, top = 22.dp, bottom = step * HILLS)) {
            Text(title, color = mainTextColor(isDark), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont, modifier = Modifier.semantics { heading() })
            // As large as it fits in one line, like the address of a website.
            val style = TextStyle(fontSize = 40.sp, lineHeight = 1.2.em, letterSpacing = (-0.02).em, fontWeight = NumberWeight, fontFamily = UiFont)
            val measurer = rememberTextMeasurer()
            val size = remember(big, room, measurer) { listOf(40.sp, 30.sp, 22.sp).find { measurer.measure(big, style.copy(fontSize = it), maxLines = 1, softWrap = false).size.width <= room } ?: 17.sp }
            Text(big, color = mainTextColor(isDark), style = style, fontSize = size, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(text, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        OneIconButton(isDark, Lucide.X, "Close", Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp), onClick = onClose)
    }
}

/** A remark with a small drawing before it. */
@Composable
internal fun IconNote(isDark: Boolean, icon: ImageVector, text: String, ink: Color = mutedColor(isDark)) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.padding(top = 1.dp).size(15.dp))
    Note(isDark, text, ink)
}

/** What one app has had today: the time, and how often it was opened. */
private data class Today(val time: Long = 0L, val opens: Int = 0)

/** Limits one app, or several at once. [first] is what the wheels start with. */
@Composable
internal fun LimitDialog(
    isDark: Boolean, packages: Set<String>, apps: List<InstalledApp>, data: PlanData, byOpens: Boolean, first: Int = 30, onClose: () -> Unit
) {
    val context = LocalContext.current
    val edited = packages.singleOrNull()
    var chosen by remember { mutableStateOf(packages) }
    var minutes by remember { mutableIntStateOf(data.limits[edited] ?: first) }
    var opens by remember { mutableStateOf(byOpens) }
    var times by remember { mutableIntStateOf(data.opens[edited] ?: 5) }
    // Only for a single app: every one of several has its own.
    val one = chosen.singleOrNull()
    val today by produceState<Today?>(null, one) {
        value = null
        if (one != null && hasUsageAccess(context)) value = withContext(Dispatchers.IO) {
            runCatching { Today(UsageMeter.today(context)[one] ?: 0L, UsageMeter.opensSoFar()[one] ?: 0) }.getOrNull()
        }
    }
    val used = today?.let { if (opens) it.opens.toFloat() / times else it.time / (minutes.coerceAtLeast(1) * 60_000f) } ?: 0f
    val title = if (edited != null) "Daily limit" else "New daily limit"
    val name = one?.let { app -> apps.find { it.packageName == app }?.label ?: remember(app) { appName(context, app) } }
    EditDialog(
        isDark, title, listOf(chosen, minutes, opens, times), onClose,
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
        onDelete = edited?.takeIf { it in if (byOpens) data.opens else data.limits }?.let { { if (opens) Plans.removeOpens(it) else Plans.removeLimit(it); onClose() } },
        header = {
            // The sun sinks with what is used up today.
            val left = (1f - used).coerceIn(0f, 1f)
            DialogSky(
                isDark, hourLeft(left), left, title, if (!opens) hoursText(minutes) else if (times == 1) "1 time" else "$times times",
                if (name != null) "a day for $name" else if (chosen.size > 1) "a day for each of ${appCount(chosen)}" else "a day", onClose
            )
        }
    ) {
        if (edited == null) Segmented(isDark, listOf(Segment(false, "Time"), Segment(true, "Opens")), opens, fill = true) { opens = it }
        if (opens) {
            NumberField(isDark, "Times a day", times.toLong(), 99, Modifier.fillMaxWidth(), min = 1) { times = it.toInt() }
            Choices { listOf(3, 5, 10, 20).forEach { amount -> FilterButton(isDark, "$amount times", times == amount) { times = amount } } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(isDark, "Hours a day", minutes / 60L, 23, Modifier.weight(1f)) { minutes = it.toInt() * 60 + minutes % 60 }
                NumberField(isDark, "Minutes a day", minutes % 60L, 59, Modifier.weight(1f)) { minutes = minutes / 60 * 60 + it.toInt() }
            }
            Choices {
                listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours").forEach { (amount, label) ->
                    FilterButton(isDark, label, minutes == amount) { minutes = amount }
                }
            }
        }
        if (edited == null) AppsButton(isDark, apps, chosen, icons = true) { chosen = it }
        today?.let { so ->
            Column(
                Modifier.fillMaxWidth().clip(TileShape).background(fieldColor(isDark)).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (edited != null) IconTile(isDark, name.orEmpty(), edited)
                    Box(Modifier.weight(1f)) { RowTitle(isDark, "Today") }
                    Note(isDark, if (opens) opensText(so.opens) else useText(so.time), mainTextColor(isDark))
                }
                UseBar(isDark, used, full = used >= 1f)
            }
        }
        val each = if (edited == null && chosen.size > 1) "Each app has its own limit. " else ""
        val over = today?.let { if (opens) it.opens > times else minutes > 0 && it.time >= minutes * 60_000L } == true
        if (over) IconNote(
            isDark, Lucide.Lock, "You already ${if (opens) opensText(today!!.opens) else "used ${useText(today!!.time)}"} today, so it's blocked until midnight as soon as you save.",
            warningColor(isDark)
        ) else IconNote(
            isDark, Lucide.Lock, each + if (opens) "The next time after that, the app is blocked until midnight. Coming back within a minute doesn't count, today's opens so far do."
            else "When it's used up, the app is blocked until midnight. Today's use so far counts too."
        )
    }
}

@Composable
private fun Choices(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

private val GROUP_NAMES = listOf("Social", "Games", "Videos", "News", "Shopping")

/** Apps that are chosen together. */
@Composable
internal fun GroupDialog(isDark: Boolean, group: AppGroup, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(group) }
    val title = if (isNew) "New group" else "Edit group"
    EditDialog(
        isDark, title, draft, onClose,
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
        onDelete = if (isNew) null else ({ Plans.removeGroup(group.id); onClose() }),
        header = {
            // The sun comes up with the first apps.
            DialogSky(
                isDark, Hour.Calm, (0.35f + draft.packages.size * 0.13f).coerceAtMost(1f), title, if (draft.packages.isEmpty()) "No apps" else appCount(draft.packages),
                draft.name.trim().ifEmpty { "No name yet" }, onClose
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OneField(isDark, draft.name, "Name of the group", "Name") { draft = draft.copy(name = it.take(40)) }
            if (isNew) Choices { GROUP_NAMES.forEach { name -> FilterButton(isDark, name, draft.name.trim() == name) { draft = draft.copy(name = name) } } }
        }
        AppsButton(isDark, apps, draft.packages, icons = true) { draft = draft.copy(packages = it) }
        if (isNew) IconNote(isDark, Lucide.Check, "One tap chooses the whole group when you pick apps for a block.")
        else IconNote(isDark, Lucide.CalendarClock, "Schedules keep the apps they were saved with.")
    }
}

/** The apps that ask for a moment first, and how long it is. */
@Composable
internal fun PauseDialog(isDark: Boolean, data: PlanData, apps: List<InstalledApp>, onClose: () -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(data.pauses) }
    var seconds by rememberSaveable { mutableIntStateOf(data.pauseSeconds) }
    val name = chosen.singleOrNull()?.let { app -> apps.find { it.packageName == app }?.label ?: remember(app) { appName(context, app) } }
    val title = "Pause before opening"
    EditDialog(
        isDark, title, chosen to seconds, onClose,
        onSave = {
            if (chosen.isEmpty() && data.pauses.isEmpty()) "Choose at least one app."
            else {
                Plans.setPauses(chosen, seconds)
                onClose()
                null
            }
        },
        onDelete = if (data.pauses.isEmpty()) null else ({ Plans.setPauses(emptySet(), seconds); onClose() }),
        header = {
            // The longer the pause, the higher the sun.
            DialogSky(
                isDark, Hour.Calm, 0.3f + seconds / 30f * 0.7f, title, "$seconds sec",
                if (name != null) "before $name opens" else if (chosen.isEmpty()) "before an app opens" else "before ${appCount(chosen)} open", onClose
            )
        }
    ) {
        Segmented(isDark, listOf(5, 10, 20, 30).map { Segment(it, "$it s") }, seconds, fill = true) { seconds = it }
        AppsButton(isDark, apps, chosen, icons = true) { chosen = it }
        IconNote(isDark, Lucide.Wind, "Then you choose: open it for 5, 15 or 30 minutes, or leave it closed. When the time is over, it asks again.")
    }
}

private val KNOWN_SITES = listOf(
    "YouTube" to "youtube.com", "Instagram" to "instagram.com", "Facebook" to "facebook.com", "Reddit" to "reddit.com", "TikTok" to "tiktok.com", "X" to "x.com", "Netflix" to "netflix.com"
)

/** Adds a website to the lists of apps. */
@Composable
internal fun SiteDialog(isDark: Boolean, sites: List<String>, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val site = remember(text) { Extras.clean(text) }
    val title = "New website"
    EditDialog(
        isDark, title, text, onClose, onDelete = null,
        onSave = {
            when (site) {
                null -> "Type a website, like instagram.com."
                in sites -> "This website is already in the list."
                else -> {
                    Extras.setSites(sites + site)
                    onClose()
                    null
                }
            }
        },
        header = {
            // The sun is up once there is an address.
            DialogSky(
                isDark, Hour.Morning, if (site == null) 0.35f else 1f, title, site ?: "No website",
                if (site == null) "Type its address" else if (site in sites) "is already in the list" else "with all of its pages", onClose
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OneField(isDark, text, "Address, like instagram.com", "Website") { text = it.take(200) }
            val more = KNOWN_SITES.filter { it.second !in sites }
            if (more.isNotEmpty()) Choices { more.forEach { (name, address) -> FilterButton(isDark, name, site == address) { text = address } } }
        }
        IconNote(isDark, Lucide.Globe, "Then choose it in any list of apps to block it, in Chrome and most other browsers. It needs Accessibility service to be on.")
    }
}

/** Every picture has its own time of day. */
private fun skyOf(icon: SessionIcon): Hour = when (icon) {
    SessionIcon.Work -> Hour.Morning
    SessionIcon.Study -> Hour.Noon
    SessionIcon.Sleep -> Hour.Night
    SessionIcon.Sport -> Hour.Dusk
    SessionIcon.Calm -> Hour.Calm
    SessionIcon.Home -> Hour.Evening
}

/** A ready-made block for the first page. */
@Composable
fun SessionDialog(isDark: Boolean, session: Session, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(session) }
    var picking by remember { mutableStateOf(false) }
    val title = if (isNew) "New session" else "Edit session"
    EditDialog(
        isDark, title, draft, onClose,
        onSave = {
            when {
                draft.name.isBlank() -> "Give the session a name."
                draft.kind != SessionKind.Until && draft.amount < 1 ->
                    if (draft.kind == SessionKind.Rounds) "Set at least 1 round." else "Set at least 1 minute."
                draft.packages.isEmpty() -> "Choose at least one app."
                else -> {
                    Sessions.save(draft.copy(name = draft.name.trim()))
                    onClose()
                    null
                }
            }
        },
        onDelete = if (isNew) null else ({ Sessions.remove(session.id); onClose() }),
        header = {
            // The longer it takes, the higher the sun.
            val hour = skyOf(draft.icon)
            val minutes = if (draft.kind == SessionKind.Rounds) draft.amount * 30f else draft.length(FocusClock.now()) / 60_000f
            val name = draft.name.trim().ifEmpty { "No name yet" }
            DialogSky(
                isDark, hour, if (hour == Hour.Night) 1f else (minutes / 240f).coerceIn(0.15f, 1f), title,
                when (draft.kind) {
                    SessionKind.Length -> hoursText(draft.amount)
                    SessionKind.Until -> "Until ${clock(draft.amount)}"
                    SessionKind.Rounds -> if (draft.amount == 1) "1 round" else "${draft.amount} rounds"
                },
                if (draft.kind == SessionKind.Rounds) "$name · 25 min each" else name, onClose
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OneField(isDark, draft.name, "Name of the session", "Name") { draft = draft.copy(name = it.take(40)) }
            Choices {
                SessionIcon.entries.forEach { icon ->
                    val on = icon == draft.icon
                    val tone = toneOf(icon.ordinal + 1)
                    Box(
                        Modifier.clip(ButtonShape).selectable(on, role = Role.RadioButton) {
                            // A new session is called like its picture until it has a name of its own.
                            val own = !isNew || (draft.name.isNotBlank() && SessionIcon.entries.none { it.label == draft.name })
                            draft = draft.copy(icon = icon, name = if (own) draft.name else icon.label)
                        }.background(if (on) toneFill(isDark, tone) else fieldColor(isDark)).semantics { contentDescription = "${icon.label} picture" }.padding(12.dp)
                    ) {
                        Icon(icon.image, contentDescription = null, tint = if (on) toneOn(isDark, tone) else toneColor(isDark, tone), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Segmented(isDark, SessionKind.entries.map { Segment(it, it.label) }, draft.kind, fill = true) { kind ->
            if (kind != draft.kind) draft = draft.copy(
                kind = kind,
                amount = if (kind == session.kind) session.amount else when (kind) {
                    SessionKind.Length -> 50
                    SessionKind.Until -> 7 * 60
                    SessionKind.Rounds -> 4
                }
            )
        }
        when (draft.kind) {
            SessionKind.Length -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(isDark, "Hours", draft.amount / 60L, 23, Modifier.weight(1f)) { draft = draft.copy(amount = it.toInt() * 60 + draft.amount % 60) }
                    NumberField(isDark, "Minutes", draft.amount % 60L, 59, Modifier.weight(1f)) { draft = draft.copy(amount = draft.amount / 60 * 60 + it.toInt()) }
                }
                Choices {
                    listOf(25 to "25 min", 50 to "50 min", 60 to "1 hour", 120 to "2 hours").forEach { (amount, label) ->
                        FilterButton(isDark, label, draft.amount == amount) { draft = draft.copy(amount = amount) }
                    }
                }
            }
            SessionKind.Until -> TimeTile(isDark, "Ends at", draft.amount, Modifier.fillMaxWidth()) { picking = true }
            SessionKind.Rounds -> NumberField(isDark, "Rounds of 25 min, with breaks of 5 min", draft.amount.toLong(), 12, Modifier.fillMaxWidth(), min = 1) {
                draft = draft.copy(amount = it.toInt())
            }
        }
        AppsButton(isDark, apps, draft.packages, icons = true) { draft = draft.copy(packages = it) }
        IconNote(isDark, Lucide.Play, "Nothing is blocked until you start the session." + if (isNew) " To change it later, hold it on the first page." else "")
    }
    if (picking) ClockPicker(
        withTime(FocusClock.now(), draft.amount / 60, draft.amount % 60),
        onPick = { hour, minute -> draft = draft.copy(amount = hour * 60 + minute) }, onDismiss = { picking = false }
    )
}
