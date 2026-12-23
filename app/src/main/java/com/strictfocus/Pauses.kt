package com.strictfocus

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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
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
        val isDark = getSharedPreferences("strictfocus_preferences", MODE_PRIVATE).getBoolean("dark_theme", true)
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
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 26.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LockText("StrictFocus", accentTextColor(isDark), 22, HeadingWeight, font = DisplayFont)
                Spacer(Modifier.height(10.dp))
                LockText("Take a breath", mainTextColor(isDark), 30, HeadingWeight, font = DisplayFont)
                LockText(
                    when (opened) {
                        0 -> "You haven't opened $label today."
                        1 -> "You opened $label once today."
                        else -> "You opened $label $opened times today."
                    }, mutedColor(isDark), 13
                )
            }
            val part by animateFloatAsState(1f - left.toFloat() / seconds.coerceAtLeast(1), tween(900), label = "ring")
            val breath by rememberInfiniteTransition(label = "breath").animateFloat(
                0f, 1f, infiniteRepeatable(tween(4_000), RepeatMode.Reverse), label = "breath"
            )
            // In for four seconds and out for four.
            val out by remember { derivedStateOf { left > 0 && (seconds - left) / 4 % 2 == 1 } }
            // Smaller where the phone is small or the text is large; the buttons always stay in sight.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val room = minOf(maxWidth, maxHeight, 300.dp)
                if (room >= 190.dp) BreathRings(isDark, { breath }, Modifier.size(room))
                if (room >= 190.dp) Canvas(Modifier.size(room * (214f / 300f))) {
                    val stroke = Stroke(width = 13.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(raisedColor(isDark), -90f, 360f, useCenter = false, style = stroke)
                    if (part > 0f) drawArc(accentColor(isDark), -90f, 360f * part, useCenter = false, style = stroke)
                }
                if (left > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LockText("$left", mainTextColor(isDark), 48, HeadingWeight, font = DisplayFont)
                    LockText(if (out) "Breathe out" else "Breathe in", mutedColor(isDark), 13)
                }
                else LockText("Still want it?", mainTextColor(isDark), if (room < 250.dp) 17 else 22, HeadingWeight, font = DisplayFont)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LockText(reason.ifBlank { "Is this what you want to do now?" }, mainTextColor(isDark), 15, FontWeight.Medium)
                Spacer(Modifier.height(16.dp))
                // Keeps its place from the start, so nothing moves under the finger.
                Row(Modifier.heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
                    if (left <= 0) listOf(5 to Tone.Teal, 15 to Tone.Amber, 30 to Tone.Orange).forEach { (minutes, tone) ->
                        OneButton(
                            isDark, if (large) "$minutes min" else "Open $minutes min", ButtonKind.Secondary,
                            Modifier.weight(1f).semantics { contentDescription = "Open $minutes min" }, tone = tone
                        ) { onOpen(minutes) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OneButton(isDark, "Don't open it", ButtonKind.Primary, Modifier.fillMaxWidth(), tone = Tone.Green, onClick = onLeave)
            }
        }
    }
}
