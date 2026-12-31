package com.strictfocus

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

enum class HabitKind(val label: String) { Tick("Tick"), Count("Count"), Focus("Focus time") }

enum class HabitUnit(val label: String, val one: String, val many: String, val step: Int) {
    Times("Times", "time", "times", 1), Glasses("Glasses", "glass", "glasses", 1), Minutes("Minutes", "min", "min", 5), Pages("Pages", "page", "pages", 1)
}

enum class HabitIcon(val label: String, val image: ImageVector) {
    Water("Water", Lucide.Droplet), Walk("Walk", Lucide.Footprints), Read("Read", Lucide.BookOpen), Sleep("Sleep", Lucide.Moon), Sport("Sport", Lucide.Dumbbell),
    Breathe("Breathe", Lucide.Wind), Heart("Heart", Lucide.Heart), Calm("Calm", Lucide.Leaf), Write("Write", Lucide.Pencil), Home("Home", Lucide.House),
    Work("Work", Lucide.Briefcase), Focus("Focus", Lucide.Sun)
}

/** Something to do on the [days] of the week (1 is Sunday). [amount] is how much makes a day done, minutes for focus time. [remind] is minutes since midnight. */
internal data class Habit(
    val id: String, val name: String, val icon: HabitIcon, val tone: Tone, val kind: HabitKind = HabitKind.Tick, val amount: Int = 1,
    val unit: HabitUnit = HabitUnit.Times, val days: Set<Int> = (1..7).toSet(), val remind: Int? = null, val made: String = dayKey(System.currentTimeMillis())
) {
    fun amountText(count: Int = amount): String = when {
        kind == HabitKind.Focus -> hoursText(count)
        kind == HabitKind.Tick -> "Once"
        else -> "$count ${if (count == 1) unit.one else unit.many}"
    }

    /** Such as 3 of 6 glasses. */
    fun progressText(mark: HabitMark): String = if (kind == HabitKind.Count) "${mark.count} of ${amountText(mark.goal)}" else "${amountText(mark.count)} of ${amountText(mark.goal)}"
}

/** What was done on a day, and how much was needed then: a new amount doesn't change the days before. */
internal data class HabitMark(val count: Int, val goal: Int) {
    val done get() = count >= goal
}

/** A month of a habit so far: [of] is on how many days it was due. */
internal class HabitMonth(val done: Int, val of: Int)

internal data class HabitData(val habits: List<Habit> = emptyList(), val marks: Map<String, Map<String, HabitMark>> = emptyMap()) {
    fun mark(habit: Habit, day: String): HabitMark = marks[habit.id]?.get(day) ?: HabitMark(0, habit.amount)
    fun isDone(habit: Habit, day: String) = marks[habit.id]?.get(day)?.done == true

    /** The day it began: when it was made, or an earlier day that was filled in. */
    fun start(habit: Habit): String = minOf(habit.made, marks[habit.id]?.filterValues { it.count > 0 }?.keys?.minOrNull() ?: habit.made)

    /** Days in a row until [today]. Today counts once it is done, and a day off neither counts nor breaks it. */
    fun streak(habit: Habit, today: Calendar): Int {
        val day = today.clone() as Calendar
        val first = start(habit)
        var row = 0
        if (!isDone(habit, dayKey(day.timeInMillis))) day.add(Calendar.DAY_OF_YEAR, -1)
        while (true) {
            val key = dayKey(day.timeInMillis)
            if (key < first) return row
            if (isDone(habit, key)) row++ else if (day.get(Calendar.DAY_OF_WEEK) in habit.days) return row
            day.add(Calendar.DAY_OF_YEAR, -1)
        }
    }

    fun best(habit: Habit, today: Calendar): Int {
        val day = dayOf(start(habit)) ?: return 0
        val last = dayKey(today.timeInMillis)
        var row = 0
        var best = 0
        while (dayKey(day.timeInMillis) <= last) {
            if (isDone(habit, dayKey(day.timeInMillis))) row++ else if (day.get(Calendar.DAY_OF_WEEK) in habit.days && dayKey(day.timeInMillis) != last) row = 0
            best = maxOf(best, row)
            day.add(Calendar.DAY_OF_YEAR, 1)
        }
        return best
    }

    /** [month] is any day in it. */
    fun month(habit: Habit, month: Calendar, today: Calendar): HabitMonth {
        val last = dayKey(today.timeInMillis)
        val first = start(habit)
        var done = 0
        var of = 0
        daysOf(month).forEach { day ->
            val key = dayKey(day.timeInMillis)
            if (key > last || key < first) return@forEach
            val isDone = isDone(habit, key)
            if (isDone) done++
            if (isDone || day.get(Calendar.DAY_OF_WEEK) in habit.days) of++
        }
        return HabitMonth(done, of)
    }

    /** The habits that are due on this day. */
    fun due(today: Calendar) = habits.filter { today.get(Calendar.DAY_OF_WEEK) in it.days }
}

internal fun dayOf(key: String): Calendar? = runCatching { SimpleDateFormat("yyyyMMdd", Locale.US).parse(key) }.getOrNull()
    ?.let { Calendar.getInstance().apply { time = it; set(Calendar.HOUR_OF_DAY, 12) } } // noon, so a change of the clock never skips a day

/** Every day of the month that [month] is in. */
internal fun daysOf(month: Calendar): List<Calendar> = (1..month.getActualMaximum(Calendar.DAY_OF_MONTH)).map { n ->
    (month.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, n) }
}

internal object Habits {
    private var app: Context? = null
    private val current = MutableStateFlow(HabitData())
    val data: StateFlow<HabitData> = current
    private const val CHANNEL = "habits"

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_habits", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        current.value = prefs(context).getString("data", null)?.let { runCatching { readHabits(JSONObject(it)) }.getOrNull() } ?: HabitData()
        syncFocus()
        plan()
    }

    fun find(id: String?) = current.value.habits.find { it.id == id }

    fun save(habit: Habit, now: Long = System.currentTimeMillis()) {
        val old = current.value
        val today = dayKey(now)
        val marks = old.marks[habit.id].orEmpty()
        store(HabitData(
            if (old.habits.any { it.id == habit.id }) old.habits.map { if (it.id == habit.id) habit else it } else old.habits + habit,
            // Today follows the new amount, the days before keep theirs.
            marks[today]?.let { old.marks + (habit.id to marks + (today to it.copy(goal = habit.amount))) } ?: old.marks
        ))
        syncFocus(now)
        plan(now)
    }

    fun remove(id: String) {
        val habit = find(id) ?: return
        clearNote(id)
        alarms()?.cancel(remindAt(habit, 0L))
        store(HabitData(current.value.habits - habit, current.value.marks - id))
    }

    /** How much of it was done on a day; nothing takes the day off the list. */
    fun set(id: String, day: String, count: Int) {
        val habit = find(id) ?: return
        val marks = current.value.marks[id].orEmpty()
        val goal = marks[day]?.goal ?: habit.amount
        val next = if (count <= 0) marks - day else marks + (day to HabitMark(count.coerceAtMost(9_999), goal))
        store(current.value.copy(marks = current.value.marks + (id to next)))
        if (next[day]?.done == true && day == dayKey(System.currentTimeMillis())) clearNote(id)
    }

    /** One tap: the next step, and back to nothing once it is full. */
    fun tap(id: String, day: String) {
        val habit = find(id)?.takeIf { it.kind != HabitKind.Focus } ?: return
        val mark = current.value.mark(habit, day)
        set(id, day, if (mark.done) 0 else if (habit.kind == HabitKind.Tick) mark.goal else minOf(mark.count + habit.unit.step, mark.goal))
    }

    fun finish(id: String, day: String) {
        val habit = find(id)?.takeIf { it.kind != HabitKind.Focus } ?: return
        val mark = current.value.mark(habit, day)
        if (!mark.done) set(id, day, mark.goal)
        clearNote(id)
    }

    /** Fills in the focus habits with the time blocks ran. */
    fun syncFocus(now: Long = System.currentTimeMillis()) {
        val context = app ?: return
        val old = current.value
        val focus = old.habits.filter { it.kind == HabitKind.Focus }
        if (focus.isEmpty()) return
        val minutes = Rewards.minutesByDay(context, now)
        var marks = old.marks
        focus.forEach { habit ->
            val own = marks[habit.id].orEmpty()
            val more = minutes.filter { (day, count) -> day >= habit.made && count > (own[day]?.count ?: 0) }
            if (more.isNotEmpty()) marks = marks + (habit.id to own + more.mapValues { (day, count) -> HabitMark(count, own[day]?.goal ?: habit.amount) })
        }
        if (marks != old.marks) store(old.copy(marks = marks))
    }

    fun write(): JSONObject? = current.value.takeIf { it.habits.isNotEmpty() }?.let { writeHabits(it) }

    fun restore(copy: JSONObject) {
        val next = readHabits(copy)
        current.value.habits.forEach { alarms()?.cancel(remindAt(it, 0L)); clearNote(it.id) }
        store(next)
        syncFocus()
        plan()
    }

    private fun store(next: HabitData) {
        current.value = next
        app?.let { prefs(it).edit().putString("data", writeHabits(next).toString()).apply() }
    }

    // Reminders

    private fun alarms() = app?.getSystemService(AlarmManager::class.java)
    private fun link(id: String, day: String = "") = Uri.Builder().scheme("fokus").authority("habit").appendPath(id).appendPath(day).build()

    private fun remindAt(habit: Habit, at: Long): PendingIntent = PendingIntent.getBroadcast(
        app, 0, Intent(app, HabitReceiver::class.java).setAction(HabitReceiver.REMIND).setData(link(habit.id)).putExtra(HabitReceiver.AT, at),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** When the next reminder comes, or null without one. */
    internal fun nextReminder(habit: Habit, now: Long): Long? {
        val minute = habit.remind ?: return null
        return (0..7).firstNotNullOfOrNull { ahead ->
            val at = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, ahead)
                set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            at.timeInMillis.takeIf { it > now && at.get(Calendar.DAY_OF_WEEK) in habit.days }
        }
    }

    /** Sets the next alarm of every habit. */
    fun plan(now: Long = System.currentTimeMillis()) {
        val alarms = alarms() ?: return
        current.value.habits.forEach { habit ->
            val at = nextReminder(habit, now)
            val alarm = remindAt(habit, at ?: 0L)
            if (at == null) alarms.cancel(alarm)
            else if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        }
    }

    /** The alarm came: says so, unless it is done or its day is over. */
    internal fun remind(id: String?, at: Long, now: Long = System.currentTimeMillis()) {
        syncFocus(now)
        val habit = find(id)
        val day = dayKey(now)
        if (habit?.remind != null && dayKey(at) == day && !current.value.isDone(habit, day)) show(habit, day, now)
        plan(now)
    }

    private fun show(habit: Habit, day: String, now: Long) {
        val context = app ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Habits", NotificationManager.IMPORTANCE_HIGH).apply { description = "Reminds you of a habit at the time you chose" }
        )
        val mark = current.value.mark(habit, day)
        val row = current.value.streak(habit, Calendar.getInstance().apply { timeInMillis = now })
        val text = when {
            mark.count > 0 -> "${habit.progressText(mark)} so far"
            row > 1 -> "$row days in a row. Keep it going."
            habit.kind == HabitKind.Tick -> "Time for it today."
            else -> "${habit.amountText()} today"
        }
        val open = PendingIntent.getActivity(
            context, 2, Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_TODAY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // An activity, as some phones drop what is sent to an app they closed.
        val done = PendingIntent.getActivity(
            context, 0, Intent(context, HabitDoneActivity::class.java).setData(link(habit.id, day)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        manager.notify(
            habit.id, NOTE,
            Notices.dress(context, CHANNEL, habit.name, text, Tone.Blue, R.drawable.ic_stat_strictfocus, button = if (habit.kind == HabitKind.Focus) null else Notices.Button("Done", done))
                .setAutoCancel(true).setContentIntent(open).build()
        )
    }

    private fun clearNote(id: String) {
        app?.getSystemService(NotificationManager::class.java)?.cancel(id, NOTE)
    }

    private const val NOTE = 71
}

/** Brings the reminders, and sets them again when the phone's clock changes. */
class HabitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            REMIND -> Habits.remind(intent.data?.pathSegments?.firstOrNull(), intent.getLongExtra(AT, 0L))
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Habits.plan()
        }
    }

    companion object {
        const val REMIND = "com.strictfocus.HABIT_REMIND"
        const val AT = "at"
    }
}

/** Invisible: the Done button of a reminder. It counts for the day the reminder came. */
class HabitDoneActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (id, day) = intent.data?.pathSegments?.takeIf { it.size == 2 } ?: listOf("", "")
        Habits.find(id)?.let {
            Habits.finish(id, day)
            Toast.makeText(this, "${it.name}: done", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}

internal fun writeHabits(data: HabitData): JSONObject = JSONObject()
    .put("habits", JSONArray(data.habits.map {
        JSONObject().put("id", it.id).put("name", it.name).put("icon", it.icon.name).put("tone", it.tone.name).put("kind", it.kind.name).put("amount", it.amount)
            .put("unit", it.unit.name).put("days", JSONArray(it.days)).put("remind", it.remind ?: -1).put("made", it.made)
    }))
    .put("marks", JSONObject().apply {
        data.marks.forEach { (id, days) -> put(id, JSONObject().apply { days.forEach { (day, mark) -> put(day, "${mark.count}/${mark.goal}") } }) }
    })

internal fun readHabits(all: JSONObject): HabitData {
    val list = all.getJSONArray("habits")
    val habits = (0 until list.length()).map { list.getJSONObject(it) }.map { one ->
        val days = one.getJSONArray("days")
        Habit(
            one.getString("id"), one.getString("name").take(40), HabitIcon.valueOf(one.getString("icon")), Tone.valueOf(one.getString("tone")), HabitKind.valueOf(one.getString("kind")),
            one.getInt("amount").coerceIn(1, 1439), HabitUnit.valueOf(one.getString("unit")), (0 until days.length()).map { days.getInt(it) }.filter { it in 1..7 }.toSet(),
            one.getInt("remind").takeIf { it in 0..1439 }, one.getString("made")
        )
    }.distinctBy { it.id }
    val marks = all.getJSONObject("marks")
    return HabitData(habits, habits.mapNotNull { habit ->
        val days = marks.optJSONObject(habit.id) ?: return@mapNotNull null
        habit.id to days.keys().asSequence().filter { it.length == 8 }.associateWith { day ->
            days.getString(day).split('/').let { HabitMark(it[0].toInt(), it[1].toInt().coerceAtLeast(1)) }
        }
    }.toMap())
}
