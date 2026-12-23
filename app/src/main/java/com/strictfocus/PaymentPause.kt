package com.strictfocus

import android.net.Uri
import android.content.pm.PackageManager
import android.content.Intent
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock

/**
 * Payment apps warn or stop working while an accessibility service is on. So StrictFocus switches its
 * own off when one of them opens, and on again when the user leaves it. FocusGuardService runs in the
 * meantime: it notices the leaving through usage access and keeps blocked apps covered.
 */
object PaymentPause {
    private const val PREFS = "strictfocus_payment"
    private const val KEY = "paused"

    /** Google Pay and super.money, until the user chooses others. */
    internal val DEFAULT = setOf("com.google.android.apps.nbu.paisa.user", "money.super.payments")

    /** These open on top of a payment app, for a permission or a Google sign-in: not a sign of leaving. */
    private val ON_TOP = setOf(
        "android", "com.android.systemui", "com.google.android.gms",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller"
    )

    /** The usage history gets this long to report that the payment app opened. */
    internal const val SETTLE_MS = 3_000L
    private var pausedAt = 0L
    private var goneLooks = 0

    /** The apps that get accessibility switched off while they are open. */
    var apps: Set<String> = DEFAULT
        private set

    fun init(context: Context) {
        apps = prefs(context).getStringSet("apps", null)?.toSet() ?: DEFAULT
    }

    fun choose(context: Context, packages: Set<String>) {
        apps = packages
        prefs(context).edit().putStringSet("apps", packages).apply()
    }

    /** An app store or cleaner can remove apps: with accessibility off there, StrictFocus itself could be removed. */
    internal fun canRemoveApps(context: Context, pkg: String): Boolean {
        if (pkg in DEFAULT) return false
        if (UninstallGuard.mayLeadOut(pkg, null)) return true
        val packages = context.packageManager
        val asks = runCatching { packages.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions }.getOrNull().orEmpty()
        val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${context.packageName}")).setPackage(pkg)
        return asks.any { it.endsWith(".DELETE_PACKAGES") || it.endsWith(".REQUEST_DELETE_PACKAGES") } || packages.resolveActivity(store, 0) != null
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Saved, so accessibility also comes back when the phone closed StrictFocus in the meantime. */
    fun isPaused(context: Context) = prefs(context).getBoolean(KEY, false)

    /** Only when StrictFocus can notice the leaving and may switch accessibility on again. */
    internal fun canPause(context: Context) = canTurnOnAccessibility(context) && hasUsageAccess(context)

    /** From the accessibility service, when an app came to the front. */
    fun appOpened(service: AccessibilityService, pkg: String) {
        if (pkg !in apps || isPaused(service) || !canPause(service)) return
        if (StrictLockManager.blockedUntil(pkg) != null) return // gets the block screen instead
        if (canRemoveApps(service, pkg)) return
        if (Extras.guards(service, pkg)) return // a blocked website could be opened there
        pausedAt = SystemClock.elapsedRealtime()
        goneLooks = 0
        prefs(service).edit().putBoolean(KEY, true).commit() // saved before anything can stop the app
        // Without the guard nothing would switch accessibility on again.
        if (FocusGuardService.start(service)) {
            FocusGuardService.scheduleWakeUp(service)
            AccessibilityLog.add(service, AccessibilityLog.What.Payment, pkg)
            service.disableSelf()
        } else prefs(service).edit().remove(KEY).apply()
    }

    /** The phone asks for its PIN or pattern on a [screen] of its settings, also for a payment. */
    internal fun hasLeft(front: String?, screen: String? = null) =
        front !in apps && front !in ON_TOP && screen?.contains("Confirm") != true

    /**
     * Looks whether the payment app was left. Only the phone's usage history counts here: a late message
     * of the accessibility service can name the payment app after it was left.
     */
    fun check(context: Context, now: Long = SystemClock.elapsedRealtime()) {
        if (!isPaused(context)) return
        if (!canPause(context)) return end(context)
        UsageFront.read(context)
        if (pausedAt != 0L && now - pausedAt < SETTLE_MS) return
        if (inFront()?.let { Extras.guards(context, it) } == true) return end(context) // the block began in the meantime
        // Behind the lock screen the payment app is still the one in front.
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        // Closed without another app reporting itself: sure at the second look.
        goneLooks = if (UsageFront.isGone) goneLooks + 1 else 0
        val front = UsageFront.app
        val left = hasLeft(front, UsageFront.screen)
        if (!left && goneLooks < 2) return
        if (front != null && left) BlockEnforcer.appInFront(context, front)
        end(context)
    }

    /** The payment app is really in front, not only the last one that was heard of. */
    internal fun inFront() = UsageFront.app?.takeIf { it in apps && !UsageFront.isGone }

    /** Switches accessibility on again. AccessibilityKeeper goes on trying when that doesn't work at once. */
    fun end(context: Context) {
        if (!isPaused(context)) return
        prefs(context).edit().remove(KEY).commit()
        AccessibilityKeeper.bringBack(context)
    }
}
