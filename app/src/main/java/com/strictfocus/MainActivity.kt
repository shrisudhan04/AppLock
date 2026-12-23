package com.strictfocus

import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.keyframes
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.rememberScrollState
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OPEN_TIMER, false)) openTimer = true
        if (intent.getBooleanExtra(OPEN_NEW, false)) openNew = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openTimer = savedInstanceState == null && intent.getBooleanExtra(OPEN_TIMER, false)
        openNew = savedInstanceState == null && intent.getBooleanExtra(OPEN_NEW, false)

        val themePrefs = getSharedPreferences("strictfocus_preferences", MODE_PRIVATE)
        paintWindow(themePrefs.getBoolean("dark_theme", true))
        Notices.showAgain(this) // back again after an update of the app, which takes the notifications and can take the alarm

        setContent {
            var isDarkTheme by remember {
                mutableStateOf(themePrefs.getBoolean("dark_theme", true))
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
                    onTheme = {
                        isDarkTheme = it
                        themePrefs.edit().putBoolean("dark_theme", isDarkTheme).apply()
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
    onTheme: (Boolean) -> Unit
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
    var durationMinutes by rememberSaveable { mutableIntStateOf(120) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = focus, 1 = blocked apps, 2 = timer, 3 = plans, 4 = settings
    LaunchedEffect(activity.openTimer) {
        if (activity.openTimer) {
            selectedTab = 2
            activity.openTimer = false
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

    val update by Updates.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            StrictLockManager.syncClock()
            PaymentPause.end(context, inApp = true) // StrictFocus is open, so the payment app isn't
            access = PhoneAccess.read(context)
            stats = FocusStatsStore.load(context)
            report = Attempts.report(context)
            newBadges = newBadges + Badges.takeNew(context, Badges.progress(context))
            FocusGuardService.update(context)
            access = PhoneAccess.read(context) // the guard may have turned accessibility on again
            Updates.resumed()
            Updates.checkQuietly(context)
            launch { apps = loadInstalledApps(context) }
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
            context, "Enable StrictFocus Accessibility Service, then return here.", android.widget.Toast.LENGTH_LONG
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

    val sheets = remember { SheetHost() }
    CompositionLocalProvider(LocalSheetHost provides sheets) { Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = backgroundColor(isDark),
        bottomBar = {
            Column {
                if (selectedTab == 0) StartBar(
                    isDark = isDark,
                    names = toBlock,
                    adding = activeRules.isNotEmpty(),
                    durationMinutes = durationMinutes,
                    onDuration = { durationMinutes = it },
                    onStart = { block(toBlock, durationMinutes * 60_000L) }
                )
                BottomMenu(
                    isDark, selectedTab, needsSetup = !access.accessibility || access.missing > 0,
                    onAdd = { adding = true }
                ) { selectedTab = it }
            }
        }
    ) { padding ->
        val list = rememberLazyListState()
        var listTab by rememberSaveable { mutableIntStateOf(selectedTab) }
        LaunchedEffect(selectedTab) {
            // Another page starts at its top.
            if (listTab != selectedTab) list.scrollToItem(0)
            listTab = selectedTab
        }
        val shownAt = remember(selectedTab) { android.os.SystemClock.uptimeMillis() }
        CompositionLocalProvider(LocalPageShownAt provides shownAt) { LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 20.dp, bottom = 16.dp)
        ) {
            part("header", "header") {
                when (selectedTab) {
                    0 -> DayHeader(isDark, activeRules, nowMillis, stats.todayMinutes, goalMinutes) { selectedTab = 1 }
                    1 -> PageHeader(
                        isDark, "Blocked",
                        if (blocks.isNotEmpty()) "Blocks end by themselves and can't be removed early." else "What is blocked now or later, and how your week went."
                    )
                    2 -> PageHeader(isDark, "Timer", "Counts down, with or without blocking apps.")
                    3 -> PageHeader(isDark, "Plans", "Blocks that repeat, limits for a day and groups of apps.")
                    else -> PageHeader(isDark, "Settings", "What keeps your blocks working, and the theme.")
                }
            }

            // What is missing for a block that lasts
            if (selectedTab != 4) {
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
                3 -> part("plans", "plans") { PlansTab(isDark, installed, access.usage) }
                4 -> part("settings", "settings") {
                    SettingsTab(isDark, access, update, installed, onTheme, onRestored = { activity.recreate() }) { access = PhoneAccess.read(context) }
                }

                0 -> {
                    part("sessions", "sessions") {
                        Box(Modifier.slideIn(0)) { SessionRow(isDark, sessions, onStart = { starting = it }, onEdit = { editing = it }) }
                    }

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
                            Modifier.fillMaxWidth().slideIn(2).panelPart(isDark, first = true, last = false).heightIn(min = 54.dp)
                                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SectionBadge(isDark, Lucide.LayoutGrid, 1, small = true)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Choose apps", color = mutedColor(isDark), fontSize = 13.sp, fontWeight = PanelWeight, fontFamily = UiFont
                                )
                                Text(
                                    if (toBlock.isEmpty()) "Hold an app to schedule a block" else "${toBlock.size} selected",
                                    color = faintColor(isDark), fontSize = 12.sp, fontFamily = UiFont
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
                            Modifier.fillMaxWidth().panelPart(isDark, first = false, last = true).padding(32.dp), contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator(Modifier.size(28.dp), color = accentColor(isDark), strokeWidth = 3.dp) }
                    } else if (filteredApps.isEmpty()) item(key = "empty", contentType = "empty") {
                        val noFavorites = appFilter == FAVORITES && search.isBlank()
                        Box(Modifier.panelPart(isDark, first = false, last = true)) {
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
                            isLast = i == filteredApps.lastIndex,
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
                        TimerCard(isDark, Modifier.slideIn(0), tone = 5) {
                            CardTitle(isDark, "Blocked apps", Lucide.Lock, 5)
                            if (blocks.isEmpty()) EmptyState(
                                isDark, Lucide.Ban, "Nothing is blocked", "Start a block to see the apps and the time left here.",
                                scene = { NightScene(isDark, Modifier.fillMaxWidth().height(130.dp)) }
                            ) {
                                OneButton(isDark, "New block", ButtonKind.Secondary, Modifier.padding(top = 8.dp), icon = Lucide.Plus) { adding = true }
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
                    part("stats", "stats") {
                        Box(Modifier.slideIn(1)) {
                            FocusAnalyticsCard(stats, goalMinutes, isDark) {
                                goalMinutes = it
                                favoritePrefs.edit().putInt("goal_minutes", it).apply()
                            }
                        }
                    }
                    part("days", "days") { Box(Modifier.slideIn(2)) { DaysCard(isDark, goalMinutes, remember(stats) { FocusStatsStore.allDays(context) }) } }
                    part("badges", "badges") { Box(Modifier.slideIn(3)) { BadgesCard(isDark, progress) } }
                    part("report", "report") { Box(Modifier.slideIn(4)) { WeekReportCard(isDark, report, labels) } }
                }
            }
        } }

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
                onOnlyTimer = null, onDismiss = { starting = null }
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
                        scope.launch {
                            runCatching { StrictLockManager.add(context, longer) }.onSuccess {
                                FocusStatsStore.recordPlannedSession(context, minutes, longer.size, isNew = false)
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
                            FocusStatsStore.recordPlannedSession(context, ((end - start) / 60_000L).toInt(), 1)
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
    ToastHost(isDark, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    } }
}

/** One part of a page, with Onedesk's room under it. */
private fun LazyListScope.part(key: String, type: String, content: @Composable () -> Unit) =
    item(key = key, contentType = type) { Box(Modifier.padding(bottom = 16.dp)) { content() } }

/** The day as on Onedesk's first page, and under it what is blocked. */
@Composable
private fun DayHeader(
    isDark: Boolean, activeRules: List<BlockRule>, now: LongState, todayMinutes: Int, goal: Int, onBlocked: () -> Unit
) {
    // Read once a minute at most: the seconds don't show.
    val minute by remember { derivedStateOf { now.longValue / 60_000L } }
    val today = remember(minute) { Calendar.getInstance() }
    val date = { pattern: String -> SimpleDateFormat(pattern, Locale.getDefault()).format(today.time) }
    val end = activeRules.maxOfOrNull { it.endMillis }
    val left by remember(end) { derivedStateOf { end?.let { formatRemaining(it - now.longValue) } } }
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                date("d"), color = accentColor(isDark), fontSize = 68.sp, letterSpacing = (-0.045).em, fontWeight = FontWeight(480), fontFamily = DisplayFont,
                style = LocalTextStyle.current.copy(
                    fontFeatureSettings = "lnum", lineHeight = 0.78.em,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
                )
            )
            Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                Text(
                    date("EEEE"), color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.15.em, letterSpacing = 0.em,
                    fontWeight = HeadingWeight, fontFamily = DisplayFont
                )
                Text(date("MMMM yyyy"), color = faintColor(isDark), fontSize = 13.sp, fontFamily = UiFont)
            }
            TapPlant(isDark, todayMinutes, goal, 76)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            when (today.get(Calendar.HOUR_OF_DAY)) {
                in 0..4 -> "Still up."
                in 5..11 -> "Good morning."
                in 12..16 -> "Good afternoon."
                else -> "Good evening."
            },
            color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.15.em, letterSpacing = (-0.02).em, fontWeight = PanelWeight,
            fontFamily = UiFont, modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(10.dp))
        if (end != null) Row(
            Modifier.clickable(onClickLabel = "Show the blocked apps", onClick = onBlocked), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BeatDot(successColor(isDark))
            Text(
                "${appCount(activeRules.map { it.packageName }.distinct())} blocked, $left left.", color = mutedColor(isDark), fontSize = 15.sp,
                fontFamily = UiFont
            )
            Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
        } else Text(
            if (todayMinutes > 0) "Nothing is blocked. ${formatDuration(todayMinutes * 60_000L)} planned today."
            else "Nothing is blocked. Choose apps and slide to start.",
            color = mutedColor(isDark), fontSize = 15.sp, fontFamily = UiFont
        )
    }
}

@Composable
private fun WarningCard(isDark: Boolean, text: String, onClick: () -> Unit) =
    TapSurface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = warningSoftColor(isDark)) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Lucide.Warning, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(18.dp))
            Text(text, color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont, modifier = Modifier.weight(1f))
            Icon(Lucide.ChevronRight, contentDescription = null, tint = warningColor(isDark), modifier = Modifier.size(16.dp))
        }
    }

/** Always at the bottom of the first page: how long, and the start. */
@Composable
internal fun StartBar(
    isDark: Boolean, names: List<String>, adding: Boolean, durationMinutes: Int, onDuration: (Int) -> Unit, onStart: () -> Unit
) {
    val count = names.size
    var exact by rememberSaveable { mutableStateOf(false) }
    Surface(color = surfaceColor(isDark)) {
        Column(Modifier.animateContentSize(tween(220, easing = DaybookEase))) {
            HorizontalDivider(color = lineColor(isDark))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (exact) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField(isDark, "Hours", durationMinutes / 60L, 23, Modifier.weight(1f)) {
                        onDuration(maxOf(1, it.toInt() * 60 + durationMinutes % 60))
                    }
                    NumberField(isDark, "Minutes", durationMinutes % 60L, 59, Modifier.weight(1f)) {
                        onDuration(maxOf(1, durationMinutes / 60 * 60 + it.toInt()))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val presets = listOf(25 to "25 min", 50 to "50 min", 90 to "90 min", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours")
                    FilterButton(
                        isDark, if (exact || presets.none { it.first == durationMinutes }) formatDuration(durationMinutes * 60_000L) else "Set",
                        exact || presets.none { it.first == durationMinutes }, Lucide.Sliders, Tone.Orange
                    ) { exact = !exact }
                    // All of them side by side, none cut off. Only very large text makes them scroll.
                    BoxWithConstraints(Modifier.weight(1f)) {
                        val fits = maxWidth >= 32.dp * presets.size * androidx.compose.ui.platform.LocalDensity.current.fontScale + 6.dp * (presets.size - 1)
                        Row(
                            if (fits) Modifier.fillMaxWidth() else Modifier.sideScroll(rememberScrollState(if (durationMinutes > 90) 10_000 else 0)),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { (preset, label) ->
                                FilterButton(
                                    isDark, if (preset > 90) "${preset / 60}h" else "${preset}m", !exact && durationMinutes == preset, tone = Tone.Teal,
                                    modifier = (if (fits) Modifier.weight(1f) else Modifier).semantics { contentDescription = label }, side = if (fits) 0.dp else 12.dp
                                ) {
                                    exact = false
                                    onDuration(preset)
                                }
                            }
                        }
                    }
                }
                SlideToStart(
                    isDark, when {
                        count == 0 -> "Select apps to block"
                        adding -> "Slide to also block ${appCount(names)}"
                        else -> "Slide to block ${appCount(names)}"
                    }, enabled = count > 0, onStart = onStart
                )
            }
        }
    }
}

@Composable
internal fun IconTile(isDark: Boolean, label: String, packageName: String) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(raisedColor(isDark)),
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
    isLast: Boolean,
    isSelected: Boolean,
    isFavorite: Boolean,
    block: AppBlock?,
    onToggle: () -> Unit,
    onSchedule: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().panelPart(isDark, first = false, last = isLast).padding(horizontal = 16.dp)) {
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
                Modifier.pop(isFavorite), tint = toneColor(isDark, Tone.Amber), onClick = onFavorite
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
            TapSurface(onShowClock, shape = CircleShape, color = toneSoft(isDark, LocalTone.current), line = toneLine(isDark, LocalTone.current)) {
                Row(
                    modifier = Modifier.heightIn(min = 28.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Lucide.Timer,
                        contentDescription = null,
                        tint = toneColor(isDark, LocalTone.current),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        left, color = toneColor(isDark, LocalTone.current),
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
    TapSurface(onClick, modifier.heightIn(min = 38.dp), color = toneSoft(isDark, LocalTone.current), line = toneLine(isDark, LocalTone.current)) {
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
    val accent = accentColor(isDark)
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
                            fontSize = 30.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em,
                            fontWeight = HeadingWeight,
                            fontFamily = DisplayFont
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
                    fontFamily = DisplayFont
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

/** Onedesk's round add button in the middle of the menu: here it starts a new block. */
@Composable
private fun RowScope.AddButton(isDark: Boolean, onClick: () -> Unit) = Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
    TapSurface(onClick, Modifier.size(48.dp).semantics { contentDescription = "New block" }, shape = CircleShape, color = accentColor(isDark)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Lucide.Plus, contentDescription = null, tint = onAccentColor(isDark), modifier = Modifier.size(24.dp))
        }
    }
}

/** Onedesk's menu on a phone: icons with their names, where only the color shows the open page, and a round + in the middle. */
@Composable
private fun BottomMenu(isDark: Boolean, selectedTab: Int, needsSetup: Boolean, onAdd: () -> Unit, onSelectTab: (Int) -> Unit) {
    var more by remember { mutableStateOf(false) }
    // More is marked while one of its pages is open, but always stays More.
    val here = when (selectedTab) { 1 -> "Blocked"; 4 -> "Settings"; else -> null }
    Surface(color = surfaceColor(isDark)) {
        Column {
            HorizontalDivider(color = lineColor(isDark))
            Row(Modifier.navigationBarsPadding().height(63.dp).selectableGroup()) {
                MenuItem(isDark, "Focus", Lucide.Focus, selectedTab == 0, Modifier.weight(1f), Tone.Blue) { onSelectTab(0) }
                MenuItem(isDark, "Timer", Lucide.Timer, selectedTab == 2, Modifier.weight(1f), Tone.Teal) { onSelectTab(2) }
                AddButton(isDark, onAdd)
                MenuItem(isDark, "Plans", Lucide.CalendarDays, selectedTab == 3, Modifier.weight(1f), Tone.Purple) { onSelectTab(3) }
                MenuItem(
                    isDark, "More", Lucide.Menu, here != null, Modifier.weight(1f), Tone.Orange, dot = needsSetup,
                    description = if (here != null) "More pages, $here is open" else "More pages"
                ) { more = true }
            }
        }
    }
    if (more) MorePages(isDark, selectedTab, needsSetup, onDismiss = { more = false }) {
        more = false
        onSelectTab(it)
    }
}

/** Onedesk's More pop-up: the other pages in one row just above the menu, which scrolls sideways when they don't fit. */
@Composable
private fun MorePages(isDark: Boolean, selectedTab: Int, needsSetup: Boolean, onDismiss: () -> Unit, onSelectTab: (Int) -> Unit) {
    // Four above the menu, which itself stands on the phone's own bar.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { 68.dp.roundToPx() } + WindowInsets.navigationBars.getBottom(density)
    val shape = RoundedCornerShape(10.dp)
    androidx.compose.ui.window.Popup(
        alignment = Alignment.BottomCenter, offset = androidx.compose.ui.unit.IntOffset(0, -gap), onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)
    ) {
        val shown = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(120, easing = DaybookEase)) }
        Row(
            Modifier.graphicsLayer { alpha = shown.value }.consumeWindowInsets(WindowInsets.navigationBars).padding(start = 8.dp, end = 8.dp, top = 24.dp).fillMaxWidth()
                .shadow(12.dp, shape).background(surfaceColor(isDark)).border(1.dp, strongLineColor(isDark), shape).padding(8.dp)
                .sideScroll().selectableGroup()
        ) {
            val size = Modifier.size(76.dp, 60.dp)
            MenuItem(isDark, "Blocked", Lucide.Lock, selectedTab == 1, size, Tone.Pink) { onSelectTab(1) }
            MenuItem(isDark, "Settings", Lucide.Settings, selectedTab == 4, size, Tone.Orange, dot = needsSetup) { onSelectTab(4) }
        }
    }
}

@Composable
private fun MenuItem(
    isDark: Boolean, label: String, icon: ImageVector, active: Boolean, modifier: Modifier, tone: Tone, dot: Boolean = false,
    description: String = label, onClick: () -> Unit
) {
    val color = if (active) toneColor(isDark, tone) else faintColor(isDark)
    // Onedesk's nav-hop: the chosen icon jumps up 5 and lands again, also when the menu first shows.
    val hop = remember { Animatable(0f) }
    LaunchedEffect(active) {
        hop.snapTo(0f)
        if (active) hop.animateTo(0f, keyframes {
            durationMillis = 380
            0f at 0 using DaybookEase
            -5f at 152 using DaybookEase
        })
    }
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(6.dp)).selectable(active, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = if (dot) "$description, a setting is missing" else description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Box {
            Icon(icon, null, tint = color, modifier = Modifier.size(22.dp).graphicsLayer { translationY = hop.value * density })
            if (dot) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(8.dp).clip(CircleShape)
                    .background(dangerColor(isDark))
            )
        }
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont, maxLines = 1)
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
