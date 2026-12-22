package com.strictfocus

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private class PhoneSetting(val title: String, val why: String, val isOn: Boolean, val open: () -> Unit)

/** Onedesk's Settings page: panels that open one at a time. */
@Composable
fun SettingsTab(isDark: Boolean, access: PhoneAccess, update: UpdateState, onTheme: (Boolean) -> Unit, onAccessChanged: () -> Unit) {
    val context = LocalContext.current
    val app = Uri.parse("package:${context.packageName}")
    val addAdmin = {
        openSettings(
            context,
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(context, FocusDeviceAdminReceiver::class.java)
            ).putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Stops StrictFocus from being uninstalled until this is switched off."
            )
        )
    }
    val settings = listOf(
        PhoneSetting("Accessibility service", "Detects blocked apps at once.", access.accessibility) {
            if (!access.accessibility && turnOnAccessibility(context)) onAccessChanged()
            else openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        PhoneSetting("No battery limits", "Stops the phone from closing StrictFocus.", access.battery) {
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
    val toggle = { id: String -> open = if (open == id) null else id }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FoldPanel(isDark, "Blocking", Lucide.ShieldCheck, 1, open == "blocking", Modifier.slideIn(0), { toggle("blocking") }) {
            SetupState(isDark, settings.count { it.isOn }, settings.size)
            settings.forEachIndexed { i, setting ->
                if (i > 0) HorizontalDivider(color = lineColor(isDark))
                SettingLine(isDark, setting.title, setting.why, onClick = setting.open.takeIf { setting.isOn }) {
                    if (setting.isOn) Icon(Lucide.CircleCheck, contentDescription = "On", tint = successColor(isDark), modifier = Modifier.size(18.dp))
                    else OneButton(isDark, "Turn on", ButtonKind.Primary, small = true, onClick = setting.open)
                }
            }
            if (access.hasAutoStart) {
                HorizontalDivider(color = lineColor(isDark))
                SettingLine(isDark, "Auto-start", "Allow StrictFocus in this list, so it can restart itself.") {
                    OneButton(isDark, "Open", ButtonKind.Secondary, small = true) { openAutoStart(context) }
                }
            }
        }

        FoldPanel(isDark, "Uninstall protection", Lucide.Lock, 2, open == "uninstall", Modifier.slideIn(1), { toggle("uninstall") }) {
            SettingLine(
                isDark, "Prevent uninstall",
                when {
                    !access.preventUninstall -> "Off. When on, StrictFocus can't be uninstalled or stopped. Turning it off takes 24 hours."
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
                    if (isOff || access.uninstallOffIn != null) ButtonKind.Primary else ButtonKind.Secondary, small = true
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
            SettingLine(isDark, "Device admin", "Optional. Makes StrictFocus harder to uninstall.") {
                if (access.admin) Icon(Lucide.CircleCheck, contentDescription = "On", tint = successColor(isDark), modifier = Modifier.size(18.dp))
                else OneButton(isDark, "Turn on", ButtonKind.Secondary, small = true) { addAdmin() }
            }
        }

        FoldPanel(isDark, "Appearance", Lucide.Palette, 3, open == "appearance", Modifier.slideIn(2), { toggle("appearance") }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(isDark, "Theme")
                Segmented(isDark, listOf(Segment(false, "Light"), Segment(true, "Dark")), isDark, fill = true, onChange = onTheme)
            }
        }

        FoldPanel(isDark, "About StrictFocus", Lucide.Info, 4, open == "about", Modifier.slideIn(3), { toggle("about") }) {
            VersionRow(isDark, update)
        }
    }
}

/** A panel whose whole head opens and closes it. */
@Composable
private fun FoldPanel(
    isDark: Boolean, title: String, icon: ImageVector, tone: Int, open: Boolean, modifier: Modifier, onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) = TimerCard(isDark, modifier, vertical = if (open) 20.dp else 12.dp) {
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
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (done) successSoftColor(isDark) else accentSoftColor(isDark)).padding(horizontal = 16.dp, vertical = 12.dp)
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
                    .background(if (done) successColor(isDark) else accentColor(isDark))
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
        Text(title, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight(600), fontFamily = UiFont)
        Text(note, color = noteColor, fontSize = 13.sp, fontFamily = UiFont)
    }
    end()
}
