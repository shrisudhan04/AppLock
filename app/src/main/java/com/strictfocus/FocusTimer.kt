package com.strictfocus

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The countdown. A running one is known by the moment it ends, counted from when the phone started,
 * so it goes on while the app is closed and doesn't change with the phone's clock.
 */
data class TimerState(
    val total: Long = 25 * 60_000L,
    /** When a running timer ends (elapsedRealtime), or null. */
    val endsAt: Long? = null,
    /** What is left of a paused timer, or null. */
    val pausedLeft: Long? = null,
    /** The apps that are blocked while it runs. Such a timer can't be paused, as the block goes on. */
    val blocked: Set<String> = emptySet()
) {
    fun left(now: Long) = when {
        endsAt != null -> (endsAt - now).coerceIn(0L, total)
        else -> pausedLeft ?: total
    }

    val isRunning get() = endsAt != null
    val isPaused get() = pausedLeft != null
    fun isOver(now: Long) = endsAt != null && endsAt <= now
}

/** Rounded up, so a timer of 5 minutes starts at 05:00 and is over at 00:00. */
internal fun timerSeconds(left: Long): Long = (left + 999L) / 1000L

/** "05:00", or "1:05:00" from an hour. */
internal fun timerText(left: Long): String {
    val seconds = timerSeconds(left)
    val minutes = "%02d:%02d".format(java.util.Locale.ROOT, seconds / 60 % 60, seconds % 60)
    return if (seconds >= 3600) "${seconds / 3600}:$minutes" else minutes
}

/** How the time of day is written. [is24] is null as long as nobody has chosen: then it goes by the phone. */
data class ClockFormat(val is24: Boolean? = null, val seconds: Boolean = true) {
    fun write() = "${is24 ?: "phone"} $seconds"

    companion object {
        fun read(text: String?): ClockFormat? {
            val (hours, seconds) = text?.split(" ")?.takeIf { it.size == 2 } ?: return null
            return ClockFormat(hours.toBooleanStrictOrNull(), seconds.toBooleanStrictOrNull() ?: return null)
        }
    }
}

object FocusTimer {
    const val SOURCE = "timer"
    const val MAX = 12 * 3_600_000L
    private const val RUNNING_CHANNEL = "timer_running"
    private const val DONE_CHANNEL = "timer_done"
    private const val RUNNING = 11
    private const val DONE = 12
    private const val RING_MS = 60_000L

    private lateinit var app: Context
    private val current = MutableStateFlow(TimerState())
    val state: StateFlow<TimerState> = current

    private val look = MutableStateFlow(ClockLook.Sky)
    val clockLook: StateFlow<ClockLook> = look
    private val wantsBlock = MutableStateFlow<Boolean?>(null)
    /** Whether the timer blocks apps too, or null as long as nobody has chosen. */
    val blocks: StateFlow<Boolean?> = wantsBlock
    private val own = MutableStateFlow(ClockStyle.START)
    val ownClock: StateFlow<ClockStyle> = own

    private val time = MutableStateFlow(false)
    /** The Timer page shows the time of day while nothing is counting down. */
    val showsTime: StateFlow<Boolean> = time
    private val format = MutableStateFlow(ClockFormat())
    val clockFormat: StateFlow<ClockFormat> = format

    private val prefs get() = app.getSharedPreferences("strictfocus_timer", Context.MODE_PRIVATE)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)

    fun init(context: Context) {
        app = context.applicationContext
        val total = prefs.getLong("total", 25 * 60_000L)
        val now = SystemClock.elapsedRealtime()
        // The count starts again when the phone restarts, so a timer from before is gone.
        val sameBoot = prefs.getInt("boot", -1) == bootCount()
        val end = prefs.getLong("ends_at", 0L).takeIf { it > 0L && sameBoot && it > now - RING_MS }
        current.value = TimerState(
            total, end, prefs.getLong("paused", 0L).takeIf { it > 0L && end == null },
            if (end == null) emptySet() else prefs.getStringSet("blocked", emptySet()).orEmpty().toSet()
        )
        look.value = ClockLook.entries.find { it.name == prefs.getString("look", null) } ?: ClockLook.Sky
        wantsBlock.value = if (prefs.contains("blocks")) prefs.getBoolean("blocks", false) else null
        own.value = ClockStyle.read(prefs.getString("own_clock", null)) ?: ClockStyle.START
        time.value = prefs.getBoolean("shows_time", false)
        format.value = ClockFormat.read(prefs.getString("clock_format", null)) ?: ClockFormat()
    }

    fun setClockFormat(next: ClockFormat) {
        format.value = next
        prefs.edit().putString("clock_format", next.write()).apply()
    }

    fun showTime(show: Boolean) {
        time.value = show
        prefs.edit().putBoolean("shows_time", show).apply()
    }

    internal fun bootCount() =
        android.provider.Settings.Global.getInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0)

    fun setBlocks(block: Boolean) {
        wantsBlock.value = block
        prefs.edit().putBoolean("blocks", block).apply()
    }

    fun setOwnClock(style: ClockStyle) {
        own.value = style
        prefs.edit().putString("own_clock", style.write()).apply()
    }

    fun chooseLook(choice: ClockLook) {
        look.value = choice
        prefs.edit().putString("look", choice.name).apply()
    }

    private fun set(next: TimerState) {
        current.value = next
        prefs.edit()
            .putLong("total", next.total)
            .putLong("ends_at", next.endsAt ?: 0L)
            .putLong("paused", next.pausedLeft ?: 0L)
            .putStringSet("blocked", next.blocked)
            .putInt("boot", bootCount())
            .apply()
        notifications.cancel(DONE)
        plan(next)
    }

    /** Sets the length. Only while it isn't counting. */
    fun setLength(millis: Long) {
        val before = current.value
        if (before.isRunning) return
        val next = TimerState(millis.coerceIn(0L, MAX))
        if (before.isPaused) return set(next)
        // Nothing is planned, so there is nothing to take back: the wheels call this for every number.
        current.value = next
        prefs.edit().putLong("total", next.total).apply()
    }

    fun start() {
        val timer = current.value
        val left = timer.pausedLeft ?: timer.total
        if (timer.isRunning || left <= 0L) return
        set(timer.copy(endsAt = SystemClock.elapsedRealtime() + left, pausedLeft = null))
    }

    /** Starts the timer, and blocks [packages] until it ends. The block stays when the timer is stopped. */
    suspend fun startBlocking(packages: Set<String>) {
        val timer = current.value
        if (timer.isRunning || timer.total <= 0L) return
        val now = FocusClock.now()
        StrictLockManager.add(app, packages.map { BlockRule(it, now, now + timer.total, SOURCE) })
        FocusStatsStore.recordPlannedSession(app, (timer.total / 60_000L).toInt(), packages.size)
        set(TimerState(timer.total, SystemClock.elapsedRealtime() + timer.total, blocked = packages))
    }

    fun pause() {
        val timer = current.value
        if (timer.blocked.isNotEmpty()) return
        val left = timer.left(SystemClock.elapsedRealtime())
        if (timer.isRunning && left > 0L) set(timer.copy(endsAt = null, pausedLeft = left))
    }

    /** Back to the full length; also stops the ringing. */
    fun reset() = set(TimerState(current.value.total))

    /** Stops the timer and the alarm together when it has run out. */
    internal fun ring() {
        val timer = current.value
        if (!timer.isOver(SystemClock.elapsedRealtime() + 1_500L)) {
            // The phone's clock was put forward, and the alarm goes by that: set it again.
            if (timer.isRunning) plan(timer)
            return
        }
        notifications.cancel(RUNNING)
        FocusWidget.update(app)
        ringNotice("Time's up", "${lengthText(current.value.total)} timer done.", TimerReceiver.STOP, untilStopped = true)
    }

    /** Rings once, or until it is stopped (a minute at most). */
    internal fun ringNotice(title: String, text: String, stop: String?, untilStopped: Boolean, tone: Tone = Tone.Green) {
        createChannels()
        notifications.notify(
            DONE,
            Notices.dress(
                app, DONE_CHANNEL, title, text, tone, R.drawable.ic_note_check,
                button = stop?.let { Notices.Button("Stop", action(it)) }
            )
                .setAutoCancel(!untilStopped)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(openApp())
                .apply { stop?.let { setDeleteIntent(action(it)) } }
                .setTimeoutAfter(if (untilStopped) RING_MS else 20_000L)
                .build()
                .apply { if (untilStopped) flags = flags or android.app.Notification.FLAG_INSISTENT }
        )
    }

    private fun plan(timer: TimerState) {
        if (timer.endsAt == null) clearNotices(TimerReceiver.RING)
        else planEnd(
            timer.left(SystemClock.elapsedRealtime()), TimerReceiver.RING, "Timer", "${lengthText(timer.total)} in total" +
                    if (timer.blocked.isEmpty()) "" else ", ${appCount(timer.blocked)} blocked", Tone.Teal
        )
    }

    /** Shows a running timer's notification again. */
    internal fun showAgain() {
        val timer = current.value
        if (timer.isRunning && !timer.isOver(SystemClock.elapsedRealtime())) plan(timer)
    }

    /** Takes back the alarm and every notification of the timer. */
    internal fun clearNotices(alarm: String) {
        app.getSystemService(AlarmManager::class.java).cancel(action(alarm))
        notifications.cancel(RUNNING)
        notifications.cancel(DONE)
        FocusWidget.update(app)
    }

    /** Sets the alarm for when this is over, and shows the time that is left. */
    internal fun planEnd(left: Long, alarm: String, title: String, text: String, tone: Tone) {
        val alarms = app.getSystemService(AlarmManager::class.java)
        val ring = action(alarm)
        FocusWidget.update(app)
        val end = System.currentTimeMillis() + left
        // An alarm clock alarm also comes on time while the phone sleeps.
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(end, openApp()), ring)
        } else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, ring)

        createChannels()
        notifications.notify(
            RUNNING,
            Notices.dress(app, RUNNING_CHANNEL, title, text, tone, R.drawable.ic_note_timer, left)
                .setOngoing(true)
                .setSilent(true)
                .setTimeoutAfter(left)
                .setContentIntent(openApp())
                .build()
        )
    }

    internal fun lengthText(millis: Long): String {
        val seconds = millis / 1000
        return listOf(seconds / 3600 to "h", seconds / 60 % 60 to "min", seconds % 60 to "sec")
            .filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }
    }

    private fun action(name: String) = PendingIntent.getBroadcast(
        app, 0, Intent(app, TimerReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun openApp() = PendingIntent.getActivity(
        app, 1,
        Intent(app, MainActivity::class.java).putExtra(MainActivity.OPEN_TIMER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun createChannels() = notifications.createNotificationChannels(
        listOf(
            NotificationChannel(RUNNING_CHANNEL, "Running timer", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shows the time left on your timer"; setShowBadge(false) },
            NotificationChannel(DONE_CHANNEL, "Timer done", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings when your timer is done"
                enableVibration(true)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                )
            }
        )
    )
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            RING -> FocusTimer.ring()
            STOP -> FocusTimer.reset()
            NEXT_PHASE -> FocusRounds.next()
            STOP_ROUNDS -> FocusRounds.stop()
        }
    }

    companion object {
        const val RING = "com.strictfocus.TIMER_RING"
        const val STOP = "com.strictfocus.TIMER_STOP"
        const val NEXT_PHASE = "com.strictfocus.NEXT_PHASE"
        const val STOP_ROUNDS = "com.strictfocus.STOP_ROUNDS"
    }
}
