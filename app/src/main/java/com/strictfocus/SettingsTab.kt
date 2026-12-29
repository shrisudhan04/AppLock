package com.strictfocus

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private class PhoneSetting(val title: String, val why: String, val isOn: Boolean, val open: () -> Unit)

/** The Settings page: parts that open one at a time. */
@Composable
fun SettingsTab(
    isDark: Boolean, look: Look, access: PhoneAccess, update: UpdateState, installed: List<InstalledApp>, onTheme: (Look) -> Unit,
    onRestored: () -> Unit, onAccessChanged: () -> Unit
) {
    val context = LocalContext.current
    val app = Uri.parse("package:${context.packageName}")
    val addAdmin = {
        openSettings(
            context,
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(context, FocusDeviceAdminReceiver::class.java)
            ).putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Stops Fokus from being uninstalled until this is switched off."
            )
        )
    }
    val settings = listOf(
        PhoneSetting("Accessibility service", "Detects blocked apps at once.", access.accessibility) {
            if (!access.accessibility && turnOnAccessibility(context)) onAccessChanged()
            else openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        PhoneSetting("No battery limits", "Stops the phone from closing Fokus.", access.battery) {
            openSettings(context, batteryIntent(context))
        },
        PhoneSetting("Usage access", "Second way to detect blocked apps.", access.usage) {
            openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        },
        PhoneSetting("Display over other apps", "Lets the block screen open on top.", access.overlay) {
            openSettings(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app))
        },
        PhoneSetting("Notifications", "Shows the time left and warns about problems.", access.notifications) {
            openSettings(
                context,
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    ).sortedBy { it.isOn } // what is missing comes first

    var open by rememberSaveable { mutableStateOf<String?>("blocking") }
    var history by remember { mutableStateOf(false) }
    if (history) HistoryDialog(isDark) { history = false }
    val toggle = { id: String -> open = if (open == id) null else id }

    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        FoldPanel(isDark, "Blocking", Lucide.ShieldCheck, Tone.Green, open == "blocking", Modifier.slideIn(0), { toggle("blocking") }) {
            SetupState(isDark, settings.count { it.isOn }, settings.size)
            settings.forEachIndexed { i, setting ->
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                SettingLine(isDark, setting.title, setting.why, onClick = setting.open.takeIf { setting.isOn }) {
                    if (setting.isOn) Icon(Lucide.CircleCheck, contentDescription = "On", tint = successColor(isDark), modifier = Modifier.size(18.dp))
                    else OneButton(isDark, "Turn on", ButtonKind.Primary, small = true, tone = Tone.Green, onClick = setting.open)
                }
            }
            HorizontalDivider(color = lineColor(isDark))
            SettingLine(isDark, "Accessibility history", "When it went off, why, and when it came back.") {
                OneButton(isDark, "Show", ButtonKind.Secondary, small = true) { history = true }
            }
            if (access.hasAutoStart) {
                HorizontalDivider(color = lineColor(isDark))
                SettingLine(isDark, "Auto-start", "Allow Fokus in this list, so it can restart itself.") {
                    OneButton(isDark, "Open", ButtonKind.Secondary, small = true) { openAutoStart(context) }
                }
            }
        }

        FoldPanel(isDark, "Play", Lucide.Lightbulb, Tone.Pink, open == "play", Modifier.slideIn(1), { toggle("play") }) {
            Play.Part.entries.forEachIndexed { i, part ->
                var on by remember { mutableStateOf(Play.isOn(context, part)) }
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                SettingLine(isDark, part.title, part.why) {
                    OneSwitch(isDark, on, part.title) {
                        on = it
                        Play.set(context, part, it)
                    }
                }
            }
        }

        FoldPanel(isDark, "Closing countdown", Lucide.Timer, Tone.Teal, open == "closing", Modifier.slideIn(1), { toggle("closing") }) {
            ClosingSettings(isDark)
        }

        FoldPanel(isDark, "Payment apps", Lucide.Wallet, Tone.Teal, open == "payment", Modifier.slideIn(1), { toggle("payment") }) {
            PaymentSettings(isDark, installed)
        }

        FoldPanel(isDark, "Uninstall protection", Lucide.Lock, Tone.Orange, open == "uninstall", Modifier.slideIn(2), { toggle("uninstall") }) {
            SettingLine(
                isDark, "Prevent uninstall",
                when {
                    !access.preventUninstall -> "Off. When on, Fokus can't be uninstalled or stopped. Turning it off takes 24 hours."
                    !access.admin -> "Needs Device admin to work."
                    access.uninstallOffIn == 0L -> "Turns off when your block ends."
                    access.uninstallOffIn != null -> "Turns off in ${formatRemaining(access.uninstallOffIn)}."
                    !access.accessibility -> "Needs the Accessibility service to work."
                    else -> "On. Turning it off takes 24 hours."
                }
            ) {
                val isOff = !access.preventUninstall || !access.admin
                OneButton(
                    isDark, if (isOff) "Turn on" else if (access.uninstallOffIn != null) "Keep on" else "Turn off",
                    if (isOff || access.uninstallOffIn != null) ButtonKind.Primary else ButtonKind.Secondary, small = true,
                    tone = if (isOff || access.uninstallOffIn != null) Tone.Green else Tone.Red
                ) {
                    when {
                        !access.preventUninstall -> {
                            UninstallGuard.turnOn(context)
                            if (!access.admin) addAdmin() else Toasts.show("Prevent uninstall is on.")
                        }
                        !access.admin -> addAdmin()
                        access.uninstallOffIn != null -> {
                            UninstallGuard.keepOn(context)
                            Toasts.show("Prevent uninstall stays on.")
                        }
                        else -> {
                            UninstallGuard.askToTurnOff(context)
                            Toasts.show("Prevent uninstall turns off in 24 hours. Tap Keep on to stop that.")
                        }
                    }
                    FocusGuardService.update(context)
                    onAccessChanged()
                }
            }
            HorizontalDivider(color = lineColor(isDark))
            SettingLine(isDark, "Device admin", "Optional. Makes Fokus harder to uninstall.") {
                if (access.admin) Icon(Lucide.CircleCheck, contentDescription = "On", tint = successColor(isDark), modifier = Modifier.size(18.dp))
                else OneButton(isDark, "Turn on", ButtonKind.Secondary, small = true, tone = Tone.Green) { addAdmin() }
            }
        }

        FoldPanel(isDark, "Flashcards", Lucide.BookOpen, Tone.Blue, open == "flashcards", Modifier.slideIn(3), { toggle("flashcards") }) {
            FlashcardSettings(isDark)
        }

        FoldPanel(isDark, "Your reason", Lucide.Quote, Tone.Pink, open == "reason", Modifier.slideIn(3), { toggle("reason") }) {
            var reason by remember { mutableStateOf(Reason.get(context)) }
            Note(isDark, "Shown in your own words when you open a blocked app, and during a pause.")
            OneField(isDark, reason, "I want to finish my course", "Your reason") {
                reason = it.take(Reason.LENGTH)
                Reason.set(context, reason.trim())
            }
        }

        FoldPanel(isDark, "Appearance", Lucide.Palette, Tone.Purple, open == "appearance", Modifier.slideIn(4), { toggle("appearance") }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(isDark, "Theme")
                Segmented(isDark, Look.entries.map { Segment(it, it.label) }, look, fill = true, onChange = onTheme)
                if (look == Look.Auto) Note(isDark, "Light during the day, dusk from 8 in the evening until 6.")
            }
            BlendChoice(isDark) {
                Blend.choose(context, it)
                Notices.showAgain(context)
            }
            FontChoice(isDark) { AppFont.choose(context, it) }
            HorizontalDivider(color = lineColor(isDark))
            GrayLine(isDark)
            HorizontalDivider(color = lineColor(isDark))
            TileLine(isDark)
        }

        FoldPanel(isDark, "Backup", Lucide.Save, Tone.Amber, open == "backup", Modifier.slideIn(5), { toggle("backup") }) {
            BackupSettings(isDark, onRestored)
        }

        FoldPanel(isDark, "About Fokus", Lucide.Info, Tone.Blue, open == "about", Modifier.slideIn(6), { toggle("about") }) {
            VersionRow(isDark, update)
        }
    }
}

/** How an app that is about to close says so. */
@Composable
private fun ClosingSettings(isDark: Boolean) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(Closing.style(context)) }
    Note(isDark, "When a daily limit or a block is about to close an app: a word at 5 minutes, a small countdown in the last minute, and large for the last 10 seconds.")
    Column(Modifier.selectableGroup()) {
        CountdownStyle.entries.forEachIndexed { i, style ->
            if (i > 0) HorizontalDivider(color = lineColor(isDark))
            Row(
                Modifier.fillMaxWidth().selectable(style == chosen, role = Role.RadioButton) {
                    chosen = style
                    Closing.choose(context, style)
                }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(style.label, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont)
                    Text(style.why, color = faintColor(isDark), fontSize = 13.sp, fontFamily = UiFont)
                }
                if (style == chosen) Icon(Lucide.CircleCheck, contentDescription = null, tint = successColor(isDark), modifier = Modifier.size(18.dp))
            }
        }
    }
    if (chosen != CountdownStyle.Off) OneButton(isDark, "Preview", ButtonKind.Secondary, Modifier.fillMaxWidth(), tone = Tone.Teal) {
        if (!Closing.preview(context)) Toasts.show("Turn on Accessibility or Display over other apps first.", isError = true)
    }
}

@Composable
private fun GrayLine(isDark: Boolean) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(GrayScreen.isOn(context)) }
    val can = canTurnOnAccessibility(context)
    SettingLine(
        isDark, "Black and white", if (can) "Takes the colors away while a block runs." else "Needs a permission that is given once from a computer.",
        if (can) faintColor(isDark) else warningColor(isDark)
    ) {
        OneSwitch(isDark, on, "Black and white", onChange = {
            if (it && !can) Toasts.show("The steps are on the Fokus page on GitHub.", isError = true)
            else {
                on = it
                GrayScreen.set(context, it)
            }
        })
    }
}

@Composable
private fun TileLine(isDark: Boolean) {
    val context = LocalContext.current
    val canAdd = android.os.Build.VERSION.SDK_INT >= 33
    SettingLine(
        isDark, "Quick Settings button", if (canAdd) "Opens a new block from the panel at the top of the phone."
        else "Pull the panel at the top all the way down, tap the pencil and drag Fokus in."
    ) {
        if (canAdd) OneButton(isDark, "Add", ButtonKind.Secondary, small = true) {
            if (android.os.Build.VERSION.SDK_INT >= 33) context.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                ComponentName(context, FocusTile::class.java), "Fokus",
                android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_stat_strictfocus), context.mainExecutor
            ) { if (it == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) Toasts.show("The button is already there.") }
        }
    }
}

@Composable
private fun PaymentSettings(isDark: Boolean, installed: List<InstalledApp>) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(PaymentPause.apps) }
    val choice = remember(installed) { installed.filter { !Extras.isExtra(it.packageName) && !PaymentPause.canRemoveApps(context, it.packageName) } }
    val here = remember(choice) { choice.map { it.packageName }.toSet() }
    Note(isDark, "Accessibility goes off while one of these is open, and comes back when you leave it. For payment and bank apps that refuse to open otherwise.")
    AppsButton(isDark, choice, chosen intersect here) {
        chosen = it + (chosen - here) // keeps the ones that aren't on this phone
        PaymentPause.choose(context, chosen)
    }
    if (!PaymentPause.canPause(context)) Note(isDark, "Needs Usage access. Turn it on under Blocking.", warningColor(isDark))
    else if (!canTurnOnAccessibility(context)) Note(
        isDark, "It goes off by itself, but you have to turn it on again. To have that done for you, give Fokus a permission once from a computer. The steps are on the Fokus page on GitHub.",
        warningColor(isDark)
    )
}

@Composable
private fun HistoryDialog(isDark: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val times = remember { AccessibilityLog.times(AccessibilityLog.read(context)) }
    OneDialog(isDark, "Accessibility history", onClose, footer = { OneButton(isDark, "Close", ButtonKind.Primary, onClick = onClose) }) {
        if (times.isEmpty()) EmptyState(isDark, Lucide.History, "Nothing yet", "It shows here when accessibility goes off, and when it comes back.")
        else Column {
            times.forEachIndexed { i, (entry, off) ->
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        RowTitle(
                            isDark, when (entry.what) {
                                AccessibilityLog.What.Payment -> entry.app?.let { appName(context, it) } ?: "Payment app"
                                AccessibilityLog.What.Stopped -> "It had stopped"
                                else -> "Switched off on the phone"
                            }
                        )
                        Text(
                            java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(entry.at) + ", " + formatTime(entry.at),
                            color = faintColor(isDark), fontSize = 12.sp, fontFamily = UiFont
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Note(
                        isDark, if (off == null) "Not back yet" else "Back after ${offText(off)}",
                        if (off == null) dangerColor(isDark) else successColor(isDark)
                    )
                }
            }
        }
    }
}

internal fun offText(millis: Long): String = when {
    millis < 1_000L -> "1 s"
    millis < 60_000L -> "${millis / 1_000L} s"
    else -> formatDuration(millis)
}

@Composable
private fun BackupSettings(isDark: Boolean, onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<SavedCopy?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { file ->
        if (file != null) scope.launch {
            val text = Backup.write(context)
            val done = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(file, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess
            }
            if (done) Toasts.show("Your copy is saved.") else Toasts.show("Could not save the copy.", isError = true)
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) scope.launch {
            found = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(file)!!.use { input ->
                        val bytes = ByteArray(Backup.MAX_SIZE + 1)
                        var size = 0
                        while (size < bytes.size) size += input.read(bytes, size, bytes.size - size).takeIf { it > 0 } ?: break
                        if (size > Backup.MAX_SIZE) null else Backup.read(String(bytes, 0, size))
                    }
                }.getOrNull()
            }
            if (found == null) Toasts.show("This isn't a copy of Fokus.", isError = true)
        }
    }
    SettingLine(isDark, "Save a copy", "Schedules, limits, pauses, groups, sessions, favorites and sentences, as one file.") {
        OneButton(isDark, "Save", ButtonKind.Primary, small = true) {
            runCatching { save.launch("Fokus-${dayKey(System.currentTimeMillis())}.json") }
                .onFailure { Toasts.show("This phone has no app to save files.", isError = true) }
        }
    }
    HorizontalDivider(color = lineColor(isDark))
    SettingLine(isDark, "Bring a copy back", "Replaces what is set up now. Running blocks stay.") {
        OneButton(isDark, "Choose file", ButtonKind.Secondary, small = true) {
            runCatching { open.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                .onFailure { Toasts.show("This phone has no app to choose files.", isError = true) }
        }
    }
    found?.let { copy -> RestoreDialog(isDark, copy, onClose = { found = null }) {
        found = null
        Backup.restore(context, copy)
        Toasts.show("Your copy is back.")
        onRestored()
    } }
}

@Composable
internal fun RestoreDialog(isDark: Boolean, copy: SavedCopy, onClose: () -> Unit, onRestore: () -> Unit) =
    OneDialog(isDark, "Bring this copy back?", onClose, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost, onClick = onClose)
        OneButton(isDark, "Bring back", ButtonKind.Primary, onClick = onRestore)
    }) {
        fun count(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
        Note(isDark, "Saved on " + java.text.SimpleDateFormat("EEE d MMM yyyy", java.util.Locale.getDefault()).format(copy.at) + ", " + formatTime(copy.at) + ".")
        Note(
            isDark, listOf(
                count(copy.plans.weekly.size, "schedule"), count(copy.plans.limits.size + copy.plans.opens.size, "daily limit"), count(copy.sites?.size ?: 0, "website"), count(copy.plans.groups.size, "group"),
                count(copy.sessions.size, "session"), count(copy.favorites.size, "favorite")
            ).joinToString(", ") + ".", mainTextColor(isDark)
        )
        Note(isDark, "This replaces what is set up now. Running blocks stay, and a schedule that would block right away comes switched off.")
    }

/** A panel whose whole head opens and closes it. */
@Composable
private fun FoldPanel(
    isDark: Boolean, title: String, icon: ImageVector, tone: Tone, open: Boolean, modifier: Modifier, onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) = TimerCard(isDark, modifier, vertical = 10.dp) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(250, easing = DaybookEase), label = "chevron")
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).heightIn(min = 36.dp)
            .semantics { stateDescription = if (open) "Open" else "Closed" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        CardTitle(isDark, title, icon, tone, Modifier.weight(1f))
        Icon(Lucide.ChevronDown, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp).rotate(turn))
    }
    if (open) {
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** How much of the setup is done, as one bar. */
@Composable
private fun SetupState(isDark: Boolean, on: Int, all: Int) {
    val done = on == all
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(if (done) successSoftColor(isDark) else warningSoftColor(isDark)).padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            if (done) "Your blocks are protected. Everything needed is turned on."
            else "$on of $all settings are on. Turn on the rest so the phone can't end a block early.",
            color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont
        )
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(surfaceColor(isDark))) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(on.toFloat() / all).clip(CircleShape)
                    .background(if (done) toneFill(isDark, Tone.Green) else sunColor(isDark))
            )
        }
    }
}

/** One setting: its name, what it does, and its button. */
@Composable
internal fun SettingLine(
    isDark: Boolean, title: String, note: String, noteColor: Color = faintColor(isDark), onClick: (() -> Unit)? = null, end: @Composable () -> Unit
) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont)
        Text(note, color = noteColor, fontSize = 13.sp, fontFamily = UiFont)
    }
    end()
}
