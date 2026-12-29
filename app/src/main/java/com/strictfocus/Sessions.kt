package com.strictfocus

import androidx.compose.ui.semantics.role
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

enum class SessionKind(val label: String) { Length("Time"), Until("Until"), Rounds("Rounds") }

enum class SessionIcon(val label: String, val image: ImageVector) {
    Work("Work", Lucide.Briefcase), Study("Study", Lucide.BookOpen), Sleep("Sleep", Lucide.Moon),
    Sport("Sport", Lucide.Dumbbell), Calm("Calm", Lucide.Leaf), Home("Home", Lucide.House)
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
        Shortcuts.publish(app, current.value)
    }

    fun save(session: Session) = store(
        if (current.value.any { it.id == session.id }) current.value.map { if (it.id == session.id) session else it }
        else current.value + session
    )

    fun restore(sessions: List<Session>) = store(sessions)

    fun remove(id: String) = store(current.value.filter { it.id != id })

    private fun store(next: List<Session>) {
        current.value = next
        prefs().edit().putString("sessions", writeSessions(next)).apply()
        Shortcuts.publish(app, next)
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

/** The sessions in a row: a tap asks and starts, holding one changes it. */
@Composable
fun SessionRow(isDark: Boolean, sessions: List<Session>, onStart: (Session) -> Unit, onEdit: (Session) -> Unit) = Row(
    Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
    sessions.forEach { session ->
        val tone = toneOf(session.icon.ordinal + 1)
        Row(
            Modifier.clip(ButtonShape).combinedClickable(
                role = Role.Button, onLongClickLabel = "Change ${session.name}", onLongClick = { onEdit(session) },
                onClick = { if (session.packages.isEmpty()) onEdit(session) else onStart(session) }
            ).background(toneFill(isDark, tone)).heightIn(min = 42.dp).padding(start = 13.dp, end = 17.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(session.icon.image, contentDescription = null, tint = toneOn(isDark, tone), modifier = Modifier.size(17.dp))
            Text(
                session.name, color = toneOn(isDark, tone), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp)
            )
        }
    }
    OneIconButton(isDark, Lucide.Plus, "New session", Modifier.size(42.dp).background(mainButtonColor(isDark), ButtonShape), 17.dp, onSunColor(isDark)) {
        onEdit(Session(Plans.newId(), "", SessionIcon.Calm, SessionKind.Length, 25))
    }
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
    val context = LocalContext.current
    val saved = remember { context.getSharedPreferences("strictfocus_app_selection", Context.MODE_PRIVATE) }
    var allBut by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(saved.getStringSet("allowed_packages", null)?.toSet() ?: emptySet()) }
    val others = remember(apps) {
        val open = alwaysOpen(context)
        apps.filter { !Extras.isExtra(it.packageName) && it.packageName !in open }
    }
    val here = remember(others) { others.map { it.packageName }.toSet() }
    val toBlock = if (allBut) here - allowed else chosen
    Sheet(isDark, "New block", onDismiss) {
        Segmented(isDark, listOf(Segment(false, "These apps"), Segment(true, "All but these")), allBut, fill = true) { allBut = it }
        if (allBut) {
            AppsButton(isDark, others, allowed intersect here, "Choose the apps that stay open") {
                allowed = it
                saved.edit().putStringSet("allowed_packages", it).apply()
            }
            Note(isDark, "Calls, alarms, the keyboard, the home screen and Settings always stay open.")
        } else AppsButton(isDark, apps, chosen, blocked = blocked) { chosen = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(isDark, "Hours", minutes / 60L, 23, Modifier.weight(1f)) { minutes = maxOf(1, it.toInt() * 60 + minutes % 60) }
            NumberField(isDark, "Minutes", minutes % 60L, 59, Modifier.weight(1f)) { minutes = maxOf(1, minutes / 60 * 60 + it.toInt()) }
        }
        Note(isDark, "Blocked until ${formatTime(FocusClock.now() + minutes * 60_000L)}. You can't end the block before then.")
        SlideToStart(
            isDark, if (toBlock.isEmpty()) "Choose apps first" else "Slide to block ${appCount(toBlock)}", enabled = toBlock.isNotEmpty()
        ) { onStart(toBlock, minutes) }
        OneButton(isDark, "Cancel", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
