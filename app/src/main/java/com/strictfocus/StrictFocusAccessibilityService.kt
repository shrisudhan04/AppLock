package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent

class StrictFocusAccessibilityService : AccessibilityService() {

    private val activities = HashMap<String, Boolean>()
    private val main = Handler(Looper.getMainLooper())
    private val looking = object : Runnable {
        override fun run() {
            val service = this@StrictFocusAccessibilityService
            if (BlockEnforcer.accessibility !== service) return
            if (getSystemService(PowerManager::class.java).isInteractive) PaymentPause.look(service)
            main.postDelayed(this, LOOK_EVERY_MS)
        }
    }

    override fun onServiceConnected() {
        BlockEnforcer.accessibility = this
        AccessibilityKeeper.connected(this)
        FocusGuardService.update(this)
        UninstallGuard.onConnected(this)
        // A payment app may have been opened while this was still starting.
        main.postDelayed({
            if (BlockEnforcer.accessibility === this) rootInActiveWindow?.packageName?.let { PaymentPause.appOpened(this, it.toString()) }
        }, 300)
        main.removeCallbacks(looking)
        main.postDelayed(looking, LOOK_EVERY_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return

        // Prevent uninstall: closes the screens that would remove StrictFocus.
        UninstallGuard.onWindow(this, pkg)
        Extras.onWindow(this, pkg)
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        // Keyboards and pop-ups report themselves too, but the app behind them is still in front.
        if (isActivity(pkg, event.className?.toString())) {
            BlockEnforcer.appInFront(this, pkg)
            PaymentPause.appOpened(this, pkg)
        } else BlockEnforcer.coverIfBlocked(this, pkg)
    }

    private fun isActivity(pkg: String, name: String?): Boolean {
        if (name == null) return false
        return activities.getOrPut("$pkg/$name") {
            runCatching { packageManager.getActivityInfo(ComponentName(pkg, name), 0) }.isSuccess
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        main.removeCallbacks(looking)
        if (BlockEnforcer.accessibility === this) BlockEnforcer.accessibility = null
        if (!PaymentPause.isPaused(this) && !isAccessibilityEnabled(this)) AccessibilityLog.add(this, AccessibilityLog.What.Phone)
        FocusGuardService.update(this)
        return super.onUnbind(intent)
    }

    private companion object {
        /** How often it looks for a payment app that didn't report itself. */
        const val LOOK_EVERY_MS = 500L
    }
}
