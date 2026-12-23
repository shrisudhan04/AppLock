package com.strictfocus

import android.content.Context
import android.provider.Settings

/** The screen without colours while something is blocked. Needs the permission that is given from a computer. */
object GrayScreen {
    private const val ENABLED = "accessibility_display_daltonizer_enabled"
    private const val MODE = "accessibility_display_daltonizer"
    private const val NO_COLOURS = 0

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_gray", Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean("on", false)

    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).commit()
        update(context)
    }

    /** A used-up limit lasts until midnight, which is no reason to take the colours away. */
    internal fun isWanted(context: Context) = isOn(context) &&
            StrictLockManager.activeRules().any { it.source != Plans.LIMIT && it.source != Plans.OPENS }

    /** Only when that changes, so the user can still switch the colours by hand in between. */
    @Synchronized
    fun update(context: Context) {
        if (StrictLockManager.rules.value == null || !canTurnOnAccessibility(context)) return
        val prefs = prefs(context)
        val wanted = isWanted(context)
        if (wanted == prefs.getBoolean("active", false)) return
        val phone = context.contentResolver
        if (wanted) {
            // Saved first: what the phone had comes back, whatever happens to StrictFocus meanwhile.
            prefs.edit().putBoolean("active", true).putInt("enabled", Settings.Secure.getInt(phone, ENABLED, 0))
                .putInt("mode", Settings.Secure.getInt(phone, MODE, -1)).commit()
            runCatching {
                Settings.Secure.putInt(phone, MODE, NO_COLOURS)
                Settings.Secure.putInt(phone, ENABLED, 1)
            }
        } else runCatching {
            Settings.Secure.putInt(phone, ENABLED, prefs.getInt("enabled", 0))
            Settings.Secure.putInt(phone, MODE, prefs.getInt("mode", -1))
        }.onSuccess { prefs.edit().putBoolean("active", false).commit() }
    }
}
