package com.strictfocus

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Websites, and the endless videos inside an app. They have a name like an app's, so everything that
 * blocks apps (by hand, schedules, sessions, groups) can block them too. Only the accessibility
 * service can see them, so they rest while it is off.
 */
object Extras {
    private const val SITE = "site:"
    private const val PART = "part:"
    private const val LOOK_EVERY_MS = 400L
    private const val NODE_LIMIT = 500
    private const val GONE_WITHIN_MS = 3_000L

    /** [ids] are the views of the page in its app, [urls] the same page in a browser. */
    internal class Part(val name: String, val label: String, val app: String, val ids: List<String>, val urls: List<String>)

    internal val PARTS = listOf(
        Part(
            PART + "youtube.shorts", "YouTube Shorts", "com.google.android.youtube",
            listOf("reel_recycler", "reel_watch_fragment_root", "reel_player_page_container"), listOf("youtube.com/shorts")
        ),
        Part(
            PART + "instagram.reels", "Instagram Reels", "com.instagram.android",
            listOf("clips_viewer_view_pager", "clips_viewer_container"), listOf("instagram.com/reels", "instagram.com/reel")
        )
    )

    private lateinit var app: Context
    private val current = MutableStateFlow<List<String>>(emptyList())
    /** The websites the user added: instagram.com. */
    val sites: StateFlow<List<String>> = current

    private val main = Handler(Looper.getMainLooper())
    private val browsers = HashMap<String, Boolean>()
    private var lastLook = 0L
    private var planned = false
    private var quietUntil = 0L

    private fun prefs() = app.getSharedPreferences("strictfocus_sites", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        current.value = prefs().getStringSet("sites", emptySet()).orEmpty().sorted()
    }

    fun setSites(sites: Collection<String>) {
        current.value = sites.mapNotNull(::clean).distinct().sorted()
        prefs().edit().putStringSet("sites", current.value.toSet()).apply()
    }

    fun isExtra(name: String) = name.startsWith(SITE) || name.startsWith(PART)
    fun isSite(name: String) = name.startsWith(SITE)
    fun nameOf(site: String) = SITE + site

    fun label(name: String): String? =
        if (isSite(name)) name.removePrefix(SITE) else PARTS.find { it.name == name }?.label

    /** The app whose icon it gets. */
    internal fun host(name: String): String? = PARTS.find { it.name == name }?.app

    /** What the app lists show next to the installed [apps]. */
    fun items(apps: List<InstalledApp>, sites: List<String>): List<InstalledApp> {
        val here = apps.map { it.packageName }.toSet()
        return PARTS.filter { it.app in here }.map { InstalledApp(it.label, it.name) } + sites.map { InstalledApp(it, nameOf(it)) }
    }

    /** "https://www.Instagram.com/reels/" becomes "instagram.com"; null when it isn't a website. */
    internal fun clean(text: String): String? {
        val host = text.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("www.")
        val ascii = runCatching { java.net.IDN.toASCII(host) }.getOrNull() ?: return null
        return ascii.takeIf { Regex("""([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z][a-z0-9-]*[a-z0-9]""").matches(it) }
    }

    /** What an address bar shows: with or without https and www, or a search, which is no address. */
    internal fun matches(name: String, shown: String): Boolean {
        val url = shown.trim().lowercase().substringAfter("://")
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        val host = clean(url) ?: return false
        fun isAt(site: String) = host == site || host.endsWith(".$site")
        if (isSite(name)) return isAt(name.removePrefix(SITE))
        val path = "/" + url.substringAfter('/', "")
        return PARTS.find { it.name == name }?.urls.orEmpty().any { page ->
            val wanted = "/" + page.substringAfter('/')
            isAt(page.substringBefore('/')) && (path == wanted || path.startsWith("$wanted/") || path.startsWith("$wanted?"))
        }
    }

    private fun blockedNow() = StrictLockManager.activeRules().map { it.packageName }.filter(::isExtra).distinct()

    private fun isBrowser(context: Context, pkg: String) = browsers.getOrPut(pkg) {
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg)
        context.packageManager.queryIntentActivities(web, android.content.pm.PackageManager.MATCH_ALL).isNotEmpty()
    }

    /** Whether a website or a part of [pkg] is blocked now: only accessibility can keep that closed. */
    internal fun guards(context: Context, pkg: String): Boolean {
        val blocked = blockedNow()
        return blocked.any { host(it) == pkg } || (blocked.any(::isSite) && isBrowser(context, pkg))
    }

    /** Whether this app, website or part can be blocked on this phone. */
    internal fun isHere(context: Context, name: String): Boolean =
        if (isSite(name)) name.removePrefix(SITE) in current.value else context.packageManager.getLaunchIntentForPackage(host(name) ?: name) != null

    /** From the accessibility service for every change on the screen, and from the guard every second. */
    fun onWindow(service: AccessibilityService, pkg: String) {
        if (PARTS.none { it.app == pkg } && !isBrowser(service, pkg)) return
        val wait = maxOf(lastLook + LOOK_EVERY_MS, quietUntil) - SystemClock.uptimeMillis()
        if (wait <= 0) return look(service)
        // Too soon after the last look: look again shortly, as the page may have changed by then.
        if (planned) return
        planned = true
        main.postDelayed({ planned = false; look(service) }, wait)
    }

    private fun look(service: AccessibilityService) {
        lastLook = SystemClock.uptimeMillis()
        val blocked = blockedNow()
        if (blocked.isEmpty() || BlockEnforcer.blockScreenVisible) return
        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        val part = PARTS.find { it.app == pkg && it.name in blocked && it.ids.any { id -> shows(root, "$pkg:id/$id") } }
        if (part != null) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) // out of the videos, the app stays open
            return cover(service, part.name, 150)
        }
        if (!isBrowser(service, pkg)) return
        val url = address(root, pkg) ?: return
        val name = blocked.find { matches(it, url) } ?: return
        // An empty start for the browser, or it would open on the same page again and again.
        runCatching {
            service.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("com.android.browser.application_id", service.packageName)
            )
        }.onFailure { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
        quietUntil = SystemClock.uptimeMillis() + GONE_WITHIN_MS + 1_000
        coverOnceGone(service, name, SystemClock.uptimeMillis() + GONE_WITHIN_MS)
    }

    /** A slow browser comes to the front once more when it opens the new page, and would hide the block screen. */
    private fun coverOnceGone(service: AccessibilityService, name: String, until: Long) {
        main.postDelayed({
            val root = service.rootInActiveWindow
            val url = root?.packageName?.let { address(root, it.toString()) }
            if ((url != null && !matches(name, url)) || SystemClock.uptimeMillis() >= until) cover(service, name, 50)
            else coverOnceGone(service, name, until)
        }, 150)
    }

    private fun cover(service: AccessibilityService, name: String, wait: Long) {
        quietUntil = SystemClock.uptimeMillis() + 1_500
        main.postDelayed({
            runCatching { service.startActivity(StrictBlockActivity.intent(service, name)) }
                .onFailure { Log.w("StrictFocus", "Could not show the block screen", it) }
        }, wait)
    }

    private fun shows(root: AccessibilityNodeInfo, id: String) =
        root.findAccessibilityNodeInfosByViewId(id).orEmpty().any { it.isVisibleToUser }

    private val BAR = listOf("url", "address", "location", "omnibar", "omnibox")

    /** The browser's address bar. Not what is inside the page, and not while the user types in it. */
    internal fun address(root: AccessibilityNodeInfo, pkg: String): String? {
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < NODE_LIMIT) {
            val node = queue.removeFirst()
            if (node.className == "android.webkit.WebView") continue
            val id = node.viewIdResourceName?.takeIf { it.startsWith("$pkg:id/") }?.substringAfter('/')?.lowercase()
            if (id != null && !node.isFocused && BAR.any { it in id }) {
                listOf(node.text, node.contentDescription).mapNotNull { it?.toString()?.trim() }
                    .firstOrNull { text -> text.none { it.isWhitespace() } && clean(text) != null }?.let { return it }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return null
    }
}
