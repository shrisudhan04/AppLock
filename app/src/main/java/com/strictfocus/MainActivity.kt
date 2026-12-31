package com.strictfocus

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListScope
import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : ComponentActivity() {

    /** Set when the timer's notification was tapped. */
    internal var openTimer by mutableStateOf(false)

    /** Set when the button in the phone's Quick Settings was tapped. */
    internal var openNew by mutableStateOf(false)

    /** Set when the reminder of a habit was tapped. */
    internal var openToday by mutableStateOf(false)

    /** Set when one of the icon's shortcuts was tapped: the session it starts. */
    internal var openSession by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Shortcuts.SESSION)?.let { openSession = it }
        if (intent.getBooleanExtra(OPEN_TIMER, false)) openTimer = true
        if (intent.getBooleanExtra(OPEN_NEW, false)) openNew = true
        if (intent.getBooleanExtra(OPEN_TODAY, false)) openToday = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openTimer = savedInstanceState == null && intent.getBooleanExtra(OPEN_TIMER, false)
        openNew = savedInstanceState == null && intent.getBooleanExtra(OPEN_NEW, false)
        openToday = savedInstanceState == null && intent.getBooleanExtra(OPEN_TODAY, false)
        openSession = if (savedInstanceState == null) intent.getStringExtra(Shortcuts.SESSION) else null

        paintWindow(Look.isDark(this))
        Notices.showAgain(this) // back again after an update of the app, which takes the notifications and can take the alarm

        setContent {
            var look by remember { mutableStateOf(Look.chosen(this)) }
            var isDarkTheme by remember { mutableStateOf(look.isDark()) }
            // Dusk and morning come while the app is open as well.
            LaunchedEffect(look) {
                while (true) {
                    isDarkTheme = look.isDark()
                    delay(30_000)
                }
            }

            // Keeps the status bar readable in both themes.
            LaunchedEffect(isDarkTheme) {
                val bars = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT
                ) { isDarkTheme }
                enableEdgeToEdge(bars, bars)
                paintWindow(isDarkTheme)
            }

            StrictFocusTheme(isDark = isDarkTheme) {
                Dashboard(
                    activity = this,
                    isDark = isDarkTheme,
                    look = look,
                    onTheme = {
                        look = it
                        isDarkTheme = it.isDark()
                        Look.choose(this, it)
                        Notices.showAgain(this@MainActivity)
                        FocusWidget.update(this)
                    }
                )
            }
        }
    }

    companion object {
        const val OPEN_TIMER = "open_timer"
        const val OPEN_NEW = "open_new"
        const val OPEN_TODAY = "open_today"
    }
}

private const val ALL = "all"
private const val FAVORITES = "favorites"

/** What the app list shows about one app's blocks. */
private data class AppBlock(val activeUntil: Long?, val nextStart: Long?)

@Composable
private fun Dashboard(
    activity: MainActivity,
    isDark: Boolean,
    look: Look,
    onTheme: (Look) -> Unit
) {
    val context = activity
    val scope = rememberCoroutineScope()

    val appSelectionPrefs = remember {
        context.getSharedPreferences("strictfocus_app_selection", Context.MODE_PRIVATE)
    }
    // Multi-select: every checked app is blocked when Start is pressed.
    var selected by remember {
        mutableStateOf(appSelectionPrefs.getStringSet("selected_packages", null)?.toSet() ?: emptySet())
    }
    LaunchedEffect(selected) {
        appSelectionPrefs.edit().putStringSet("selected_packages", selected.toSet()).apply()
    }

    val favoritePrefs = remember {
        context.getSharedPreferences("strictfocus_favorites", Context.MODE_PRIVATE)
    }
    var favorites by remember {
        mutableStateOf(favoritePrefs.getStringSet("favorite_packages", emptySet())?.toSet() ?: emptySet())
    }
    LaunchedEffect(favorites) {
        favoritePrefs.edit().putStringSet("favorite_packages", favorites.toSet()).apply()
    }

    var goalMinutes by remember { mutableIntStateOf(favoritePrefs.getInt("goal_minutes", 120)) }
    var stats by remember { mutableStateOf(FocusStatsStore.load(context)) }
    var report by remember { mutableStateOf(Attempts.report(context)) }
    val progress = remember(stats, report) { Badges.progress(context) }
    var newBadges by remember { mutableStateOf(emptyList<Badge>()) }
    val groups = Plans.data.collectAsState().value.groups

    var appFilter by rememberSaveable { mutableStateOf(ALL) } // ALL, FAVORITES or the id of a group
    val sessions by Sessions.all.collectAsState()
    var editing by remember { mutableStateOf<Session?>(null) }
    var starting by remember { mutableStateOf<Session?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var durationMinutes by rememberSaveable { mutableIntStateOf(favoritePrefs.getInt("last_minutes", 120)) }
    LaunchedEffect(durationMinutes) { favoritePrefs.edit().putInt("last_minutes", durationMinutes).apply() }
    var choosing by rememberSaveable { mutableStateOf(false) } // the list of apps, in the place of the timer
    var exact by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = focus, 1 = blocked apps, 2 = timer, 3 = practice, 4 = settings
    LaunchedEffect(activity.openSession, sessions) {
        val asked = sessions.find { it.id == activity.openSession } ?: return@LaunchedEffect
        selectedTab = 0
        choosing = false
        starting = asked
        activity.openSession = null
    }
    LaunchedEffect(activity.openTimer) {
        if (activity.openTimer) {
            selectedTab = 2
            activity.openTimer = false
        }
    }
    LaunchedEffect(activity.openToday) {
        if (activity.openToday) {
            selectedTab = 1
            activity.openToday = false
        }
    }
    var search by rememberSaveable { mutableStateOf("") }
    val sites by Extras.sites.collectAsState()
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var access by remember { mutableStateOf(PhoneAccess.read(context)) }

    // Schedule popup state
    var pendingApp by remember { mutableStateOf<InstalledApp?>(null) }
    var scheduleStart by remember { mutableLongStateOf(0L) }
    var scheduleEnd by remember { mutableLongStateOf(0L) }
    var clockPackage by remember { mutableStateOf<String?>(null) }

    // Ticks every second so blocks switch on and off on time. Only read through derivedStateOf,
    // so the screen is redrawn when something visible changes and not on every tick.
    val nowMillis = remember { mutableLongStateOf(FocusClock.now()) }
    val storedRules by StrictLockManager.rules.collectAsState()
    val activeRules by remember {
        derivedStateOf { storedRules.orEmpty().filter { it.isActiveAt(nowMillis.longValue) } }
    }
    val blocks by remember {
        derivedStateOf {
            val now = nowMillis.longValue
            storedRules.orEmpty().filter { !it.isExpiredAt(now) }.groupBy { it.packageName }
                .mapValues { (_, rules) ->
                    AppBlock(
                        activeUntil = rules.filter { it.isActiveAt(now) }.maxOfOrNull { it.endMillis },
                        // What a weekly plan or the rounds will block later can still be blocked by hand.
                        nextStart = rules.filter { it.startMillis > now && it.source == null }.minOfOrNull { it.startMillis }
                    )
                }
                .filterValues { it.activeUntil != null || it.nextStart != null }
        }
    }

    val hasWords = Flashcards.cards.collectAsState().value.isNotEmpty()
    var seen by remember { mutableIntStateOf(0) } // so often this page came to the front; words may have been answered in between
    val update by Updates.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            seen++
            StrictLockManager.syncClock()
            PaymentPause.end(context, inApp = true) // Fokus is open, so the payment app isn't
            access = PhoneAccess.read(context)
            stats = FocusStatsStore.load(context)
            report = Attempts.report(context)
            newBadges = newBadges + Badges.takeNew(context, Badges.progress(context))
            FocusGuardService.update(context)
            access = PhoneAccess.read(context) // the guard may have turned accessibility on again
            Updates.resumed()
            Updates.checkQuietly(context)
            launch { apps = loadInstalledApps(context) }
            if (Flashcards.cards.value.isEmpty()) launch { Flashcards.refresh() } // Deutschly may have been opened in between
            var day = dayKey(System.currentTimeMillis())
            while (true) {
                nowMillis.longValue = FocusClock.now()
                val today = dayKey(System.currentTimeMillis())
                if (today != day) { // midnight, with the page open
                    day = today
                    stats = FocusStatsStore.load(context)
                    report = Attempts.report(context)
                }
                delay(1000)
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { access = PhoneAccess.read(context) }

    val installed = remember(apps, sites) {
        apps?.let { all -> (all + Extras.items(all, sites)).sortedBy { it.label.lowercase() } }.orEmpty()
    }
    val labels = remember(installed) { installed.associate { it.packageName to it.label } }
    // A group can be deleted while it is chosen here.
    val inFilter = if (appFilter == FAVORITES) favorites else groups.find { it.id == appFilter }?.packages
    val filteredApps = remember(installed, inFilter, search) {
        val query = search.trim()
        installed.filter { app ->
            (inFilter == null || app.packageName in inFilter) &&
                    app.label.contains(query, ignoreCase = true)
        }
    }
    // Apps that are already blocked, or no longer installed, don't count.
    val toBlock = remember(installed, selected, blocks) {
        installed.map { it.packageName }.filter { it in selected && it !in blocks }
    }

    fun openSchedule(app: InstalledApp) {
        val now = FocusClock.now()
        scheduleStart = now
        scheduleEnd = now + 60 * 60_000L // default: 1 hour
        pendingApp = app
    }

    /** False while blocks can't work; then it opens the setting that is missing. */
    fun canBlock(): Boolean {
        // Read again: the phone may have switched it off while this page was open.
        val on = turnOnAccessibility(context)
        access = PhoneAccess.read(context)
        if (on) return true
        openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        // The phone's own message: the settings page covers ours.
        android.widget.Toast.makeText(
            context, "Enable Fokus Accessibility Service, then return here.", android.widget.Toast.LENGTH_LONG
        ).show()
        return false
    }

    fun block(packages: Collection<String>, length: Long) {
        if (!canBlock()) return
        scope.launch {
            val now = FocusClock.now()
            runCatching {
                StrictLockManager.addRules(context, packages, now, now + length)
            }.onSuccess {
                nowMillis.longValue = FocusClock.now()
                FocusStatsStore.recordPlannedSession(context, (length / 60_000L).toInt(), packages.size)
                stats = FocusStatsStore.load(context)
                if (!access.notifications && Build.VERSION.SDK_INT >= 33) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(StrictBlockActivity.intent(context))
                }
            }.onFailure {
                Toasts.show(it.message ?: "Could not start the focus session.", isError = true)
            }
        }
    }

    fun startRounds(rounds: RoundSettings) {
        if (!canBlock()) return
        val elapsed = android.os.SystemClock.elapsedRealtime()
        val timer = FocusTimer.state.value
        // One that is over and still ringing makes room.
        if (timer.isOver(elapsed)) FocusTimer.reset()
        if (FocusRounds.phase()?.isOver == true) FocusRounds.stop()
        if (FocusRounds.startedAt.value != null || FocusTimer.state.value.run { isRunning || isPaused }) {
            Toasts.show("Stop the timer that is running first.", isError = true)
            selectedTab = 2
            return
        }
        scope.launch {
            FocusRounds.start(rounds)
            nowMillis.longValue = FocusClock.now()
            stats = FocusStatsStore.load(context)
            if (!access.notifications && Build.VERSION.SDK_INT >= 33) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            selectedTab = 2
        }
    }

    if (exact) LengthDialog(isDark, durationMinutes, { durationMinutes = it }) { exact = false }
    val sheets = remember { SheetHost() }
    CompositionLocalProvider(LocalSheetHost provides sheets) { Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = backgroundColor(isDark), contentWindowInsets = WindowInsets(0),
        bottomBar = {
            Column {
                if (selectedTab == 0) {
                    if (choosing) ChooseBar(isDark, toBlock) { choosing = false }
                    else StartBar(isDark, toBlock, adding = activeRules.isNotEmpty()) { block(toBlock, durationMinutes * 60_000L) }
                }
                BottomMenu(isDark, selectedTab, needsSetup = !access.accessibility || access.missing > 0) {
                    selectedTab = it
                    choosing = false // a tap on Focus leads back to the sun as well
                }
            }
        }
    ) { padding ->
        val list = rememberLazyListState()
        val page = if (choosing && selectedTab == 0) -1 else selectedTab
        var listPage by rememberSaveable { mutableIntStateOf(page) }
        LaunchedEffect(page) {
            // Another page starts at its top.
            if (listPage != page) list.scrollToItem(0)
            listPage = page
        }
        BackHandler(page == -1) { choosing = false }
        val shownAt = remember(page) { android.os.SystemClock.uptimeMillis() }
        // The new page comes from the side its icon is on.
        val arrive = remember { Animatable(1f) }
        var from by remember { mutableFloatStateOf(1f) }
        var before by remember { mutableIntStateOf(page) }
        LaunchedEffect(page) {
            if (before == page) return@LaunchedEffect
            val places = listOf(-1, 0, 2, 3, 1, 4)
            from = if (places.indexOf(page) > places.indexOf(before)) 1f else -1f
            before = page
            arrive.snapTo(0f)
            arrive.animateTo(1f, tween(280, easing = DaybookEase))
        }
        CompositionLocalProvider(LocalPageShownAt provides shownAt) { LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(padding).graphicsLayer {
                translationX = (1f - arrive.value) * from * 48.dp.toPx()
                alpha = 0.3f + 0.7f * arrive.value
            },
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            part("header", "header", wide = true) {
                when (page) {
                    -1 -> SkyHeader(isDark, Hour.Morning, "Apps to block", "Tap to choose. Hold an app to schedule a block.")
                    0 -> {
                        val until by remember(durationMinutes) { derivedStateOf { formatTime(nowMillis.longValue + durationMinutes * 60_000L) } }
                        val minute by remember { derivedStateOf { nowMillis.longValue; minuteOfDay() } } // looks every second
                        val facts = remember(stats, report, seen) {
                            listOf(
                                if (stats.todayMinutes > 0) "${hoursText(stats.todayMinutes)} of focus planned today" else "No focus planned yet today",
                                "Times you held back today: ${report.tries.last()}",
                                "Days in a row: ${stats.streakDays}",
                                "Urges let go in all: ${Play.beatenAll(context)}"
                            )
                        }
                        SunDial(
                            isDark, minute, durationMinutes, until, Modifier.fillMaxWidth(), onExact = { exact = true }, onNew = { adding = true },
                            onPulled = { length ->
                                if (toBlock.isEmpty()) Toasts.show("Choose apps first, then pull the sun down.", isError = true)
                                else {
                                    durationMinutes = length
                                    block(toBlock, length * 60_000L)
                                }
                            }, facts = facts
                        ) { durationMinutes = it }
                    }
                    1 -> {
                        val minute by remember { derivedStateOf { nowMillis.longValue; minuteOfDay() } }
                        val best = remember(stats, minute) { FocusStatsStore.bestByNow(context, minute) }
                        val aim = goalMinutes.coerceAtLeast(1).toFloat()
                        SkyHeader(
                            isDark, Hour.Noon, hoursText(stats.todayMinutes), dayText(stats) + (best?.let { "\n" + raceText(stats.todayMinutes, it.first) } ?: ""),
                            big = true, sunny = stats.todayMinutes / aim, ghost = best?.let { it.first / aim }
                        )
                    }
                    2 -> TimerHead(isDark)
                    3 -> {
                        val goal by Flashcards.goal.collectAsState()
                        val words by Flashcards.cards.collectAsState()
                        val done = remember(seen, words) { Flashcards.today() }
                        SkyHeader(isDark, Hour.Morning, "Practice", if (words.isEmpty()) null else cardsToday(done, goal), sunny = done / goal.coerceAtLeast(1).toFloat())
                    }
                    else -> SkyHeader(isDark, Hour.Calm, "Settings")
                }
            }

            if (page == 0 && activeRules.isNotEmpty()) part("running", "running") { RunningLine(isDark, activeRules, nowMillis) { selectedTab = 1 } }

            // What is missing for a block that lasts
            if (selectedTab != 4 && selectedTab != 3 && page != -1) {
                if (!access.accessibility) part("accessibility", "warning") {
                    WarningCard(isDark, "Accessibility service is off, so blocks won't work. Tap to turn it on.") {
                        if (turnOnAccessibility(context)) access = PhoneAccess.read(context)
                        else openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                } else if (access.missing > 0) part("setup", "warning") {
                    WarningCard(
                        isDark,
                        "The phone may end a block early. ${access.missing} " +
                                "${if (access.missing == 1) "setting is" else "settings are"} missing. Tap to fix."
                    ) { selectedTab = 4 }
                }
            }

            when (selectedTab) {
                2 -> part("timer", "timer") { TimerTab(isDark, installed, selected) { selected = it } }
                3 -> {
                    if (hasWords) part("words", "words") {
                        val minute by remember { derivedStateOf { nowMillis.longValue / 60_000 } }
                        val goal by Flashcards.goal.collectAsState()
                        val words by Flashcards.cards.collectAsState()
                        val hidden by Flashcards.hidden.collectAsState()
                        val (ready, next) = remember(minute, seen, words, hidden) { Flashcards.ready() to Flashcards.nextAt() }
                        Box(Modifier.slideIn(1)) {
                            WordsCard(isDark, remember(minute, seen) { Flashcards.today() }, goal, ready, next, remember(seen, words, hidden) { Flashcards.difficult().size }, onDifficult = { context.startActivity(WordsActivity.intent(context, difficult = true)) }, onSay = { context.startActivity(WordsActivity.intent(context, say = true)) }) { context.startActivity(WordsActivity.intent(context)) }
                        }
                    }
                    else part("words", "words") {
                        TimerCard(isDark, Modifier.slideIn(1)) {
                            CardTitle(isDark, "Words", Lucide.Cards, Tone.Purple)
                            Spacer(Modifier.height(6.dp))
                            Note(isDark, when (remember(seen) { Flashcards.source() }) {
                                Flashcards.Source.NoApp -> "Your words come from Deutschly, which isn't on this phone."
                                Flashcards.Source.OldApp -> "Your words come from Deutschly. Update it, open it once, then come back."
                                else -> "Your words come from Deutschly. Open it once, then come back."
                            })
                        }
                    }
                    part("sentences", "sentences") {
                        val sentences by Sentences.all.collectAsState()
                        val changed by Sentences.changed.collectAsState()
                        SentencesCard(isDark, remember(sentences, changed) { Sentences.chosen().size }, remember(sentences, changed) { Sentences.seen() }) { context.startActivity(WordsActivity.sentences(context)) }
                    }
                }
                4 -> part("settings", "settings") {
                    SettingsTab(isDark, look, access, update, installed, onTheme, onRestored = { activity.recreate() }) { access = PhoneAccess.read(context) }
                }

                0 -> if (!choosing) {
                    part("sessions", "sessions") {
                        Box(Modifier.slideIn(0)) { SessionRow(isDark, sessions, onStart = { starting = it }, onEdit = { editing = it }) }
                    }
                    part("chosen", "chosen") { Box(Modifier.slideIn(1)) { ChosenApps(isDark, toBlock, labels) { choosing = true } } }
                    part("plans", "plans") { PlansTab(isDark, installed, access.usage) }
                } else {

                    // What the list shows; "Select all" then takes the whole group.
                    part("filters", "filters") {
                        Segmented(
                            isDark,
                            listOf(
                                Segment(ALL, "All", installed.size),
                                Segment(FAVORITES, "Favorites", installed.count { it.packageName in favorites })
                            ) + groups.map { group -> Segment(group.id, group.name, installed.count { it.packageName in group.packages }) },
                            if (inFilter == null) ALL else appFilter, Modifier.fillMaxWidth().slideIn(1)
                        ) { appFilter = it }
                    }

                    part("search", "search") {
                        OneField(isDark, search, "Search apps", "Search apps", Modifier.slideIn(1), Lucide.Search) { search = it }
                    }

                    // The apps, as rows of one panel
                    item(key = "choose", contentType = "heading") {
                        val free = filteredApps.map { it.packageName }.filter { it !in blocks }.toSet()
                        val allChosen = free.isNotEmpty() && selected.containsAll(free)
                        Row(
                            Modifier.fillMaxWidth().slideIn(2).heightIn(min = 48.dp).padding(start = 20.dp, end = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (toBlock.isEmpty()) "None selected" else "${toBlock.size} selected",
                                    color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = PanelWeight, fontFamily = UiFont
                                )
                            }
                            if (toBlock.isNotEmpty()) OneButton(isDark, "Clear", ButtonKind.Ghost, small = true, tone = Tone.Red) { selected = emptySet() }
                            if (free.isNotEmpty() && !allChosen) OneButton(isDark, "Select all", ButtonKind.Ghost, small = true, tone = Tone.Blue) {
                                selected = selected + free
                            }
                        }
                    }

                    if (apps == null) item(key = "loading", contentType = "loading") {
                        Box(
                            Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator(Modifier.size(28.dp), color = accentColor(isDark), strokeWidth = 3.dp) }
                    } else if (filteredApps.isEmpty()) item(key = "empty", contentType = "empty") {
                        val noFavorites = appFilter == FAVORITES && search.isBlank()
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            EmptyState(
                                isDark, if (noFavorites) Lucide.Star else Lucide.Search, if (noFavorites) "No favorite apps yet" else "No apps found",
                                if (noFavorites) "Tap the star beside an app to add it to Favorites." else "Try another app name.",
                                scene = if (noFavorites) null else ({ SearchScene(isDark, Modifier.size(180.dp, 84.dp)) })
                            ) {
                                OneButton(isDark, "Show all apps", ButtonKind.Secondary, Modifier.padding(top = 8.dp)) { search = ""; appFilter = ALL }
                            }
                        }
                    } else itemsIndexed(filteredApps, key = { _, app -> app.packageName }, contentType = { _, _ -> "app" }) { i, app ->
                        val pkg = app.packageName
                        AppRow(
                            modifier = Modifier.animateItem().slideIn(i + 2),
                            app = app,
                            isDark = isDark,
                            isSelected = pkg in selected,
                            isFavorite = pkg in favorites,
                            block = blocks[pkg],
                            onToggle = { selected = if (pkg in selected) selected - pkg else selected + pkg },
                            onSchedule = { openSchedule(app) },
                            onFavorite = { favorites = if (pkg in favorites) favorites - pkg else favorites + pkg }
                        )
                    }
                }

                1 -> {
                    part("blocked", "card") {
                        TimerCard(isDark, Modifier.slideIn(0)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CardTitle(isDark, "Blocked apps", Lucide.Lock, Tone.Purple, Modifier.weight(1f))
                                if (blocks.isNotEmpty()) OneIconButton(isDark, Lucide.Plus, "New block", size = 20.dp, tint = mainTextColor(isDark)) { adding = true }
                            }
                            if (blocks.isEmpty()) EmptyState(
                                isDark, Lucide.Ban, "Nothing is blocked", "Start a block to see the apps and the time left here.",
                                scene = { NightScene(isDark, Modifier.fillMaxWidth().height(130.dp)) }
                            ) {
                                OneButton(isDark, "New block", ButtonKind.Primary, Modifier.padding(top = 8.dp), icon = Lucide.Plus) { adding = true }
                            } else {
                                Spacer(Modifier.height(8.dp))
                                // Blocked now first, then the scheduled ones.
                                blocks.toList().sortedWith(
                                    compareBy({ it.second.activeUntil == null }, { (labels[it.first] ?: appName(context, it.first)).lowercase() })
                                ).forEachIndexed { i, (pkg, block) ->
                                    key(pkg) {
                                        if (i > 0) HorizontalDivider(color = lineColor(isDark))
                                        BlockedRow(isDark, labels[pkg] ?: appName(context, pkg), pkg, block, nowMillis) { clockPackage = pkg }
                                    }
                                }
                            }
                        }
                    }
                    part("yourday", "yourday") {
                        val today by ScreenTime.today.collectAsState()
                        val screen by ScreenTime.rules.collectAsState()
                        val wordGoal by Flashcards.goal.collectAsState()
                        val words by Flashcards.cards.collectAsState()
                        val cards = remember(seen, words) { Flashcards.today() }
                        val used = ((today?.total ?: 0L) / 60_000L).toInt()
                        val most = screen.goal.takeIf { it > 0 } ?: 240
                        Box(Modifier.slideIn(0)) {
                            YourDayCard(isDark, listOfNotNull(
                                DayRing("Focus", hoursText(stats.todayMinutes), stats.todayMinutes / goalMinutes.coerceAtLeast(1).toFloat(), Tone.Green, "of ${hoursText(goalMinutes)}"),
                                DayRing("Screen", hoursText(used), used / most.toFloat(), Tone.Orange, if (access.usage) "of ${hoursText(most)}" else "needs usage access"),
                                if (words.isEmpty()) null else DayRing("Words", "$cards", cards / wordGoal.coerceAtLeast(1).toFloat(), Tone.Purple, "of $wordGoal cards")
                            ))
                        }
                    }
                    part("habits", "habits") { Box(Modifier.slideIn(1)) { HabitsCard(isDark) } }
                    part("scratch", "scratch") { Box(Modifier.slideIn(1)) { ScratchSection(isDark, seen) { seen++ } } }
                    part("tower", "tower") {
                        val minute by remember { derivedStateOf { nowMillis.longValue / 60_000 } }
                        Box(Modifier.slideIn(1)) { TowerCard(isDark, seen, minute, activeRules.isNotEmpty() && report.tries.last() > 0) }
                    }
                    part("hill", "hill") {
                        Box(Modifier.slideIn(1)) { HillCard(isDark, activeRules.isNotEmpty(), stats.todayMinutes > 0, stats.todayMinutes, goalMinutes, seen) }
                    }
                    part("screen", "screen") {
                        val today by ScreenTime.today.collectAsState()
                        val days by ScreenTime.days.collectAsState()
                        val rules by ScreenTime.rules.collectAsState()
                        KeepScreenTime()
                        Box(Modifier.slideIn(1)) {
                            ScreenTimeCard(isDark, access.usage, today, remember(days, today) { ScreenTime.yesterday() }, rules.goal, labels, remember(today) { System.currentTimeMillis() }) {
                                context.startActivity(ScreenTimeActivity.intent(context, it))
                            }
                        }
                    }
                    part("stats", "stats") {
                        Box(Modifier.slideIn(1)) {
                            FocusAnalyticsCard(stats, goalMinutes, isDark) {
                                goalMinutes = it
                                favoritePrefs.edit().putInt("goal_minutes", it).apply()
                            }
                        }
                    }
                    part("numbers", "numbers") {
                        val words by Flashcards.cards.collectAsState()
                        DayNumbers(isDark, if (words.isEmpty()) null else remember(seen, words) { Flashcards.learned() }, report.tries.last(), stats.streakDays)
                    }
                    part("days", "days") { Box(Modifier.slideIn(2)) { DaysCard(isDark, goalMinutes, remember(stats) { FocusStatsStore.allDays(context) }) } }
                    part("badges", "badges") { Box(Modifier.slideIn(3)) { BadgesCard(isDark, progress) } }
                    part("report", "report") { Box(Modifier.slideIn(4)) { WeekReportCard(isDark, report, labels, ScreenTime.days.collectAsState().value.let { days -> remember(days, report) { ScreenWeek.of(days) } }) } }
                }
            }
        } }

        TopCover(isDark, list)

        if (update.offer) UpdateDialog(isDark, update)
        else newBadges.firstOrNull()?.let { androidx.compose.runtime.key(it) { BadgeDialog(isDark, it, progress, isNew = true) { newBadges = newBadges - it } } }

        editing?.let { SessionDialog(isDark, it, installed, isNew = sessions.none { old -> old.id == it.id }) { editing = null } }
        // Until the list is there, every app looks removed.
        if (apps != null) starting?.let { session ->
            val packages = session.packages.filterTo(mutableSetOf()) { it in labels }
            val length = remember(session) { if (session.kind == SessionKind.Rounds) 0L else session.length(FocusClock.now()) }
            if (packages.isEmpty()) LaunchedEffect(session) { // all of them were removed from the phone
                starting = null
                editing = session
            } else StartDialog(
                isDark, packages, if (session.kind == SessionKind.Rounds) session.rounds else null, length, isTimer = false,
                onBlock = {
                    starting = null
                    if (session.kind == SessionKind.Rounds) startRounds(session.rounds.copy(packages = packages))
                    else block(packages, session.length(FocusClock.now()))
                },
                onOnlyTimer = null, onDismiss = { starting = null }, onChange = {
                    starting = null
                    editing = session
                }
            )
        }

        LaunchedEffect(activity.openNew, apps) {
            if (activity.openNew && apps != null) {
                adding = true
                activity.openNew = false
            }
        }
        if (adding && apps != null) NewBlockSheet(
            isDark, installed, toBlock.toSet(), durationMinutes,
            onStart = { packages, minutes ->
                adding = false
                block(packages, minutes * 60_000L)
            },
            onDismiss = { adding = false }
        )

        // Closed when the block ends, so it doesn't open by itself at the next one.
        LaunchedEffect(clockPackage, blocks) { if (blocks[clockPackage]?.activeUntil == null) clockPackage = null }
        clockPackage?.let { pkg ->
            blocks[pkg]?.activeUntil?.let { end ->
                SessionClockDialog(
                    isDark = isDark,
                    appLabel = labels[pkg] ?: appName(context, pkg),
                    endMillis = end,
                    others = blocks.count { it.key != pkg && it.value.activeUntil != null },
                    onAdd = { minutes, all ->
                        clockPackage = null
                        val now = FocusClock.now()
                        val longer = blocks.filter { (it.key == pkg || all) && it.value.activeUntil != null }.map { (name, block) ->
                            BlockRule(name, now, (maxOf(block.activeUntil!!, now) + minutes * 60_000L).coerceAtMost(now + 86_400_000L))
                        }
                        // The added time comes after what is blocked already.
                        val from = System.currentTimeMillis() + ((blocks[pkg]?.activeUntil ?: now) - now).coerceAtLeast(0L)
                        scope.launch {
                            runCatching { StrictLockManager.add(context, longer) }.onSuccess {
                                FocusStatsStore.recordPlannedSession(context, minutes, longer.size, isNew = false, from = from)
                                stats = FocusStatsStore.load(context)
                                val until = longer.first { it.packageName == pkg }.endMillis
                                Toasts.show(
                                    if (longer.size > 1) "${longer.size} apps are blocked longer"
                                    else "${labels[pkg] ?: appName(context, pkg)} is blocked until ${formatTime(until)}"
                                )
                            }.onFailure { Toasts.show(it.message ?: "Could not save the block.", isError = true) }
                        }
                    },
                    onDismiss = { clockPackage = null }
                )
            }
        }

        // Schedule popup
        pendingApp?.let { app ->
            ScheduleDialog(
                isDark = isDark,
                app = app,
                startMillis = scheduleStart,
                endMillis = scheduleEnd,
                onStartChange = {
                    // Moving the start keeps the chosen length.
                    scheduleEnd += it - scheduleStart
                    scheduleStart = it
                },
                onEndChange = { scheduleEnd = it },
                onDismiss = { pendingApp = null },
                onConfirm = {
                    if (!canBlock()) return@ScheduleDialog
                    val start = scheduleStart
                    val end = scheduleEnd
                    scope.launch {
                        runCatching {
                            StrictLockManager.addRules(context, listOf(app.packageName), start, end)
                        }.onSuccess {
                            nowMillis.longValue = FocusClock.now()
                            FocusStatsStore.recordPlannedSession(context, ((end - start) / 60_000L).toInt(), 1, from = System.currentTimeMillis() + (start - FocusClock.now()).coerceAtLeast(0L))
                            stats = FocusStatsStore.load(context)
                            Toasts.show(
                                if (start <= FocusClock.now()) "${app.label} is blocked"
                                else "${app.label} will be blocked from ${formatTime(start)}"
                            )
                            selected = selected - app.packageName
                            pendingApp = null
                            selectedTab = 1
                        }.onFailure {
                            Toasts.show(it.message ?: "Could not save the block.", isError = true)
                        }
                    }
                }
            )
        }
    }
    SheetLayer(sheets)
    ToastHost(isDark, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (selectedTab == 0) 150.dp else 84.dp))
    } }
}

/** One part of a page, with room around it. Only the sky at the top is [wide]. */
private fun LazyListScope.part(key: String, type: String, wide: Boolean = false, content: @Composable () -> Unit) =
    item(key = key, contentType = type) { Box(Modifier.padding(horizontal = if (wide) 0.dp else 20.dp).padding(bottom = if (wide) 12.dp else 18.dp)) { content() } }

/** How today is next to yesterday. */
private fun dayText(stats: FocusStats): String {
    val yesterday = stats.weeklyMinutes[stats.weeklyMinutes.size - 2]
    val more = stats.todayMinutes - yesterday
    return when {
        stats.todayMinutes == 0 -> "Nothing planned yet today"
        yesterday == 0 -> "planned today"
        more == 0 -> "as much as yesterday"
        else -> hoursText(kotlin.math.abs(more)) + if (more > 0) " more than yesterday" else " less than yesterday"
    }
}

/** Today next to the best other day, at this time of day. */
internal fun raceText(today: Int, best: Int): String = when {
    today == best -> "level with your best day at this hour"
    today > best -> "${hoursText(today - best)} ahead of your best day"
    else -> "${hoursText(best - today)} behind your best day"
}

/** What is blocked right now; a tap shows it. */
@Composable
private fun RunningLine(isDark: Boolean, activeRules: List<BlockRule>, now: LongState, onBlocked: () -> Unit) {
    val end = activeRules.maxOf { it.endMillis }
    val left by remember(end) { derivedStateOf { formatRemaining(end - now.longValue) } }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Show the blocked apps", onClick = onBlocked).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BeatDot(sunColor(isDark))
        Text(
            "${appCount(activeRules.map { it.packageName }.distinct())} blocked, $left left", color = mainTextColor(isDark), fontSize = 15.sp,
            fontFamily = UiFont, modifier = Modifier.weight(1f)
        )
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
    }
}

/** The small numbers of the day, one under the other. [words] is null without word cards. */
@Composable
private fun DayNumbers(isDark: Boolean, words: Int?, heldBack: Int, streak: Int) = Column {
    listOfNotNull(words?.let { "Words" to "$it" }, "Times you held back" to "$heldBack", "Urges let go" to "${Play.beaten(androidx.compose.ui.platform.LocalContext.current)}", "Days in a row" to "$streak").forEach { (name, value) ->
        NumberRow(isDark, name, value)
        HorizontalDivider(color = lineColor(isDark))
    }
}

@Composable
internal fun NumberRow(isDark: Boolean, name: String, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically
) {
    Text(name, color = mainTextColor(isDark), fontSize = 15.sp, fontFamily = UiFont, modifier = Modifier.weight(1f))
    Text(value, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont)
}

@Composable
private fun WarningCard(isDark: Boolean, text: String, onClick: () -> Unit) =
    TapSurface(onClick, Modifier.fillMaxWidth(), shape = TileShape, color = warningSoftColor(isDark)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Lucide.Warning, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(18.dp))
            Text(text, color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont, modifier = Modifier.weight(1f))
            Icon(Lucide.ChevronRight, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(16.dp))
        }
    }

@Composable
internal fun IconTile(isDark: Boolean, label: String, packageName: String) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(fieldColor(isDark)),
        contentAlignment = Alignment.Center
    ) {
        if (Extras.isSite(packageName)) Icon(Lucide.Globe, contentDescription = null, tint = accentColor(isDark), modifier = Modifier.size(18.dp))
        else AppIcon(packageName) {
            Text(
                label.take(1).uppercase(),
                color = accentColor(isDark), fontWeight = LabelWeight, fontFamily = UiFont
            )
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledApp,
    isDark: Boolean,
    isSelected: Boolean,
    isFavorite: Boolean,
    block: AppBlock?,
    onToggle: () -> Unit,
    onSchedule: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        HorizontalDivider(color = lineColor(isDark))
        Row(
            // A tap selects at once. Waiting for a double tap made every tap feel slow.
            // Blocked apps can't be selected or rescheduled from here.
            Modifier.fillMaxWidth().semantics {
                if (block == null) {
                    role = Role.Checkbox
                    toggleableState = if (isSelected) ToggleableState.On else ToggleableState.Off
                }
            }.combinedClickable(
                enabled = block == null, onClick = onToggle, onLongClickLabel = "Schedule a block", onLongClick = onSchedule
            ).heightIn(min = 52.dp).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(isDark, app.label, app.packageName)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    app.label, color = if (block == null) mainTextColor(isDark) else faintColor(isDark),
                    fontWeight = FontWeight.Medium, fontSize = 15.sp, fontFamily = UiFont,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (block != null) Text(
                    describe(block),
                    color = if (block.activeUntil != null) successColor(isDark) else accentTextColor(isDark),
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = UiFont
                )
            }
            OneIconButton(
                isDark, if (isFavorite) Lucide.StarFilled else Lucide.Star, if (isFavorite) "Remove from favorites" else "Add to favorites",
                Modifier.pop(isFavorite), tint = if (isFavorite) sunColor(isDark) else faintColor(isDark), onClick = onFavorite
            )
            Spacer(Modifier.width(10.dp))
            if (block == null) TickBox(isDark, isSelected)
            else Icon(Lucide.Lock, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.padding(2.dp).size(16.dp))
        }
    }
}

private fun describe(block: AppBlock): String = when {
    block.activeUntil != null -> "Blocked now · until ${formatTime(block.activeUntil)}"
    block.nextStart != null -> "Scheduled · ${formatDay(block.nextStart)} ${formatTime(block.nextStart)}"
    else -> ""
}

@Composable
private fun BlockedRow(
    isDark: Boolean,
    label: String,
    packageName: String,
    block: AppBlock,
    now: LongState,
    onShowClock: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(isDark, label, packageName)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label, color = mainTextColor(isDark),
                fontWeight = FontWeight.Medium, fontSize = 15.sp, fontFamily = UiFont,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                describe(block),
                color = if (block.activeUntil != null) successColor(isDark) else accentColor(isDark),
                fontSize = 12.sp, fontFamily = UiFont
            )
        }

        // Timer: tap to open the clock popup
        if (block.activeUntil != null) {
            val left by remember(block.activeUntil) {
                derivedStateOf { formatRemaining(block.activeUntil - now.longValue) }
            }
            TapSurface(onShowClock, shape = ButtonShape, color = mainButtonColor(isDark)) {
                Row(
                    modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Lucide.Timer,
                        contentDescription = null,
                        tint = onSunColor(isDark),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        left, color = onSunColor(isDark),
                        fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
                    )
                }
            }
        }
    }
}

private enum class Picking { StartDay, StartTime, EndDay, EndTime }

@Composable
private fun ScheduleDialog(
    isDark: Boolean,
    app: InstalledApp,
    startMillis: Long,
    endMillis: Long,
    onStartChange: (Long) -> Unit,
    onEndChange: (Long) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val durationMs = endMillis - startMillis

    val error: String? = when {
        durationMs < 60_000L -> "The end must be after the start."
        endMillis <= FocusClock.now() -> "The end time has already passed."
        durationMs > 86_400_000L -> "A block can be up to 24 hours."
        else -> null
    }

    var picking by remember { mutableStateOf<Picking?>(null) }
    picking?.let { what ->
        val close = { picking = null }
        when (what) {
            Picking.StartDay -> DayPicker(startMillis, { y, m, d -> onStartChange(withDate(startMillis, y, m, d)) }, close)
            Picking.StartTime -> ClockPicker(startMillis, { h, min -> onStartChange(withTime(startMillis, h, min)) }, close)
            Picking.EndDay -> DayPicker(endMillis, { y, m, d -> onEndChange(withDate(endMillis, y, m, d)) }, close)
            Picking.EndTime -> ClockPicker(endMillis, { h, min -> onEndChange(withTime(endMillis, h, min)) }, close)
        }
    }

    OneDialog(isDark, "Schedule a block", onDismiss, error = error, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss)
        OneButton(isDark, "Done", ButtonKind.Primary, enabled = error == null, onClick = onConfirm)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(isDark, app.label, app.packageName)
            RowTitle(isDark, app.label)
        }
        Row(
            modifier = Modifier.fillMaxWidth().sideScroll(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(30 to "30 min", 60 to "1 hour", 120 to "2 hours", 240 to "4 hours").forEach { (mins, label) ->
                FilterButton(isDark, label, durationMs == mins * 60_000L) { onEndChange(startMillis + mins * 60_000L) }
            }
        }
        TimeCard(
            isDark, label = "From", millis = startMillis,
            onDate = { picking = Picking.StartDay }, onTime = { picking = Picking.StartTime }
        )
        TimeCard(
            isDark, label = "To", millis = endMillis,
            onDate = { picking = Picking.EndDay }, onTime = { picking = Picking.EndTime }
        )
        if (error == null) Note(isDark, "Blocks ${app.label} for ${formatDuration(durationMs)}.")
    }
}

@Composable
private fun TimeCard(
    isDark: Boolean,
    label: String,
    millis: Long,
    onDate: () -> Unit,
    onTime: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(isDark, label)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickButton(isDark, Lucide.CalendarDays, SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(millis), Modifier.weight(1.2f), onDate)
            PickButton(isDark, Lucide.Clock, formatTime(millis), Modifier.weight(1f), onTime)
        }
    }
}

/** Shows a day or a time as a field; a tap opens its picker. */
@Composable
private fun PickButton(isDark: Boolean, icon: ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) =
    TapSurface(onClick, modifier.heightIn(min = 46.dp), shape = TileShape, color = fieldColor(isDark)) {
        Row(
            Modifier.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
            Text(text, color = mainTextColor(isDark), fontSize = 15.sp, fontFamily = UiFont, maxLines = 1)
        }
    }

@Composable
private fun SessionClockDialog(
    isDark: Boolean,
    appLabel: String,
    endMillis: Long,
    others: Int,
    onAdd: (minutes: Int, all: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var more by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(false) }
    val accent = sunColor(isDark)
    val muted = mutedColor(isDark)
    val textColor = mainTextColor(isDark)

    var now by remember { mutableLongStateOf(FocusClock.now()) }
    var initialRemaining by remember { mutableLongStateOf((endMillis - now).coerceAtLeast(1L)) }
    LaunchedEffect(endMillis) {
        now = FocusClock.now()
        initialRemaining = (endMillis - now).coerceAtLeast(1L)
        while (now < endMillis) {
            delay(1000L)
            now = FocusClock.now()
        }
    }
    val remaining = (endMillis - now).coerceAtLeast(0L)
    val progress = (remaining.toFloat() / initialRemaining.toFloat()).coerceIn(0f, 1f)
    val countdown = formatCountdownHms(remaining)

    OneDialog(isDark, appLabel, onDismiss, footer = {
        if (more == 0) OneButton(isDark, "Got it", ButtonKind.Primary, onClick = onDismiss)
        else {
            OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onDismiss)
            OneButton(isDark, "Block ${FocusTimer.lengthText(more * 60_000L)} longer", ButtonKind.Primary) { onAdd(more, all) }
        }
    }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // Circular countdown ring with a live HH:MM:SS timer in the center.
                Box(
                    modifier = Modifier.size(230.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 13.dp.toPx()
                        val inset = strokeWidth / 2f
                        val arcSize = androidx.compose.ui.geometry.Size(
                            size.width - strokeWidth,
                            size.height - strokeWidth
                        )
                        val topLeft = Offset(inset, inset)
                        drawArc(
                            color = raisedColor(isDark),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth)
                        )
                        drawArc(
                            color = if (remaining <= 60_000L) dangerColor(isDark) else accent,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(
                                width = strokeWidth,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Time left",
                            color = muted,
                            fontSize = 12.sp,
                            fontWeight = LabelWeight,
                            fontFamily = UiFont
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = countdown, style = LocalTextStyle.current.copy(fontFeatureSettings = "lnum, tnum"),
                            color = if (remaining <= 60_000L) dangerColor(isDark) else textColor,
                            fontSize = 40.sp, lineHeight = 1.2.em, letterSpacing = (-0.02).em,
                            fontWeight = NumberWeight,
                            fontFamily = UiFont
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Block ends",
                    color = muted,
                    fontSize = 12.sp,
                    fontWeight = LabelWeight,
                    fontFamily = UiFont
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = formatTime(endMillis),
                    color = textColor,
                    fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
                    fontWeight = HeadingWeight,
                    fontFamily = UiFont
                )
                Text(
                    text = formatDate(endMillis),
                    color = muted,
                    fontSize = 13.sp,
                    fontFamily = UiFont
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "This app stays blocked until the countdown ends.",
                    color = muted,
                    fontSize = 13.sp,
                    fontFamily = UiFont,
                    textAlign = TextAlign.Center
                )
            }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(isDark, "Block it longer")
            Row(Modifier.fillMaxWidth().sideScroll(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours").forEach { (minutes, label) ->
                    FilterButton(isDark, label, more == minutes) { more = if (more == minutes) 0 else minutes }
                }
            }
            if (more > 0) {
                if (others > 0) Row(
                    Modifier.fillMaxWidth().semantics { toggleableState = if (all) ToggleableState.On else ToggleableState.Off }
                        .clickable { all = !all }.heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TickBox(isDark, all)
                    Text(
                        if (others == 1) "Also the other blocked app" else "Also the other $others blocked apps",
                        color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont
                    )
                }
                Note(isDark, "This can't be undone.", warningColor(isDark))
            }
        }
    }
}

internal fun formatCountdownHms(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds)
}

private const val MENU_HIGH = 72
private const val MENU_SIDE = 14
private val MENU_PLUM = Color(0xFF2E2948)
private val MENU_QUIET = Color(0xFFB7B1D3)
private val MENU_GOLD = Color(0xFFF2CB7A)
private val MENU_GOLD_EDGE = Color(0xFFFFE8B5)
private val MENU_ON_GOLD = Color(0xFF3B2900)

/** Five icons on a plum dock. A gold tile slides to the open page. */
@Composable
private fun BottomMenu(isDark: Boolean, selectedTab: Int, needsSetup: Boolean, onSelectTab: (Int) -> Unit) {
    // The pages in the order of their icons.
    val places = listOf(0, 2, 3, 1, 4)
    val place = places.indexOf(selectedTab).toFloat()
    val way = remember { Animatable(place) }
    LaunchedEffect(place) { way.animateTo(place, tween(380, easing = DaybookEase)) }
    Box(
        Modifier.fillMaxWidth().background(backgroundColor(isDark)).navigationBarsPadding().height(MENU_HIGH.dp)
            .padding(start = MENU_SIDE.dp, end = MENU_SIDE.dp, top = 4.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(MENU_PLUM).drawBehind {
                val wide = size.width / places.size
                val middle = wide * (way.value + 0.5f)
                val side = 46.dp.toPx()
                val at = Offset((if (layoutDirection == LayoutDirection.Rtl) size.width - middle else middle) - side / 2f, (size.height - side) / 2f)
                val corner = CornerRadius(10.dp.toPx())
                drawRoundRect(MENU_GOLD, at, Size(side, side), corner)
                drawRoundRect(MENU_GOLD_EDGE, at, Size(side, side), corner, style = Stroke(1.dp.toPx()))
            }.selectableGroup()
        ) {
            MenuItem("Focus", Lucide.Sun, selectedTab == 0, Modifier.weight(1f)) { onSelectTab(0) }
            MenuItem("Timer", Lucide.Clock, selectedTab == 2, Modifier.weight(1f)) { onSelectTab(2) }
            MenuItem("Practice", Lucide.BookOpen, selectedTab == 3, Modifier.weight(1f)) { onSelectTab(3) }
            MenuItem("Today", Lucide.ChartColumn, selectedTab == 1, Modifier.weight(1f)) { onSelectTab(1) }
            MenuItem("Settings", Lucide.Settings, selectedTab == 4, Modifier.weight(1f), dot = needsSetup, dotColor = dangerColor(true)) { onSelectTab(4) }
        }
    }
}

@Composable
private fun MenuItem(
    label: String, icon: ImageVector, active: Boolean, modifier: Modifier, dot: Boolean = false, dotColor: Color = Color.Unspecified, onClick: () -> Unit
) {
    val color by animateColorAsState(if (active) MENU_ON_GOLD else MENU_QUIET, tween(260, easing = DaybookEase), label = "icon")
    Box(
        modifier.fillMaxHeight().selectable(active, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = if (dot) "$label, a setting is missing" else label },
        contentAlignment = Alignment.Center
    ) {
        Box {
            Icon(icon, null, tint = color, modifier = Modifier.size(24.dp).pop(active))
            if (dot) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(8.dp).clip(CircleShape).background(dotColor))
        }
    }
}

internal fun formatTime(millis: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(millis)

private fun formatDate(millis: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(millis)

/** "today", "tomorrow" or the date. */
internal fun formatDay(millis: Long): String {
    val tomorrow = Calendar.getInstance().apply {
        timeInMillis = FocusClock.now()
        add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis
    return when (val date = formatDate(millis)) {
        formatDate(FocusClock.now()) -> "today"
        formatDate(tomorrow) -> "tomorrow"
        else -> date
    }
}

/** Rounded up, so a new 2-hour block shows "2h 0m" left. */
internal fun formatRemaining(millis: Long): String = formatDuration(millis + 59_999L)

internal fun formatDuration(millis: Long): String {
    val totalMinutes = (millis / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) (if (minutes > 0) "${hours}h ${minutes}m" else "${hours}h") else "$minutes min"
}

/** Also for nothing: "0 min". */
internal fun hoursText(minutes: Int): String = if (minutes <= 0) "0 min" else formatDuration(minutes * 60_000L)

private fun withDate(base: Long, year: Int, month: Int, day: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = base
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, day)
    }.timeInMillis

internal fun withTime(base: Long, hour: Int, minute: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = base
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
