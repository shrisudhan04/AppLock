package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * "Prevent uninstall": while a block is running, the screens that would remove StrictFocus are closed
 * as soon as they open: the uninstall question, StrictFocus's App info page (Uninstall, Force stop,
 * Clear storage), the Device admin page and the Accessibility page (which would turn this guard off).
 * Device admin itself stops a plain uninstall until it is switched off on that guarded page.
 *
 * It can't reach safe mode, a computer over USB debugging or a factory reset: no app can.
 */
object UninstallGuard {
    private const val PREFS = "strictfocus_guard"
    private const val KEY = "prevent_uninstall"
    private const val CHECK_EVERY_MS = 250L
    private const val NODE_LIMIT = 600

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var lastCheck = 0L
    private var lastClose = 0L

    fun isOn(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setOn(context: Context, on: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()

    /** On, and a block is running now: then the setting can't be turned off either. */
    fun isGuarding(context: Context) = isOn(context) && StrictLockManager.activeRules().isNotEmpty()

    /** Apps where StrictFocus can be uninstalled, stopped or have its protection switched off. */
    internal fun mayLeadOut(pkg: String, home: String?): Boolean {
        val p = pkg.lowercase()
        return p == home || "settings" in p || "packageinstaller" in p || "permissioncontroller" in p ||
            "launcher" in p || "imanager" in p || "securitycenter" in p || "safecenter" in p ||
            p == "com.iqoo.secure" || p == "com.google.android.gms"
    }

    /** Words that only show on a page that can remove StrictFocus or switch off its protection. */
    private val DANGER = listOf(
        "uninstall", "force stop", "clear storage", "clear data", "clear cache", "deactivate",
        "device admin", "admin app", "accessibility", "disable", "turn off", "stop app"
    )

    /** [texts] are what the window shows; true when it is a way to remove [appName]. */
    internal fun isWayOut(texts: List<String>, appName: String): Boolean {
        val all = texts.joinToString("\n").lowercase()
        return appName.lowercase() in all && DANGER.any { it in all }
    }

    /** From the accessibility service, for every new window and change in one. */
    fun onWindow(service: AccessibilityService, pkg: String) {
        if (pkg == service.packageName) return
        if (!mayLeadOut(pkg, homePackage(service))) return
        val now = SystemClock.uptimeMillis()
        if (now - lastCheck < CHECK_EVERY_MS) return
        lastCheck = now
        if (!isGuarding(service)) return

        val root = service.rootInActiveWindow ?: return
        val texts = ArrayList<String>()
        collect(root, texts)
        if (!isWayOut(texts, appName(service))) return

        // Back closes a question; Home leaves a settings page.
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        main.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 120)
        if (now - lastClose > 4_000) {
            Toast.makeText(service, "StrictFocus can't be removed during a block.", Toast.LENGTH_SHORT).show()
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
