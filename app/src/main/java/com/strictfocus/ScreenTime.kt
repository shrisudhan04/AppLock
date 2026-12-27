package com.strictfocus

import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.roundToInt

/** All apps of one day. [day] is its midnight. */
data class DayUse(val day: Long, val apps: Map<String, AppUse>) {
    val total = apps.values.sumOf { it.time }

    /** The most used first; what was open for less than a minute is left out. */
    fun most(): List<Pair<String, AppUse>> = apps.filterValues { it.time >= 60_000L }.toList().sortedByDescending { it.second.time }

    /** How much of it was over at this time of the day. */
    fun until(sinceMidnight: Long): Long {
        val hour = (sinceMidnight / 3_600_000L).toInt().coerceIn(0, 23)
        val part = (sinceMidnight % 3_600_000L) / 3_600_000.0
        return apps.values.sumOf { app -> app.hours.take(hour).sumOf { it * 1000L } + (app.hours[hour] * 1000L * part).toLong() }
    }
}

/** When the phone reminds, and how much is enough. Zero turns either of them off. */
data class ScreenRules(val goal: Int = 0, val remind: Int = 0, val quiet: Set<String> = emptySet())

/** How long the phone is used, app by app. The phone forgets it after about a week, so every finished day is kept here. */
object ScreenTime {
    const val KEEP_DAYS = 35
    private const val PHONE_KEEPS = 9
    val GOALS = listOf(0, 120, 180, 240, 300)
    val REMINDERS = listOf(0, 15, 30, 45, 60)

    private lateinit var app: Context
    private val current = MutableStateFlow<DayUse?>(null)
    private val finished = MutableStateFlow<Map<String, DayUse>>(emptyMap())
    private val chosen = MutableStateFlow(ScreenRules())

    /** Today so far; null until it was read, or without usage access. */
    val today: StateFlow<DayUse?> = current

    /** The days that are over, by [dayKey]. */
    val days: StateFlow<Map<String, DayUse>> = finished
    val rules: StateFlow<ScreenRules> = chosen

    private val reading = Mutex()
    private var isRead = false
    private var lookedOn = "" // the day on which the phone was asked for older days
    private val counted = HashMap<String, Boolean>()

    fun init(context: Context) {
        app = context.applicationContext
        chosen.value = settings().run {
            ScreenRules(getInt("goal", 0), getInt("remind", 0), getStringSet("quiet", null)?.toSet().orEmpty())
        }
    }

    private fun settings() = app.getSharedPreferences("strictfocus_screen_settings", Context.MODE_PRIVATE)
    private fun store() = app.getSharedPreferences("strictfocus_screen_time", Context.MODE_PRIVATE)

    fun setRules(rules: ScreenRules) {
        chosen.value = rules
        settings().edit().putInt("goal", rules.goal).putInt("remind", rules.remind).putStringSet("quiet", rules.quiet).apply()
        FocusGuardService.update(app)
    }

    /** The guard has to run for the reminder. */
    fun isWatching(context: Context) = chosen.value.remind > 0 && hasUsageAccess(context)

    /** Reads today, and once a day what is missing of the days before. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        reading.withLock {
            if (!isRead) {
                finished.value = store().all.mapNotNull { (day, text) -> readDay(day, text as? String)?.let { day to it } }.toMap()
                isRead = true
            }
            if (!hasUsageAccess(context)) {
                current.value = null
                return@withLock
            }
            val now = System.currentTimeMillis()
            val key = dayKey(now)
            if (lookedOn != key) {
                // The first day it remembers isn't whole.
                val oldest = UsageMeter.oldest(context, dayBefore(now, PHONE_KEEPS + 1)) ?: now
                val missing = (1..PHONE_KEEPS).map { dayBefore(now, it) }.filter { it > oldest && dayKey(it) !in finished.value }
                val found = missing.map { day -> dayKey(day) to DayUse(day, ofApps(context, UsageMeter.past(context, day))) }
                    .filter { it.second.total > 0 }.toMap() // the phone was off; such a day would only pull the averages down
                keep(found, dayKey(dayBefore(now, KEEP_DAYS)), key)
                lookedOn = key
            }
            current.value = DayUse(midnight(now), ofApps(context, UsageMeter.uses(context)))
        }
    }

    private fun keep(found: Map<String, DayUse>, oldest: String, today: String) {
        val old = finished.value.keys.filter { it < oldest || it >= today } // the clock was set back
        if (found.isEmpty() && old.isEmpty()) return
        finished.value = finished.value - old.toSet() + found
        store().edit().apply {
            old.forEach { remove(it) }
            found.forEach { (day, use) -> putString(day, writeDay(use)) }
        }.apply()
    }

    private fun ofApps(context: Context, all: Map<String, AppUse>) = all.filter { (name, use) -> use.time > 0 && isCounted(context, name) }

    /** Not the home screen, Fokus itself, or parts of the phone that can't be opened. */
    fun isCounted(context: Context, name: String): Boolean = synchronized(counted) {
        counted.getOrPut(name) {
            val manager = context.packageManager
            if (name == context.packageName) return@getOrPut false
            val home = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
            // The settings have a home screen for emergencies.
            val settings = manager.queryIntentActivities(Intent(Settings.ACTION_SETTINGS), 0).map { it.activityInfo.packageName }
            (name !in home || name in settings) && (manager.getLaunchIntentForPackage(name) != null || !isInstalled(context, name))
        }
    }

    private fun isInstalled(context: Context, name: String) = runCatching { context.packageManager.getApplicationInfo(name, 0) }.isSuccess

    /** The last [count] days, today last. Null where nothing is known. */
    fun week(count: Int = 7, now: Long = System.currentTimeMillis()): List<Pair<Long, DayUse?>> = (count - 1 downTo 0).map { back ->
        val day = dayBefore(now, back)
        day to if (back == 0) current.value else finished.value[dayKey(day)]
    }

    fun yesterday(now: Long = System.currentTimeMillis()): DayUse? = finished.value[dayKey(dayBefore(now, 1))]

    internal fun reset() {
        isRead = false; lookedOn = ""; current.value = null; finished.value = emptyMap(); chosen.value = ScreenRules()
        synchronized(counted) { counted.clear() }
    }
}

/** Midnight at the start of the day that many days ago. */
internal fun dayBefore(now: Long, days: Int): Long = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -days) }.at(0)

/** One app a line: its name, time, opens, longest time, and the seconds of the hours it was used in. */
internal fun writeDay(day: DayUse): String = JSONObject().put("day", day.day).put("apps", JSONObject().apply {
    day.apps.forEach { (name, use) ->
        val hours = use.hours.withIndex().filter { it.value > 0 }.joinToString(",") { "${it.index}:${it.value}" }
        put(name, JSONArray(listOf(use.time, use.opens, use.longest, hours)))
    }
}).toString()

internal fun readDay(key: String, text: String?): DayUse? = runCatching {
    val all = JSONObject(text!!)
    val apps = all.getJSONObject("apps")
    DayUse(all.getLong("day"), apps.keys().asSequence().associateWith { name ->
        val use = apps.getJSONArray(name)
        val hours = MutableList(24) { 0 }
        use.getString(3).split(',').filter { it.isNotEmpty() }.forEach { hours[it.substringBefore(':').toInt()] = it.substringAfter(':').toInt() }
        AppUse(use.getLong(0), use.getInt(1), use.getLong(2), hours)
    }).takeIf { key.length == 8 }
}.getOrNull()

/** What can be said about several days. */
internal object ScreenFacts {
    /** Per day, over the days that are known; null without any. */
    fun average(days: List<DayUse?>): Long? = days.filterNotNull().takeIf { it.isNotEmpty() }?.let { known -> known.sumOf { it.total } / known.size }

    fun average(days: List<DayUse?>, name: String): Long? =
        days.filterNotNull().takeIf { it.isNotEmpty() }?.let { known -> known.sumOf { it.apps[name]?.time ?: 0L } / known.size }

    /** All of the days added up. */
    fun together(days: List<DayUse?>): DayUse {
        val known = days.filterNotNull()
        val names = known.flatMap { it.apps.keys }.toSet()
        return DayUse(known.firstOrNull()?.day ?: 0L, names.associateWith { name ->
            val uses = known.mapNotNull { it.apps[name] }
            AppUse(uses.sumOf { it.time }, uses.sumOf { it.opens }, uses.maxOf { it.longest }, List(24) { hour -> uses.sumOf { it.hours[hour] } })
        })
    }

    /** The hour in which most of it happened, or null when there is hardly anything. */
    fun busiest(hours: List<Int>): Int? = hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] >= 60 }

    /**
     * A limit worth trying: a good half of the usual time, in round numbers. Null for an app that isn't used
     * much, or when too little is known.
     */
    fun limitFor(days: List<DayUse?>, name: String): Int? {
        if (days.count { it != null } < 3) return null
        val usual = ((average(days, name) ?: 0L) / 60_000L).toInt()
        if (usual < 30) return null
        val step = if (usual >= 60) 15 else 5
        return ((usual * 0.6 / step).roundToInt() * step).coerceAtLeast(step)
    }

    /**
     * How much less the phone was used on days with a planned block than on days without one, in milliseconds a day.
     * Negative when it was more; null until there are two days of each.
     */
    fun wonBack(days: Collection<DayUse>, planned: (Long) -> Int): Long? {
        val (with, without) = days.partition { planned(it.day) > 0 }
        if (with.size < 2 || without.size < 2) return null
        return average(without)!! - average(with)!!
    }

    /** German words that fit into so much time: two a minute, in round numbers. */
    fun wordsIn(time: Long): Int = (time / 30_000L).toInt().let { if (it >= 100) it / 10 * 10 else it / 5 * 5 }
}

/** The last seven days that are over, next to the seven before them. */
data class ScreenWeek(val average: Long, val before: Long?, val best: DayUse, val most: List<Pair<String, Long>>) {
    companion object {
        /** Null until three days are known. */
        fun of(days: Map<String, DayUse>, now: Long = System.currentTimeMillis()): ScreenWeek? {
            fun some(from: Int) = (from until from + 7).mapNotNull { days[dayKey(dayBefore(now, it))] }
            val week = some(1)
            if (week.size < 3) return null
            return ScreenWeek(
                ScreenFacts.average(week)!!, some(8).takeIf { it.size >= 3 }?.let { ScreenFacts.average(it) }, week.minBy { it.total },
                ScreenFacts.together(week).most().map { it.first to it.second.time / week.size }
            )
        }
    }
}

/** Says so, quietly, when one app has been open for a while. */
internal object ScreenReminder {
    private const val CHANNEL = "screen_time"
    private const val NOTIFICATION = 7
    private val said = HashMap<String, Int>() // how often during this stay in the app; a short look elsewhere doesn't end it

    suspend fun check(context: Context) {
        val rules = ScreenTime.rules.value
        if (rules.remind <= 0) return
        val (name, time) = withContext(Dispatchers.IO) { UsageMeter.inFront(context) } ?: return
        val due = (time / (rules.remind * 60_000L)).toInt()
        val before = said.put(name, due) ?: 0
        if (due <= before) return
        if (name in rules.quiet || name in PaymentPause.apps || !ScreenTime.isCounted(context, name)) return
        show(context, name, time)
    }

    private fun show(context: Context, name: String, time: Long) {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        manager.createNotificationChannel(
            android.app.NotificationChannel(CHANNEL, "Screen time", android.app.NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminds you after a while in the same app"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
        val open = android.app.PendingIntent.getActivity(
            context, 6, ScreenTimeActivity.intent(context, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        runCatching {
            manager.notify(
                NOTIFICATION,
                Notices.dress(context, CHANNEL, "${useText(time)} in ${appName(context, name)}", "Time for a break? Tap to see your day.", Tone.Teal, R.drawable.ic_note_timer)
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setTimeoutAfter(10 * 60_000L).setContentIntent(open).build()
            )
        }
    }

    internal fun reset() {
        said.clear()
    }
}
