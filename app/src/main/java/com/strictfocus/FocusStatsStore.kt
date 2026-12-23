package com.strictfocus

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

    private fun dayKey(millis: Long = System.currentTimeMillis()): String = com.strictfocus.dayKey(millis)

    fun minutesOn(context: Context, day: Long): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(PREFIX + dayKey(day), 0)

    fun recordPlannedSession(context: Context, minutes: Int, appCount: Int, isNew: Boolean = true) {
        if (minutes <= 0 || appCount <= 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = PREFIX + dayKey()
        prefs.edit()
            .putInt(key, prefs.getInt(key, 0) + minutes)
            .putInt("total_sessions", prefs.getInt("total_sessions", 0) + if (isNew) 1 else 0)
            .apply()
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
    val accent = accentColor(isDark)
    val progress = (stats.todayMinutes.toFloat() / goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
    val shownProgress by animateFloatAsState(progress, tween(400, easing = DaybookEase), label = "goal")
    val fill = rememberGrow()
    // Green once the day's goal is reached, like Daybook's day.
    val barColor = if (progress >= 1f) successColor(isDark) else accent
    TimerCard(isDark) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardTitle(isDark, "Focus insights", Lucide.TrendingUp, 2, Modifier.weight(1f))
                Row(
                    Modifier.clip(CircleShape).background(warningSoftColor(isDark)).padding(horizontal = 8.dp).height(22.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Lucide.Flame, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(12.dp))
                    Text("${stats.streakDays} day streak", color = warningColor(isDark), fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${stats.todayMinutes / 60}h ${stats.todayMinutes % 60}m", color = text, fontSize = 30.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontFamily = DisplayFont, fontWeight = HeadingWeight)
                Spacer(Modifier.width(8.dp))
                Text("planned today", color = muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
                Spacer(Modifier.weight(1f))
                if (progress >= 1f) Icon(Lucide.Trophy, contentDescription = null, tint = successColor(isDark), modifier = Modifier.size(20.dp))
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(raisedColor(isDark))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((shownProgress * fill.value).coerceIn(0f, 1f)).clip(CircleShape).background(barColor))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${(progress * 100).toInt()}% of daily goal", color = muted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text("Goal: ${goalMinutes / 60}h ${goalMinutes % 60}m", color = text, fontSize = 12.sp, fontWeight = LabelWeight)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().height(76.dp)) {
                val max = (stats.weeklyMinutes.maxOrNull() ?: 0).coerceAtLeast(1)
                stats.weeklyMinutes.forEachIndexed { index, minutes ->
                    val grow = rememberGrow(index)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth(0.68f).height((minutes.toFloat() / max * 52f * grow.value).coerceAtLeast(4f).dp).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(if (minutes > 0) accent else raisedColor(isDark)))
                        }
                        Text(stats.weeklyLabels.getOrElse(index) { "·" }, color = muted, fontSize = 12.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${stats.totalSessions} sessions planned", color = muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Segmented(isDark, listOf(60, 120, 180, 240).map { Segment(it, "${it / 60}h") }, goalMinutes, small = true, onChange = onGoalChange)
            }
            Text("Statistics count planned block duration; Android cannot reliably verify actual focus time.", color = faintColor(isDark), fontSize = 12.sp)
        }
    }
}
