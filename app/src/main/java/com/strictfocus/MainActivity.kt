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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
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

    var appFilter by rememberSaveable { mutableIntStateOf(0) } // 0 = all, 1 = favorites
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
    val filteredApps = remember(apps, appFilter, favorites, search) {
        val query = search.trim()
        installed.filter { app ->
            (appFilter == 0 || app.packageName in favorites) &&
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

    fun start() {
        if (!access.accessibility) {
            openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            toast("Enable StrictFocus Accessibility Service, then return here.")
            return
        }
        scope.launch {
            val now = FocusClock.now()
            runCatching {
                StrictLockManager.addRules(context, toBlock, now, now + durationMinutes * 60_000L)
            }.onSuccess {
                nowMillis.longValue = FocusClock.now()
                FocusStatsStore.recordPlannedSession(context, durationMinutes, toBlock.size)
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

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = Color.Black.copy(alpha = 0.42f),
        drawerContent = {
            BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
            SidePanel(isDark, access, update, onThemeToggle) { scope.launch { drawerState.close() } }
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
                        onStart = { start() }
                    )
                    BottomMenu(isDark, selectedTab) { selectedTab = it }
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
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                Icons.Filled.Menu,
                                contentDescription = "Open menu",
                                tint = accentColor(isDark),
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "StrictFocus", color = mainTextColor(isDark),
                                fontSize = 30.sp, lineHeight = 1.2.em, letterSpacing = (-0.02).em, fontWeight = HeadingWeight, fontFamily = DisplayFont
                            )
                            Text(
                                "Make time for what matters.", color = mutedColor(isDark),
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

                // Overview card
                item(key = "overview", contentType = "card") {
                    OverviewCard(isDark, activeRules, nowMillis)
                }

                if (selectedTab == 2) item(key = "timer", contentType = "timer") {
                    TimerTab(isDark, installed, selected) { selected = it }
                }
                if (selectedTab == 3) item(key = "plans", contentType = "plans") { PlansTab(isDark, installed, access.usage) }

                if (selectedTab == 0) {
                    item(key = "duration", contentType = "card") {
                        Box(Modifier.slideIn(0)) { DurationCard(isDark, durationMinutes) { durationMinutes = it } }
                    }

                    item(key = "choose", contentType = "heading") {
                        Row(Modifier.slideIn(1), verticalAlignment = Alignment.CenterVertically) {
                            SectionHeading(isDark, "Choose apps", "${toBlock.size} selected")
                            Spacer(Modifier.weight(1f))
                            if (access.deviceOwner) Text(
                                "Device Owner",
                                color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont
                            )
                        }
                    }

                    // Quick selection chips
                    item(key = "chips", contentType = "chips") {
                        val visiblePackages = filteredApps.map { it.packageName }.filter { it !in blocks }.toSet()
                        val favoritePackages = installed.map { it.packageName }
                            .filter { it in favorites && it !in blocks }.toSet()
                        val allVisibleSelected = visiblePackages.isNotEmpty() && visiblePackages.all { it in selected }
                        val allFavoritesSelected = favoritePackages.isNotEmpty() && favoritePackages.all { it in selected }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SelectionActionChip(
                                label = if (allVisibleSelected) "Deselect visible" else "Select visible",
                                selected = allVisibleSelected,
                                enabled = visiblePackages.isNotEmpty(),
                                isDark = isDark,
                                onClick = {
                                    selected = if (allVisibleSelected) selected - visiblePackages
                                    else selected + visiblePackages
                                }
                            )
                            SelectionActionChip(
                                label = if (allFavoritesSelected) "Deselect favorites" else "Select favorites",
                                selected = allFavoritesSelected,
                                enabled = favoritePackages.isNotEmpty(),
                                isDark = isDark,
                                onClick = {
                                    selected = if (allFavoritesSelected) selected - favoritePackages
                                    else selected + favoritePackages
                                }
                            )
                            SelectionActionChip(
                                label = "Clear selection",
                                selected = false,
                                enabled = toBlock.isNotEmpty(),
                                isDark = isDark,
                                onClick = { selected = emptySet() },
                                secondary = true
                            )
                        }
                    }

                    if (groups.isNotEmpty()) item(key = "groups", contentType = "groups") {
                        val free = installed.map { it.packageName }.filter { it !in blocks }.toSet()
                        GroupChips(isDark, groups, free, selected) { selected = it }
                    }

                    // App filters
                    item(key = "filters", contentType = "filters") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilterButton(isDark, "All apps  ${installed.size}", appFilter == 0) { appFilter = 0 }
                            FilterButton(
                                isDark, "Favorites  ${installed.count { it.packageName in favorites }}", appFilter == 1, Icons.Filled.Star
                            ) { appFilter = 1 }
                        }
                    }

                    // Search
                    item(key = "search", contentType = "search") {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text("Search installed apps…", color = mutedColor(isDark), fontFamily = UiFont)
                            },
                            leadingIcon = {
                                Icon(Icons.Filled.Search, contentDescription = null, tint = accentColor(isDark))
                            },
                            trailingIcon = {
                                if (search.isNotEmpty()) {
                                    IconButton(onClick = { search = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = mutedColor(isDark))
                                    }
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
                                    val noFavorites = appFilter == 1 && search.isBlank()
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
                                    TextButton(onClick = { search = ""; appFilter = 0 }) {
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
                else "Check apps and press Block, or hold an app to schedule a block.",
                color = mutedColor(isDark),
                fontSize = 13.sp, fontFamily = UiFont
            )
        }
    }
}

@Composable
private fun DurationCard(isDark: Boolean, minutes: Int, onChange: (Int) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = surfaceColor(isDark)),
        border = BorderStroke(1.dp, lineColor(isDark)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Focus duration", color = mainTextColor(isDark),
                    fontWeight = PanelWeight, fontSize = 17.sp, letterSpacing = (-0.01).em, fontFamily = UiFont
                )
                Spacer(Modifier.weight(1f))
                Text(
                    formatDuration(minutes * 60_000L), color = accentColor(isDark),
                    fontWeight = PanelWeight, fontSize = 17.sp, letterSpacing = (-0.01).em, fontFamily = UiFont
                )
            }
            // Without steps, which would draw 238 tick marks.
            Slider(
                value = minutes.toFloat(),
                onValueChange = { onChange(it.roundToInt()) },
                valueRange = 1f..240f,
                colors = SliderDefaults.colors(
                    thumbColor = accentColor(isDark),
                    activeTrackColor = accentColor(isDark),
                    inactiveTrackColor = raisedColor(isDark)
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(25 to "25 min", 50 to "50 min", 90 to "90 min", 120 to "2 hours", 180 to "3 hours", 240 to "4 hours")
                    .forEach { (preset, label) ->
                        FilterButton(isDark, label, minutes == preset) { onChange(preset) }
                    }
            }
        }
    }
}

@Composable
private fun StartBar(isDark: Boolean, count: Int, adding: Boolean, durationMinutes: Int, onStart: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Surface(color = backgroundColor(isDark)) {
        Button(
            enabled = count > 0,
            onClick = onStart,
            interactionSource = touch,
            modifier = Modifier
                .pressed(touch)
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = accentColor(isDark),
                contentColor = onAccentColor(isDark),
                disabledContainerColor = raisedColor(isDark),
                disabledContentColor = mutedColor(isDark)
            )
        ) {
            Text(
                if (count == 0) "Select apps to block"
                else "${if (adding) "Also block" else "Block"} $count ${if (count == 1) "app" else "apps"} · " +
                        formatDuration(durationMinutes * 60_000L),
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                fontFamily = UiFont
            )
        }
    }
}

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
private fun SelectionActionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    isDark: Boolean,
    onClick: () -> Unit,
    secondary: Boolean = false
) {
    val chipColor = when {
        !enabled -> surfaceColor(isDark)
        selected -> accentSoftColor(isDark)
        else -> surfaceColor(isDark)
    }
    val borderColor = if (selected) accentColor(isDark) else strongLineColor(isDark)

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = chipColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = when {
                    secondary -> Icons.Filled.ClearAll
                    selected -> Icons.Filled.Check
                    else -> Icons.Filled.Add
                },
                contentDescription = null,
                tint = if (secondary) mutedColor(isDark) else accentColor(isDark),
                modifier = Modifier.size(16.dp)
            )
            Text(
                label,
                color = when {
                    !enabled -> mutedColor(isDark)
                    selected -> accentColor(isDark)
                    else -> mainTextColor(isDark)
                },
                fontSize = 12.sp,
                fontWeight = LabelWeight,
                fontFamily = UiFont
            )
        }
    }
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

/** Daybook's menu on a phone: a flat bar at the bottom, where only the color shows the open page. */
@Composable
private fun BottomMenu(isDark: Boolean, selectedTab: Int, onSelectTab: (Int) -> Unit) {
    Surface(color = surfaceColor(isDark)) {
        Column {
            HorizontalDivider(color = lineColor(isDark))
            Row(Modifier.navigationBarsPadding().height(64.dp).selectableGroup()) {
                MenuItem(isDark, "Focus", Icons.Outlined.CenterFocusStrong, selectedTab == 0) { onSelectTab(0) }
                MenuItem(isDark, "Blocked", Icons.Outlined.Block, selectedTab == 1) { onSelectTab(1) }
                MenuItem(isDark, "Timer", Icons.Outlined.Timer, selectedTab == 2) { onSelectTab(2) }
                MenuItem(isDark, "Plans", Icons.Outlined.DateRange, selectedTab == 3) { onSelectTab(3) }
            }
        }
    }
}

@Composable
private fun RowScope.MenuItem(isDark: Boolean, label: String, icon: ImageVector, active: Boolean, onClick: () -> Unit) {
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
        Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp).graphicsLayer { translationY = hop.value * density })
        Text(label, color = color, fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1)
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
private fun formatRemaining(millis: Long): String = formatDuration(millis + 59_999L)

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
