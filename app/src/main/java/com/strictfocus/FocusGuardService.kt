package com.strictfocus

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Runs while apps are blocked or Prevent uninstall is on, with a notification showing the time left.
 * It keeps phones from closing Fokus in the background, checks every second which app is in front (with usage
 * access), and says so when the accessibility service was turned off.
 */
class FocusGuardService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false
    private var shown: Any? = null
    private var alerted = false
    private var startId = 0
    private var passedOn = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        this.startId = startId
        createChannels(this)
        show(force = true)
        if (!watching) {
            watching = true
            scope.launch { watch() }
        }
        return START_STICKY
    }

    private suspend fun watch() {
        StrictLockManager.awaitRules()
        val power = getSystemService(PowerManager::class.java)
        var ticks = 0
        while (isNeeded(this)) {
            GrayScreen.update(this)
            if (power.isInteractive) {
                readAppInFront()
                PaymentPause.check(this)
                // Opened again before accessibility was back to notice it.
                BlockEnforcer.accessibility?.let { service -> PaymentPause.inFront()?.let { PaymentPause.appOpened(service, it) } }
                runCatching { Plans.applyLimits(this) }.onFailure { Log.w(TAG, "Could not check the limits", it) }
                BlockEnforcer.check(BlockEnforcer.accessibility ?: this)
                runCatching { Closing.tick(this) }.onFailure { Log.w(TAG, "Could not count down", it) }
            } else Closing.hide()
            // Not every second, in case something on the phone keeps switching it off.
            if (ticks % 3 == 0) AccessibilityKeeper.bringBack(this)
            show()
            if (ticks % 10 == 0 && PaymentPause.isPaused(this)) scheduleWakeUp(this)
            if (ticks % 10 == 5 && power.isInteractive) runCatching { ScreenReminder.check(this) }.onFailure { Log.w(TAG, "Could not remind", it) }
            // Every day has to be kept before the phone forgets it.
            if (ticks % 60 == 30 && (ticks % 1800 == 30 || power.isInteractive && ScreenWidget.isUsed(this))) {
                runCatching { ScreenTime.refresh(this) }.onFailure { Log.w(TAG, "Could not read the screen time", it) }
                ScreenWidget.update(this)
            }
            if (ticks++ % 60 == 0) {
                StrictLockManager.syncClock()
                FocusClock.save()
                scheduleWakeUp(this)
            }
            delay(1000)
        }
        GrayScreen.update(this)
        Closing.hide()
        runCatching { StrictLockManager.removeEnded(this) }
        // A new block may have been added in the meantime.
        if (isNeeded(this)) return watch()
        scheduleWakeUp(this)
        FocusWidget.update(this)
        // "Your block is still running" is no longer true.
        getSystemService(NotificationManager::class.java).cancel(ALERT)
        alerted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        watching = false
    }

    private fun readAppInFront() {
        UsageFront.read(this)
        // The payment pause reads the same history, so this goes by what was passed on last.
        if (UsageFront.since == passedOn) return
        passedOn = UsageFront.since
        UsageFront.app?.let { BlockEnforcer.appInFront(BlockEnforcer.accessibility ?: this, it, UsageFront.since) }
    }

    private fun show(force: Boolean = false) {
        val now = FocusClock.now()
        val active = StrictLockManager.activeRules(now)
        val end = active.maxOfOrNull { it.endMillis }
        val apps = appCount(active.map { it.packageName }.distinct())
        val paused = PaymentPause.isPaused(this)
        val protected = paused || isAccessibilityEnabled(this)
        val guarding = UninstallGuard.isGuarding(this)
        val next = StrictLockManager.nextStart(now)
        val limited = Plans.data.value.run { limits.keys + opens.keys }.size
        val title = when {
            end != null -> "$apps blocked"
            next != null && next - now <= EARLY_MS -> "A block starts soon"
            paused && limited == 0 && !guarding -> "Paused for your payment app"
            limited == 0 && guarding -> "Prevent uninstall is on"
            limited == 0 -> "Fokus is on"
            else -> if (limited == 1) "1 app has a daily limit" else "$limited apps have a daily limit"
        }
        // The sun goes down in eight steps, so the notification isn't sent anew all the time.
        val start = active.filter { it.endMillis == end }.minOfOrNull { it.startMillis }
        val sun = if (end != null && start != null) ((end - now) * 8f / (end - start).coerceAtLeast(1)).roundToInt().coerceIn(0, 8) / 8f else null
        val hour = end?.let { hourFor(((it - now + 59_999) / 60_000).toInt()) }
        val state = listOf(end, title, protected, paused, Notices.isDark(this), sun, hour)
        if (!force && state == shown) return
        shown = state
        FocusWidget.update(this)

        val notification = Notices.dress(
            this, CHANNEL, title,
            when {
                paused && !canTurnOnAccessibility(this) -> "Fokus asks you to turn accessibility on when you leave."
                paused -> "Accessibility turns on again when you leave your payment app."
                protected -> "Stay in your zone."
                else -> "Accessibility is off. Tap to turn it on again."
            },
            if (paused) Tone.Teal else if (protected) Tone.Blue else Tone.Amber,
            if (!protected) R.drawable.ic_note_warning else if (end != null) R.drawable.ic_note_lock else R.drawable.ic_note_shield,
            left = end?.let { it - now }, sun = sun.takeIf { protected && !paused }
        )
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openApp(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION, notification,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            )
        } catch (error: Exception) {
            Log.w(TAG, "Could not stay in the foreground", error)
        }

        val manager = getSystemService(NotificationManager::class.java)
        if (protected) {
            manager.cancel(ALERT)
            alerted = false
        } else if ((end != null || guarding || AccessibilityKeeper.isWanted(this)) && !alerted) {
            alert(this)
            alerted = true
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Some phones close the whole app when it is swiped away.
        scheduleWakeUp(this, soon = true)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "StrictFocus"
        private const val CHANNEL = "focus_active"
        private const val ALERT_CHANNEL = "focus_problem"
        private const val NOTIFICATION = 1
        private const val ALERT = 2
        private const val ASK = 3
        private const val EARLY_MS = 60 * 60_000L
        private const val WAKE_UP_MS = 15 * 60_000L
        private const val PAUSED_WAKE_UP_MS = 20_000L

        /** Running an hour early makes sure a scheduled block starts on time. */
        private fun isNeeded(context: Context, now: Long = FocusClock.now()): Boolean {
            if (Plans.watchesLimits(context) || Plans.watchesPauses(context) || ScreenTime.isWatching(context) || UninstallGuard.isGuarding(context) || PaymentPause.isPaused(context)) return true
            if (AccessibilityKeeper.isMissing(context)) return true
            val next = StrictLockManager.nextStart(now)
            return StrictLockManager.activeRules(now).isNotEmpty() || (next != null && next - now <= EARLY_MS)
        }

        /** Starts the guard if a block needs it. It stops by itself. */
        fun update(context: Context) {
            if (StrictLockManager.rules.value == null) return // called again once they are read
            StrictLockManager.syncClock()
            GrayScreen.update(context)
            PaymentPause.check(context) // the phone may have frozen the guard since the payment app was left
            if (!isNeeded(context)) return scheduleWakeUp(context)
            AccessibilityKeeper.bringBack(context)
            if (PaymentPause.isPaused(context) || AccessibilityKeeper.isMissing(context)) scheduleWakeUp(context)
            if (start(context)) return
            PaymentPause.end(context) // nothing else would notice that the payment app was left
            createChannels(context)
            if (!isAccessibilityEnabled(context)) alert(context)
            scheduleWakeUp(context)
        }

        /** False when Android refuses, which it can while the app is in the background. */
        internal fun start(context: Context): Boolean = runCatching {
            ContextCompat.startForegroundService(context, Intent(context, FocusGuardService::class.java))
        }.onFailure { Log.w(TAG, "Could not start the guard", it) }.isSuccess

        internal fun scheduleWakeUp(context: Context, soon: Boolean = false) {
            val now = FocusClock.now()
            val next = StrictLockManager.nextStart(now)
            val offForNow = PaymentPause.isPaused(context) || AccessibilityKeeper.isMissing(context)
            val wait = when {
                offForNow -> PAUSED_WAKE_UP_MS
                soon && isNeeded(context, now) -> 3_000L
                isNeeded(context, now) -> WAKE_UP_MS
                // Looks in between whether the phone switched accessibility off.
                AccessibilityKeeper.isWanted(context) ->
                    (if (next != null) next - now - EARLY_MS else Long.MAX_VALUE).coerceIn(WAKE_UP_MS, 2 * WAKE_UP_MS)
                next != null -> (next - now - EARLY_MS).coerceAtLeast(WAKE_UP_MS)
                else -> null
            }
            val alarm = PendingIntent.getBroadcast(
                context, 0, Intent(context, BootReceiver::class.java).setAction(BootReceiver.WAKE_UP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val alarms = context.getSystemService(AlarmManager::class.java)
            if (wait == null) return alarms.cancel(alarm)
            // Some phones freeze Fokus behind the payment app; an exact alarm wakes it. Not while the screen is off.
            if (offForNow && runCatching {
                    alarms.setExact(AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + wait, alarm)
                }.isSuccess) return
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + wait, alarm
            )
        }

        private fun openApp(context: Context) = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        private fun alert(context: Context) {
            val blocked = StrictLockManager.activeRules().isNotEmpty()
            val covered = hasUsageAccess(context) && Settings.canDrawOverlays(context)
            runCatching {
                context.getSystemService(NotificationManager::class.java).notify(
                    ALERT,
                    Notices.dress(
                        context, ALERT_CHANNEL,
                        if (covered || !blocked) "Accessibility was turned off" else "Blocking has stopped",
                        if (blocked) "Tap to turn Fokus on again. Your block is still running."
                        else "Tap to turn it on again. Until then Fokus can be removed.",
                        if (covered || !blocked) Tone.Amber else Tone.Red, R.drawable.ic_note_warning
                    )
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .setContentIntent(openApp(context))
                        .build()
                )
            }
        }

        /** After a payment app, when Fokus may not turn accessibility on by itself. */
        internal fun askBack(context: Context) {
            // The guard itself says so while something is blocked or Prevent uninstall is on.
            if (StrictLockManager.activeRules().isNotEmpty() || UninstallGuard.isGuarding(context)) return
            ask(context, "Turn accessibility on again", "It went off for your payment app. Tap to turn it on.", openApp(context))
        }

        /** Without usage access nothing would notice that the payment app was left, so accessibility stays on. */
        internal fun askUsageAccess(context: Context, pkg: String) = ask(
            context, "Accessibility is still on", "Allow Usage access, so it can go off in ${appName(context, pkg)}. Tap to open Fokus.", openApp(context)
        )

        internal fun isBack(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ASK)

        private fun ask(context: Context, title: String, text: String, open: PendingIntent) {
            createChannels(context)
            runCatching {
                context.getSystemService(NotificationManager::class.java).notify(
                    ASK,
                    Notices.dress(context, ALERT_CHANNEL, title, text, Tone.Amber, R.drawable.ic_note_warning)
                        .setPriority(NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(open).build()
                )
            }
        }

        private fun createChannels(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL, "Active block", NotificationManager.IMPORTANCE_LOW)
                        .apply { description = "Shows the time left while apps are blocked"; setShowBadge(false) },
                    NotificationChannel(ALERT_CHANNEL, "Blocking problems", NotificationManager.IMPORTANCE_HIGH)
                        .apply { description = "Tells you when the phone stopped a block" }
                )
            )
        }
    }
}
