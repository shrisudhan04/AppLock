package com.strictfocus

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import androidx.compose.material3.TextButton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

enum class SessionKind(val label: String) { Length("For a time"), Until("Until"), Rounds("Rounds") }

enum class SessionIcon(val label: String, val image: ImageVector) {
    Work("Work", Icons.Filled.Work), Study("Study", Icons.AutoMirrored.Filled.MenuBook), Sleep("Sleep", Icons.Filled.Bedtime),
    Sport("Sport", Icons.Filled.FitnessCenter), Calm("Calm", Icons.Filled.SelfImprovement), Home("Home", Icons.Filled.Home)
}

/** A ready-made block on the first page. [amount] is minutes, minutes since midnight or a number of rounds, by [kind]. */
data class Session(
    val id: String, val name: String, val icon: SessionIcon, val kind: SessionKind, val amount: Int,
    val packages: Set<String> = emptySet()
) {
    val rounds get() = RoundSettings(25, 5, amount, packages)

    /** How long it blocks when it starts at [now]. Not for rounds. */
    fun length(now: Long): Long {
        if (kind != SessionKind.Until) return amount * 60_000L
        val end = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, amount / 60)
            set(Calendar.MINUTE, amount % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            // Less than a minute away counts as tomorrow, like a time that has passed.
            if (timeInMillis < now + 60_000L) add(Calendar.DAY_OF_YEAR, 1)
        }
        return (end.timeInMillis - now).coerceAtMost(86_400_000L)
    }

    fun describe() = when (kind) {
        SessionKind.Length -> FocusTimer.lengthText(amount * 60_000L)
        SessionKind.Until -> "Until ${clock(amount)}"
        SessionKind.Rounds -> if (amount == 1) "1 round of 25 min" else "$amount × 25 min"
    }
}

object Sessions {
    private lateinit var app: Context
    private val current = MutableStateFlow<List<Session>>(emptyList())
    val all: StateFlow<List<Session>> = current

    private fun prefs() = app.getSharedPreferences("strictfocus_sessions", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val saved = prefs().getString("sessions", null)
        current.value = saved?.let { runCatching { readSessions(it) }.getOrNull() } ?: listOf(
            Session("work", "Work", SessionIcon.Work, SessionKind.Length, 50),
            Session("study", "Study", SessionIcon.Study, SessionKind.Rounds, 4),
            Session("sleep", "Sleep", SessionIcon.Sleep, SessionKind.Until, 7 * 60)
        )
    }

    fun save(session: Session) = store(
        if (current.value.any { it.id == session.id }) current.value.map { if (it.id == session.id) session else it }
        else current.value + session
    )

    fun remove(id: String) = store(current.value.filter { it.id != id })

    private fun store(next: List<Session>) {
        current.value = next
        prefs().edit().putString("sessions", writeSessions(next)).apply()
    }
}

internal fun writeSessions(sessions: List<Session>): String = JSONArray(sessions.map {
    JSONObject().put("id", it.id).put("name", it.name).put("icon", it.icon.name).put("kind", it.kind.name)
        .put("amount", it.amount).put("apps", JSONArray(it.packages))
}).toString()

internal fun readSessions(json: String): List<Session> = JSONArray(json).let { all ->
    (0 until all.length()).map { all.getJSONObject(it) }
}.map { one ->
    val apps = one.getJSONArray("apps")
    Session(
        one.getString("id"), one.getString("name"), SessionIcon.valueOf(one.getString("icon")),
        SessionKind.valueOf(one.getString("kind")), one.getInt("amount"), (0 until apps.length()).map { apps.getString(it) }.toSet()
    )
}

/** The sessions in a row: a tap asks and starts, the pencil changes one. */
@Composable
fun SessionRow(isDark: Boolean, sessions: List<Session>, onStart: (Session) -> Unit, onEdit: (Session) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)
) {
    sessions.forEach { session ->
        Surface(
            onClick = { if (session.packages.isEmpty()) onEdit(session) else onStart(session) },
            modifier = Modifier.widthIn(max = 240.dp), shape = RoundedCornerShape(14.dp), color = surfaceColor(isDark),
            border = BorderStroke(1.dp, lineColor(isDark))
        ) {
            Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SessionTile(isDark, session.icon)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        session.name, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (session.packages.isEmpty()) "Choose apps" else "${session.describe()} · ${appCount(session.packages.size)}",
                        color = if (session.packages.isEmpty()) accentTextColor(isDark) else mutedColor(isDark),
                        fontSize = 12.sp, fontFamily = UiFont, maxLines = 1
                    )
                }
                IconButton(onClick = { onEdit(session) }) {
                    Icon(
                        Icons.Filled.Edit, contentDescription = "Change ${session.name}", tint = faintColor(isDark),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
    Surface(
        onClick = { onEdit(Session(Plans.newId(), "", SessionIcon.Calm, SessionKind.Length, 25)) },
        modifier = Modifier.fillMaxHeight(), shape = RoundedCornerShape(14.dp), color = backgroundColor(isDark),
        border = BorderStroke(1.dp, strongLineColor(isDark))
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = accentColor(isDark), modifier = Modifier.size(20.dp))
            Text("New", color = accentTextColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)
        }
    }
}

@Composable
private fun SessionTile(isDark: Boolean, icon: SessionIcon, modifier: Modifier = Modifier) = Box(
    modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(accentSoftColor(isDark)), contentAlignment = Alignment.Center
) { Icon(icon.image, contentDescription = null, tint = accentColor(isDark), modifier = Modifier.size(20.dp)) }

@Composable
fun SessionDialog(isDark: Boolean, session: Session, apps: List<InstalledApp>, isNew: Boolean, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(session) }
    var picking by remember { mutableStateOf(false) }
    EditDialog(
        isDark, if (isNew) "New session" else "Change session", draft, onClose,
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
        onDelete = if (isNew) null else ({ Sessions.remove(session.id); onClose() })
    ) {
        NameField(isDark, draft.name, "Work, study…") { draft = draft.copy(name = it) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionIcon.entries.forEach { icon ->
                val on = icon == draft.icon
                Surface(
                    shape = RoundedCornerShape(10.dp), color = if (on) accentColor(isDark) else surfaceColor(isDark),
                    border = BorderStroke(1.dp, if (on) accentColor(isDark) else strongLineColor(isDark)),
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .selectable(on, role = Role.RadioButton) { draft = draft.copy(icon = icon) }
                        .semantics { contentDescription = "${icon.label} picture" }
                ) {
                    Icon(
                        icon.image, contentDescription = null, tint = if (on) onAccentColor(isDark) else mutedColor(isDark),
                        modifier = Modifier.padding(11.dp).size(20.dp)
                    )
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionKind.entries.forEach { kind ->
                FilterButton(isDark, kind.label, kind == draft.kind) {
                    if (kind != draft.kind) draft = draft.copy(
                        kind = kind,
                        amount = if (kind == session.kind) session.amount else when (kind) {
                            SessionKind.Length -> 50
                            SessionKind.Until -> 7 * 60
                            SessionKind.Rounds -> 4
                        }
                    )
                }
            }
        }
        when (draft.kind) {
            SessionKind.Length -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberField(isDark, "Hours", draft.amount / 60L, 23, Modifier.weight(1f)) {
                    draft = draft.copy(amount = it.toInt() * 60 + draft.amount % 60)
                }
                NumberField(isDark, "Minutes", draft.amount % 60L, 59, Modifier.weight(1f)) {
                    draft = draft.copy(amount = draft.amount / 60 * 60 + it.toInt())
                }
            }
            SessionKind.Until -> TimeButton(isDark, "Ends at", draft.amount, Modifier.fillMaxWidth()) { picking = true }
            SessionKind.Rounds -> NumberField(isDark, "Rounds of 25 min, with breaks of 5 min", draft.amount.toLong(), 12, Modifier.fillMaxWidth(), min = 1) {
                draft = draft.copy(amount = it.toInt())
            }
        }
        AppsButton(isDark, apps, draft.packages) { draft = draft.copy(packages = it) }
        Note(isDark, "Nothing is blocked until you start the session.")
    }
    if (picking) ClockPicker(
        withTime(FocusClock.now(), draft.amount / 60, draft.amount % 60),
        onPick = { hour, minute -> draft = draft.copy(amount = hour * 60 + minute) }, onDismiss = { picking = false }
    )
}

/** The round + of the menu: chosen apps for a time, started with a slide. */
@Composable
fun NewBlockSheet(
    isDark: Boolean, apps: List<InstalledApp>, chosenAtFirst: Set<String>, minutesAtFirst: Int,
    onStart: (Set<String>, Int) -> Unit, onDismiss: () -> Unit
) {
    val blocked = rememberBlockedNow()
    var chosen by remember { mutableStateOf(chosenAtFirst - blocked.keys) }
    var minutes by remember { mutableIntStateOf(minutesAtFirst) }
    Sheet(isDark, onDismiss) {
        Text(
            "New block", color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
            fontWeight = HeadingWeight, fontFamily = DisplayFont
        )
        AppsButton(isDark, apps, chosen, blocked = blocked) { chosen = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours", minutes / 60L, 23, Modifier.weight(1f)) { minutes = maxOf(1, it.toInt() * 60 + minutes % 60) }
            NumberField(isDark, "Minutes", minutes % 60L, 59, Modifier.weight(1f)) { minutes = maxOf(1, minutes / 60 * 60 + it.toInt()) }
        }
        Note(isDark, "Blocked until ${formatTime(FocusClock.now() + minutes * 60_000L)}. You can't end the block before then.")
        SlideToStart(
            isDark, if (chosen.isEmpty()) "Choose apps first" else "Slide to block ${appCount(chosen.size)}", enabled = chosen.isNotEmpty()
        ) { onStart(chosen, minutes) }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Cancel", color = mutedColor(isDark), fontFamily = UiFont)
        }
    }
}
