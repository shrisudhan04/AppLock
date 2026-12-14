package com.strictfocus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Continues blocks after a restart or an app update, and when the phone closed the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, WAKE_UP)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            withTimeoutOrNull(5_000) { StrictLockManager.awaitRules() }
            FocusGuardService.update(context.applicationContext)
            pending.finish()
        }
    }

    companion object {
        const val WAKE_UP = "com.strictfocus.WAKE_UP"
    }
}
