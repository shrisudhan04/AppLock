package com.strictfocus

import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.min
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.widget.Toast
import androidx.compose.ui.unit.em
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The time of day for the clock: "7:05:09", or "19:05" with 24 hours and no seconds. */
internal fun clockText(millis: Long, is24: Boolean, seconds: Boolean = true): String =
    java.text.SimpleDateFormat((if (is24) "HH:mm" else "h:mm") + (if (seconds) ":ss" else ""), java.util.Locale.ROOT).format(millis)

/** Stands with it, as a clock has no letters: "PM, Monday 28 December". */
internal fun clockNote(millis: Long, is24: Boolean): String = java.text.SimpleDateFormat(if (is24) "EEEE d MMMM" else "a, EEEE d MMMM", java.util.Locale.getDefault()).format(millis)

private enum class Mode { Timer, Rounds, Time }

/** What the clock shows: the plain timer, the focus rounds, or the [time] of day. */
private data class ClockNow(
    val left: Long, val total: Long, val isRunning: Boolean, val isPaused: Boolean, val isRounds: Boolean, val note: String?,
    val blocked: Int = 0, val time: Long? = null, val text: String = timerText(left), val says: String = "$text left"
) {
    val isOver get() = isRunning && left <= 0L
    val isIdle get() = !isRunning && !isPaused
    val isTime get() = time != null
    /** What is left, or for the time of day how much of the minute has passed. */
    val part get() = if (time != null) time / 1000 % 60 / 60f else if (total > 0) left.toFloat() / total else 0f
}

/** Goes on while it is on screen. */
@Composable
private fun clockNow(): ClockNow {
    val timer by FocusTimer.state.collectAsState()
    val rounds by FocusRounds.settings.collectAsState()
    val started by FocusRounds.startedAt.collectAsState()
    val showRounds by FocusRounds.isShown.collectAsState()
    val showsTime by FocusTimer.showsTime.collectAsState()
    val format by FocusTimer.clockFormat.collectAsState()
    val is24 = format.is24 ?: android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    var now by remember(timer, started, showsTime) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    val since = started
    val clock = when {
        since != null -> rounds.phaseAt(now - since).let {
            val note = when {
                it.isOver -> "All ${rounds.count} rounds done"
                it.isBreak -> "Break, then round ${it.round + 1} of ${rounds.count}"
                else -> "Focus round ${it.round} of ${rounds.count}"
            }
            ClockNow(it.left, it.length, isRunning = true, isPaused = false, isRounds = true, note = note)
        }
        // Read again whenever [now] changes, every second. The phone's own clock, which a countdown never goes by.
        showsTime && !timer.isRunning && !timer.isPaused -> remember(now, is24) { System.currentTimeMillis() }.let {
            ClockNow(
                0L, 0L, isRunning = false, isPaused = false, isRounds = false, note = clockNote(it, is24), time = it, text = clockText(it, is24, format.seconds),
                says = "It is " + java.text.SimpleDateFormat(if (is24) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(it)
            )
        }
        showRounds && !timer.isRunning && !timer.isPaused ->
            ClockNow(rounds.focus * 60_000L, rounds.focus * 60_000L, isRunning = false, isPaused = false, isRounds = true, note = null)
        else -> ClockNow(timer.left(now), timer.total, timer.isRunning, timer.isPaused, isRounds = false, note = null, blocked = timer.blocked.size)
    }
    val latest by rememberUpdatedState(clock)
    LaunchedEffect(timer, started, showsTime) {
        while (latest.isTime || latest.isRunning && !latest.isOver) {
            // Wakes up just when the next second starts.
            delay(if (latest.isTime) 1000 - System.currentTimeMillis() % 1000 else (latest.left - 1) % 1000 + 1)
            now = SystemClock.elapsedRealtime()
            withFrameNanos { }
        }
    }
    return clock
}

@Composable
fun TimerTab(isDark: Boolean, apps: List<InstalledApp>, selected: Set<String>, onSelect: (Set<String>) -> Unit) {
    // Apps that were removed from the phone don't count.
    // An app that is blocked already can't be added to the timer.
    val blocked = rememberBlockedNow()
    val chosen = remember(apps, selected, blocked) { apps.map { it.packageName }.filter { it in selected && it !in blocked }.toSet() }
    val context = LocalContext.current
    val timer by FocusTimer.state.collectAsState()
    val look by FocusTimer.clockLook.collectAsState()
    val own by FocusTimer.ownClock.collectAsState()
    val clock = clockNow()
    // Until it is chosen: apps that are ticked are blocked, as they are on the Focus page.
    val wants by FocusTimer.blocks.collectAsState()
    val blocks = wants ?: chosen.isNotEmpty()
    var choosing by remember { mutableStateOf(false) }
    val choose = { picked: Set<String> -> onSelect(picked + (selected intersect blocked.keys)) }
    if (choosing) AppPicker(isDark, apps, chosen, blocked, onDismiss = { choosing = false }) {
        choosing = false
        choose(it)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TimerCard(isDark, Modifier.slideIn(0)) {
            if (clock.isIdle) {
                Segmented(
                    isDark, listOf(Segment(Mode.Timer, "Timer"), Segment(Mode.Rounds, "Rounds"), Segment(Mode.Time, "Clock")),
                    if (clock.isTime) Mode.Time else if (clock.isRounds) Mode.Rounds else Mode.Timer, fill = true
                ) {
                    FocusTimer.showTime(it == Mode.Time)
                    if (it != Mode.Time) FocusRounds.show(it == Mode.Rounds)
                }
                Spacer(Modifier.height(12.dp))
            }
            if (look != ClockLook.Sky) Box {
                ClockFace(
                    look, isDark, clock.text, clock.part,
                    Modifier.fillMaxWidth().height(if (look == ClockLook.Ring) 240.dp else 190.dp)
                        .clip(RoundedCornerShape(24.dp)).border(1.dp, lineColor(isDark), RoundedCornerShape(24.dp)), says = clock.says
                )
                FullButton(isDark, look.ink(isDark, own), Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (clock.isOver) Confetti(isDark, Modifier.matchParentSize())
            }
            if (clock.isRounds) {
                Spacer(Modifier.height(12.dp))
                RoundsLine(isDark, clock.note, clock.left)
            }
            if (clock.blocked > 0 && clock.isRunning && !clock.isOver) {
                Spacer(Modifier.height(12.dp))
                BlockedNote(isDark, clock)
            }
            Spacer(Modifier.height(14.dp))
            if (clock.isTime) {
                Text(clock.note.orEmpty(), Modifier.fillMaxWidth(), color = mutedColor(isDark), fontSize = 15.sp, fontFamily = UiFont, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                OneButton(isDark, "Show on the full screen", ButtonKind.Primary, Modifier.fillMaxWidth(), icon = Lucide.Maximize) {
                    context.startActivity(Intent(context, ClockActivity::class.java))
                }
            } else if (clock.isIdle && !clock.isRounds) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        RowTitle(isDark, "Block apps too")
                        Note(isDark, if (blocks) "Closes them until the timer ends" else "Just a timer")
                    }
                    OneSwitch(isDark, blocks, "Block apps") { FocusTimer.setBlocks(it) }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (!clock.isTime) TimerButtons(isDark, clock, if (blocks) chosen else emptySet(), onChoose = if (blocks) ({ choosing = true }) else null)
        }

        if (clock.isIdle && clock.isRounds) RoundsCard(isDark, apps)
        if (clock.isIdle && !clock.isRounds && !clock.isTime && blocks) TimerCard(isDark, Modifier.slideIn(1)) {
            CardTitle(isDark, "Block apps while it runs", Lucide.Lock, Tone.Orange)
            Spacer(Modifier.height(12.dp))
            AppsButton(isDark, apps, chosen, "No apps selected", blocked) { choose(it) }
            Spacer(Modifier.height(8.dp))
            Note(
                isDark, if (chosen.isEmpty()) "Select apps to block them until the timer ends."
                else "The same apps as on the Focus page. You're asked before anything is blocked."
            )
        }
        if (clock.isIdle && !clock.isRounds && !clock.isTime) TimerCard(isDark, Modifier.slideIn(1)) {
            CardTitle(isDark, "Set the time", Lucide.Clock, Tone.Blue)
            Spacer(Modifier.height(12.dp))
            LengthFields(isDark, timer.total)
            Spacer(Modifier.height(12.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(5, 10, 15, 25, 45, 60).forEach { minutes ->
                    FilterButton(isDark, if (minutes == 60) "1 hour" else "$minutes min", timer.total == minutes * 60_000L) {
                        FocusTimer.setLength(minutes * 60_000L)
                    }
                }
            }
        }

        if (clock.isTime) TimerCard(isDark, Modifier.slideIn(1)) {
            val format by FocusTimer.clockFormat.collectAsState()
            CardTitle(isDark, "Time format", Lucide.Clock, Tone.Blue)
            Spacer(Modifier.height(12.dp))
            Segmented(
                isDark, listOf(Segment(false, "12 hours"), Segment(true, "24 hours")),
                format.is24 ?: android.text.format.DateFormat.is24HourFormat(context), fill = true
            ) { FocusTimer.setClockFormat(format.copy(is24 = it)) }
            Spacer(Modifier.height(10.dp))
            Segmented(isDark, listOf(Segment(true, "HH:MM:SS"), Segment(false, "HH:MM")), format.seconds, fill = true) { FocusTimer.setClockFormat(format.copy(seconds = it)) }
        }

        TimerCard(isDark, Modifier.slideIn(2)) {
            CardTitle(isDark, "Clock theme", Lucide.Palette, Tone.Purple)
            Spacer(Modifier.height(12.dp))
            var changing by remember { mutableStateOf(false) }
            (ClockLook.entries - ClockLook.Own).chunked(2).forEachIndexed { i, pair ->
                if (i > 0) Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { choice -> LookTile(isDark, choice, choice == look, Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            LookTile(isDark, ClockLook.Own, look == ClockLook.Own, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OneButton(isDark, "Choose colors and font", ButtonKind.Secondary, Modifier.fillMaxWidth(), icon = Lucide.Palette) { changing = true }
            if (changing) OwnClockDialog(isDark, own, { changing = false }) {
                FocusTimer.setOwnClock(it)
                FocusTimer.chooseLook(ClockLook.Own)
                changing = false
            }
        }
    }
}

/** The sky over the timer. With the Day sky clock the time stands in the sun; the other clocks stand below it. */
@Composable
internal fun TimerHead(isDark: Boolean) {
    val look by FocusTimer.clockLook.collectAsState()
    if (look != ClockLook.Sky) return SkyHeader(isDark, Hour.Morning, "Timer")
    val clock = clockNow()
    val sky = skyOf(isDark, Hour.Morning)
    val ground = backgroundColor(isDark)
    val rise = rememberGrow()
    val left by animateFloatAsState(clock.part, tween(900, easing = LinearEasing), label = "left")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val step = min(landStep(maxWidth), androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp / 440f)
        val head = statusHeight() + 20.dp + 40.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        // From the ground up: the hills, a little sky, and the sun with its dots.
        Box(Modifier.fillMaxWidth().height(head + step * 204).clipToBounds().drawBehind {
            val one = step.toPx()
            air(sky)
            sunClock(sky, Offset(size.width / 2, size.height - (131 - 40 * (1f - rise.value)) * one), 62 * one, left)
            land(sky, ground, size.height, one)
        }) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = statusHeight() + 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Timer", color = mainTextColor(isDark), fontSize = 26.sp, lineHeight = 1.15.em, letterSpacing = (-0.02).em, fontFamily = UiFont,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                FullButton(isDark, mainTextColor(isDark), Modifier)
            }
            val text = clock.text
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = step * (131 - 62)).size(step * 124).clearAndSetSemantics { contentDescription = clock.says }, Alignment.Center
            ) { ClockDigits(text, step * (if (text.length > 5) 24 else 34), ClockFont.Thin, onSunColor(isDark), sky.sun) }
            if (clock.isOver) Confetti(isDark, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun FullButton(isDark: Boolean, tint: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    val context = LocalContext.current
    OneIconButton(isDark, Lucide.Maximize, "Show the clock on the full screen", modifier, 18.dp, tint) { context.startActivity(Intent(context, ClockActivity::class.java)) }
}

/** One bar for every round and break: done, running and still to come. */
@Composable
private fun RoundsLine(isDark: Boolean, note: String?, left: Long) {
    val rounds by FocusRounds.settings.collectAsState()
    val phase = remember(left, note) { FocusRounds.phase() } // [left] changes every second, and the bar with it
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(rounds.count) { i ->
            val past = phase != null && (phase.isOver || phase.round > i + 1 || (phase.round == i + 1 && phase.isBreak))
            val here = phase != null && !phase.isOver && phase.round == i + 1
            val part = phase?.let { 1f - it.left.toFloat() / it.length } ?: 0f
            RoundBar(isDark, rounds.focus.toFloat(), past, if (here && !phase!!.isBreak) part else null)
            if (i < rounds.count - 1) RoundBar(
                isDark, rounds.rest.toFloat(), phase != null && (phase.isOver || phase.round > i + 1),
                if (here && phase!!.isBreak) part else null
            )
        }
    }
    if (note != null) {
        Spacer(Modifier.height(8.dp))
        Note(isDark, note)
        if (phase != null && !phase.isOver && !phase.isBreak && rounds.packages.isNotEmpty()) {
            Note(isDark, "${appCount(rounds.packages)} blocked until this round ends, even if you stop the clock.")
        }
    }
}

@Composable
private fun RowScope.RoundBar(isDark: Boolean, weight: Float, done: Boolean, running: Float?) {
    val shape = androidx.compose.foundation.shape.CircleShape
    val fill by animateColorAsState(
        when {
            running != null -> fieldColor(isDark)
            done -> sunColor(isDark)
            else -> raisedColor(isDark)
        }, tween(300), label = "round"
    )
    Box(Modifier.weight(weight).height(8.dp).clip(shape).background(fill)) {
        // The running part fills up while it goes on.
        if (running != null) Box(
            Modifier.fillMaxHeight().fillMaxWidth(running.coerceIn(0.04f, 1f)).clip(shape).background(sunColor(isDark))
        )
    }
}

@Composable
private fun RoundsCard(isDark: Boolean, apps: List<InstalledApp>) = TimerCard(isDark, Modifier.slideIn(1)) {
    val rounds by FocusRounds.settings.collectAsState()
    CardTitle(isDark, "Set the rounds", Lucide.Repeat, Tone.Teal)
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NumberField(isDark, "Focus min", rounds.focus.toLong(), 90, Modifier.weight(1f), min = 1) { FocusRounds.change(rounds.copy(focus = it.toInt())) }
        NumberField(isDark, "Break min", rounds.rest.toLong(), 60, Modifier.weight(1f), min = 1) { FocusRounds.change(rounds.copy(rest = it.toInt())) }
        NumberField(isDark, "Rounds", rounds.count.toLong(), 12, Modifier.weight(1f), min = 1) { FocusRounds.change(rounds.copy(count = it.toInt())) }
    }
    Spacer(Modifier.height(12.dp))
    AppsButton(isDark, apps, rounds.packages, "No apps blocked") { FocusRounds.change(rounds.copy(packages = it)) }
    Spacer(Modifier.height(8.dp))
    Note(
        isDark, if (rounds.packages.isEmpty()) "Choose apps to block them while you focus."
        else "Blocked while you focus and open in the breaks. A round that has started can't be ended early."
    )
}

/** One part of a page: plain on the ground, with a thin line under it. */
@Composable
internal fun TimerCard(isDark: Boolean, modifier: Modifier = Modifier, vertical: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().animateContentSize(tween(260, easing = DaybookEase)).padding(top = vertical, bottom = vertical.coerceAtLeast(18.dp).takeIf { vertical == 0.dp } ?: vertical), content = content)
    HorizontalDivider(color = lineColor(isDark))
}

/** The name of a part, behind its icon on a soft tile. Parts that follow each other have different colors. */
@Composable
internal fun CardTitle(isDark: Boolean, text: String, icon: ImageVector, tone: Tone, modifier: Modifier = Modifier) = Row(
    modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    Box(Modifier.size(34.dp).clip(ButtonShape).background(toneFill(isDark, tone)), Alignment.Center) {
        Icon(icon, contentDescription = null, tint = toneOn(isDark, tone), modifier = Modifier.size(20.dp))
    }
    Text(
        text, color = mainTextColor(isDark), fontSize = 17.sp, letterSpacing = (-0.01).em, fontWeight = PanelWeight, fontFamily = UiFont,
        maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun LookTile(isDark: Boolean, look: ClockLook, chosen: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.clip(shape).selectable(chosen, role = Role.RadioButton) { FocusTimer.chooseLook(look) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ClockFace(
            look, isDark, "25:00", 0.7f,
            Modifier.fillMaxWidth().height(76.dp).clip(shape)
                .border(if (chosen) 2.dp else 1.dp, if (chosen) sunColor(isDark) else lineColor(isDark), shape)
        )
        Text(
            look.label, color = if (chosen) mainTextColor(isDark) else mutedColor(isDark),
            fontSize = 13.sp, fontWeight = if (chosen) LabelWeight else FontWeight.Normal, fontFamily = UiFont,
            modifier = Modifier.padding(vertical = 6.dp)
        )
    }
}

/** Start, pause and reset; one button to stop the ringing when the time is up. */
@Composable
private fun TimerButtons(isDark: Boolean, clock: ClockNow, selected: Set<String>, onChoose: (() -> Unit)? = null) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val rounds by FocusRounds.settings.collectAsState()
    val ready = if (clock.isRounds) rounds.focus > 0 && rounds.rest > 0 && rounds.count > 0 else clock.left > 0L
    val isRounds by rememberUpdatedState(clock.isRounds)
    val scope = rememberCoroutineScope()
    val toBlock = if (clock.isRounds) rounds.packages else selected
    var asking by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
    fun begin() {
        when {
            isRounds -> scope.launch { FocusRounds.start() }
            blocking -> scope.launch { FocusTimer.startBlocking(toBlock) }
            else -> FocusTimer.start()
        }
    }
    // Without notifications the timer can't ring while Fokus is closed.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }
    fun start() {
        focus.clearFocus()
        val allowed = Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (allowed) begin() else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    if (asking) StartDialog(
        isDark, toBlock, if (clock.isRounds) rounds else null, clock.total, isTimer = true,
        onBlock = {
            asking = false
            if (turnOnAccessibility(context)) {
                blocking = true
                start()
            } else {
                openSettings(context, Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(context, "Turn on the Fokus accessibility service first, then start again.", Toast.LENGTH_LONG).show()
            }
        },
        onOnlyTimer = if (clock.isRounds) null else ({
            asking = false
            blocking = false
            start()
        }),
        onDismiss = { asking = false }
    )

    val over = clock.isOver
    val mustChoose = onChoose != null && clock.isIdle && !clock.isRounds && toBlock.isEmpty()
    val stopRounds = clock.isRounds && clock.isRunning
    val stopTimer = clock.blocked > 0 && clock.isRunning
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!over && !clock.isIdle && !stopRounds && !stopTimer) OneButton(isDark, "Reset", ButtonKind.Secondary, Modifier.weight(1f), icon = Lucide.RotateCcw) {
            FocusTimer.reset()
        }
        OneButton(
            isDark,
            when {
                over -> if (stopRounds) "Well done · Close" else "Time's up · Stop"
                stopRounds -> "Stop the rounds"
                stopTimer -> "Stop the timer"
                clock.isRunning -> "Pause"
                clock.isPaused -> "Continue"
                mustChoose -> "Choose apps to block"
                toBlock.isNotEmpty() -> "Start and block ${appCount(toBlock)}"
                else -> "Start"
            },
            ButtonKind.Primary, Modifier.weight(1.4f), enabled = !clock.isIdle || ready || mustChoose,
            icon = if (over) null else if (mustChoose) Lucide.Lock else if (stopRounds || stopTimer) Lucide.Square else if (clock.isRunning) Lucide.Pause else Lucide.Play,
            onClick = {
                when {
                    stopRounds -> FocusRounds.stop()
                    over || stopTimer -> FocusTimer.reset()
                    clock.isRunning -> FocusTimer.pause()
                    mustChoose -> onChoose?.invoke()
                    clock.isIdle && toBlock.isNotEmpty() -> {
                        focus.clearFocus()
                        asking = true
                    }
                    else -> {
                        blocking = false
                        start()
                    }
                }
            }
        )
    }
}

@Composable
private fun BlockedNote(isDark: Boolean, clock: ClockNow) = Note(
    isDark, "${appCount(clock.blocked)} blocked until ${formatTime(FocusClock.now() + clock.left)}, even if you stop the timer."
)

/** Asks before anything is blocked, as a block can't be ended early. [rounds] is null for one block of the whole [length]. */
@Composable
internal fun StartDialog(
    isDark: Boolean, packages: Set<String>, rounds: RoundSettings?, length: Long, isTimer: Boolean,
    onBlock: () -> Unit, onOnlyTimer: (() -> Unit)?, onDismiss: () -> Unit, onChange: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val apps = remember(packages) {
        packages.map { it to appName(context, it) }.sortedBy { it.second.lowercase() }
    }
    val title = "Block ${appCount(packages)} for " +
            (if (rounds == null) FocusTimer.lengthText((length + 30_000L) / 60_000L * 60_000L).ifEmpty { FocusTimer.lengthText(length) } else "${rounds.count} × ${rounds.focus} min") + "?"
    Sheet(isDark, title, onDismiss) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(fieldColor(isDark)).heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    apps.forEach { (name, label) ->
                        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(isDark, label, name)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                label, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Note(
                    isDark, if (rounds == null) "Blocked until ${formatTime(FocusClock.now() + length)}. " +
                            if (isTimer) "You can't pause the timer or end the block before then." else "You can't end the block before then."
                    else "Blocked while you focus and open in the breaks. A round that has started can't be ended early."
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideToStart(isDark, "Slide to block and start", onStart = onBlock)
                    if (onOnlyTimer != null) OneButton(
                        isDark, "Start without blocking", ButtonKind.Secondary, Modifier.fillMaxWidth(), onClick = onOnlyTimer
                    )
                    if (onChange != null) OneButton(isDark, "Change this session", ButtonKind.Secondary, Modifier.fillMaxWidth(), icon = Lucide.Pencil, onClick = onChange)
                    OneButton(isDark, "Cancel", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDismiss)
                }
    }
}

@Composable
private fun LengthFields(isDark: Boolean, total: Long) {
    val seconds = total / 1000
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NumberField(isDark, "Hours", seconds / 3600, 11, Modifier.weight(1f)) {
            FocusTimer.setLength((it * 3600 + seconds % 3600) * 1000)
        }
        NumberField(isDark, "Minutes", seconds / 60 % 60, 59, Modifier.weight(1f)) {
            FocusTimer.setLength((seconds / 3600 * 3600 + it * 60 + seconds % 60) * 1000)
        }
        NumberField(isDark, "Seconds", seconds % 60, 59, Modifier.weight(1f)) {
            FocusTimer.setLength((seconds / 60 * 60 + it) * 1000)
        }
    }
}

/** The clock on the whole screen, upright or sideways. The screen stays on; a tap shows the buttons. */
class ClockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val isDark = Look.isDark(this)
        paintWindow(isDark)
        setContent { StrictFocusTheme(isDark) { FullClock(isDark, onClose = ::finish) } }
    }
}

@Composable
private fun FullClock(isDark: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val blocked = rememberBlockedNow()
    val kept = remember {
        context.getSharedPreferences("strictfocus_app_selection", android.content.Context.MODE_PRIVATE)
            .getStringSet("selected_packages", emptySet()).orEmpty()
            .filterTo(mutableSetOf()) { Extras.isHere(context, it) }
    }
    val wants by FocusTimer.blocks.collectAsState()
    val selected = if (wants == false) emptySet() else kept - blocked.keys
    val look by FocusTimer.clockLook.collectAsState()
    val own by FocusTimer.ownClock.collectAsState()
    val clock = clockNow()
    var controls by remember { mutableStateOf(true) }
    val over = clock.isOver
    // Stopped or paused: the buttons come back.
    val goes = clock.isRunning || clock.isTime
    LaunchedEffect(goes) { if (!goes) controls = true }
    LaunchedEffect(controls, goes) {
        // The buttons go away by themselves while the timer or the time runs.
        if (controls && goes) {
            delay(4_000)
            controls = false
        }
    }
    var ground by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(0) }
    Box(
        Modifier.fillMaxSize().onSizeChanged { high = it.height }.clickable(
            interactionSource = null, indication = null, onClickLabel = "Show or hide the buttons"
        ) { controls = !controls }
    ) {
        // The hills end above the buttons, which stand on the plain ground.
        Column(Modifier.fillMaxSize().background(if (look == ClockLook.Sky) backgroundColor(isDark) else androidx.compose.ui.graphics.Color.Transparent)) {
            ClockFace(look, isDark, clock.text, clock.part, Modifier.fillMaxWidth().weight(1f), says = clock.says)
            if (look == ClockLook.Sky) Spacer(Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { ground.toDp() }))
        }
        if (over) Confetti(isDark, Modifier.fillMaxSize())
        clock.note?.let {
            Text(
                it, color = look.ink(isDark, own),
                fontSize = 15.sp, fontFamily = UiFont, modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(28.dp)
            )
        }
        AnimatedVisibility(controls || over, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) { Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            OneIconButton(
                isDark, Lucide.Minimize, "Close the full screen", Modifier.align(Alignment.TopEnd), 20.dp,
                look.ink(isDark, own), onClose
            )
            if (!clock.isTime) Surface(
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 420.dp).onGloballyPositioned { ground = (high - it.positionInRoot().y.toInt()).coerceAtLeast(0) },
                shape = RoundedCornerShape(28.dp), color = surfaceColor(isDark)
            ) { Box(Modifier.padding(12.dp)) {
                Column {
                    if (clock.blocked > 0 && clock.isRunning && !over) {
                        BlockedNote(isDark, clock)
                        Spacer(Modifier.height(10.dp))
                    }
                    TimerButtons(isDark, clock, selected)
                }
            } }
        } }
    }
}
