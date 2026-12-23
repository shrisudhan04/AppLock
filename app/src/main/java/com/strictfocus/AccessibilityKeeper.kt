package com.strictfocus

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Brings the accessibility service back whenever it isn't running, block or no block, and keeps trying
 * until it really runs: after a payment app, after the phone switched it off, and after it stopped while
 * the phone's settings still say it is on. Needs the permission from the README.
 */
object AccessibilityKeeper {
    private const val PREFS = "strictfocus_accessibility"
    private const val KEY = "wanted"

    /** The phone gets this long to start the service, before it is switched off and on again. */
    internal const val START_MS = 8_000L

    private val main = Handler(Looper.getMainLooper())
    private var changedAt = SystemClock.elapsedRealtime()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The user turned the service on once, and StrictFocus may do it again. */
    fun isWanted(context: Context) = prefs(context).getBoolean(KEY, false) && canTurnOnAccessibility(context)

    fun connected(context: Context) {
        prefs(context).edit().putBoolean(KEY, true).apply()
        AccessibilityLog.add(context, AccessibilityLog.What.Back)
        FocusGuardService.isBack(context)
    }

    /** Should run now but doesn't. */
    fun isMissing(context: Context) =
        BlockEnforcer.accessibility == null && isWanted(context) && !PaymentPause.isPaused(context)

    /** One try; the guard calls it every few seconds. */
    fun bringBack(context: Context, now: Long = SystemClock.elapsedRealtime()) {
        if (BlockEnforcer.accessibility != null || PaymentPause.isPaused(context)) return
        if (!isAccessibilityEnabled(context)) {
            changedAt = now
            if (isWanted(context)) AccessibilityLog.add(context, AccessibilityLog.What.Phone)
            turnOnAccessibility(context)
            return
        }
        // On in the settings, but not running: only switching it off and on starts it again.
        if (!canTurnOnAccessibility(context) || now - changedAt < START_MS) return
        changedAt = now
        AccessibilityLog.add(context, AccessibilityLog.What.Stopped)
        turnOffAccessibility(context)
        val app = context.applicationContext
        main.postDelayed({ if (!PaymentPause.isPaused(app)) turnOnAccessibility(app) }, 500)
    }
}
