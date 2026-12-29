package com.strictfocus

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** Apps that ask for a moment first. The user can always go on, for a while. */
object Pauses {
    private val main = Handler(Looper.getMainLooper())
    /** By app: until when it may stay open, in time since the phone started. */
    private val allowed = HashMap<String, Long>()

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_pauses", Context.MODE_PRIVATE)

    fun isNeeded(packageName: String, now: Long = SystemClock.elapsedRealtime()) =
        packageName in Plans.data.value.pauses && now >= (allowed[packageName] ?: 0L)

    /** Opened after all. The pause comes back when the time is over, also while the app is still open. */
    fun allow(context: Context, packageName: String, minutes: Int) {
        val app = context.applicationContext
        val length = minutes * 60_000L
        allowed[packageName] = SystemClock.elapsedRealtime() + length
        val prefs = prefs(app)
        val day = dayKey(System.currentTimeMillis())
        prefs.edit().putInt("$day|$packageName", opened(app, packageName) + 1)
            .apply { prefs.all.keys.filter { it.substringBefore('|') < day }.forEach { remove(it) } }.apply()
        main.postDelayed({ BlockEnforcer.check(BlockEnforcer.accessibility ?: app) }, length + 200)
    }

    /** How often it was opened today after a pause. */
    fun opened(context: Context, packageName: String): Int = prefs(context).getInt("${dayKey(System.currentTimeMillis())}|$packageName", 0)

    internal fun reset() = allowed.clear()
}

/** Comes before a distracting app opens: a moment to breathe, and then the choice. */
class PauseActivity : ComponentActivity() {
    private var app by mutableStateOf("")
    private var visit by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = intent.getStringExtra(EXTRA_PACKAGE) ?: return finish()
        val isDark = Look.isDark(this)
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { isDark }
        enableEdgeToEdge(bars, bars)
        paintWindow(isDark)
        setContent {
            BackHandler { leave() }
            StrictFocusTheme(isDark) { key(app, visit) { PauseScreen(isDark, app, Plans.data.value.pauseSeconds, ::open, ::leave) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        app = intent.getStringExtra(EXTRA_PACKAGE) ?: return
        visit++
    }

    override fun onResume() {
        super.onResume()
        BlockEnforcer.blockScreenVisible = true
    }

    override fun onPause() {
        BlockEnforcer.blockScreenVisible = false
        super.onPause()
    }

    private fun open(minutes: Int) {
        Pauses.allow(this, app, minutes)
        finish() // the app is right behind this screen
        BlockEnforcer.appInFront(this, app)
    }

    private fun leave() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "paused_package"

        fun intent(context: Context, packageName: String): Intent = Intent(context, PauseActivity::class.java)
            .putExtra(EXTRA_PACKAGE, packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}

@Composable
internal fun PauseScreen(isDark: Boolean, packageName: String, seconds: Int, onOpen: (Int) -> Unit, onLeave: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val label = remember { appName(context, packageName) }
    val opened = remember { Pauses.opened(context, packageName) }
    val reason = remember { Reason.get(context) }
    var left by remember { mutableIntStateOf(seconds) }
    // Counts only while it is being looked at.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (left > 0) {
                delay(1000)
                left--
            }
        }
    }
        val words by Flashcards.cards.collectAsState()
    val nouns = remember(words.isNotEmpty()) { fallingWords(Flashcards.chosen()).isNotEmpty() }
    // One of the tasks that are switched on stands before the app, another one from visit to visit.
    val turn = remember { kotlin.random.Random.nextInt(1_000) }
    val tasks = listOfNotNull(Play.Part.Catch.takeIf { nouns }, Play.Part.Blow).filter { Play.isOn(context, it) }
    var drawn by remember { mutableStateOf(false) }
    if (tasks.isNotEmpty() && !drawn && left <= 0) when (tasks[turn % tasks.size]) {
        Play.Part.Catch -> return FallingWords(isDark, onWon = { drawn = true }, onDone = onLeave)
        else -> return BlowClouds(isDark, onDone = { drawn = true }, onLeave = onLeave)
    }
    val sky = skyOf(isDark, Hour.Calm)
    val ground = backgroundColor(isDark)
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        0f, 1f, infiniteRepeatable(tween(4_000), RepeatMode.Reverse), label = "breath"
    )
    // In for four seconds and out for four.
    val out by remember { derivedStateOf { left > 0 && (seconds - left) / 4 % 2 == 1 } }
    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale
    Surface(Modifier.fillMaxSize(), color = ground) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val head = statusHeight() + 112.dp * large.coerceAtLeast(1f)
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val step = landStep(maxWidth)
                    val room = maxHeight - head - step * HILLS
                    val sun = minOf(maxWidth * 0.36f, room / 2)
                    // The seconds stand large in the sun; on a very small screen in the sentence instead.
                    val inSun = sun > 44.dp
                    Box(Modifier.fillMaxSize().clipToBounds().drawBehind {
                        val one = step.toPx()
                        // The sun grows with the breath, between the words and the hills.
                        val r = sun.toPx()
                        air(sky)
                        if (r > 24.dp.toPx()) {
                            val at = Offset(size.width / 2, size.height - HILLS * one - r + 6 * one)
                            drawCircle(sky.hill, r * (0.8f + 0.2f * breath), at, alpha = 0.6f)
                            drawCircle(sky.sun, r * (0.62f + 0.24f * breath), at)
                        }
                        land(sky, ground, size.height, one)
                    }) {
                        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = statusHeight() + 22.dp)) {
                            LockText(if (left <= 0) "Still want it?" else if (out) "Breathe out" else "Breathe in", mainTextColor(isDark), 40, NumberWeight, align = TextAlign.Start)
                            LockText(
                                if (left <= 0) "$label is ready. Is it worth it?" else if (inSun) "until you can open $label"
                                else "You can open $label in $left ${if (left == 1) "second" else "seconds"}",
                                mutedColor(isDark), 15, align = TextAlign.Start
                            )
                        }
                        if (left > 0 && inSun) Box(
                            Modifier.align(Alignment.BottomCenter).offset(y = step * 6 - step * HILLS).size(sun * 2)
                                .clearAndSetSemantics { contentDescription = if (left == 1) "1 second left" else "$left seconds left" },
                            contentAlignment = Alignment.Center
                        ) { ClockDigits(left.toString(), sun * 0.85f, ClockFont.Light, onSunColor(isDark), sky.sun) }
                    }
                }
                Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 18.dp)) {
                    if (reason.isNotBlank()) LockText(reason, mainTextColor(isDark), 17, HeadingWeight, align = TextAlign.Start, lines = 6)
                    LockText(
                        when (opened) {
                            0 -> "You haven't opened it today."
                            1 -> "You opened it once today."
                            else -> "You opened it $opened times today."
                        }, if (reason.isBlank()) mainTextColor(isDark) else mutedColor(isDark), 15, align = TextAlign.Start
                    )
                    Spacer(Modifier.height(18.dp))
                    // Keeps its place from the start, so nothing moves under the finger.
                    Row(Modifier.heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (left <= 0) listOf(5, 15, 30).forEach { minutes ->
                            TapSurface(
                                { onOpen(minutes) }, Modifier.weight(1f).heightIn(min = 44.dp).semantics { contentDescription = "Open $minutes min" }, shape = ButtonShape,
                                color = fieldColor(isDark)
                            ) { Box(contentAlignment = Alignment.Center) { LockText(if (large > 1.15f) "$minutes min" else "Open $minutes min", mainTextColor(isDark), 13, LabelWeight) } }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OneButton(isDark, "Go back", ButtonKind.Primary, Modifier.fillMaxWidth().height(56.dp), onClick = onLeave)
                }
            }
        }
    }
}
