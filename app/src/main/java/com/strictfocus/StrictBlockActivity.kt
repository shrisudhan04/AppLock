package com.strictfocus

import kotlin.math.cos
import kotlin.math.PI
import androidx.compose.animation.core.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.em
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    private var bubble by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blockedPackage = intent.getStringExtra(EXTRA_PACKAGE)
        if (savedInstanceState == null) countTry()

        readTheme()

        setContent {
            BackHandler { if (bubble) leave() else askToLeave() }
            StrictFocusTheme(isDark) {
                val pkg = blockedPackage
                // The cards come first; on the way out the app rises as a bubble, to be let go of.
                if (bubble && pkg != null) UrgeBubble(isDark, pkg, onBeaten = { Play.beat(this); leave() }, onStay = { bubble = false }, onAlone = ::leave)
                else androidx.compose.foundation.layout.Box {
                    BlockScreen(isDark, pkg, onLeave = ::askToLeave, onEnded = ::finish)
                    ShakeTask(isDark)
                }
            }
        }
    }

    private fun readTheme() {
        isDark = Look.isDark(this)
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
        bubble = false
    }

    private fun askToLeave() {
        if (blockedPackage != null && Play.isOn(this, Play.Part.Bubble)) bubble = true else leave()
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

    val title = if (appLabel != null) "$appLabel is blocked" else "Stay in your zone."
    val reason = remember { Reason.get(context) }
    val note = when (source) {
        Plans.LIMIT -> "You've used today's time for this app."
        Plans.OPENS -> "You've opened it often enough today."
        FocusTimer.SOURCE -> "It opens again when your timer ends."
        // No break comes after the last round, nor after stopping them.
        FocusRounds.SOURCE -> if ((FocusRounds.phase()?.round ?: Int.MAX_VALUE) < FocusRounds.settings.value.count) "It opens again in the break."
        else "It opens again when this round ends."
        else -> null
    }
    val minutes = (remaining / 60_000f).coerceAtLeast(0f)
    var article by remember { mutableStateOf<String?>(null) } // of the word in sight
    val sky = rememberSky(article?.takeIf { showCards }?.let { articleSky(isDark, it) } ?: skyOf(isDark, if (showCards) Hour.Dusk else if (minutes >= 40) Hour.Morning else if (minutes >= 5) Hour.Evening else Hour.Dusk))
    val rise = rememberGrow()
    val sun by animateFloatAsState(sunDegrees(minutes), tween(900), label = "sun")
    val leave = @Composable { kind: ButtonKind ->
        OneButton(
            isDark, if (packageName == null) "Done" else if (Extras.isExtra(packageName)) "Go back" else "Go to home screen", kind, Modifier.fillMaxWidth(),
            onClick = onLeave
        )
    }
    val bottom = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp)
    // The icons stay in their place when they are tapped.
    var choosing by remember { mutableStateOf(false) }
    var matching by remember { mutableStateOf(false) }
    if (matching) {
        BackHandler { matching = false }
        return WordMatch(isDark) { matching = false }
    }
    val icons = @Composable {
        if (hasCards) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (showCards) TopIcon(isDark, Lucide.Repeat, "Word match", null) { matching = true }
            TopIcon(isDark, Lucide.Cards, "Flashcards", wantsCards) { Flashcards.setOn(true) }
            TopIcon(isDark, Lucide.Clock, "Timer", !wantsCards) { Flashcards.setOn(false) }
            if (showCards) TopIcon(isDark, Lucide.Sliders, "Categories and voice", null) { choosing = true }
            else Spacer(Modifier.size(38.dp))
        }
    }
    if (choosing) CardOptions(isDark) { choosing = false }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        if (showCards) {
            CardStage(isDark, sky, sun, onArticle = { article = it }, top = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        LockText(title, mainTextColor(isDark), 17, LabelWeight, align = TextAlign.Start)
                        LockText(if (remaining > 0) "${timeLeft(remaining)} left" else "", mutedColor(isDark), 13, align = TextAlign.Start)
                    }
                    icons()
                }
                val words = note ?: reason
                if (words.isNotBlank()) LockText(words, mutedColor(isDark), 13, modifier = Modifier.fillMaxWidth(), align = TextAlign.Start)
            }) { leave(ButtonKind.Secondary) }
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val large = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val head = statusHeight() + 104.dp * large
            val most = maxHeight * 0.56f
            // The icons stand beside the time.
            val size = if (!hasCards) 60 else if (maxWidth < 400.dp) 40 else 48
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    SunScene(isDark, sky, sunStep(maxWidth, maxHeight - head), { sun * rise.value }, Modifier.fillMaxSize()) {
                        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = statusHeight() + 14.dp).semantics(mergeDescendants = true) { }) {
                            BigText(timeLeft(remaining), mainTextColor(isDark), size)
                            LockText("until the sun is down", mutedColor(isDark), 15, align = TextAlign.Start)
                        }
                        Box(Modifier.align(Alignment.TopEnd).padding(top = statusHeight() + 14.dp, end = 22.dp)) { icons() }
                    }
                }
                // Where the phone is small or the text is large, this part scrolls; the button always stays in sight.
                Column(Modifier.heightIn(max = most).verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, top = 10.dp)) {
                    LockText(reason.ifBlank { "The distractions can wait." }, mainTextColor(isDark), 22, HeadingWeight, align = TextAlign.Start, lines = 6)
                    Spacer(Modifier.height(2.dp))
                    LockText(note ?: if (reason.isBlank()) "You chose to protect this time." else "Your reason", mutedColor(isDark), 13, align = TextAlign.Start)
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = lineColor(isDark))
                    NumberRow(isDark, title, if (remaining > 0) "until ${formatTime(FocusClock.now() + remaining)}" else "")
                    if (packageName != null) {
                        InsteadButton(isDark)
                        Spacer(Modifier.height(12.dp))
                    }
                }
                Box(bottom) { leave(ButtonKind.Primary) }
            }
        }
    }
}

/** The cards under the [sky]: the sun stands behind them, [sun] degrees on its way, and the hills behind that. */
@Composable
internal fun CardStage(
    isDark: Boolean, sky: Sky, sun: Float, onArticle: (String?) -> Unit, onCount: (Int) -> Unit = {}, just: WordRound? = null, top: @Composable ColumnScope.() -> Unit, bottom: @Composable () -> Unit
) {
    var card by remember { mutableFloatStateOf(0f) }
    var ground by remember { mutableFloatStateOf(0f) }
    val rise = rememberGrow()
    val white = backgroundColor(isDark)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val step = landStep(maxWidth)
        val airy = maxHeight >= 640.dp
        Canvas(Modifier.fillMaxSize()) {
            val one = step.toPx()
            air(sky)
            if (airy && card > 0f) drawCircle(sky.sun, 17 * one, Offset(size.width * (0.5f + 0.32f * cos(sun / 180f * PI.toFloat())), card + (1f - rise.value) * 20 * one))
            if (ground > 0f) land(sky, white, ground, one)
        }
        Column(Modifier.fillMaxSize().padding(top = statusHeight() + 14.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp)) {
            top()
            WordDeck(isDark, Modifier.weight(1f).padding(top = if (airy) 50.dp else 12.dp, bottom = 8.dp), onCard = { card = it }, onGround = { ground = it }, onArticle = onArticle, onCount = onCount, just = just)
            bottom()
        }
    }
}

/** The minutes that are left; in the last one the seconds. */
internal fun timeLeft(millis: Long): String = if (millis in 1..59_999L) "${(millis + 999) / 1000} s" else formatRemaining(millis.coerceAtLeast(0L))

/** Says with its color whether it is [chosen]; null for one that only opens something. */
@Composable
internal fun TopIcon(isDark: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, chosen: Boolean?, onTap: () -> Unit) = TapSurface(
    onTap, Modifier.size(38.dp).semantics {
        contentDescription = label
        if (chosen != null) selected = chosen
    }, shape = ButtonShape, color = if (chosen == true) surfaceColor(isDark).copy(alpha = 0.8f) else Color.Transparent
) {
    Box(contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = if (chosen == true) mainTextColor(isDark) else mutedColor(isDark), modifier = Modifier.size(18.dp))
    }
}

/** The block ended while its screen was open. */
@Composable
internal fun WellDone(isDark: Boolean, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val minutes = remember { FocusStatsStore.minutesOn(context, System.currentTimeMillis()) }
    val heldBack = remember { Attempts.report(context).tries.last() }
    val words by Flashcards.cards.collectAsState()
    val sky = skyOf(isDark, Hour.Night)
    val ground = backgroundColor(isDark)
    val rise = rememberGrow()
    val twinkle by rememberInfiniteTransition(label = "stars").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600), RepeatMode.Reverse), label = "stars")
    Surface(Modifier.fillMaxSize(), color = ground) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val step = landStep(maxWidth)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().drawBehind {
                    val one = step.toPx()
                    val low = size.height - 118 * one
                    air(sky)
                    moon(
                        sky, Offset(size.width * 0.72f, low + (1f - rise.value) * 60 * one), 17 * one,
                        listOf(0.17f to -8f, 0.35f to 28f, 0.53f to -4f, 0.9f to 38f, 0.24f to 52f).map { (x, y) -> Offset(size.width * x, low + y * one) }, twinkle
                    )
                    land(sky, ground, size.height, one)
                }) {
                    Column(Modifier.padding(start = 22.dp, end = 22.dp, top = statusHeight() + 22.dp)) {
                        LockText("Well done", mainTextColor(isDark), 40, NumberWeight, align = TextAlign.Start)
                        LockText(if (minutes > 0) "${hoursText(minutes)} of focus today" else "You saw it through to the end.", mutedColor(isDark), 15, align = TextAlign.Start)
                    }
                }
                Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 18.dp)) {
                    if (words.isNotEmpty()) {
                        NumberRow(isDark, "Words learned", "${Flashcards.learned()}")
                        HorizontalDivider(color = lineColor(isDark))
                    }
                    NumberRow(isDark, "Times you held back", "$heldBack")
                    Spacer(Modifier.height(18.dp))
                    OneButton(isDark, "Open my apps", ButtonKind.Primary, Modifier.fillMaxWidth().height(56.dp), onClick = onDone)
                }
            }
            Confetti(isDark, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun LockText(
    text: String, color: Color, size: Int, weight: FontWeight = FontWeight.Normal,
    font: FontFamily = UiFont, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center, lines: Int = 2
) = Text(
    text, modifier, color = color, style = LocalTextStyle.current.copy(fontFeatureSettings = "lnum, tnum"), fontSize = size.sp, lineHeight = 1.35.em,
    letterSpacing = if (size >= 22) (-0.01).em else 0.em, fontWeight = weight,
    fontFamily = font, textAlign = align,
    maxLines = lines, overflow = TextOverflow.Ellipsis
)
