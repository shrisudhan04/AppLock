package com.strictfocus

import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the clock shows: the plain timer or the focus rounds. */
private data class ClockNow(
    val left: Long, val total: Long, val isRunning: Boolean, val isPaused: Boolean, val isRounds: Boolean, val note: String?,
    val blocked: Int = 0
) {
    val isOver get() = isRunning && left <= 0L
    val isIdle get() = !isRunning && !isPaused
    val part get() = if (total > 0) left.toFloat() / total else 0f
}

/** Counts down while it is on screen. */
@Composable
private fun clockNow(): ClockNow {
    val timer by FocusTimer.state.collectAsState()
    val rounds by FocusRounds.settings.collectAsState()
    val started by FocusRounds.startedAt.collectAsState()
    val showRounds by FocusRounds.isShown.collectAsState()
    var now by remember(timer, started) { mutableLongStateOf(SystemClock.elapsedRealtime()) }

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
        showRounds && !timer.isRunning && !timer.isPaused ->
            ClockNow(rounds.focus * 60_000L, rounds.focus * 60_000L, isRunning = false, isPaused = false, isRounds = true, note = null)
        else -> ClockNow(timer.left(now), timer.total, timer.isRunning, timer.isPaused, isRounds = false, note = null, blocked = timer.blocked.size)
    }
    val latest by rememberUpdatedState(clock)
    LaunchedEffect(timer, started) {
        while (latest.isRunning && !latest.isOver) {
            // Wakes up just when the next second starts.
            delay((latest.left - 1) % 1000 + 1)
            now = SystemClock.elapsedRealtime()
            withFrameNanos { }
        }
    }
    return clock
}

@Composable
fun TimerTab(isDark: Boolean, apps: List<InstalledApp>, selected: Set<String>, onSelect: (Set<String>) -> Unit) {
    // Apps that were removed from the phone don't count.
    val chosen = remember(apps, selected) { apps.map { it.packageName }.filter { it in selected }.toSet() }
    val context = LocalContext.current
    val timer by FocusTimer.state.collectAsState()
    val look by FocusTimer.clockLook.collectAsState()
    val clock = clockNow()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TimerCard(isDark, Modifier.slideIn(0)) {
            if (clock.isIdle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterButton(isDark, "Timer", !clock.isRounds) { FocusRounds.show(false) }
                    FilterButton(isDark, "Focus rounds", clock.isRounds) { FocusRounds.show(true) }
                }
                Spacer(Modifier.height(12.dp))
            }
            Box {
                ClockFace(
                    look, isDark, timerText(clock.left), clock.part,
                    Modifier.fillMaxWidth().height(if (look == ClockLook.Ring) 240.dp else 190.dp)
                        .clip(RoundedCornerShape(10.dp)).border(1.dp, lineColor(isDark), RoundedCornerShape(10.dp))
                )
                IconButton(
                    onClick = { context.startActivity(Intent(context, ClockActivity::class.java)) },
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        Icons.Filled.Fullscreen, contentDescription = "Show the clock on the full screen",
                        tint = look.digits(isDark).takeIf { look != ClockLook.Flip } ?: mutedColor(isDark)
                    )
                }
                if (clock.isOver) Confetti(isDark, Modifier.matchParentSize())
            }
            if (clock.isRounds) {
                Spacer(Modifier.height(12.dp))
                RoundsLine(isDark, clock.note)
            }
            if (clock.blocked > 0 && clock.isRunning && !clock.isOver) {
                Spacer(Modifier.height(12.dp))
                BlockedNote(isDark, clock)
            }
            Spacer(Modifier.height(14.dp))
            TimerButtons(isDark, clock, chosen)
        }

        if (clock.isIdle && clock.isRounds) RoundsCard(isDark, apps)
        if (clock.isIdle && !clock.isRounds) TimerCard(isDark, Modifier.slideIn(1)) {
            CardTitle(isDark, "Block apps while it runs")
            Spacer(Modifier.height(12.dp))
            AppsButton(isDark, apps, chosen, "No apps selected") { onSelect(it) }
            Spacer(Modifier.height(8.dp))
            Note(
                isDark, if (chosen.isEmpty()) "Select apps to block them until the timer ends."
                else "The same apps as on the Focus page. You're asked before anything is blocked."
            )
        }
        if (clock.isIdle && !clock.isRounds) TimerCard(isDark, Modifier.slideIn(1)) {
            CardTitle(isDark, "Set the time")
            Spacer(Modifier.height(12.dp))
            LengthFields(isDark, timer.total)
            Spacer(Modifier.height(12.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(5, 10, 15, 25, 45, 60).forEach { minutes ->
                    val chosen = timer.total == minutes * 60_000L
                    Surface(
                        onClick = { FocusTimer.setLength(minutes * 60_000L) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (chosen) accentColor(isDark) else surfaceColor(isDark),
                        border = BorderStroke(1.dp, if (chosen) accentColor(isDark) else strongLineColor(isDark))
                    ) {
                        Text(
                            if (minutes == 60) "1 hour" else "$minutes min",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            color = if (chosen) onAccentColor(isDark) else mainTextColor(isDark),
                            fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
                        )
                    }
                }
            }
        }

        TimerCard(isDark, Modifier.slideIn(2)) {
            CardTitle(isDark, "Clock theme")
            Spacer(Modifier.height(12.dp))
            ClockLook.entries.chunked(2).forEachIndexed { i, pair ->
                if (i > 0) Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { choice -> LookTile(isDark, choice, choice == look, Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** One bar for every round and break: done, running and still to come. */
@Composable
private fun RoundsLine(isDark: Boolean, note: String?) {
    val rounds by FocusRounds.settings.collectAsState()
    val phase = FocusRounds.phase()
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
            Note(isDark, "${appCount(rounds.packages.size)} blocked until this round ends, even if you stop the clock.")
        }
    }
}

@Composable
private fun RowScope.RoundBar(isDark: Boolean, weight: Float, done: Boolean, running: Float?) {
    val shape = androidx.compose.foundation.shape.CircleShape
    val fill by animateColorAsState(
        when {
            running != null -> accentSoftColor(isDark)
            done -> successColor(isDark)
            else -> raisedColor(isDark)
        }, tween(300), label = "round"
    )
    Box(Modifier.weight(weight).height(8.dp).clip(shape).background(fill)) {
        // The running part fills up while it goes on.
        if (running != null) Box(
            Modifier.fillMaxHeight().fillMaxWidth(running.coerceIn(0.04f, 1f)).clip(shape).background(accentColor(isDark))
        )
    }
}

@Composable
private fun RoundsCard(isDark: Boolean, apps: List<InstalledApp>) = TimerCard(isDark, Modifier.slideIn(1)) {
    val rounds by FocusRounds.settings.collectAsState()
    CardTitle(isDark, "Set the rounds")
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NumberField(isDark, "Focus min", rounds.focus.toLong(), 90, Modifier.weight(1f)) { FocusRounds.change(rounds.copy(focus = it.toInt())) }
        NumberField(isDark, "Break min", rounds.rest.toLong(), 60, Modifier.weight(1f)) { FocusRounds.change(rounds.copy(rest = it.toInt())) }
        NumberField(isDark, "Rounds", rounds.count.toLong(), 12, Modifier.weight(1f)) { FocusRounds.change(rounds.copy(count = it.toInt())) }
    }
    Spacer(Modifier.height(12.dp))
    AppsButton(isDark, apps, rounds.packages, "No apps blocked") { FocusRounds.change(rounds.copy(packages = it)) }
    Spacer(Modifier.height(8.dp))
    Note(
        isDark, if (rounds.packages.isEmpty()) "Choose apps to block them while you focus."
        else "Blocked while you focus and open in the breaks. A round that has started can't be ended early."
    )
}

@Composable
internal fun TimerCard(isDark: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier = modifier,
    colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)),
    border = BorderStroke(1.dp, lineColor(isDark)),
    shape = RoundedCornerShape(16.dp)
) { Column(Modifier.fillMaxWidth().animateContentSize(tween(260, easing = DaybookEase)).padding(16.dp), content = content) }

@Composable
internal fun CardTitle(isDark: Boolean, text: String) = Text(
    text, color = mainTextColor(isDark), fontSize = 17.sp, letterSpacing = (-0.01).em, fontWeight = PanelWeight, fontFamily = UiFont
)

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
                .border(if (chosen) 2.dp else 1.dp, if (chosen) accentColor(isDark) else lineColor(isDark), shape)
        )
        Text(
            look.label, color = if (chosen) accentTextColor(isDark) else mutedColor(isDark),
            fontSize = 13.sp, fontWeight = if (chosen) LabelWeight else FontWeight.Normal, fontFamily = UiFont,
            modifier = Modifier.padding(vertical = 6.dp)
        )
    }
}

/** Start, pause and reset; one button to stop the ringing when the time is up. */
@Composable
private fun TimerButtons(isDark: Boolean, clock: ClockNow, selected: Set<String>) {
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
    // Without notifications the timer can't ring while StrictFocus is closed.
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
            if (PhoneAccess.read(context).accessibility) {
                blocking = true
                start()
            } else {
                openSettings(context, Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(context, "Turn on the StrictFocus accessibility service first, then start again.", Toast.LENGTH_LONG).show()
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
    val stopRounds = clock.isRounds && clock.isRunning
    val stopTimer = clock.blocked > 0 && clock.isRunning
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!over && !clock.isIdle && !stopRounds && !stopTimer) OutlinedButton(
            onClick = { FocusTimer.reset() },
            modifier = Modifier.weight(1f).height(48.dp),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, strongLineColor(isDark)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = surfaceColor(isDark), contentColor = mainTextColor(isDark)
            )
        ) { Text("Reset", fontFamily = UiFont) }
        Button(
            onClick = {
                when {
                    stopRounds -> FocusRounds.stop()
                    over || stopTimer -> FocusTimer.reset()
                    clock.isRunning -> FocusTimer.pause()
                    clock.isIdle && toBlock.isNotEmpty() -> {
                        focus.clearFocus()
                        asking = true
                    }
                    else -> {
                        blocking = false
                        start()
                    }
                }
            },
            enabled = !clock.isIdle || ready,
            modifier = Modifier.weight(1.4f).height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                when {
                    over -> if (stopRounds) "Well done · Close" else "Time's up · Stop"
                    stopRounds -> "Stop the rounds"
                    stopTimer -> "Stop the timer"
                    clock.isRunning -> "Pause"
                    clock.isPaused -> "Continue"
                    toBlock.isNotEmpty() -> "Start and block ${appCount(toBlock.size)}"
                    else -> "Start"
                },
                fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1
            )
        }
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
    onBlock: () -> Unit, onOnlyTimer: (() -> Unit)?, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val apps = remember(packages) {
        packages.map { it to appName(context, it) }.sortedBy { it.second.lowercase() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 420.dp),
            shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "Block ${appCount(apps.size)} for " +
                            (if (rounds == null) FocusTimer.lengthText((length + 30_000L) / 60_000L * 60_000L).ifEmpty { FocusTimer.lengthText(length) } else "${rounds.count} × ${rounds.focus} min") + "?",
                    color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
                    fontWeight = HeadingWeight, fontFamily = DisplayFont
                )
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp)).background(fieldColor(isDark)).padding(horizontal = 12.dp, vertical = 6.dp)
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
                    if (onOnlyTimer != null) OutlinedButton(
                        onClick = onOnlyTimer, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, strongLineColor(isDark)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = mainTextColor(isDark))
                    ) { Text("Start without blocking", fontFamily = UiFont) }
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel", color = mutedColor(isDark), fontFamily = UiFont)
                    }
                }
            }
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

@Composable
internal fun NumberField(
    isDark: Boolean, label: String, value: Long, max: Long, modifier: Modifier, onChange: (Long) -> Unit
) {
    var typed by remember { mutableStateOf(TextFieldValue(value.toString())) }
    // Follows the presets, but leaves an emptied field alone while typing.
    if ((typed.text.toLongOrNull() ?: 0L) != value) typed = TextFieldValue(value.toString(), TextRange(value.toString().length))
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicTextField(
            value = typed,
            onValueChange = { next ->
                val number = next.text.filter { it.isDigit() }.takeLast(2)
                val amount = (number.toLongOrNull() ?: 0L).coerceAtMost(max)
                val text = if (number.isEmpty()) "" else amount.toString()
                typed = if (text == next.text) next else TextFieldValue(text, TextRange(text.length))
                onChange(amount)
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            textStyle = TextStyle(
                color = mainTextColor(isDark), fontSize = 22.sp, fontWeight = HeadingWeight,
                fontFamily = DisplayFont, fontFeatureSettings = "lnum, tnum", textAlign = TextAlign.Center
            ),
            cursorBrush = SolidColor(accentColor(isDark)),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            decorationBox = { field ->
                Surface(
                    shape = RoundedCornerShape(10.dp), color = fieldColor(isDark),
                    border = BorderStroke(1.dp, strongLineColor(isDark))
                ) { Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { field() } }
            }
        )
        Text(
            label, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
            modifier = Modifier.padding(top = 5.dp)
        )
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
        val isDark = getSharedPreferences("strictfocus_preferences", MODE_PRIVATE).getBoolean("dark_theme", true)
        setContent { StrictFocusTheme(isDark) { FullClock(isDark, onClose = ::finish) } }
    }
}

@Composable
private fun FullClock(isDark: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val selected = remember {
        context.getSharedPreferences("strictfocus_app_selection", android.content.Context.MODE_PRIVATE)
            .getStringSet("selected_packages", emptySet()).orEmpty()
            .filterTo(mutableSetOf()) { context.packageManager.getLaunchIntentForPackage(it) != null }
    }
    val look by FocusTimer.clockLook.collectAsState()
    val clock = clockNow()
    var controls by remember { mutableStateOf(true) }
    val over = clock.isOver
    // Stopped or paused: the buttons come back.
    LaunchedEffect(clock.isRunning) { if (!clock.isRunning) controls = true }
    LaunchedEffect(controls, clock.isRunning) {
        // The buttons go away by themselves while the timer runs.
        if (controls && clock.isRunning) {
            delay(4_000)
            controls = false
        }
    }
    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = null, indication = null, onClickLabel = "Show or hide the buttons"
        ) { controls = !controls }
    ) {
        ClockFace(look, isDark, timerText(clock.left), clock.part, Modifier.fillMaxSize())
        if (over) Confetti(isDark, Modifier.fillMaxSize())
        clock.note?.let {
            Text(
                it, color = if (look == ClockLook.Flip) mutedColor(isDark) else look.digits(isDark),
                fontSize = 15.sp, fontFamily = UiFont, modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(28.dp)
            )
        }
        AnimatedVisibility(controls || over, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) { Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(
                    Icons.Filled.FullscreenExit, contentDescription = "Close the full screen",
                    tint = look.digits(isDark).takeIf { look != ClockLook.Flip } ?: mutedColor(isDark)
                )
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 420.dp),
                shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark))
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
