package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * "Prevent uninstall": from the moment it is on (with Device admin), the screens that would remove
 * Fokus are closed as soon as they open: the uninstall question, Fokus's App info page
 * (Uninstall, Force stop, Clear storage), the Device admin page and the Accessibility page (which
 * would turn this guard off). Device admin itself stops a plain uninstall until it is switched off
 * on that guarded page. Turning it off takes 24 hours, and never happens during a block.
 *
 * It can't reach safe mode, a computer over USB debugging or a factory reset: no app can.
 */
object UninstallGuard {
    private const val PREFS = "strictfocus_guard"
    private const val KEY = "prevent_uninstall"
    private const val OFF_AT = "off_at"
    internal const val OFF_WAIT_MS = 24 * 60 * 60_000L
    /** Before 2.1.0. Some phones go on showing it for a while after the update. */
    private const val OLD_NAME = "StrictFocus"
    private const val CHECK_EVERY_MS = 250L
    private const val NODE_LIMIT = 600

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var lastCheck = 0L
    private var lastClose = 0L
    private var checkPlanned = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** On until the 24 hours are over and no block is running. */
    @Synchronized
    fun isOn(context: Context): Boolean {
        val prefs = prefs(context)
        if (!prefs.getBoolean(KEY, false)) return false
        val offAt = prefs.getLong(OFF_AT, 0L)
        if (offAt == 0L || FocusClock.now() < offAt) return true
        // Not known yet, or a block is running: stay on.
        if (StrictLockManager.rules.value == null || StrictLockManager.activeRules().isNotEmpty()) return true
        prefs.edit().putBoolean(KEY, false).remove(OFF_AT).apply()
        return false
    }

    @Synchronized
    fun turnOn(context: Context) = prefs(context).edit().putBoolean(KEY, true).remove(OFF_AT).apply()

    /** Starts the 24 hours. Asking again doesn't start them anew. */
    @Synchronized
    fun askToTurnOff(context: Context) {
        if (!isOn(context) || isTurningOff(context)) return
        prefs(context).edit().putLong(OFF_AT, FocusClock.now() + OFF_WAIT_MS).apply()
        FocusClock.save()
    }

    /** Stays on after all. */
    @Synchronized
    fun keepOn(context: Context) = prefs(context).edit().remove(OFF_AT).apply()

    /** While this is true the phone's clock must not be taken over, or changing it would skip the wait. */
    fun isTurningOff(context: Context) = isOn(context) && prefs(context).getLong(OFF_AT, 0L) != 0L

    /** How long until it turns off, or null when nobody asked. 0 when only a running block keeps it on. */
    fun offIn(context: Context): Long? =
        if (isTurningOff(context)) (prefs(context).getLong(OFF_AT, 0L) - FocusClock.now()).coerceAtLeast(0L) else null

    /** Closing screens now. Not before Device admin is on, or its own page could never be opened to turn it on. */
    fun isGuarding(context: Context) = isOn(context) &&
        context.getSystemService(DevicePolicyManager::class.java)
            .isAdminActive(ComponentName(context, FocusDeviceAdminReceiver::class.java))

    /** Apps where Fokus can be uninstalled, stopped or have its protection switched off. */
    internal fun mayLeadOut(pkg: String, home: String?): Boolean {
        val p = pkg.lowercase()
        return p == home || "settings" in p || "packageinstaller" in p || "permissioncontroller" in p ||
            "launcher" in p || "imanager" in p || "securitycenter" in p || "safecenter" in p ||
            p == "com.iqoo.secure" || p == "com.google.android.gms"
    }

    /** Words that only show on a page that can remove Fokus or switch off its protection. */
    private val DANGER = listOf(
        "uninstall", "force stop", "clear storage", "clear data", "clear cache", "deactivate",
        "device admin", "admin app", "accessibility"
    )

    /** Common words, which only count next to the app's name: "Turn off Fokus?" */
    private val DANGER_WITH_NAME = listOf("disable", "turn off", "stop", "remove", "delete")

    /** A question on the home screen shows few texts; a page full of icons shows more. */
    private const val QUESTION_TEXTS = 6

    /**
     * [texts] are what the window shows; true when it is a way to remove [appName]. The home screen
     * always shows Fokus's icon, so there another app's Uninstall must not count.
     */
    internal fun isWayOut(texts: List<String>, appName: String, onHome: Boolean = false): Boolean {
        val name = appName.lowercase()
        val lines = texts.map { it.lowercase() }
        if (lines.none { name in it }) return false
        if (lines.any { line -> name in line && ("uninstall" in line || DANGER_WITH_NAME.any { it in line.replace(name, "") }) }) return true
        if (onHome && lines.size > QUESTION_TEXTS) return false
        return lines.any { line -> DANGER.any { it in line } }
    }

    /** From the accessibility service, for every new window and change in one. */
    fun onWindow(service: AccessibilityService, pkg: String) {
        if (pkg == service.packageName) return
        if (!mayLeadOut(pkg, homePackage(service))) return
        val now = SystemClock.uptimeMillis()
        val wait = lastCheck + CHECK_EVERY_MS - now
        if (wait <= 0) return check(service)
        // Too soon after the last look: look again shortly, as the page may have filled in by then.
        if (checkPlanned) return
        checkPlanned = true
        main.postDelayed({ checkPlanned = false; check(service) }, wait)
    }

    /** The service just came (back) on: a page may be open already. */
    fun onConnected(service: AccessibilityService) {
        main.postDelayed({ check(service) }, CHECK_EVERY_MS)
    }

    private fun check(service: AccessibilityService) {
        val now = SystemClock.uptimeMillis()
        lastCheck = now
        if (!isGuarding(service)) return

        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        val home = homePackage(service)
        if (pkg == service.packageName || !mayLeadOut(pkg, home)) return
        val texts = ArrayList<String>()
        collect(root, texts)
        val onHome = pkg == home || "launcher" in pkg.lowercase()
        if (listOf(appName(service), OLD_NAME).none { isWayOut(texts, it, onHome) }) return

        // Back closes a question; Home leaves a settings page.
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        main.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 120)
        if (now - lastClose > 4_000) {
            Toast.makeText(service, "Prevent uninstall is on. You can turn it off in Fokus, which takes 24 hours.", Toast.LENGTH_LONG).show()
        }
        lastClose = now
    }

    private fun collect(node: AccessibilityNodeInfo, into: MutableList<String>) {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(node) }
        var seen = 0
        while (queue.isNotEmpty() && seen < NODE_LIMIT) {
            val n = queue.removeFirst()
            seen++
            n.text?.let { into.add(it.toString()) }
            n.contentDescription?.let { into.add(it.toString()) }
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
    }

    private var home: String? = null
    private fun homePackage(context: Context): String? = home ?: runCatching {
        context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }.getOrNull().also { home = it }

    private fun appName(context: Context) = context.applicationInfo.loadLabel(context.packageManager).toString()
}
