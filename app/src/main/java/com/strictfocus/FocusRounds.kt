package com.strictfocus

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** [focus] and [rest] are minutes. The [packages] are blocked while focusing and open in the breaks. */
data class RoundSettings(
    val focus: Int = 25, val rest: Int = 5, val count: Int = 4, val packages: Set<String> = emptySet()
) {
    private val step get() = (focus + rest) * 60_000L
    val length get() = count * step - rest * 60_000L // no break after the last round

    /** Where the rounds are, [elapsed] after they started. */
    fun phaseAt(elapsed: Long): Phase {
        if (elapsed >= length) return Phase(count, isBreak = false, left = 0L, length = focus * 60_000L, isOver = true)
        val time = elapsed.coerceAtLeast(0L)
        val round = (time / step).toInt()
        val inRound = time % step
        val focusing = focus * 60_000L
        return if (inRound < focusing) Phase(round + 1, false, focusing - inRound, focusing, false)
        else Phase(round + 1, true, step - inRound, rest * 60_000L, false)
    }

    /** The blocks for all rounds. */
    fun rules(start: Long): List<BlockRule> = (0 until count).flatMap { round ->
        val from = start + round * step
        packages.map { BlockRule(it, from, from + focus * 60_000L, FocusRounds.SOURCE) }
    }
}

data class Phase(val round: Int, val isBreak: Boolean, val left: Long, val length: Long, val isOver: Boolean)

/** Focus, break, focus, break: rings at every change, and blocks apps only while focusing. */
object FocusRounds {
    const val SOURCE = "rounds"
    private const val EARLY_MS = 1_500L

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val chosen = MutableStateFlow(RoundSettings())
    val settings: StateFlow<RoundSettings> = chosen

    /** When the rounds started (elapsedRealtime), or null. */
    private val started = MutableStateFlow<Long?>(null)
    val startedAt: StateFlow<Long?> = started

    /** Whether the Timer page shows the rounds instead of the plain timer. */
    private val shown = MutableStateFlow(false)
    val isShown: StateFlow<Boolean> = shown

    private val prefs get() = app.getSharedPreferences("strictfocus_rounds", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        chosen.value = RoundSettings(
            prefs.getInt("focus", 25), prefs.getInt("rest", 5), prefs.getInt("count", 4),
            prefs.getStringSet("packages", emptySet()).orEmpty().toSet()
        )
        shown.value = prefs.getBoolean("shown", false)
        val start = prefs.getLong("started", -1L)
        if (start < 0L) return
        val elapsed = SystemClock.elapsedRealtime() - start
        if (prefs.getInt("boot", -1) == FocusTimer.bootCount() && elapsed in 0 until chosen.value.length + 60_000L) {
            started.value = start
        } else stop() // the phone restarted in the meantime
    }

    fun show(rounds: Boolean) {
        shown.value = rounds
        prefs.edit().putBoolean("shown", rounds).apply()
    }

    fun change(next: RoundSettings) {
        if (started.value != null) return
        chosen.value = next
        prefs.edit().putInt("focus", next.focus).putInt("rest", next.rest).putInt("count", next.count)
            .putStringSet("packages", next.packages).apply()
    }

    /** Starts the rounds of the Timer page, or those of a [session]. */
    suspend fun start(session: RoundSettings? = null) {
        if (started.value != null) return
        if (session != null) {
            val own = chosen.value
            change(session)
            prefs.edit().putBoolean("session", true).putInt("own_focus", own.focus).putInt("own_rest", own.rest)
                .putInt("own_count", own.count).putStringSet("own_packages", own.packages).apply()
        }
        val rounds = chosen.value
        if (rounds.packages.isNotEmpty()) {
            StrictLockManager.add(app, rounds.rules(FocusClock.now()))
            // Each round on its own, so those that are stopped can be taken back.
            val wall = System.currentTimeMillis()
            val starts = (0 until rounds.count).map { wall + it * (rounds.focus + rounds.rest) * 60_000L }
            starts.forEachIndexed { i, from ->
                FocusStatsStore.recordPlannedSession(app, rounds.focus, rounds.packages.size, isNew = i == 0, from = from)
            }
            prefs.edit().putString("round_starts", starts.joinToString(",")).apply()
        }
        val now = SystemClock.elapsedRealtime()
        started.value = now
        prefs.edit().putLong("started", now).putInt("boot", FocusTimer.bootCount()).apply()
        plan(rounds.phaseAt(0L))
    }

    /** Stops the clock and the rounds that haven't begun. A block that is running goes on until its end. */
    fun stop() {
        val later = prefs.getString("round_starts", null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
            .filter { it > System.currentTimeMillis() + 1_000L }
        if (later.isNotEmpty()) {
            FocusStatsStore.takeBack(app, later.size * chosen.value.focus)
            Rewards.forget(app, later.toSet())
        }
        prefs.edit().remove("round_starts").apply()
        started.value = null
        prefs.edit().remove("started").apply()
        if (prefs.getBoolean("session", false)) {
            prefs.edit().remove("session").apply()
            change(
                RoundSettings(
                    prefs.getInt("own_focus", 25), prefs.getInt("own_rest", 5), prefs.getInt("own_count", 4),
                    prefs.getStringSet("own_packages", emptySet()).orEmpty().toSet()
                )
            )
        }
        FocusTimer.clearNotices(TimerReceiver.NEXT_PHASE)
        scope.launch { StrictLockManager.cancelUpcoming(app, SOURCE) }
    }

    fun phase(now: Long = SystemClock.elapsedRealtime()): Phase? = started.value?.let { chosen.value.phaseAt(now - it) }

    /** Called by the alarm at the end of every phase. */
    internal fun next() {
        val now = SystemClock.elapsedRealtime()
        if (now + EARLY_MS < prefs.getLong("phase_ends", 0L)) {
            // The phone's clock was put forward, and the alarm goes by that: set it again.
            phase(now)?.let { plan(it) }
            return
        }
        // The alarm can come a moment early.
        val phase = phase(now + EARLY_MS)?.let { it.copy(left = it.left + EARLY_MS) } ?: return
        val rounds = chosen.value
        when {
            phase.isOver -> {
                FocusTimer.clearNotices(TimerReceiver.NEXT_PHASE)
                FocusTimer.ringNotice(
                    "All ${rounds.count} rounds done", "${FocusTimer.lengthText(rounds.count * rounds.focus * 60_000L)} of focus.",
                    TimerReceiver.STOP_ROUNDS, untilStopped = true
                )
                return
            }
            phase.isBreak -> FocusTimer.ringNotice(
                "Time for a break", "${rounds.rest} min, then round ${phase.round + 1} of ${rounds.count}.", null, untilStopped = false, Tone.Orange
            )
            else -> FocusTimer.ringNotice(
                "Back to focus", "Round ${phase.round} of ${rounds.count}, ${rounds.focus} min.", null, untilStopped = false, Tone.Purple
            )
        }
        plan(phase)
    }

    private fun plan(phase: Phase) {
        prefs.edit().putLong("phase_ends", SystemClock.elapsedRealtime() + phase.left).apply()
        val title = if (phase.isBreak) "Break" else "Focus round ${phase.round} of ${chosen.value.count}"
        FocusTimer.planEnd(phase.left, TimerReceiver.NEXT_PHASE, title, FocusTimer.lengthText(phase.length), if (phase.isBreak) Tone.Orange else Tone.Purple)
    }

    /** Shows the notification of running rounds again. */
    internal fun showAgain() {
        phase()?.takeIf { !it.isOver }?.let { plan(it) }
    }
}
