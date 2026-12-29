package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How the last minute before an app closes is shown. */
enum class CountdownStyle(val label: String, val why: String) {
    Sun("Setting sun", "A small sun goes down behind the hills."),
    Line("Edge line", "A thin line along the top gets shorter."),
    Rabbit("Rabbit going home", "Your rabbit hops to its burrow."),
    Ring("Ring", "A round timer that empties."),
    Word("German word", "A word from your flashcards while you wait."),
    Off("Off", "No countdown.")
}

internal enum class Stage { Banner, Small, Final }

internal const val FINAL_MS = 10_000L
internal const val SMALL_MS = 60_000L
internal const val BANNER_FROM_MS = 5 * 60_000L
private const val BANNER_FOR_MS = 4_000L
private const val BANNER_AGAIN_MS = 10 * 60_000L
private const val EXTRA_MS = 60_000L

/** What to show with [left] to go. [banner] is whether the early word is still due. */
internal fun stageOf(left: Long, banner: Boolean): Stage? = when {
    left <= 0L -> null
    left <= FINAL_MS -> Stage.Final
    left <= SMALL_MS -> Stage.Small
    banner && left <= BANNER_FROM_MS -> Stage.Banner
    else -> null
}

/**
 * When [app] will be covered, or null when nothing is coming. [limitLeft] is what is left of its daily limit,
 * [grace] the end of its extra minute.
 */
internal fun closesAt(app: String, now: Long, rules: List<BlockRule>, limitLeft: Long?, grace: Long?): Long? {
    if (grace != null && grace > now) return grace
    val own = rules.filter { it.packageName == app }
    if (own.any { it.isActiveAt(now) }) return null
    return listOfNotNull(own.filter { it.startMillis > now }.minOfOrNull { it.startMillis }, limitLeft?.takeIf { it > 0L }?.let { now + it }).minOrNull()
}

/** What the popup on the screen shows. */
internal class Countdown(
    val app: String, val name: String, val style: CountdownStyle, val stage: Stage,
    val left: Long, val word: WordCard?, val canExtend: Boolean, val preview: Boolean = false, val byLimit: Boolean = false
)

/** The countdown over an app that is about to close. */
object Closing {
    private val main = Handler(Looper.getMainLooper())
    internal var now by mutableStateOf<Countdown?>(null)
        private set

    private var window: Window? = null
    private var word: Pair<String, WordCard?>? = null
    private val bannerAt = HashMap<String, Long>()
    private var quietUntil = 0L
    private var previewing = false

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_closing", Context.MODE_PRIVATE)

    fun style(context: Context): CountdownStyle =
        CountdownStyle.entries.find { it.name == prefs(context).getString("style", null) } ?: CountdownStyle.Sun

    fun choose(context: Context, style: CountdownStyle) {
        prefs(context).edit().putString("style", style.name).apply()
        close() // a preview of the last choice ends; a real countdown comes back within a second
    }

    /** Only one that was given a moment ago counts: with the phone's date set ahead and back, it would last for weeks. */
    private fun grace(context: Context, app: String, at: Long = FocusClock.now()): Long? =
        prefs(context).getLong("grace_$app", 0L).takeIf { it > 0L && it - at <= 2 * EXTRA_MS }

    /** What the extra minute adds to [app]'s daily limit today. */
    internal fun bonus(context: Context, app: String, at: Long = FocusClock.now()): Long =
        if (prefs(context).getString("bonus_$app", null) == dayKey(at)) EXTRA_MS else 0L

    /** Whether [app] still has its extra minute, and so isn't covered yet. */
    fun isGraced(context: Context, app: String, at: Long = FocusClock.now()) = (grace(context, app, at) ?: 0L) > at

    /** Once a day, for one app. */
    internal fun canExtend(context: Context, at: Long = FocusClock.now()) = prefs(context).getString("extra_day", null) != dayKey(at)

    internal fun extend(context: Context, app: String, closesAt: Long, at: Long = FocusClock.now(), byLimit: Boolean = false) {
        if (!canExtend(context, at)) return
        // A limit counts time in the app, so the minute is added to it and isn't lost while the app is away.
        if (byLimit) {
            prefs(context).edit().putString("extra_day", dayKey(at)).putString("bonus_$app", dayKey(at)).commit()
            return
        }
        val until = closesAt + EXTRA_MS
        prefs(context).edit().putString("extra_day", dayKey(at)).putLong("grace_$app", until).commit()
        // The guard looks every second; this is for when it doesn't run.
        val app2 = context.applicationContext
        main.postDelayed({ BlockEnforcer.check(BlockEnforcer.accessibility ?: app2) }, (until - at).coerceAtLeast(0L) + 100L)
    }

    /** Called by the guard every second while the screen is on. */
    suspend fun tick(context: Context) {
        if (previewing) return
        val app = BlockEnforcer.front
        val style = style(context)
        val at = FocusClock.now()
        if (app == null || style == CountdownStyle.Off || at < quietUntil || app == context.packageName ||
            BlockEnforcer.blockScreenVisible || app in PaymentPause.apps ||
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) return hide()

        val limit = Plans.data.value.limits[app]?.takeIf { hasUsageAccess(context) }?.let { minutes ->
            minutes * 60_000L + bonus(context, app, at) - (withContext(Dispatchers.IO) { UsageMeter.today(context) }[app] ?: 0L)
        }
        val end = closesAt(app, at, StrictLockManager.rules.value.orEmpty(), limit, grace(context, app)) ?: return hide()
        val left = end - at
        val shownAt = bannerAt[app]
        val banner = shownAt == null || at - shownAt < BANNER_FOR_MS || at - shownAt > BANNER_AGAIN_MS
        val stage = stageOf(left, banner) ?: return hide()
        if (stage == Stage.Banner && (shownAt == null || at - shownAt > BANNER_AGAIN_MS)) bannerAt[app] = at

        if (style == CountdownStyle.Word && stage != Stage.Banner && word?.first != app) {
            if (Flashcards.chosen().isEmpty()) runCatching { Flashcards.refresh() }
            word = matchWords(Flashcards.chosen()).firstOrNull()?.let { app to it }
        }
        // The front app can have changed while the words or the usage were read.
        if (BlockEnforcer.front != app) return hide()
        val card = word?.takeIf { it.first == app }?.second
        show(context, Countdown(app, appName(context, app), usable(style, card), stage, left, card, canExtend(context, at) && grace(context, app).let { it == null || it <= at }, byLimit = limit != null && end == at + limit))
    }

    /** Without words there is nothing to ask, so the sun stands in. */
    private fun usable(style: CountdownStyle, word: WordCard?) = if (style == CountdownStyle.Word && word == null) CountdownStyle.Sun else style

    /** Shows the chosen style for a few seconds, from the Settings page. False when the phone doesn't allow it. */
    fun preview(context: Context): Boolean {
        if (BlockEnforcer.accessibility == null && !Settings.canDrawOverlays(context)) return false
        val style = style(context)
        if (style == CountdownStyle.Off) return true
        val card = if (style == CountdownStyle.Word) matchWords(Flashcards.chosen()).firstOrNull() else null
        val app = context.applicationContext
        previewing = true
        main.removeCallbacksAndMessages(PREVIEW)
        fun step(seconds: Int) {
            if (!previewing) return
            if (seconds <= 0) return close()
            val left = seconds * 1000L
            show(app, Countdown("", "This app", usable(style, card), stageOf(left, false)!!, left, card, canExtend = true, preview = true))
            main.postAtTime({ step(seconds - 1) }, PREVIEW, android.os.SystemClock.uptimeMillis() + 1000L)
        }
        step(16)
        return true
    }

    internal fun closeNow(context: Context) {
        val preview = now?.preview == true
        close()
        if (preview) return
        quietUntil = FocusClock.now() + 2_000L
        if (BlockEnforcer.accessibility?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) != true) runCatching {
            context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    internal fun oneMore(context: Context) {
        val shown = now ?: return
        if (shown.preview) return close()
        extend(context, shown.app, FocusClock.now() + shown.left, byLimit = shown.byLimit)
        hide()
    }

    /** Another app came to the front. */
    fun frontChanged(app: String) {
        val shown = now ?: return
        if (!shown.preview && shown.app != app) hide()
    }

    private fun close() {
        previewing = false
        main.removeCallbacksAndMessages(PREVIEW)
        hide()
    }

    fun hide() {
        if (previewing && window != null) return
        now = null
        word = null
        window?.remove()
        window = null
    }

    private fun show(context: Context, next: Countdown) {
        now = next
        val service = BlockEnforcer.accessibility
        val host = service ?: context.applicationContext
        val shape = Triple(next.stage, next.style, service != null)
        window?.let {
            if (it.shape == shape) return
            it.remove()
            window = null
        }
        // Over other apps needs one of these two.
        if (service == null && !Settings.canDrawOverlays(host)) return
        window = runCatching { Window(host, shape, service != null) }
            .onFailure { Log.w("StrictFocus", "Could not show the countdown", it) }.getOrNull()
    }

    private const val PREVIEW = "preview"

    private class Owner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private class Window(context: Context, val shape: Triple<Stage, CountdownStyle, Boolean>, accessibility: Boolean) {
        private val manager = context.getSystemService(WindowManager::class.java)
        private val owner = Owner()
        private val view = ComposeView(context)

        init {
            val (stage, style) = shape
            val line = stage == Stage.Small && style == CountdownStyle.Line
            val wide = WindowManager.LayoutParams.MATCH_PARENT
            val fit = WindowManager.LayoutParams.WRAP_CONTENT
            var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            if (stage == Stage.Banner || line) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            val params = WindowManager.LayoutParams(
                if (stage == Stage.Final || line) wide else fit,
                if (stage == Stage.Final) wide else fit,
                if (accessibility) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags, PixelFormat.TRANSLUCENT
            )
            params.gravity = when {
                stage == Stage.Banner || line -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                stage == Stage.Small -> Gravity.END or Gravity.CENTER_VERTICAL
                else -> Gravity.CENTER
            }
            // Below that, a phone lets no touches through a window that can't be touched.
            if (line && !accessibility) params.alpha = 0.8f
            view.setViewTreeLifecycleOwner(owner)
            view.setViewTreeSavedStateRegistryOwner(owner)
            view.setContent {
                ClosingPopup(context) { dx, dy ->
                    params.x -= dx.toInt()
                    params.y += dy.toInt()
                    runCatching { manager.updateViewLayout(view, params) }
                }
            }
            manager.addView(view, params)
        }

        fun remove() {
            runCatching { manager.removeView(view) }
            owner.destroy()
        }
    }
}
