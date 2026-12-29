package com.strictfocus

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.em
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Tracks scheduled focus duration locally. Values represent planned minutes, not verified foreground focus. */
data class FocusStats(
    val todayMinutes: Int,
    val streakDays: Int,
    val weeklyMinutes: List<Int>,
    val weeklyLabels: List<String>,
    val totalSessions: Int
)

object FocusStatsStore {
    private const val PREFS = "strictfocus_stats"
    private const val PREFIX = "day_"
    private const val AT = "at_"

    private fun dayKey(millis: Long = System.currentTimeMillis()): String = com.strictfocus.dayKey(millis)

    fun minutesOn(context: Context, day: Long): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(PREFIX + dayKey(day), 0)

    /** Minutes by day (yyyyMMdd). */
    fun allDays(context: Context): Map<String, Int> = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        .filterKeys { it.startsWith(PREFIX) }.map { (key, value) -> key.removePrefix(PREFIX) to (value as? Int ?: 0) }.toMap()

    fun recordPlannedSession(context: Context, minutes: Int, appCount: Int, isNew: Boolean = true, from: Long = System.currentTimeMillis()) {
        if (minutes <= 0 || appCount <= 0) return
        Rewards.record(context, from, minutes, isNew)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = PREFIX + dayKey()
        val at = AT + dayKey()
        prefs.edit()
            .putInt(key, prefs.getInt(key, 0) + minutes)
            .putString(at, listOfNotNull(prefs.getString(at, null), "${minuteOfDay()}:$minutes").joinToString(","))
            .putInt("total_sessions", prefs.getInt("total_sessions", 0) + if (isNew) 1 else 0)
            .apply()
    }

    /** Minutes that were counted ahead and won't be blocked after all. */
    fun takeBack(context: Context, minutes: Int) {
        if (minutes <= 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = PREFIX + dayKey()
        val at = AT + dayKey()
        prefs.edit()
            .putInt(key, (prefs.getInt(key, 0) - minutes).coerceAtLeast(0))
            .putString(at, listOfNotNull(prefs.getString(at, null), "${minuteOfDay()}:-$minutes").joinToString(","))
            .apply()
    }

    /** The best other day that has its times kept: what it had by this [minute] of the day, and in all. Null before there is one. */
    fun bestByNow(context: Context, minute: Int = minuteOfDay(), today: String = dayKey()): Pair<Int, Int>? {
        val all = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val best = all.keys.filter { it.startsWith(AT) && it != AT + today }
            .maxByOrNull { all[PREFIX + it.removePrefix(AT)] as? Int ?: 0 } ?: return null
        val times = (all[best] as String).split(',').map { it.substringBefore(':').toInt() to it.substringAfter(':').toInt() }
        return times.filter { it.first <= minute }.sumOf { it.second } to times.sumOf { it.second }
    }

    fun load(context: Context): FocusStats {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val calendar = Calendar.getInstance()
        val today = dayKey()
        val todayMinutes = prefs.getInt(PREFIX + today, 0)
        val week = mutableListOf<Int>()
        val labels = mutableListOf<String>()
        for (i in 0..6) {
            calendar.timeInMillis = System.currentTimeMillis()
            calendar.add(Calendar.DAY_OF_YEAR, -i)
            val key = dayKey(calendar.timeInMillis)
            val minutes = prefs.getInt(PREFIX + key, 0)
            week.add(minutes)
            labels.add(SimpleDateFormat("EE", Locale.getDefault()).format(Date(calendar.timeInMillis)).take(1))
        }
        var streak = 0
        calendar.timeInMillis = System.currentTimeMillis()
        if (todayMinutes == 0) calendar.add(Calendar.DAY_OF_YEAR, -1)
        while (true) {
            val key = dayKey(calendar.timeInMillis)
            if (prefs.getInt(PREFIX + key, 0) <= 0) break
            streak++
            calendar.add(Calendar.DAY_OF_YEAR, -1)
            if (streak >= 3650) break
        }
        return FocusStats(todayMinutes, streak, week.reversed(), labels.reversed(), prefs.getInt("total_sessions", 0))
    }
}

@Composable
fun FocusAnalyticsCard(
    stats: FocusStats,
    goalMinutes: Int,
    isDark: Boolean,
    onGoalChange: (Int) -> Unit
) {
    val text = mainTextColor(isDark)
    val muted = mutedColor(isDark)
    val accent = sunColor(isDark)
    val progress = (stats.todayMinutes.toFloat() / goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
    val shownProgress by animateFloatAsState(progress, tween(400, easing = DaybookEase), label = "goal")
    val fill = rememberGrow()
    TimerCard(isDark) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CardTitle(isDark, "Focus insights", Lucide.TrendingUp, Tone.Green)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(plantText(progress), color = text, fontSize = 17.sp, lineHeight = 1.35.em, fontFamily = UiFont)
                }
                TapPlant(isDark, stats.todayMinutes, goalMinutes, 104)
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((shownProgress * fill.value).coerceIn(0f, 1f)).clip(CircleShape).background(accent))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${(progress * 100).toInt()}% of daily goal", color = muted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text("Goal: ${hoursText(goalMinutes)}", color = text, fontSize = 12.sp, fontWeight = LabelWeight)
            }
            var day by remember(stats) { mutableIntStateOf(6) } // today
            if (stats.weeklyMinutes.all { it == 0 }) Text("Your week shows here after your first block.", color = muted, fontSize = 13.sp)
            else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().height(92.dp)) {
                val max = (stats.weeklyMinutes.maxOrNull() ?: 0).coerceAtLeast(1)
                stats.weeklyMinutes.forEachIndexed { index, minutes ->
                    val grow = rememberGrow(index)
                    Column(
                        Modifier.weight(1f).clickable(onClickLabel = "Show the day") { day = index },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (index == day) hoursText(minutes) else "", color = text, fontSize = 12.sp, fontWeight = LabelWeight, maxLines = 1, softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Visible
                        )
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth(0.68f).height((minutes.toFloat() / max * 52f * grow.value).coerceAtLeast(4f).dp).clip(RoundedCornerShape(8.dp)).background(if (minutes == 0) raisedColor(isDark) else if (index == day) accent else accent.copy(alpha = 0.5f)))
                        }
                        Text(stats.weeklyLabels.getOrElse(index) { "·" }, color = muted, fontSize = 12.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (stats.totalSessions == 1) "1 block started" else "${stats.totalSessions} blocks started", color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Segmented(isDark, listOf(60, 120, 180, 240).map { Segment(it, "${it / 60}h") }, goalMinutes, small = true, onChange = onGoalChange)
            }
            Text("This counts the time you planned to focus.", color = faintColor(isDark), fontSize = 12.sp)
        }
    }
}

/** The day's plant. A tap makes it sway and says how far it is. */
@Composable
fun TapPlant(isDark: Boolean, minutes: Int, goal: Int, size: Int) {
    val part = (minutes.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f)
    var taps by remember { mutableIntStateOf(0) }
    Plant(
        isDark, part, Modifier.size(size.dp).clip(RoundedCornerShape(16.dp)).semantics { contentDescription = "Today's plant. " + plantText(part) }
            .clickable(onClickLabel = "Say how far it is") {
                taps++
                Toasts.show(plantText(part))
            }, taps
    )
}
