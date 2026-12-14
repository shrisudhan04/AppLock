package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class StrictFocusAccessibilityService : AccessibilityService() {

    private val activities = HashMap<String, Boolean>()

    override fun onServiceConnected() {
        BlockEnforcer.accessibility = this
        FocusGuardService.update(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui") return

        // Keyboards and pop-ups report themselves too, but the app behind them is still in front.
        if (isActivity(pkg, event.className?.toString())) BlockEnforcer.appInFront(this, pkg)
        else BlockEnforcer.coverIfBlocked(this, pkg)
    }

    private fun isActivity(pkg: String, name: String?): Boolean {
        if (name == null) return false
        return activities.getOrPut("$pkg/$name") {
            runCatching { packageManager.getActivityInfo(ComponentName(pkg, name), 0) }.isSuccess
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (BlockEnforcer.accessibility === this) BlockEnforcer.accessibility = null
        FocusGuardService.update(this)
        return super.onUnbind(intent)
    }
}
