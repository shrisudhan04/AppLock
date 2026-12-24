package com.strictfocus

import androidx.compose.ui.unit.em
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Covers a blocked app. Without an app it shows the block that was just started. */
class StrictBlockActivity : ComponentActivity() {

    private var blockedPackage by mutableStateOf<String?>(null)
    private var isDark by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blockedPackage = intent.getStringExtra(EXTRA_PACKAGE)
        if (savedInstanceState == null) countTry()

        readTheme()

        setContent {
            BackHandler { leave() }
            StrictFocusTheme(isDark) {
                BlockScreen(isDark, blockedPackage, onLeave = ::leave, onEnded = ::finish)
            }
        }
    }

    private fun readTheme() {
        isDark = getSharedPreferences("strictfocus_preferences", MODE_PRIVATE).getBoolean("dark_theme", true)
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { isDark }
        enableEdgeToEdge(bars, bars)
        paintWindow(isDark)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTheme()
        blockedPackage = intent.getStringExtra(EXTRA_PACKAGE)
        countTry()
    }

    private fun countTry() = blockedPackage?.let { Attempts.record(this, it) }

    override fun onResume() {
        super.onResume()
        BlockEnforcer.blockScreenVisible = true
    }

    override fun onPause() {
        BlockEnforcer.blockScreenVisible = false
        super.onPause()
    }

    /** Goes to the home screen, never back to the blocked app behind this screen. */
    private fun leave() {
        // A website or video page was already left behind this screen, so its app may be used.
        if (blockedPackage?.let(Extras::isExtra) == false) {
            startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "blocked_package"

        fun intent(context: Context, packageName: String? = null): Intent =
            Intent(context, StrictBlockActivity::class.java)
                .putExtra(EXTRA_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}

@Composable
internal fun BlockScreen(isDark: Boolean, packageName: String?, onLeave: () -> Unit, onEnded: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appLabel = remember(packageName) {
        packageName?.let { pkg ->
            Extras.label(pkg) ?: runCatching {
                val manager = context.packageManager
                manager.getApplicationLabel(manager.getApplicationInfo(pkg, 0)).toString()
            }.getOrNull()
        }
    }

    var remaining by remember { mutableLongStateOf(0L) }
    var source by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableFloatStateOf(1f) }
    var over by remember(packageName) { mutableStateOf(false) }
    if (over) return WellDone(isDark, onEnded)
    val words by Flashcards.cards.collectAsState()
    val wantsCards by Flashcards.on.collectAsState()
    val hasCards = packageName != null && words.isNotEmpty()
    val showCards = hasCards && wantsCards
    if (packageName != null) LaunchedEffect(packageName) { Flashcards.refresh() }

    LaunchedEffect(packageName) {
        StrictLockManager.awaitRules()
        while (true) {
            val now = FocusClock.now()
            val rule = StrictLockManager.activeRules(now)
                .filter { packageName == null || it.packageName == packageName }
                // A new block shows its own time, not that of a used-up daily limit.
                .let { all -> if (packageName == null) all.filter { it.source != Plans.LIMIT && it.source != Plans.OPENS }.ifEmpty { all } else all }
                .maxByOrNull { it.endMillis }
            if (rule == null) {
                // Seen to the end: that deserves a moment. Otherwise there is nothing to show.
                if (remaining in 1..5_000L) over = true else onEnded()
                break
            }
            remaining = rule.endMillis - now
            source = rule.source
            progress = remaining.toFloat() / (rule.endMillis - rule.startMillis)
            delay(1000)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        NightBehind(isDark, 1f - progress, Modifier.fillMaxSize())
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 26.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val title = if (appLabel != null) "$appLabel is blocked" else "Stay in your zone."
                val reason = remember { Reason.get(context) }
                val note = if (showCards && reason.isNotBlank() && source != Plans.LIMIT && source != Plans.OPENS) reason else when (source) {
                    Plans.LIMIT -> "You've used today's time for this app."
                    Plans.OPENS -> "You've opened it often enough today."
                    FocusTimer.SOURCE -> "It opens again when your timer ends."
                    // No break comes after the last round, nor after stopping them.
                    FocusRounds.SOURCE -> if ((FocusRounds.phase()?.round ?: Int.MAX_VALUE) < FocusRounds.settings.value.count) "It opens again in the break."
                    else "It opens again when this round ends."
                    else -> null
                }
                if (hasCards) {
                    // Small, so that the card gets the room. The icons stay in their place when they are tapped.
                    var choosing by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column(Modifier.weight(1f).padding(end = 4.dp)) {
                            LockText(title, mainTextColor(isDark), 17, HeadingWeight, font = DisplayFont, align = TextAlign.Start)
                            if (showCards) LockText(if (remaining > 0) "${formatRemaining(remaining)} left" else "", mutedColor(isDark), 13, align = TextAlign.Start)
                        }
                        TopIcon(isDark, Lucide.Cards, "Flashcards", wantsCards) { Flashcards.setOn(true) }
                        TopIcon(isDark, Lucide.Clock, "Timer", !wantsCards) { Flashcards.setOn(false) }
                        if (showCards) TopIcon(isDark, Lucide.Sliders, "Categories and voice", null) { choosing = true }
                        else Spacer(Modifier.size(36.dp))
                    }
                    if (note != null) LockText(note, mutedColor(isDark), 13, modifier = Modifier.fillMaxWidth(), align = TextAlign.Start)
                    if (choosing) CardOptions(isDark) { choosing = false }
                } else {
                    LockText("StrictFocus", accentTextColor(isDark), 22, HeadingWeight, font = DisplayFont)
                    Spacer(Modifier.height(10.dp))
                    LockText(title, mainTextColor(isDark), 30, HeadingWeight, font = DisplayFont)
                    LockText(note ?: "The distractions can wait.", mutedColor(isDark), 13)
                }
            }

            if (showCards) WordDeck(isDark, Modifier.weight(1f).padding(vertical = 14.dp))
            // The lock closes first, and the ring draws itself.
            var locked by rememberSaveable(packageName) { mutableStateOf(false) }
            LaunchedEffect(packageName) {
                delay(900)
                locked = true
            }
            val ring = rememberGrow()
            val part by animateFloatAsState(progress.coerceIn(0f, 1f), tween(900), label = "ring")
            // Smaller where the phone is small or the text is large; the buttons always stay in sight.
            if (!showCards) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { val room = minOf(maxWidth, maxHeight, 270.dp); Box(contentAlignment = Alignment.Center, modifier = Modifier.breathing()) {
                if (room >= 190.dp) Canvas(Modifier.size(room).padding(8.dp)) {
                    val stroke = Stroke(width = 15.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(raisedColor(isDark), -90f, 360f, useCenter = false, style = stroke)
                    drawArc(accentColor(isDark), -90f, 360f * part * ring.value, useCenter = false, style = stroke)
                }
                Crossfade(locked, animationSpec = tween(260), label = "lock") { isLocked -> if (!isLocked) ClosingLock(
                    accentColor(isDark), Modifier.size(84.dp)
                ) else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LockText("Time remaining", mutedColor(isDark), 13)
                    Spacer(Modifier.height(12.dp))
                    LockText(formatCountdownHms(remaining), mainTextColor(isDark), 30, HeadingWeight, font = DisplayFont)
                    Spacer(Modifier.height(8.dp))
                    LockText("Focus mode active", successColor(isDark), 13, LabelWeight)
                } }
            } }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val reason = remember { Reason.get(context) }
                if (!showCards) {
                    if (reason.isNotBlank()) LockText("Your reason", mutedColor(isDark), 13)
                    else LockText("You chose to protect this time.", mainTextColor(isDark), 15, FontWeight.Medium)
                    Spacer(Modifier.height(7.dp))
                    if (reason.isNotBlank()) LockText(reason, mainTextColor(isDark), 17, PanelWeight)
                    else LockText("Take a breath. One task at a time.", mutedColor(isDark), 13)
                    Spacer(Modifier.height(18.dp))
                    if (packageName != null) {
                        InsteadButton(isDark)
                        Spacer(Modifier.height(10.dp))
                    }
                }
                OneButton(
                    isDark, if (packageName == null) "Done" else if (Extras.isExtra(packageName)) "Go back" else "Go to home screen", if (showCards) ButtonKind.Secondary else ButtonKind.Primary, Modifier.fillMaxWidth(),
                    onClick = onLeave
                )
            }
        }
    }
}

/** Says with its color whether it is [chosen]; null for one that only opens something. */
@Composable
private fun TopIcon(isDark: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, chosen: Boolean?, onTap: () -> Unit) = TapSurface(
    onTap, Modifier.size(36.dp).semantics {
        contentDescription = label
        if (chosen != null) selected = chosen
    }, shape = RoundedCornerShape(8.dp), color = if (chosen == true) toneSoft(isDark, Tone.Blue) else Color.Transparent
) {
    Box(contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = if (chosen == true) toneColor(isDark, Tone.Blue) else mutedColor(isDark), modifier = Modifier.size(18.dp))
    }
}

/** The block ended while its screen was open. */
@Composable
internal fun WellDone(isDark: Boolean, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val minutes = remember { FocusStatsStore.minutesOn(context, System.currentTimeMillis()) }
    val goal = remember { context.getSharedPreferences("strictfocus_favorites", Context.MODE_PRIVATE).getInt("goal_minutes", 120) }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Confetti(isDark, Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 26.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
        ) {
            LockText("StrictFocus", accentTextColor(isDark), 22, HeadingWeight, font = DisplayFont)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Plant(isDark, minutes.toFloat() / goal.coerceAtLeast(1), Modifier.size(200.dp))
                Spacer(Modifier.height(18.dp))
                LockText("Well done.", mainTextColor(isDark), 30, HeadingWeight, font = DisplayFont)
                Spacer(Modifier.height(4.dp))
                LockText("You saw it through to the end.", mutedColor(isDark), 15)
            }
            OneButton(isDark, "Done", ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}

@Composable
internal fun LockText(
    text: String, color: Color, size: Int, weight: FontWeight = FontWeight.Normal,
    font: FontFamily = UiFont, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center
) = Text(
    text, modifier, color = color, style = LocalTextStyle.current.copy(fontFeatureSettings = "lnum, tnum"), fontSize = size.sp, lineHeight = 1.35.em,
    letterSpacing = if (size >= 22) (-0.01).em else 0.em, fontWeight = weight,
    fontFamily = font, textAlign = align,
    maxLines = 2, overflow = TextOverflow.Ellipsis
)
