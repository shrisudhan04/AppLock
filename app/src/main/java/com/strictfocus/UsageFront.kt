package com.strictfocus

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/** The app in front as the phone's usage history tells it. Works without the accessibility service. */
object UsageFront {
    /** ACTIVITY_STOPPED, which exists since Android 10. */
    private const val STOPPED = 23
    private const val OVERLAP_MS = 2_000L

    /** The app that came to the front last, or null when not known. */
    var app: String? = null
        private set

    /** When that was, by the phone's clock. */
    var since = 0L
        private set

    /** That app has closed or gone behind, and no other app reported itself. */
    var isGone = false
        private set

    /** The screen of [app] that came to the front last. */
    var screen: String? = null
        private set
    private var readUntil = 0L

    /** Reads what is new. */
    fun read(context: Context) {
        if (!hasUsageAccess(context)) return
        val now = System.currentTimeMillis()
        // The first look goes further back, to find an app that has been open for a while. Later ones read the
        // last moment again: an entry can arrive late, and reading one twice changes nothing.
        val from = if (readUntil == 0L || readUntil > now) now - 30 * 60_000L else readUntil - OVERLAP_MS
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, now) ?: return
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            readUntil = event.timeStamp
            @Suppress("DEPRECATION") // the same value as ACTIVITY_RESUMED, which needs Android 10
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    app = event.packageName
                    screen = event.className
                    since = event.timeStamp
                    isGone = false
                }
                // A screen that made room for the next one of the same app is not the last one.
                STOPPED -> if (event.packageName == app && event.className == screen) isGone = true
            }
        }
    }

    internal fun reset() {
        app = null; screen = null; since = 0; readUntil = 0; isGone = false
    }
}
