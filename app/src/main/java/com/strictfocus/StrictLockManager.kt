package com.strictfocus

import android.content.Context
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Context.lockStore by preferencesDataStore(
    name = "strict_lock",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/**
 * One block: a single app is blocked from startMillis until endMillis. [source] is null for one
 * started by hand, or says what made it: a weekly plan, a daily limit or focus rounds.
 */
data class BlockRule(
    val packageName: String, val startMillis: Long, val endMillis: Long, val source: String? = null
) {
    fun isActiveAt(now: Long) = now >= startMillis && now < endMillis
    fun isExpiredAt(now: Long) = now >= endMillis
}

object StrictLockManager {
    private const val TAG = "StrictFocus"
    private val rulesKey = stringSetPreferencesKey("block_rules")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var saved: List<BlockRule>? = null
    private var app: Context? = null
    private val all = MutableStateFlow<List<BlockRule>?>(null)

    /**
     * Every saved block and those of the weekly plans for the coming week, or null until they have
     * been read. May include ones that just ended.
     */
    val rules: StateFlow<List<BlockRule>?> = all

    /** Works out the weekly plans again: they changed, or time went by. */
    @Synchronized
    fun refresh() {
        val known = saved ?: return
        all.value = (known + Plans.weeklyRules(FocusClock.now())).sortedBy { it.startMillis }
    }

    @Synchronized
    private fun take(rules: List<BlockRule>) {
        saved = rules
        refresh()
    }

    fun init(context: Context) {
        val app = context.applicationContext
        this.app = app
        scope.launch {
            app.lockStore.data
                .retryWhen { error, _ ->
                    Log.w(TAG, "Could not read the blocks, trying again", error)
                    delay(1000)
                    true
                }
                .collect { prefs ->
                    take(read(prefs))
                    BlockEnforcer.rulesChanged(app)
                }
        }
    }

    private fun encode(rule: BlockRule) = "${rule.packageName}|${rule.startMillis}|${rule.endMillis}" + rule.source?.let { "|$it" }.orEmpty()

    private fun decode(value: String): BlockRule? {
        val parts = value.split("|")
        if (parts.size !in 3..4) return null
        val start = parts[1].toLongOrNull() ?: return null
        val end = parts[2].toLongOrNull() ?: return null
        return BlockRule(parts[0], start, end, parts.getOrNull(3))
    }

    private fun read(prefs: Preferences) =
        (prefs[rulesKey] ?: emptySet()).mapNotNull { decode(it) }.sortedBy { it.startMillis }

    /** Waits until the saved blocks have been read once. */
    suspend fun awaitRules(): List<BlockRule> = rules.filterNotNull().first()

    private fun current() = rules.value.orEmpty()

    /** When the app's current block ends, or null if it isn't blocked now. */
    fun blockedUntil(packageName: String, now: Long = FocusClock.now()): Long? =
        current().filter { it.packageName == packageName && it.isActiveAt(now) }.maxOfOrNull { it.endMillis }

    fun activeRules(now: Long = FocusClock.now()) = current().filter { it.isActiveAt(now) }

    fun nextStart(now: Long = FocusClock.now()): Long? =
        current().filter { it.startMillis > now }.minOfOrNull { it.startMillis }

    /**
     * Blocks the apps. Existing blocks are never removed or shortened, so the lock can only
     * get stricter. Either all apps are saved or none.
     */
    suspend fun addRules(
        context: Context, packages: Collection<String>, startMillis: Long, endMillis: Long, source: String? = null
    ) {
        require(packages.isNotEmpty()) { "Choose at least one app." }
        require(endMillis - startMillis >= 60_000L) { "A block must be at least 1 minute." }
        require(endMillis - startMillis <= 86_400_000L) { "A block can be at most 24 hours." }
        require(endMillis > FocusClock.now()) { "The end time has already passed." }

        add(context, packages.map { BlockRule(it, startMillis, endMillis, source) })
    }

    /** Saves more blocks next to the ones there are. */
    suspend fun add(context: Context, rules: List<BlockRule>) {
        context.lockStore.edit { prefs ->
            val now = FocusClock.now()
            val existing = read(prefs).filter { !it.isExpiredAt(now) }
            prefs[rulesKey] = (existing + rules).map { encode(it) }.toSet()
        }
        FocusClock.save()
    }

    /** Removes what [source] planned but hasn't started. Running blocks stay. */
    suspend fun cancelUpcoming(context: Context, source: String) {
        context.lockStore.edit { prefs ->
            val now = FocusClock.now()
            prefs[rulesKey] = read(prefs).filter { it.source != source || it.startMillis <= now }.map { encode(it) }.toSet()
        }
    }

    /** Takes over the phone's clock, unless something is blocked or Prevent uninstall is counting down. */
    fun syncClock() {
        val counting = app?.let { UninstallGuard.isTurningOff(it) } == true
        if (rules.value != null && activeRules().isEmpty() && !counting) FocusClock.reset()
        refresh()
    }

    /** Removes only blocks that have already ended. */
    suspend fun removeEnded(context: Context) {
        context.lockStore.edit { prefs ->
            val now = FocusClock.now()
            val rules = read(prefs)
            val live = rules.filter { !it.isExpiredAt(now) }
            if (live.size != rules.size) prefs[rulesKey] = live.map { encode(it) }.toSet()
        }
    }
}
