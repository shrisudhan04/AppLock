package com.strictfocus

import android.net.Uri
import android.content.pm.PackageManager
import android.content.Intent
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Payment apps warn or stop working while an accessibility service is on. So StrictFocus switches its
 * own off when one of them opens, and on again when the user leaves it. FocusGuardService runs in the
 * meantime: it notices the leaving through usage access and keeps blocked apps covered. Without the
 * permission from the README it can't be switched on again by itself, so the user is asked to.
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

    private val LOCKS = listOf("Confirm", "PasswordActivity", "AccessibilitySettings")

    /** The usage history gets this long to report that the payment app opened. */
    internal const val SETTLE_MS = 3_000L

    /** Accessibility stays off this long after leaving, so that going straight back into the payment app works. */
    internal const val STAY_OFF_MS = 5_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var leftAt = 0L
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

    /** Only when StrictFocus can notice the leaving. */
    internal fun canPause(context: Context) = hasUsageAccess(context)

    /**
     * From the accessibility service while the screen is on. A payment app can hide its screens from
     * accessibility, so that no message tells of its opening; the phone's usage history always does.
     */
    fun look(service: AccessibilityService) {
        if (apps.isEmpty() || !canPause(service)) return
        UsageFront.read(service)
        inFront()?.let { appOpened(service, it) }
    }

    /** From the accessibility service, when an app came to the front. */
    fun appOpened(service: AccessibilityService, pkg: String) {
        if (pkg !in apps) return
        // Paused, but the service runs in front of the payment app: something else switched it on. Off again.
        if (isPaused(service) && pausedAt != 0L && SystemClock.elapsedRealtime() - pausedAt < SETTLE_MS) return
        if (StrictLockManager.blockedUntil(pkg) != null) return // gets the block screen instead
        if (canRemoveApps(service, pkg)) return
        if (keepsOn(service, pkg)) return
        if (!canPause(service)) return FocusGuardService.askUsageAccess(service, pkg)
        pausedAt = SystemClock.elapsedRealtime()
        goneLooks = 0
        leftAt = 0L
        prefs(service).edit().putBoolean(KEY, true).commit() // saved before anything can stop the app
        // Without the guard nothing would switch accessibility on again.
        if (FocusGuardService.start(service)) {
            FocusGuardService.scheduleWakeUp(service)
            FocusGuardService.isBack(service) // nothing to ask any more
            AccessibilityLog.add(service, AccessibilityLog.What.Payment, pkg)
            service.disableSelf()
            askAgain(service.applicationContext, pkg)
        } else prefs(service).edit().remove(KEY).apply()
    }

    /**
     * A payment app looks for accessibility the moment it comes to the front, before StrictFocus can switch
     * it off, and refuses. It looks again when it comes back to the front: [AgainActivity] makes that happen.
     */
    private fun askAgain(context: Context, pkg: String) {
        val until = SystemClock.uptimeMillis() + SETTLE_MS
        fun look() {
            if (!isPaused(context) || SystemClock.uptimeMillis() > until) return
            UsageFront.read(context)
            val isOff = BlockEnforcer.accessibility == null && !isAccessibilityEnabled(context)
            // Not over the phone's PIN screen or app lock.
            if (isOff && inFront() == pkg) main.postDelayed({ if (isPaused(context) && inFront() == pkg) AgainActivity.show(context) }, 300)
            else main.postDelayed(::look, 150)
        }
        main.postDelayed(::look, 150)
    }

    /** A blocked website or part could be opened there. Never in Google Pay or super.money. */
    private fun keepsOn(context: Context, pkg: String) = pkg !in DEFAULT && Extras.guards(context, pkg)

    /**
     * The phone asks for its PIN or pattern on a [screen] of its settings, also for a payment. The app lock
     * of vivo and iQOO phones (com.vivo.settings.secret.PasswordActivity) comes over the payment app the same way.
     * And a payment app that refuses sends the user to the accessibility page.
     */
    internal fun hasLeft(front: String?, screen: String? = null) =
        front !in apps && front !in ON_TOP && (screen == null || LOCKS.none { it in screen })

    /**
     * Looks whether the payment app was left. Only the phone's usage history counts here: a late message
     * of the accessibility service can name the payment app after it was left.
     */
    fun check(context: Context, now: Long = SystemClock.elapsedRealtime()) {
        if (!isPaused(context)) return
        if (!canPause(context)) return end(context)
        UsageFront.read(context)
        if (pausedAt != 0L && now - pausedAt < SETTLE_MS) return
        if (inFront()?.let { keepsOn(context, it) } == true) return end(context) // the block began in the meantime
        // Behind the lock screen the payment app is still the one in front.
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        // Closed without another app reporting itself: sure at the second look.
        goneLooks = if (UsageFront.isGone) goneLooks + 1 else 0
        val front = UsageFront.app
        val left = hasLeft(front, UsageFront.screen)
        if (!left && goneLooks < 2) {
            if (goneLooks == 0) leftAt = 0L
            return
        }
        if (leftAt == 0L) {
            leftAt = now
            if (front != null && left) BlockEnforcer.appInFront(context, front)
        }
        // The guard may have been frozen since; the usage history knows for how long.
        val away = maxOf(now - leftAt, if (left && front != null) System.currentTimeMillis() - UsageFront.since else 0L)
        // At once where StrictFocus could be removed. The home screen only asks; the phone's installer does it.
        val risky = left && front != null &&
            (front == context.packageName || (UninstallGuard.mayLeadOut(front, null) && "launcher" !in front.lowercase()))
        if (away < STAY_OFF_MS && !risky) return
        end(context)
    }

    /** The payment app is really in front, not only the last one that was heard of. */
    internal fun inFront() = UsageFront.app?.takeIf { it in apps && !UsageFront.isGone }

    /**
     * Switches accessibility on again. AccessibilityKeeper goes on trying when that doesn't work at once.
     * Where StrictFocus may not do that, it asks the user, unless [inApp], where the page says so.
     */
    fun end(context: Context, inApp: Boolean = false) {
        if (!isPaused(context)) return
        prefs(context).edit().remove(KEY).commit()
        AccessibilityKeeper.bringBack(context)
        if (!inApp && !canTurnOnAccessibility(context) && !isAccessibilityEnabled(context)) FocusGuardService.askBack(context)
    }
}
