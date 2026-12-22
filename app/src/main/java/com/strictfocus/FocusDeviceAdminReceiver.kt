package com.strictfocus

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class FocusDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = FocusGuardService.update(context.applicationContext)

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        runBlocking { withTimeoutOrNull(2_000) { StrictLockManager.awaitRules() } }
        val now = FocusClock.now()
        val end = StrictLockManager.activeRules(now).maxOfOrNull { it.endMillis }
            ?: return "StrictFocus can then be force-stopped or uninstalled."
        val minutes = (end - now + 59_999L) / 60_000L
        return "Apps are still blocked for about $minutes minutes. Turning this off doesn't end the block."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(context, "Device Admin disabled.", Toast.LENGTH_SHORT).show()
    }
}
