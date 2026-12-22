package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.Context

/**
 * Payment apps warn or stop working while an accessibility service is on. So StrictFocus switches its
 * own off when one of them opens, and on again when the user leaves it. FocusGuardService runs in the
 * meantime: it notices the leaving through usage access and keeps blocked apps covered.
 */
object PaymentPause {
    private const val PREFS = "strictfocus_payment"
    private const val KEY = "paused"

    /** Google Pay and super.money. */
    internal val APPS = setOf("com.google.android.apps.nbu.paisa.user", "money.super.payments")

    /** These open on top of a payment app, for a permission or a Google sign-in: not a sign of leaving. */
    private val ON_TOP = setOf(
        "android", "com.android.systemui", "com.google.android.gms",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller"
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Saved, so accessibility also comes back when the phone closed StrictFocus in the meantime. */
    fun isPaused(context: Context) = prefs(context).getBoolean(KEY, false)

    /** Only when StrictFocus can notice the leaving and may switch accessibility on again. */
    internal fun canPause(context: Context) = canTurnOnAccessibility(context) && hasUsageAccess(context)

    /** From the accessibility service, when an app came to the front. */
    fun appOpened(service: AccessibilityService, pkg: String) {
        if (pkg !in APPS || isPaused(service) || !canPause(service)) return
        if (StrictLockManager.blockedUntil(pkg) != null) return // gets the block screen instead
        prefs(service).edit().putBoolean(KEY, true).apply()
        // Without the guard nothing would switch accessibility on again.
        if (FocusGuardService.start(service)) service.disableSelf()
        else prefs(service).edit().remove(KEY).apply()
    }

    internal fun hasLeft(front: String?) = front !in APPS && front !in ON_TOP

    /** Every second from the guard. [front] is the app in front, if known. */
    fun check(context: Context, front: String?) {
        if (isPaused(context) && (hasLeft(front) || !canPause(context))) end(context)
    }

    /** Switches accessibility on again. */
    fun end(context: Context) {
        if (!isPaused(context)) return
        prefs(context).edit().remove(KEY).apply()
        turnOnAccessibility(context)
    }
}
