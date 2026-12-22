package com.strictfocus

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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

/**
 * Runs while apps are blocked or Prevent uninstall is on, with a notification showing the time left.
 * It keeps phones from closing StrictFocus in the background, checks every second which app is in front (with usage
 * access), and says so when the accessibility service was turned off.
 */
class FocusGuardService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching = false
    private var shown: Any? = null
    private var alerted = false
    private var startId = 0
    private var lastEvent = 0L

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
            if (power.isInteractive) {
                readAppInFront()
                PaymentPause.check(this, BlockEnforcer.front)
                runCatching { Plans.applyLimits(this) }.onFailure { Log.w(TAG, "Could not check the limits", it) }
                BlockEnforcer.check(BlockEnforcer.accessibility ?: this)
            }
            // Not every second, in case something on the phone keeps switching it off.
            if (ticks % 3 == 0 && !PaymentPause.isPaused(this)) turnOnAccessibility(this)
            show()
            if (ticks++ % 60 == 0) {
                StrictLockManager.syncClock()
                FocusClock.save()
                scheduleWakeUp(this)
            }
            delay(1000)
        }
        runCatching { StrictLockManager.removeEnded(this) }
        // A new block may have been added in the meantime.
        if (isNeeded(this)) return watch()
        scheduleWakeUp(this)
        FocusWidget.update(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        watching = false
    }

    private fun readAppInFront() {
        if (!hasUsageAccess(this)) return
        val now = System.currentTimeMillis()
        // The first look goes further back, to find an app that has been open for a while.
        val from = if (lastEvent == 0L || lastEvent > now) now - 30 * 60_000L else lastEvent + 1
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(from, now) ?: return
        val event = UsageEvents.Event()
        var latest: String? = null
        while (events.getNextEvent(event)) {
            @Suppress("DEPRECATION") // the same value as ACTIVITY_RESUMED, which needs Android 10
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                latest = event.packageName
                lastEvent = event.timeStamp
            }
        }
        latest?.let { BlockEnforcer.appInFront(BlockEnforcer.accessibility ?: this, it, lastEvent) }
    }

    private fun show(force: Boolean = false) {
        val now = FocusClock.now()
        val active = StrictLockManager.activeRules(now)
        val end = active.maxOfOrNull { it.endMillis }
        val apps = active.map { it.packageName }.distinct().size
        val paused = PaymentPause.isPaused(this)
        val protected = paused || isAccessibilityEnabled(this)
        val guarding = UninstallGuard.isGuarding(this)
        val next = StrictLockManager.nextStart(now)
        val limited = Plans.data.value.limits.size
        val title = when {
            end != null -> if (apps == 1) "1 app blocked" else "$apps apps blocked"
            next != null && next - now <= EARLY_MS -> "A block starts soon"
            paused && limited == 0 && !guarding -> "Paused for your payment app"
            limited == 0 && guarding -> "Prevent uninstall is on"
            else -> if (limited == 1) "1 app has a daily limit" else "$limited apps have a daily limit"
        }
        val state = listOf(end, title, protected, paused)
        if (!force && state == shown) return
        shown = state
        FocusWidget.update(this)

        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_strictfocus)
            .setColor(0xFF2F55D4.toInt())
            .setContentTitle(title)
            .setContentText(
                when {
                    paused -> "Accessibility turns on again when you leave your payment app."
                    protected -> "Stay in your zone."
                    else -> "Accessibility is off. Tap to turn it on again."
                }
            )
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(end != null)
            .setContentIntent(openApp(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (end != null) {
                    setWhen(System.currentTimeMillis() + (end - now))
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                }
            }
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
        } else if ((end != null || guarding) && !alerted) {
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
        private const val EARLY_MS = 60 * 60_000L
        private const val WAKE_UP_MS = 15 * 60_000L

        /** Running an hour early makes sure a scheduled block starts on time. */
        private fun isNeeded(context: Context, now: Long = FocusClock.now()): Boolean {
            if (Plans.watchesLimits(context) || UninstallGuard.isGuarding(context) || PaymentPause.isPaused(context)) return true
            val next = StrictLockManager.nextStart(now)
            return StrictLockManager.activeRules(now).isNotEmpty() || (next != null && next - now <= EARLY_MS)
        }

        /** Starts the guard if a block needs it. It stops by itself. */
        fun update(context: Context) {
            if (StrictLockManager.rules.value == null) return // called again once they are read
            StrictLockManager.syncClock()
            if (!isNeeded(context)) return scheduleWakeUp(context)
            if (!PaymentPause.isPaused(context)) turnOnAccessibility(context)
            if (start(context)) return
            createChannels(context)
            if (!isAccessibilityEnabled(context)) alert(context)
            scheduleWakeUp(context)
        }

        /** False when Android refuses, which it can while the app is in the background. */
        internal fun start(context: Context): Boolean = runCatching {
            ContextCompat.startForegroundService(context, Intent(context, FocusGuardService::class.java))
        }.onFailure { Log.w(TAG, "Could not start the guard", it) }.isSuccess

        private fun scheduleWakeUp(context: Context, soon: Boolean = false) {
            val now = FocusClock.now()
            val next = StrictLockManager.nextStart(now)
            val wait = when {
                soon && isNeeded(context, now) -> 3_000L
                isNeeded(context, now) -> WAKE_UP_MS
                next != null -> (next - now - EARLY_MS).coerceAtLeast(WAKE_UP_MS)
                else -> null
            }
            val alarm = PendingIntent.getBroadcast(
                context, 0, Intent(context, BootReceiver::class.java).setAction(BootReceiver.WAKE_UP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val alarms = context.getSystemService(AlarmManager::class.java)
            if (wait == null) alarms.cancel(alarm)
            else alarms.setAndAllowWhileIdle(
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
                    NotificationCompat.Builder(context, ALERT_CHANNEL)
                        .setSmallIcon(R.drawable.ic_stat_strictfocus)
                        .setColor(0xFF2F55D4.toInt())
                        .setContentTitle(if (covered || !blocked) "Accessibility was turned off" else "Blocking has stopped")
                        .setContentText(
                            if (blocked) "Tap to turn StrictFocus on again. Your block is still running."
                            else "Tap to turn it on again. Until then StrictFocus can be removed."
                        )
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true)
                        .setContentIntent(openApp(context))
                        .build()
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
