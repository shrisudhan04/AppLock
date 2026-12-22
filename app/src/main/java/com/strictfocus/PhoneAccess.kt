package com.strictfocus

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast

/** The phone settings StrictFocus depends on. */

fun isAccessibilityEnabled(context: Context): Boolean {
    val expected = ComponentName(context, StrictFocusAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    // Phones write the name in a long or a short form.
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
}

/** Granted once from a computer (see README); no phone screen offers it. */
fun canTurnOnAccessibility(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

/**
 * Turns the accessibility service back on after the phone switched it off, and leaves other apps'
 * services as they are. False when it isn't allowed to.
 */
fun turnOnAccessibility(context: Context): Boolean {
    if (isAccessibilityEnabled(context)) return true
    if (!canTurnOnAccessibility(context)) return false
    return runCatching {
        val settings = context.contentResolver
        val ours = ComponentName(context, StrictFocusAccessibilityService::class.java).flattenToString()
        val others = Settings.Secure.getString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').filter { it.isNotBlank() }
        Settings.Secure.putString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + ours).joinToString(":"))
        Settings.Secure.putInt(settings, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        isAccessibilityEnabled(context)
    }.onFailure { Log.w("StrictFocus", "Could not turn accessibility on", it) }.getOrDefault(false)
}

/** Takes only StrictFocus's service out of the phone's list. */
internal fun turnOffAccessibility(context: Context) {
    runCatching {
        val settings = context.contentResolver
        val ours = ComponentName(context, StrictFocusAccessibilityService::class.java)
        val others = Settings.Secure.getString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != ours }
        Settings.Secure.putString(settings, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
    }.onFailure { Log.w("StrictFocus", "Could not restart accessibility", it) }
}

@Suppress("DEPRECATION")
fun hasUsageAccess(context: Context): Boolean =
    context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
    ) == AppOpsManager.MODE_ALLOWED

fun isBatteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife")
fun batteryIntent(context: Context) =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

// Screens where these makers let the user allow an app to start in the background.
private val AUTO_START_SCREENS = listOf(
    "com.android.settings" to "com.android.settings.Settings\$SelfStartListActivity", // newer iQOO and vivo
    "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
    "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
    "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
    "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
)

/** True on phones whose maker closes background apps unless they are allowed to auto-start. */
fun hasAutoStartSetting(context: Context): Boolean = AUTO_START_SCREENS.any { (pkg, screen) ->
    runCatching { context.packageManager.getActivityInfo(ComponentName(pkg, screen), 0) }.isSuccess
}

/** Opens the maker's auto-start screen, or the app's own settings page if it is locked. */
fun openAutoStart(context: Context) {
    val opened = AUTO_START_SCREENS.any { (pkg, screen) ->
        runCatching { context.startActivity(Intent().setComponent(ComponentName(pkg, screen))) }.isSuccess
    }
    if (opened) return
    openSettings(
        context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    )
    Toast.makeText(context, "Not on this page? Search for \"Auto-start\" in the phone settings.", Toast.LENGTH_LONG).show()
}

fun openSettings(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
        .recoverCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
}

/** Which of those settings are on. */
data class PhoneAccess(
    val accessibility: Boolean,
    val battery: Boolean,
    val usage: Boolean,
    val overlay: Boolean,
    val notifications: Boolean,
    val admin: Boolean,
    val deviceOwner: Boolean,
    val hasAutoStart: Boolean,
    val preventUninstall: Boolean = false,
    /** How long until Prevent uninstall turns off, or null when it stays on. */
    val uninstallOffIn: Long? = null
) {
    /** How many of the settings that protect a block are off. Device admin is optional. */
    val missing get() = listOf(accessibility, battery, usage, overlay, notifications).count { !it }

    companion object {
        fun read(context: Context): PhoneAccess {
            val policies = context.getSystemService(DevicePolicyManager::class.java)
            return PhoneAccess(
                accessibility = isAccessibilityEnabled(context),
                battery = isBatteryUnrestricted(context),
                usage = hasUsageAccess(context),
                overlay = Settings.canDrawOverlays(context),
                notifications = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
                admin = policies.isAdminActive(ComponentName(context, FocusDeviceAdminReceiver::class.java)),
                deviceOwner = policies.isDeviceOwnerApp(context.packageName),
                hasAutoStart = hasAutoStartSetting(context),
                preventUninstall = UninstallGuard.isOn(context),
                uninstallOffIn = UninstallGuard.offIn(context)
            )
        }
    }
}
