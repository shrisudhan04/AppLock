package com.strictfocus

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * The time used for every block. It counts on from a known moment using the time since the phone
 * started, so changing the phone's clock can't end a block. The phone's clock is taken over again
 * whenever nothing is blocked.
 */
object FocusClock {
    private const val PREFS = "strictfocus_clock"
    private lateinit var app: Context
    private var anchorWall = 0L
    private var anchorElapsed = 0L

    @Synchronized
    fun init(context: Context) {
        app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedWall = prefs.getLong("wall", 0L)
        if (savedWall > 0L && prefs.getInt("boot", -1) == bootCount()) {
            anchorWall = savedWall
            anchorElapsed = prefs.getLong("elapsed", 0L)
        } else {
            // After a restart only the phone's clock is left, but it can't be earlier than before.
            anchorWall = maxOf(System.currentTimeMillis(), savedWall)
            anchorElapsed = SystemClock.elapsedRealtime()
            save()
        }
    }

    @Synchronized
    fun now(): Long = anchorWall + (SystemClock.elapsedRealtime() - anchorElapsed)

    /** Takes over the phone's clock. Only called while nothing is blocked. */
    @Synchronized
    fun reset() {
        anchorWall = System.currentTimeMillis()
        anchorElapsed = SystemClock.elapsedRealtime()
        save()
    }

    /** Remembers the current time for when Android restarts the app. */
    @Synchronized
    fun save() {
        val now = now()
        anchorElapsed = SystemClock.elapsedRealtime()
        anchorWall = now
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("boot", bootCount())
            .putLong("wall", anchorWall)
            .putLong("elapsed", anchorElapsed)
            .apply()
    }

    private fun bootCount() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
}
