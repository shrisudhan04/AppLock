package com.strictfocus

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    /** Set when the timer's notification was tapped. */
    internal var openTimer by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OPEN_TIMER, false)) openTimer = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openTimer = savedInstanceState == null && intent.getBooleanExtra(OPEN_TIMER, false)

        val themePrefs = getSharedPreferences("strictfocus_preferences", MODE_PRIVATE)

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
            }

            StrictFocusTheme(isDark = isDarkTheme) {
                Dashboard(
                    activity = this,
                    isDark = isDarkTheme,
                    onThemeToggle = {
                        isDarkTheme = !isDarkTheme
                        themePrefs.edit().putBoolean("dark_theme", isDarkTheme).apply()
                        FocusWidget.update(this)
                    }
                )
            }
        }
    }

    companion object {
        const val OPEN_TIMER = "open_timer"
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
    onThemeToggle: () -> Unit
) {
    val context = activity
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    fun toast(message: String) {
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    }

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
    val groups = Plans.data.collectAsState().value.groups

    var appFilter by rememberSaveable { mutableStateOf(ALL) } // ALL, FAVORITES or the id of a group
    val sessions by Sessions.all.collectAsState()
    var editing by remember { mutableStateOf<Session?>(null) }
    var starting by remember { mutableStateOf<Session?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var durationMinutes by rememberSaveable { mutableIntStateOf(120) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = focus, 1 = blocked apps, 2 = timer, 3 = plans
    LaunchedEffect(activity.openTimer) {
        if (activity.openTimer) {
            selectedTab = 2
            activity.openTimer = false
        }
    }
    var search by rememberSaveable { mutableStateOf("") }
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
            PaymentPause.end(context) // StrictFocus is open, so the payment app isn't
            access = PhoneAccess.read(context)
            stats = FocusStatsStore.load(context)
            report = Attempts.report(context)
            FocusGuardService.update(context)
            Updates.resumed()
            Updates.checkQuietly(context)
            launch { apps = loadInstalledApps(context) }
            while (true) {
                nowMillis.longValue = FocusClock.now()
                delay(1000)
            }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { access = PhoneAccess.read(context) }

    val installed = apps.orEmpty()
    val labels = remember(apps) { installed.associate { it.packageName to it.label } }
    // A group can be deleted while it is chosen here.
    val inFilter = if (appFilter == FAVORITES) favorites else groups.find { it.id == appFilter }?.packages
    val filteredApps = remember(apps, inFilter, search) {
        val query = search.trim()
        installed.filter { app ->
            (inFilter == null || app.packageName in inFilter) &&
                    app.label.contains(query, ignoreCase = true)
        }
    }
    // Apps that are already blocked, or no longer installed, don't count.
    val toBlock = remember(apps, selected, blocks) {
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
        if (access.accessibility) return true
        openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        toast("Enable StrictFocus Accessibility Service, then return here.")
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
                toast(it.message ?: "Could not start the focus session.")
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
            toast("Stop the timer that is running first.")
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
    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        drawerContent = {
            BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
            SidePanel(isDark, access, update, onThemeToggle, onAccessChanged = { access = PhoneAccess.read(context) }) {
                scope.launch { drawerState.close() }
            }
        }
    ) {
        Scaffold(
            containerColor = backgroundColor(isDark),
            bottomBar = {
                Column {
                    if (selectedTab == 0) StartBar(
                        isDark = isDark,
                        count = toBlock.size,
                        adding = activeRules.isNotEmpty(),
                        durationMinutes = durationMinutes,
                        onDuration = { durationMinutes = it },
                        onStart = { block(toBlock, durationMinutes * 60_000L) }
                    )
                    BottomMenu(
                        isDark, selectedTab, needsSetup = !access.accessibility || access.missing > 0,
                        onAdd = { adding = true }, onSettings = { scope.launch { drawerState.open() } }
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
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 18.dp),
                contentPadding = PaddingValues(top = 22.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                // Header
                item(key = "header", contentType = "header") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "StrictFocus", color = mainTextColor(isDark),
                                fontSize = 30.sp, lineHeight = 1.1.em, letterSpacing = (-0.02).em, fontWeight = HeadingWeight, fontFamily = DisplayFont
                            )
                            Text(
                                if (stats.todayMinutes > 0) "${formatDuration(stats.todayMinutes * 60_000L)} planned today"
                                else "Make time for what matters.",
                                color = mutedColor(isDark),
                                fontSize = 13.sp, fontFamily = UiFont
                            )
                        }

                        val isActive = activeRules.isNotEmpty()
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (isActive) successSoftColor(isDark)
                                    else raisedColor(isDark)
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isActive) BeatDot(successColor(isDark))
                            Text(
                                if (isActive) "Active" else "Ready",
                                color = if (isActive) successColor(isDark) else mutedColor(isDark),
                                fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
                            )
                        }
                    }
                }

                // What is missing for a block that lasts
                if (!access.accessibility) {
                    item(key = "accessibility", contentType = "warning") {
                        WarningCard(isDark, "Accessibility service is off, so blocks won't work. Tap to turn it on.") {
                            openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    }
                } else if (access.missing > 0) {
                    item(key = "setup", contentType = "warning") {
                        WarningCard(
                            isDark,
                            "The phone may end a block early. ${access.missing} " +
                                    "${if (access.missing == 1) "setting is" else "settings are"} missing. Tap to fix."
                        ) { scope.launch { drawerState.open() } }
                    }
                }

                // On the first page one line, and only while something is blocked
                if (selectedTab != 0) item(key = "overview", contentType = "card") {
                    OverviewCard(isDark, activeRules, nowMillis)
                } else if (activeRules.isNotEmpty()) item(key = "running", contentType = "running") {
                    RunningLine(isDark, activeRules, nowMillis) { selectedTab = 1 }
                }

                if (selectedTab == 2) item(key = "timer", contentType = "timer") {
                    TimerTab(isDark, installed, selected) { selected = it }
                }
                if (selectedTab == 3) item(key = "plans", contentType = "plans") { PlansTab(isDark, installed, access.usage) }

                if (selectedTab == 0) {
                    item(key = "sessions", contentType = "sessions") {
                        Box(Modifier.slideIn(0)) { SessionRow(isDark, sessions, onStart = { starting = it }, onEdit = { editing = it }) }
                    }

                    item(key = "choose", contentType = "heading") {
                        val free = filteredApps.map { it.packageName }.filter { it !in blocks }.toSet()
                        val allChosen = free.isNotEmpty() && selected.containsAll(free)
                        Row(Modifier.slideIn(1), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                SectionHeading(
                                    isDark, "Choose apps",
                                    if (toBlock.isEmpty()) "Hold an app to schedule a block" else "${toBlock.size} selected"
                                )
                            }
                            if (toBlock.isNotEmpty()) TextButton(onClick = { selected = emptySet() }) {
                                Text("Clear", color = mutedColor(isDark), fontFamily = UiFont)
                            }
                            if (free.isNotEmpty() && !allChosen) TextButton(onClick = { selected = selected + free }) {
                                Text("Select all", color = accentTextColor(isDark), fontFamily = UiFont)
                            }
                        }
                    }

                    item(key = "search", contentType = "search") { SearchField(isDark, search) { search = it } }

                    // What the list shows; "Select all" then takes the whole group.
                    item(key = "filters", contentType = "filters") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterButton(isDark, "All  ${installed.size}", inFilter == null) { appFilter = ALL }
                            FilterButton(
                                isDark, "Favorites  ${installed.count { it.packageName in favorites }}", appFilter == FAVORITES, Icons.Filled.Star
                            ) { appFilter = FAVORITES }
                            groups.forEach { group ->
                                FilterButton(
                                    isDark, "${group.name}  ${installed.count { it.packageName in group.packages }}", appFilter == group.id
                                ) { appFilter = group.id }
                            }
                        }
                    }

                    // App list
                    if (apps == null) {
                        item(key = "loading", contentType = "loading") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = accentColor(isDark))
                            }
                        }
                    } else if (filteredApps.isEmpty()) {
                        item(key = "empty", contentType = "card") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)),
                                border = BorderStroke(1.dp, lineColor(isDark)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    val noFavorites = appFilter == FAVORITES && search.isBlank()
                                    Text(
                                        if (noFavorites) "No favorite apps yet" else "No apps found",
                                        color = mainTextColor(isDark),
                                        fontWeight = LabelWeight, fontFamily = UiFont
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        if (noFavorites) "Tap the star beside an app to add it to Favorites."
                                        else "Try another app name.",
                                        color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont
                                    )
                                    TextButton(onClick = { search = ""; appFilter = ALL }) {
                                        Text("Show all apps", color = accentColor(isDark), fontFamily = UiFont)
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredApps, key = { it.packageName }, contentType = { "app" }) { app ->
                            val pkg = app.packageName
                            AppRow(
                                modifier = Modifier.animateItem(),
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
                } else if (selectedTab == 1) {
                    // Blocked apps tab
                    item(key = "blocked", contentType = "heading") {
                        Box(Modifier.slideIn(0)) {
                            SectionHeading(
                                isDark,
                                "Blocked apps",
                                if (blocks.isNotEmpty()) "Blocks end by themselves and can't be removed early"
                                else "Your blocked apps appear here when a focus session is active"
                            )
                        }
                    }

                    if (blocks.isEmpty()) {
                        item(key = "none", contentType = "card") {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)),
                                border = BorderStroke(1.dp, lineColor(isDark)),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        Icons.Filled.Block,
                                        contentDescription = null,
                                        tint = accentColor(isDark),
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "No active blocked apps",
                                        color = mainTextColor(isDark),
                                        fontWeight = PanelWeight, fontSize = 17.sp, letterSpacing = (-0.01).em, fontFamily = UiFont
                                    )
                                    Text(
                                        "Start a focus session to see the apps and remaining time here.",
                                        color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        // Blocked now first, then the scheduled ones.
                        val shown = blocks.toList().sortedWith(
                            compareBy({ it.second.activeUntil == null }, { (labels[it.first] ?: appName(context, it.first)).lowercase() })
                        )
                        items(shown, key = { "blocked:${it.first}" }, contentType = { "blocked" }) { (pkg, block) ->
                            Box(Modifier.animateItem().slideIn(1)) {
                                BlockedRow(isDark, labels[pkg] ?: appName(context, pkg), pkg, block, nowMillis) { clockPackage = pkg }
                            }
                        }
                    }

                    item(key = "stats", contentType = "stats") {
                        Box(Modifier.slideIn(2)) {
                            FocusAnalyticsCard(stats, goalMinutes, isDark) {
                                goalMinutes = it
                                favoritePrefs.edit().putInt("goal_minutes", it).apply()
                            }
                        }
                    }
                    item(key = "report", contentType = "report") {
                        Box(Modifier.slideIn(3)) { WeekReportCard(isDark, report, labels) }
                    }
                }
            } }

            if (update.offer) UpdateDialog(isDark, update)

            editing?.let { SessionDialog(isDark, it, installed, isNew = sessions.none { old -> old.id == it.id }) { editing = null } }
            starting?.let { session ->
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

            if (adding) NewBlockSheet(
                isDark, installed, toBlock.toSet(), durationMinutes,
                onStart = { packages, minutes ->
                    adding = false
                    block(packages, minutes * 60_000L)
                },
                onDismiss = { adding = false }
            )

            clockPackage?.let { pkg ->
                blocks[pkg]?.activeUntil?.let { end ->
                    SessionClockDialog(
                        isDark = isDark,
                        appLabel = labels[pkg] ?: appName(context, pkg),
                        endMillis = end,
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
                        val start = scheduleStart
                        val end = scheduleEnd
                        scope.launch {
                            runCatching {
                                StrictLockManager.addRules(context, listOf(app.packageName), start, end)
                            }.onSuccess {
                                nowMillis.longValue = FocusClock.now()
                                FocusStatsStore.recordPlannedSession(context, ((end - start) / 60_000L).toInt(), 1)
                                stats = FocusStatsStore.load(context)
                                toast(
                                    if (start <= FocusClock.now()) "${app.label} is blocked"
                                    else "${app.label} will be blocked from ${formatTime(start)}"
                                )
                                selected = selected - app.packageName
                                pendingApp = null
                                selectedTab = 1
                            }.onFailure {
                                toast(it.message ?: "Could not save the block.")
                            }
                        }
                    }
                )
            }
        }
    }
    SheetLayer(sheets)
    } }
}

@Composable
private fun WarningCard(isDark: Boolean, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = warningSoftColor(isDark),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = warningColor(isDark),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(text, color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont)
        }
    }
}

@Composable
private fun RunningLine(isDark: Boolean, activeRules: List<BlockRule>, now: LongState, onClick: () -> Unit) {
    val end = activeRules.maxOf { it.endMillis }
    val left by remember(end) { derivedStateOf { formatRemaining(end - now.longValue) } }
    Surface(
        onClick = onClick, shape = RoundedCornerShape(14.dp), color = successSoftColor(isDark), modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = successColor(isDark), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "${appCount(activeRules.distinctBy { it.packageName }.size)} blocked", color = mainTextColor(isDark), fontSize = 15.sp,
                fontWeight = FontWeight.Medium, fontFamily = UiFont, modifier = Modifier.weight(1f)
            )
            Text("$left left", color = successColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)
        }
    }
}

@Composable
private fun OverviewCard(isDark: Boolean, activeRules: List<BlockRule>, now: LongState) {
    val end = activeRules.maxOfOrNull { it.endMillis }
    val left by remember(end) { derivedStateOf { end?.let { formatRemaining(it - now.longValue) } } }
    val count = activeRules.distinctBy { it.packageName }.size
    Card(
        colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)),
        border = BorderStroke(1.dp, lineColor(isDark)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                "Your focus", color = accentColor(isDark),
                fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (end != null) "Stay in your zone." else "Ready to focus?",
                color = mainTextColor(isDark),
                fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (end != null)
                    "$count ${if (count == 1) "app" else "apps"} blocked · $left left. Blocks can't be removed early."
                else "Choose apps and slide to block them, or hold an app to schedule a block.",
                color = mutedColor(isDark),
                fontSize = 13.sp, fontFamily = UiFont
            )
        }
    }
}

/** Always at the bottom of the first page: how long, and the start. */
@Composable
private fun StartBar(
    isDark: Boolean, count: Int, adding: Boolean, durationMinutes: Int, onDuration: (Int) -> Unit, onStart: () -> Unit
) {
    var exact by rememberSaveable { mutableStateOf(false) }
    Surface(color = surfaceColor(isDark)) {
        Column(Modifier.animateContentSize(tween(220, easing = DaybookEase))) {
            HorizontalDivider(color = lineColor(isDark))
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        exact || presets.none { it.first == durationMinutes }, Icons.Filled.Tune
                    ) { exact = !exact }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState(if (durationMinutes > 90) 10_000 else 0)), // in sight from the start
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { (preset, label) ->
                            FilterButton(isDark, label, !exact && durationMinutes == preset) {
                                exact = false
                                onDuration(preset)
                            }
                        }
                    }
                }
                SlideToStart(
                    isDark, when {
                        count == 0 -> "Select apps to block"
                        adding -> "Slide to also block ${appCount(count)}"
                        else -> "Slide to block ${appCount(count)}"
                    }, enabled = count > 0, onStart = onStart
                )
            }
        }
    }
}

@Composable
private fun SearchField(isDark: Boolean, search: String, onSearch: (String) -> Unit) = OutlinedTextField(
    value = search,
    onValueChange = onSearch,
    modifier = Modifier.fillMaxWidth(),
    placeholder = { Text("Search apps", color = mutedColor(isDark), fontFamily = UiFont) },
    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = accentColor(isDark)) },
    trailingIcon = {
        if (search.isNotEmpty()) IconButton(onClick = { onSearch("") }) {
            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = mutedColor(isDark))
        }
    },
    singleLine = true,
    shape = RoundedCornerShape(10.dp),
    colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = accentColor(isDark),
        unfocusedBorderColor = strongLineColor(isDark),
        focusedContainerColor = surfaceColor(isDark),
        unfocusedContainerColor = surfaceColor(isDark),
        focusedTextColor = mainTextColor(isDark),
        unfocusedTextColor = mainTextColor(isDark),
        cursorColor = accentColor(isDark)
    )
)

@Composable
internal fun FilterButton(isDark: Boolean, label: String, chosen: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val fill by animateColorAsState(if (chosen) accentColor(isDark) else surfaceColor(isDark), tween(160), label = "fill")
    val line by animateColorAsState(if (chosen) accentColor(isDark) else strongLineColor(isDark), tween(160), label = "line")
    val ink by animateColorAsState(if (chosen) onAccentColor(isDark) else mainTextColor(isDark), tween(160), label = "ink")
    val touch = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = Modifier.pressed(touch),
        interactionSource = touch,
        shape = RoundedCornerShape(10.dp),
        color = fill,
        border = BorderStroke(1.dp, line)
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
            Text(label, color = ink, fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont)
        }
    }
}

@Composable
internal fun IconTile(isDark: Boolean, label: String, packageName: String) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(raisedColor(isDark)),
        contentAlignment = Alignment.Center
    ) {
        AppIcon(packageName) {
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
    // Blocked apps can't be selected or rescheduled from here.
    val marked = isSelected && block == null
    val shape = RoundedCornerShape(10.dp)
    val fill by animateColorAsState(if (marked) accentSoftColor(isDark) else surfaceColor(isDark), tween(200), label = "fill")
    val line by animateColorAsState(if (marked) accentColor(isDark) else lineColor(isDark), tween(200), label = "line")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.dp, line, shape)
            // A tap selects at once. Waiting for a double tap made every tap feel slow.
            .combinedClickable(
                enabled = block == null,
                onClick = onToggle,
                onLongClickLabel = "Schedule a block",
                onLongClick = onSchedule
            )
            .heightIn(min = 60.dp).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconTile(isDark, app.label, app.packageName)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                app.label, color = if (block == null) mainTextColor(isDark) else mutedColor(isDark),
                fontWeight = FontWeight.Medium, fontSize = 15.sp, fontFamily = UiFont,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (block != null) Text(
                describe(block),
                color = if (block.activeUntil != null) successColor(isDark) else accentColor(isDark),
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = UiFont
            )
        }
        IconButton(onClick = onFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                tint = if (isFavorite) warningColor(isDark) else mutedColor(isDark),
                modifier = Modifier.size(24.dp).pop(isFavorite)
            )
        }
        if (block == null) Checkbox(
            checked = isSelected,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(
                checkedColor = accentColor(isDark),
                uncheckedColor = mutedColor(isDark),
                checkmarkColor = onAccentColor(isDark)
            )
        ) else Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = mutedColor(isDark),
            modifier = Modifier.padding(horizontal = 14.dp).size(20.dp)
        )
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
            .clip(RoundedCornerShape(10.dp))
            .background(surfaceColor(isDark))
            .border(1.dp, lineColor(isDark), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
            Surface(onClick = onShowClock, shape = RoundedCornerShape(10.dp), color = raisedColor(isDark)) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Filled.Timer,
                        contentDescription = null,
                        tint = accentColor(isDark),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        left, color = accentColor(isDark),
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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = surfaceColor(isDark),
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "Schedule a block", color = accentColor(isDark),
                    fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont
                )
                Text(
                    app.label, color = mainTextColor(isDark),
                    fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )

                // Quick durations
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30 to "30 min", 60 to "1 hour", 120 to "2 hours", 240 to "4 hours").forEach { (mins, label) ->
                        val chosen = durationMs == mins * 60_000L
                        Surface(
                            onClick = { onEndChange(startMillis + mins * 60_000L) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (chosen) accentColor(isDark) else surfaceColor(isDark),
                            border = BorderStroke(1.dp, if (chosen) accentColor(isDark) else strongLineColor(isDark))
                        ) {
                            Text(
                                label,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                color = if (chosen) onAccentColor(isDark) else mainTextColor(isDark),
                                fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont
                            )
                        }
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

                Text(
                    error ?: "Blocks ${app.label} for ${formatDuration(durationMs)}.",
                    color = if (error == null) mutedColor(isDark) else dangerColor(isDark),
                    fontSize = 13.sp, fontFamily = UiFont
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = mainTextColor(isDark))
                    ) {
                        Text("Cancel", fontFamily = UiFont)
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = error == null,
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor(isDark),
                            contentColor = onAccentColor(isDark),
                            disabledContainerColor = raisedColor(isDark),
                            disabledContentColor = mutedColor(isDark)
                        )
                    ) {
                        Text("Done", fontWeight = LabelWeight, fontFamily = UiFont)
                    }
                }
            }
        }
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = fieldColor(isDark)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                label, color = accentColor(isDark),
                fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onDate,
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(10.dp),
                    color = surfaceColor(isDark),
                    border = BorderStroke(1.dp, strongLineColor(isDark))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Filled.DateRange,
                            contentDescription = null,
                            tint = accentColor(isDark),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(millis),
                            color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1
                        )
                    }
                }
                Surface(
                    onClick = onTime,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = surfaceColor(isDark),
                    border = BorderStroke(1.dp, strongLineColor(isDark))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Filled.Schedule,
                            contentDescription = null,
                            tint = accentColor(isDark),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatTime(millis),
                            color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionClockDialog(
    isDark: Boolean,
    appLabel: String,
    endMillis: Long,
    onDismiss: () -> Unit
) {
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(16.dp),
            color = surfaceColor(isDark),
            border = BorderStroke(1.dp, lineColor(isDark)),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Focus session",
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = LabelWeight,
                    fontFamily = UiFont
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = appLabel,
                    color = textColor,
                    fontSize = 17.sp, letterSpacing = (-0.01).em,
                    fontWeight = PanelWeight,
                    fontFamily = UiFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(20.dp))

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
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Got it",
                        color = onAccentColor(isDark),
                        fontWeight = LabelWeight,
                        fontFamily = UiFont
                    )
                }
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

@Composable
private fun SectionHeading(isDark: Boolean, title: String, subtitle: String) {
    Column {
        Text(
            title, color = mainTextColor(isDark),
            fontSize = 17.sp, letterSpacing = (-0.01).em, fontWeight = PanelWeight, fontFamily = UiFont
        )
        Text(
            subtitle, color = mutedColor(isDark),
            fontSize = 13.sp, fontFamily = UiFont
        )
    }
}

/** Daybook's round add button in the middle of the menu: here it starts a new block. */
@Composable
private fun RowScope.AddButton(isDark: Boolean, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick, interactionSource = touch, shape = CircleShape, color = accentColor(isDark),
            modifier = Modifier.pressed(touch).size(48.dp).semantics { contentDescription = "New block" }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = onAccentColor(isDark), modifier = Modifier.size(24.dp))
            }
        }
    }
}

/** Daybook's menu on a phone: a flat bar of icons at the bottom, where only the color shows the open page, and a round + in the middle. */
@Composable
private fun BottomMenu(
    isDark: Boolean, selectedTab: Int, needsSetup: Boolean, onAdd: () -> Unit, onSettings: () -> Unit, onSelectTab: (Int) -> Unit
) {
    var more by remember { mutableStateOf(false) }
    Surface(color = surfaceColor(isDark)) {
        Column {
            HorizontalDivider(color = lineColor(isDark))
            Row(Modifier.navigationBarsPadding().height(64.dp).selectableGroup()) {
                MenuItem(isDark, "Focus", Icons.Outlined.CenterFocusStrong, selectedTab == 0) { onSelectTab(0) }
                MenuItem(isDark, "Timer", Icons.Outlined.Timer, selectedTab == 2) { onSelectTab(2) }
                AddButton(isDark, onAdd)
                MenuItem(isDark, "Plans", Icons.Outlined.DateRange, selectedTab == 3) { onSelectTab(3) }
                // Like Daybook: More is marked while one of its pages is open, and has a dot while a setting is missing.
                MenuItem(
                    isDark, if (selectedTab == 1) "More pages, Blocked is open" else "More pages", Icons.Filled.MoreHoriz,
                    selectedTab == 1, dot = needsSetup
                ) { more = true }
            }
        }
    }
    if (more) MorePages(
        isDark, selectedTab == 1, needsSetup, onDismiss = { more = false },
        onBlocked = { more = false; onSelectTab(1) }, onSettings = { more = false; onSettings() }
    )
}

/** Daybook's More pop-up: the other places in one row, just above the menu. */
@Composable
private fun MorePages(
    isDark: Boolean, blockedOpen: Boolean, needsSetup: Boolean, onDismiss: () -> Unit, onBlocked: () -> Unit, onSettings: () -> Unit
) {
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.roundToPx() }
    androidx.compose.ui.window.Popup(
        alignment = Alignment.BottomCenter, offset = androidx.compose.ui.unit.IntOffset(0, -gap), onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)
    ) {
        Surface(
            modifier = Modifier.navigationBarsPadding().padding(horizontal = 8.dp).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = BorderStroke(1.dp, lineColor(isDark)),
            shadowElevation = 8.dp
        ) {
            Row(Modifier.padding(8.dp).height(60.dp).selectableGroup()) {
                MenuItem(isDark, "Blocked", Icons.Outlined.Block, blockedOpen, showLabel = true, onClick = onBlocked)
                MenuItem(isDark, "Settings", Icons.Outlined.Settings, false, showLabel = true, dot = needsSetup, onClick = onSettings)
            }
        }
    }
}

@Composable
private fun RowScope.MenuItem(
    isDark: Boolean, label: String, icon: ImageVector, active: Boolean, showLabel: Boolean = false, dot: Boolean = false,
    onClick: () -> Unit
) {
    val color = if (active) accentTextColor(isDark) else faintColor(isDark)
    // The chosen icon hops, like in Daybook.
    val hop = remember { Animatable(0f) }
    var wasActive by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active && !wasActive) {
            hop.animateTo(-5f, tween(150))
            hop.animateTo(0f, tween(230))
        }
        wasActive = active
    }
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).selectable(active, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = if (dot) "$label, a setting is missing" else label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Box {
            Icon(
                icon, null, tint = color,
                modifier = Modifier.size(if (showLabel) 22.dp else 26.dp).graphicsLayer { translationY = hop.value * density }
            )
            if (dot) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp).size(8.dp).clip(CircleShape)
                    .background(dangerColor(isDark))
            )
        }
        if (showLabel) Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont, maxLines = 1)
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

private fun formatDuration(millis: Long): String {
    val totalMinutes = (millis / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "$minutes min"
}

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
