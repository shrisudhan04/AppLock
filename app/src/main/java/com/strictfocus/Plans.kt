package com.strictfocus

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/** Apps that are picked together. */
data class AppGroup(val id: String, val name: String, val packages: Set<String>)

/**
 * Blocks the apps on the same days every week. [days] are Calendar's (1 = Sunday); the times are
 * minutes since midnight. An end at or before the start is on the next day.
 */
data class WeeklyPlan(
    val id: String, val name: String, val packages: Set<String>,
    val days: Set<Int>, val start: Int, val end: Int, val on: Boolean = true
) {
    /** When it blocks: from now (or while it is running) until a week ahead. */
    fun times(now: Long): List<Pair<Long, Long>> {
        if (!on || packages.isEmpty()) return emptyList()
        return (-1..7).mapNotNull { offset ->
            val day = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, offset) }
            if (day.get(Calendar.DAY_OF_WEEK) !in days) return@mapNotNull null
            val from = day.at(start)
            if (end <= start) day.add(Calendar.DAY_OF_YEAR, 1)
            val to = day.at(end)
            (from to to).takeIf { to > now && to > from }
        }
    }

    fun runningUntil(now: Long): Long? = times(now).filter { it.first <= now }.maxOfOrNull { it.second }
}

private fun Calendar.at(minutes: Int): Long = (clone() as Calendar).apply {
    set(Calendar.HOUR_OF_DAY, minutes / 60)
    set(Calendar.MINUTE, minutes % 60)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

data class PlanData(
    val groups: List<AppGroup> = emptyList(),
    val weekly: List<WeeklyPlan> = emptyList(),
    /** Minutes a day, by app. */
    val limits: Map<String, Int> = emptyMap(),
    /** Apps that ask for a moment before they open, and how long that takes. */
    val pauses: Set<String> = emptySet(),
    val pauseSeconds: Int = 10,
    /** How often a day an app may be opened. */
    val opens: Map<String, Int> = emptyMap()
)

/** App groups, weekly blocks and daily limits. */
object Plans {
    const val WEEKLY = "weekly"
    const val LIMIT = "limit"
    const val OPENS = "opens"

    private lateinit var app: Context
    private val current = MutableStateFlow(PlanData())
    val data: StateFlow<PlanData> = current
    private val limitsApplied = HashSet<String>()

    fun init(context: Context) {
        app = context.applicationContext
        current.value = runCatching { readPlans(prefs().getString("data", null) ?: "{}") }.getOrDefault(PlanData())
    }

    private fun prefs() = app.getSharedPreferences("strictfocus_plans", Context.MODE_PRIVATE)

    private fun save(next: PlanData) {
        current.value = next
        prefs().edit().putString("data", writePlans(next)).apply()
        StrictLockManager.refresh()
        BlockEnforcer.rulesChanged(app)
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun saveGroup(group: AppGroup) = save(current.value.run { copy(groups = groups.filter { it.id != group.id } + group) })
    fun removeGroup(id: String) = save(current.value.run { copy(groups = groups.filter { it.id != id }) })

    /** A plan that is blocking right now can't be changed, just like any other block. */
    fun isLocked(id: String, now: Long = FocusClock.now()) =
        current.value.weekly.any { it.id == id && it.runningUntil(now) != null }

    fun savePlan(plan: WeeklyPlan): Boolean {
        if (isLocked(plan.id)) return false
        val plans = current.value.weekly
        save(current.value.copy(weekly = if (plans.any { it.id == plan.id }) plans.map { if (it.id == plan.id) plan else it } else plans + plan))
        return true
    }

    fun removePlan(id: String): Boolean {
        if (isLocked(id)) return false
        save(current.value.run { copy(weekly = weekly.filter { it.id != id }) })
        return true
    }

    /** Today's block of a used-up limit stays, whatever the limit becomes. */
    fun setLimits(packages: Collection<String>, minutes: Int) =
        save(current.value.run { copy(limits = limits + packages.associateWith { minutes }) })

    fun removeLimit(packageName: String) = save(current.value.run { copy(limits = limits - packageName) })

    fun setOpens(packages: Collection<String>, times: Int) =
        save(current.value.run { copy(opens = opens + packages.associateWith { times }) })

    fun removeOpens(packageName: String) = save(current.value.run { copy(opens = opens - packageName) })

    /** A website that was removed. A schedule that is blocking now keeps it. */
    fun forget(name: String, now: Long = FocusClock.now()) = save(current.value.run {
        copy(
            groups = groups.map { it.copy(packages = it.packages - name) },
            weekly = weekly.map { if (it.runningUntil(now) != null) it else it.copy(packages = it.packages - name) }
        )
    })

    fun setPauses(packages: Set<String>, seconds: Int) = save(current.value.copy(pauses = packages, pauseSeconds = seconds))

    /**
     * Takes over a saved copy. A schedule that is blocking now stays as it is, and one from the copy that
     * would block right away comes switched off.
     */
    fun restore(copy: PlanData, now: Long = FocusClock.now()) {
        val running = current.value.weekly.filter { it.runningUntil(now) != null }
        val others = copy.weekly.filter { plan -> running.none { it.id == plan.id } }
        save(copy.copy(weekly = running + others.map { if (it.runningUntil(now) != null) it.copy(on = false) else it }))
    }

    fun weeklyRules(now: Long): List<BlockRule> = current.value.weekly.flatMap { plan ->
        plan.times(now).flatMap { (from, to) -> plan.packages.map { BlockRule(it, from, to, WEEKLY) } }
    }

    /** The guard notices these apps while accessibility is off. */
    fun watchesPauses(context: Context) = current.value.pauses.isNotEmpty() && hasUsageAccess(context) && !isAccessibilityEnabled(context)

    fun watchesLimits(context: Context) = current.value.run { limits.isNotEmpty() || opens.isNotEmpty() } && hasUsageAccess(context)

    /** Blocks every app whose time for today is used up, until midnight. */
    suspend fun applyLimits(context: Context) {
        val limits = current.value.limits
        val opens = current.value.opens
        if (limits.isEmpty() && opens.isEmpty() || !hasUsageAccess(context)) return
        val used = withContext(Dispatchers.IO) { UsageMeter.today(context) }
        val now = FocusClock.now()
        val day = dayKey(now)
        val opened = UsageMeter.opensSoFar()
        val usedUp = limits.filter { (pkg, minutes) -> (used[pkg] ?: 0L) >= minutes * 60_000L }.keys.map { it to LIMIT } +
                opens.filter { (pkg, times) -> (opened[pkg] ?: 0) > times }.keys.map { it to OPENS }
        usedUp.forEach { (pkg, why) ->
            val key = "$day|$pkg|$why"
            if (key in limitsApplied) return@forEach
            if (StrictLockManager.blockedUntil(pkg, now).let { it == null || it < nextMidnight(now) }) {
                // A day can last 25 hours when the clocks change; a block can't.
                val end = nextMidnight(now).coerceIn(now + 60_000L, now + 86_400_000L)
                StrictLockManager.addRules(context, listOf(pkg), now, end, why)
            }
            limitsApplied += key
        }
    }
}

internal fun dayKey(millis: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(millis)

internal fun nextMidnight(now: Long): Long =
    Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1) }.at(0)

internal fun midnight(now: Long): Long = Calendar.getInstance().apply { timeInMillis = now }.at(0)

internal fun writePlans(data: PlanData): String = JSONObject()
    .put("groups", JSONArray(data.groups.map {
        JSONObject().put("id", it.id).put("name", it.name).put("apps", JSONArray(it.packages))
    }))
    .put("weekly", JSONArray(data.weekly.map {
        JSONObject().put("id", it.id).put("name", it.name).put("apps", JSONArray(it.packages))
            .put("days", JSONArray(it.days)).put("start", it.start).put("end", it.end).put("on", it.on)
    }))
    .put("limits", JSONObject(data.limits.toMap<String, Any>()))
    .put("pauses", JSONArray(data.pauses)).put("pauseSeconds", data.pauseSeconds)
    .put("opens", JSONObject(data.opens.toMap<String, Any>()))
    .toString()

internal fun readPlans(json: String): PlanData {
    val all = JSONObject(json)
    fun objects(name: String) = all.optJSONArray(name)?.let { list -> (0 until list.length()).map { list.getJSONObject(it) } }.orEmpty()
    fun JSONObject.apps() = getJSONArray("apps").let { list -> (0 until list.length()).map { list.getString(it) }.toSet() }
    val limits = all.optJSONObject("limits")
    val opens = all.optJSONObject("opens")
    return PlanData(
        groups = objects("groups").map { AppGroup(it.getString("id"), it.getString("name"), it.apps()) },
        weekly = objects("weekly").map { plan ->
            val days = plan.getJSONArray("days")
            WeeklyPlan(
                plan.getString("id"), plan.getString("name"), plan.apps(),
                (0 until days.length()).map { days.getInt(it) }.toSet(),
                plan.getInt("start"), plan.getInt("end"), plan.getBoolean("on")
            )
        },
        limits = limits?.keys()?.asSequence()?.associateWith { limits.getInt(it) }.orEmpty(),
        pauses = all.optJSONArray("pauses")?.let { list -> (0 until list.length()).map { list.getString(it) }.toSet() }.orEmpty(),
        pauseSeconds = all.optInt("pauseSeconds", 10).coerceIn(5, 60),
        opens = opens?.keys()?.asSequence()?.associateWith { opens.getInt(it) }.orEmpty()
    )
}

/** Adds up how long each app was in front, from the phone's own record of apps opening and closing. */
internal class UsageCounter(private val dayStart: Long) {
    private val used = HashMap<String, Long>()
    private var open: String? = null
    private var openSince = 0L
    private val leftAt = HashMap<String, Long>()
    /** How often each app was opened today. A short look elsewhere doesn't count as leaving it. */
    val opens = HashMap<String, Int>()

    fun opened(packageName: String, at: Long) {
        if (open != packageName) {
            close(at)
            open = packageName
            val left = leftAt[packageName]
            if (at >= dayStart && (left == null || at - left > SHORT_BREAK_MS)) opens[packageName] = (opens[packageName] ?: 0) + 1
            openSince = maxOf(at, dayStart) // it can be open since yesterday
        }
    }

    fun closed(packageName: String, at: Long) {
        if (open == packageName) close(at)
    }

    /** Another app came to the front, or the screen went off. */
    fun close(at: Long) {
        open?.let {
            add(it, at - openSince)
            leftAt[it] = at
        }
        open = null
    }

    companion object {
        const val SHORT_BREAK_MS = 60_000L
    }

    private fun add(packageName: String, time: Long) {
        if (time > 0) used[packageName] = (used[packageName] ?: 0L) + time
    }

    fun total(now: Long): Map<String, Long> = HashMap(used).also { all ->
        open?.let { all[it] = (all[it] ?: 0L) + (now - openSince).coerceAtLeast(0L) }
    }
}

object UsageMeter {
    private var day = -1L
    private var last = 0L
    private var counter = UsageCounter(0L)

    /** Milliseconds each app was used today. Only reads what is new since the last time. */
    @Synchronized
    fun today(context: Context): Map<String, Long> {
        if (!hasUsageAccess(context)) return emptyMap()
        val now = System.currentTimeMillis()
        val start = midnight(now)
        if (start != day || last > now) {
            day = start
            last = start - LOOK_BACK // finds what was still open at midnight
            counter = UsageCounter(start)
        }
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(last + 1, now)
        val event = UsageEvents.Event()
        while (events != null && events.getNextEvent(event)) {
            @Suppress("DEPRECATION") // the same values as ACTIVITY_RESUMED and ACTIVITY_PAUSED
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> counter.opened(event.packageName, event.timeStamp)
                UsageEvents.Event.MOVE_TO_BACKGROUND -> counter.closed(event.packageName, event.timeStamp)
                SCREEN_OFF, SHUTDOWN -> counter.close(event.timeStamp)
            }
            last = maxOf(last, event.timeStamp)
        }
        return counter.total(now)
    }

    /** As of the last time [today] was read. */
    @Synchronized
    fun opensSoFar(): Map<String, Int> = HashMap(counter.opens)

    private const val LOOK_BACK = 6 * 3_600_000L
    private const val SCREEN_OFF = 16 // SCREEN_NON_INTERACTIVE, Android 9
    private const val SHUTDOWN = 26 // DEVICE_SHUTDOWN, Android 10
}

/** Counts how often blocked apps were opened, for the weekly report. */
object Attempts {
    private const val KEEP_DAYS = 14
    private var lastApp: String? = null
    private var lastAt = 0L

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_attempts", Context.MODE_PRIVATE)

    fun record(context: Context, packageName: String, now: Long = System.currentTimeMillis()) {
        // The block screen can open twice for one try.
        if (packageName == lastApp && now - lastAt in 0..3_000L) return
        lastApp = packageName
        lastAt = now
        val prefs = prefs(context)
        val key = "${dayKey(now)}|$packageName"
        val oldest = dayKey(daysBefore(now, KEEP_DAYS))
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).putInt("total", total(context) + 1)
            .apply { prefs.all.keys.filter { it.substringBefore('|') < oldest }.forEach { remove(it) } }
            .apply()
    }

    /** Ever. Before this was counted, it was what the last two weeks add up to. */
    fun total(context: Context): Int = prefs(context).run {
        if (contains("total")) getInt("total", 0) else all.values.sumOf { it as? Int ?: 0 }
    }

    fun report(context: Context, now: Long = System.currentTimeMillis()): WeekReport {
        val counts = prefs(context).all
        fun of(day: Long) = counts.filterKeys { it.startsWith(dayKey(day) + "|") }
            .map { (key, count) -> key.substringAfter('|') to (count as? Int ?: 0) }
        val days = (6 downTo 0).map { daysBefore(now, it) }
        val thisWeek = days.map { of(it) }
        return WeekReport(
            days = days,
            tries = thisWeek.map { day -> day.sumOf { it.second } },
            triesBefore = (7..13).sumOf { back -> of(daysBefore(now, back)).sumOf { it.second } },
            apps = thisWeek.flatten().groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
                .toList().sortedByDescending { it.second },
            minutes = days.sumOf { FocusStatsStore.minutesOn(context, it) },
            minutesBefore = (7..13).sumOf { FocusStatsStore.minutesOn(context, daysBefore(now, it)) }
        )
    }

    private fun daysBefore(now: Long, days: Int): Long =
        Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -days) }.timeInMillis
}

/** The last seven days, and the seven before them. */
data class WeekReport(
    val days: List<Long>, val tries: List<Int>, val triesBefore: Int,
    val apps: List<Pair<String, Int>>, val minutes: Int, val minutesBefore: Int
)
