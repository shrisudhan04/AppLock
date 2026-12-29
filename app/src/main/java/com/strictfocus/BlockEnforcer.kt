package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Knows which app is in front and covers it while it is blocked. Fed by the accessibility service
 * (at once) and by FocusGuardService (every second), so one of them failing doesn't end a block.
 */
object BlockEnforcer {
    private const val RETRY_MS = 700L
    private val main = Handler(Looper.getMainLooper())
    private val retry = Handler(Looper.getMainLooper())

    private var foreground: String? = null
    private var foregroundAt = 0L
    private var lastLaunch = 0L

    /** The app in front, or null when not known yet. */
    val front get() = foreground

    /** Set by StrictBlockActivity. */
    var blockScreenVisible = false

    /** The running accessibility service, or null. */
    var accessibility: AccessibilityService? = null

    /** [at] is when the app came to the front, by the phone's clock. */
    fun appInFront(context: Context, packageName: String, at: Long = System.currentTimeMillis()) {
        // The two sources can report the same change in a different order.
        if (at < foregroundAt && foregroundAt <= System.currentTimeMillis()) return
        foreground = packageName
        foregroundAt = at
        Closing.frontChanged(packageName)
        check(context)
    }

    /** Covers the app in front if it is blocked now, or asks for a moment first. */
    fun check(context: Context) {
        val app = foreground ?: return
        if (StrictLockManager.blockedUntil(app) != null) coverIfBlocked(context, app)
        else {
            accessibility?.let { Extras.onWindow(it, app) }
            pauseIfNeeded(context, app)
        }
    }

    private fun pauseIfNeeded(context: Context, packageName: String) {
        if (packageName == context.packageName || blockScreenVisible || !Pauses.isNeeded(packageName)) return
        val wait = lastLaunch + RETRY_MS - SystemClock.uptimeMillis()
        if (wait > 0) {
            retry.removeCallbacksAndMessages(null)
            retry.postDelayed({ check(context) }, wait)
            return
        }
        lastLaunch = SystemClock.uptimeMillis()
        runCatching { context.startActivity(PauseActivity.intent(context, packageName)) }
            .onFailure { Log.w("StrictFocus", "Could not show the pause", it) }
    }

    fun coverIfBlocked(context: Context, packageName: String) {
        if (packageName == context.packageName || blockScreenVisible) return
        if (StrictLockManager.blockedUntil(packageName) == null) return
        if (Closing.isGraced(context, packageName)) return // its extra minute

        val wait = lastLaunch + RETRY_MS - SystemClock.uptimeMillis()
        if (wait > 0) {
            retry.removeCallbacksAndMessages(null)
            retry.postDelayed({ check(context) }, wait)
            return
        }
        lastLaunch = SystemClock.uptimeMillis()
        runCatching { context.startActivity(StrictBlockActivity.intent(context, packageName)) }
            .onFailure { Log.w("StrictFocus", "Could not show the block screen", it) }

        // If the phone didn't show it, leave the app at least.
        retry.removeCallbacksAndMessages(null)
        retry.postDelayed({
            if (!blockScreenVisible && foreground == packageName && StrictLockManager.blockedUntil(packageName) != null) {
                accessibility?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                check(context)
            }
        }, RETRY_MS + 100)
    }

    /** Called from any thread when the saved blocks changed. */
    fun rulesChanged(context: Context) {
        main.post {
            check(accessibility ?: context)
            FocusGuardService.update(context)
            FocusWidget.update(context)
        }
    }
}
