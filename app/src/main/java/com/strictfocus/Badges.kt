package com.strictfocus

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** What all days together add up to. */
data class Progress(val blocks: Int, val minutes: Int, val longestStreak: Int, val heldBack: Int)

enum class Badge(val title: String, val text: String, val icon: ImageVector, val tone: Int, val need: Int, val unit: String, val value: (Progress) -> Int) {
    First("First step", "Start your first block.", Lucide.Sprout, 1, 1, "blocks", { it.blocks }),
    Ten("Getting going", "Start 10 blocks.", Lucide.Focus, 2, 10, "blocks", { it.blocks }),
    Fifty("Regular", "Start 50 blocks.", Lucide.ShieldCheck, 3, 50, "blocks", { it.blocks }),
    Days3("Three in a row", "Focus on 3 days in a row.", Lucide.Flame, 4, 3, "days", { it.longestStreak }),
    Days7("A whole week", "Focus on 7 days in a row.", Lucide.CalendarDays, 5, 7, "days", { it.longestStreak }),
    Days30("A whole month", "Focus on 30 days in a row.", Lucide.Trophy, 7, 30, "days", { it.longestStreak }),
    Hours10("Ten hours", "Plan 10 hours of focus.", Lucide.Hourglass, 6, 10, "hours", { it.minutes / 60 }),
    Hours100("A hundred hours", "Plan 100 hours of focus.", Lucide.Medal, 2, 100, "hours", { it.minutes / 60 }),
    Held25("Strong will", "Turn back from a blocked app 25 times.", Lucide.Lock, 5, 25, "times", { it.heldBack });

    fun isEarned(progress: Progress) = value(progress) >= need
}

object Badges {
    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_badges", Context.MODE_PRIVATE)

    fun progress(context: Context): Progress = FocusStatsStore.allDays(context).let { days ->
        Progress(FocusStatsStore.load(context).totalSessions, days.values.sum(), longestStreak(days.filterValues { it > 0 }.keys), Attempts.total(context))
    }

    /** [days] as yyyyMMdd. */
    internal fun longestStreak(days: Set<String>): Int {
        val format = SimpleDateFormat("yyyyMMdd", Locale.US)
        var longest = 0
        var length = 0
        var next: String? = null
        for (day in days.sorted()) {
            val date = runCatching { format.parse(day) }.getOrNull() ?: continue
            length = if (day == next) length + 1 else 1
            longest = maxOf(longest, length)
            next = format.format(Calendar.getInstance().apply { time = date; add(Calendar.DAY_OF_YEAR, 1) }.time)
        }
        return longest
    }

    /** Badges earned since the last look. What was earned before there were badges is not announced. */
    fun takeNew(context: Context, progress: Progress): List<Badge> {
        val earned = Badge.entries.filter { it.isEarned(progress) }
        val seen = prefs(context).getStringSet("seen", null)
        val fresh = earned.filter { seen != null && it.name !in seen }
        if (seen == null || fresh.isNotEmpty()) prefs(context).edit().putStringSet("seen", seen.orEmpty() + earned.map { it.name }).apply()
        return fresh
    }
}

@Composable
private fun Medal(isDark: Boolean, badge: Badge, earned: Boolean, modifier: Modifier, icon: Int) = Box(modifier, contentAlignment = Alignment.Center) {
    val color = if (earned) sectionColor(isDark, badge.tone) else raisedColor(isDark)
    val inside = if (earned) onAccentColor(isDark).copy(alpha = 0.55f) else strongLineColor(isDark)
    Canvas(Modifier.matchParentSize()) { medal(color, inside) }
    Icon(badge.icon, contentDescription = null, tint = if (earned) onAccentColor(isDark) else faintColor(isDark), modifier = Modifier.size(icon.dp))
}

@Composable
fun BadgesCard(isDark: Boolean, progress: Progress) = TimerCard(isDark, tone = 4) {
    var open by remember { mutableStateOf<Badge?>(null) }
    val earned = Badge.entries.count { it.isEarned(progress) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardTitle(isDark, "Badges", Lucide.Medal, 4, Modifier.weight(1f))
        Note(isDark, "$earned of ${Badge.entries.size}")
    }
    Spacer(Modifier.height(12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Badge.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { badge ->
                    val has = badge.isEarned(progress)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Show the badge") { open = badge }
                            .semantics(mergeDescendants = true) { contentDescription = if (has) "Earned" else "Not earned yet" }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Medal(isDark, badge, has, Modifier.size(58.dp).pop(has), 22)
                        Text(
                            badge.title, color = if (has) mainTextColor(isDark) else mutedColor(isDark), fontSize = 12.sp, fontWeight = LabelWeight,
                            fontFamily = UiFont, textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
    open?.let { BadgeDialog(isDark, it, progress, isNew = false) { open = null } }
}

/** One badge, large. A tap turns it around once. */
@Composable
fun BadgeDialog(isDark: Boolean, badge: Badge, progress: Progress, isNew: Boolean, onClose: () -> Unit) {
    val earned = badge.isEarned(progress)
    OneDialog(isDark, if (isNew) "New badge" else badge.title, onClose, footer = {
        OneButton(isDark, if (isNew) "Nice" else "Close", ButtonKind.Primary, onClick = onClose)
    }) {
        Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
            var turns by remember { mutableIntStateOf(0) }
            val turn = remember { Animatable(0f) }
            LaunchedEffect(turns) {
                turn.snapTo(if (turns == 0) -180f else 0f)
                turn.animateTo(if (turns == 0) 0f else 360f, tween(800, easing = DaybookEase))
            }
            if (isNew) Confetti(isDark, Modifier.matchParentSize())
            Medal(
                isDark, badge, earned, Modifier.size(128.dp).graphicsLayer { rotationY = turn.value; cameraDistance = 14 * density }.clip(CircleShape)
                    .clickable(onClickLabel = "Turn it around") { turns++ }, 48
            )
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isNew) RowTitle(isDark, badge.title)
            Note(isDark, badge.text)
            val has = badge.value(progress).coerceAtMost(badge.need)
            val grow = rememberGrow()
            if (earned) Note(isDark, "Earned", successColor(isDark))
            else {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(has.toFloat() / badge.need * grow.value).clip(CircleShape).background(sectionColor(isDark, badge.tone)))
                }
                Note(isDark, "$has of ${badge.need} ${badge.unit}")
            }
        }
    }
}

/** The last five weeks, darker the more was planned. A tap shows the day. */
@Composable
fun DaysCard(isDark: Boolean, goal: Int, days: Map<String, Int>) = TimerCard(isDark, tone = 3) {
    CardTitle(isDark, "Last five weeks", Lucide.CalendarDays, 3)
    Spacer(Modifier.height(12.dp))
    val today = remember(days, dayKey(rememberNow())) { Calendar.getInstance() } // also right after midnight
    val first = remember(today) {
        (today.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -((get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7))
            add(Calendar.WEEK_OF_YEAR, -4)
        }
    }
    var chosen by remember(today) { mutableStateOf(dayKey(today.timeInMillis)) }
    val now = dayKey(today.timeInMillis)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(7) { d ->
            val at = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, d) }
            Text(
                SimpleDateFormat("EE", Locale.getDefault()).format(at.time).take(1), color = faintColor(isDark), fontSize = 12.sp, fontFamily = UiFont,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(5) { w ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(7) { d ->
                    val at = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, w * 7 + d) }
                    val key = dayKey(at.timeInMillis)
                    val minutes = days[key] ?: 0
                    val part = (minutes.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val grow = rememberGrow(w)
                    val shape = RoundedCornerShape(8.dp)
                    val isChosen = key == chosen
                    if (key > now) Spacer(Modifier.weight(1f).height(30.dp))
                    else Box(
                        Modifier.weight(1f).height(30.dp).clip(shape).background(raisedColor(isDark))
                            .background(toneColor(isDark, LocalTone.current).copy(alpha = if (minutes == 0) 0f else (0.25f + 0.75f * part) * grow.value))
                            .border(if (isChosen) 2.dp else 0.dp, if (isChosen) toneColor(isDark, LocalTone.current) else androidx.compose.ui.graphics.Color.Transparent, shape)
                            .clickable { chosen = key }
                            .semantics { contentDescription = dayText(key, minutes); selected = isChosen }
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Note(isDark, dayText(chosen, days[chosen] ?: 0), mainTextColor(isDark))
}

private fun dayText(key: String, minutes: Int): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.US).parse(key) ?: return ""
    return SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(day) + if (minutes == 0) ": nothing planned" else ": ${hoursText(minutes)} planned"
}

/** Small things to do instead of opening the blocked app. */
internal val INSTEAD = listOf(
    "Drink a glass of water", "Stand up and stretch", "Take ten slow breaths", "Look out of the window", "Tidy one small thing",
    "Write down your next step", "Read two pages", "Walk around for a minute", "Rest your eyes", "Finish one tiny task"
)

/** An idea, and another one with every tap. */
@Composable
fun InsteadButton(isDark: Boolean) {
    var at by remember { mutableIntStateOf(kotlin.random.Random.nextInt(INSTEAD.size)) }
    TapSurface({ at = (at + 1) % INSTEAD.size }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = toneSoft(isDark, Tone.Amber), line = toneLine(isDark, Tone.Amber)) {
        Row(Modifier.padding(horizontal = 14.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Lucide.Lightbulb, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(18.dp).pop(at))
            Column(Modifier.weight(1f)) {
                Text("Do this instead", color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont)
                androidx.compose.animation.Crossfade(at, animationSpec = tween(220), label = "idea") { RowTitle(isDark, INSTEAD[it]) }
            }
            Icon(Lucide.Repeat, contentDescription = "Another idea", tint = toneColor(isDark, Tone.Amber), modifier = Modifier.size(16.dp))
        }
    }
}
