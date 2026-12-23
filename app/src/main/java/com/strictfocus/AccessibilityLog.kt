package com.strictfocus

import android.content.Context

/** When accessibility went off and came back, so it is easy to see what the phone did. */
object AccessibilityLog {
    enum class What { Payment, Phone, Stopped, Back }

    /** [app] is the payment app that was opened. */
    data class Entry(val at: Long, val what: What, val app: String? = null)

    private const val KEEP = 40
    private const val PREFS = "strictfocus_accessibility_log"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The oldest first. */
    fun read(context: Context): List<Entry> = prefs(context).getString("entries", null).orEmpty().lines().mapNotNull { line ->
        val parts = line.split('|')
        val at = parts[0].toLongOrNull() ?: return@mapNotNull null
        val what = What.entries.find { it.name == parts.getOrNull(1) } ?: return@mapNotNull null
        Entry(at, what, parts.getOrNull(2))
    }

    @Synchronized
    fun add(context: Context, what: What, app: String? = null, at: Long = System.currentTimeMillis()) {
        val known = read(context)
        val wasOff = known.isNotEmpty() && known.last().what != What.Back
        // Only what changes something: it can't go off twice, or come back when it wasn't off.
        if (wasOff == (what != What.Back)) return
        val next = (known + Entry(at, what, app)).takeLast(KEEP)
        prefs(context).edit().putString("entries", next.joinToString("\n") { "${it.at}|${it.what}" + it.app?.let { a -> "|$a" }.orEmpty() }).apply()
    }

    /** Each time it was off, the newest first, with how long that took or null while it is still off. */
    fun times(entries: List<Entry>): List<Pair<Entry, Long?>> = entries.mapIndexedNotNull { i, entry ->
        if (entry.what == What.Back) null
        else entry to entries.getOrNull(i + 1)?.takeIf { it.what == What.Back }?.let { (it.at - entry.at).coerceAtLeast(0L) }
    }.reversed()
}
