package com.strictfocus

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private class PhoneSetting(
    val icon: ImageVector, val title: String, val why: String, val isOn: Boolean?, val open: () -> Unit
)

/** Daybook's side menu: the name on top and the theme and version at the bottom stay put, only the settings scroll. */
@Composable
fun SidePanel(
    isDark: Boolean, access: PhoneAccess, update: UpdateState, onThemeToggle: () -> Unit,
    onAccessChanged: () -> Unit = {}, onClose: () -> Unit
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
                "Stops StrictFocus from being uninstalled until this is switched off."
            )
        )
    }
    val settings = listOfNotNull(
        PhoneSetting(Icons.Filled.Accessibility, "Accessibility service", "Detects blocked apps at once", access.accessibility) {
            if (!access.accessibility && turnOnAccessibility(context)) onAccessChanged()
            else openSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        PhoneSetting(Icons.Filled.BatteryFull, "No battery limits", "Stops the phone from closing StrictFocus", access.battery) {
            openSettings(context, batteryIntent(context))
        },
        PhoneSetting(Icons.Filled.QueryStats, "Usage access", "Second way to detect blocked apps", access.usage) {
            openSettings(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        },
        PhoneSetting(Icons.Filled.Layers, "Display over other apps", "Lets the block screen open on top", access.overlay) {
            openSettings(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app))
        },
        PhoneSetting(Icons.Filled.Notifications, "Notifications", "Shows the time left and warns about problems", access.notifications) {
            openSettings(
                context,
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    )
    val more = listOfNotNull(
        if (access.hasAutoStart) PhoneSetting(
            Icons.Filled.RestartAlt, "Auto-start", "Allow StrictFocus in this list, so it can restart itself", null
        ) { openAutoStart(context) } else null,
        PhoneSetting(
            Icons.Filled.Lock, "Prevent uninstall",
            when {
                !access.preventUninstall -> "Off. When on, StrictFocus can't be uninstalled or stopped. Turning it off takes 24 hours"
                !access.admin -> "Needs Device admin: tap to turn it on"
                access.uninstallOffIn == 0L -> "Turns off when your block ends. Tap to keep it on"
                access.uninstallOffIn != null -> "Turns off in ${formatRemaining(access.uninstallOffIn)}. Tap to keep it on"
                else -> "Needs the Accessibility service"
            },
            if (access.preventUninstall && access.admin && access.accessibility && access.uninstallOffIn == null) true else null
        ) {
            fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            when {
                !access.preventUninstall -> {
                    UninstallGuard.turnOn(context)
                    if (!access.admin) addAdmin() else say("Prevent uninstall is on.")
                }
                !access.admin -> addAdmin()
                access.uninstallOffIn != null -> {
                    UninstallGuard.keepOn(context)
                    say("Prevent uninstall stays on.")
                }
                else -> {
                    UninstallGuard.askToTurnOff(context)
                    say("Prevent uninstall turns off in 24 hours. Tap again to keep it on.")
                }
            }
            FocusGuardService.update(context)
            onAccessChanged()
        },
        PhoneSetting(
            Icons.Filled.AdminPanelSettings, "Device admin", "Optional. Makes StrictFocus harder to uninstall",
            if (access.admin) true else null
        ) { addAdmin() }
    )
    val (on, missing) = settings.partition { it.isOn == true }

    ModalDrawerSheet(
        drawerContainerColor = surfaceColor(isDark),
        drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
        modifier = Modifier.fillMaxWidth(0.84f).widthIn(max = 320.dp)
    ) {
        Column(Modifier.fillMaxHeight()) {
            Row(
                Modifier.padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(accentSoftColor(isDark)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(R.drawable.ic_stat_strictfocus), contentDescription = null,
                        colorFilter = ColorFilter.tint(accentColor(isDark)), modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "StrictFocus", color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em,
                    letterSpacing = (-0.01).em, fontWeight = HeadingWeight, fontFamily = DisplayFont, modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close menu", tint = mutedColor(isDark), modifier = Modifier.size(20.dp))
                }
            }
            HorizontalDivider(color = lineColor(isDark))

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 14.dp)) {
                SetupState(isDark, on.size, settings.size)
                if (missing.isNotEmpty()) {
                    PanelLabel(isDark, "To turn on")
                    missing.forEach { SettingRow(isDark, it) }
                }
                if (on.isNotEmpty()) {
                    PanelLabel(isDark, "Turned on")
                    on.forEach { SettingRow(isDark, it) }
                }
                PanelLabel(isDark, "More")
                more.forEach { SettingRow(isDark, it) }
            }

            HorizontalDivider(color = lineColor(isDark))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                PanelRow(
                    isDark, if (isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    if (isDark) "Light theme" else "Dark theme", onClick = onThemeToggle
                )
                VersionRow(isDark, update)
            }
        }
    }
}

/** How much of the setup is done, as one bar. */
@Composable
private fun SetupState(isDark: Boolean, on: Int, all: Int) {
    val done = on == all
    val color = if (done) successColor(isDark) else accentColor(isDark)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (done) successSoftColor(isDark) else accentSoftColor(isDark)).padding(14.dp)
    ) {
        Text(
            if (done) "Your blocks are protected" else "$on of $all settings are on",
            color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont
        )
        Text(
            if (done) "Everything needed is turned on." else "Turn on the rest so the phone can't end a block early.",
            color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont
        )
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(surfaceColor(isDark))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(on.toFloat() / all).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun PanelLabel(isDark: Boolean, text: String) = Text(
    text, color = faintColor(isDark), fontSize = 12.sp, fontWeight = LabelWeight, fontFamily = UiFont,
    modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp)
)

/** What is on needs only its name; what is off also says why it matters. */
@Composable
private fun SettingRow(isDark: Boolean, setting: PhoneSetting) = PanelRow(
    isDark, setting.icon, setting.title, setting.why.takeIf { setting.isOn != true },
    tint = if (setting.isOn == false) warningColor(isDark) else mutedColor(isDark),
    end = {
        when (setting.isOn) {
            true -> Icon(
                Icons.Filled.CheckCircle, contentDescription = "On", tint = successColor(isDark), modifier = Modifier.size(18.dp)
            )
            false -> Text(
                "Turn on", color = onAccentColor(isDark), fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accentColor(isDark)).padding(horizontal = 12.dp, vertical = 5.dp)
            )
            null -> Icon(
                Icons.Filled.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp)
            )
        }
    },
    onClick = setting.open
)

/** One line of the side menu, like a link in Daybook's. */
@Composable
internal fun PanelRow(
    isDark: Boolean, icon: ImageVector, title: String, note: String? = null, tint: Color = mutedColor(isDark),
    noteColor: Color = faintColor(isDark), enabled: Boolean = true, end: @Composable () -> Unit = {}, onClick: () -> Unit
) = Surface(
    onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp), color = surfaceColor(isDark),
    modifier = Modifier.fillMaxWidth()
) {
    Row(
        Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFamily = UiFont)
            if (note != null) Text(note, color = noteColor, fontSize = 12.sp, fontFamily = UiFont)
        }
        end()
    }
}
