package com.strictfocus

import androidx.compose.ui.unit.em
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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

    fun recordPlannedSession(context: Context, minutes: Int, appCount: Int) {
        if (minutes <= 0 || appCount <= 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = PREFIX + dayKey()
        prefs.edit()
            .putInt(key, prefs.getInt(key, 0) + minutes)
            .putInt("total_sessions", prefs.getInt("total_sessions", 0) + 1)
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
    Card(colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)), border = BorderStroke(1.dp, lineColor(isDark)), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Insights, contentDescription = null, tint = accent)
                Spacer(Modifier.width(8.dp))
                Text("Focus insights", color = text, fontSize = 17.sp, letterSpacing = (-0.01).em, fontWeight = PanelWeight)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(18.dp))
                Text("${stats.streakDays} day streak", color = text, fontSize = 13.sp, fontWeight = LabelWeight)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${stats.todayMinutes / 60}h ${stats.todayMinutes % 60}m", color = text, fontSize = 30.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontFamily = DisplayFont, fontWeight = HeadingWeight)
                Spacer(Modifier.width(8.dp))
                Text("planned today", color = muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 5.dp))
                Spacer(Modifier.weight(1f))
                Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = successColor(isDark), modifier = Modifier.size(22.dp))
            }
            LinearProgressIndicator(progress = { shownProgress * fill.value }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), color = barColor, trackColor = raisedColor(isDark))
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
                Text("${stats.totalSessions} sessions planned", color = muted, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(60, 120, 180, 240).forEach { goal ->
                        FilterChip(selected = goalMinutes == goal, onClick = { onGoalChange(goal) }, label = { Text("${goal / 60}h", fontSize = 12.sp) }, modifier = Modifier.height(30.dp))
                    }
                }
            }
            Text("Statistics count planned block duration; Android cannot reliably verify actual focus time.", color = muted, fontSize = 12.sp)
        }
    }
}
