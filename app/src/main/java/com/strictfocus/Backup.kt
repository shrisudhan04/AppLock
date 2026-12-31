package com.strictfocus

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** How the flashcards are practised. */
data class WordOptions(val goal: Int, val first: FirstSide, val say: Boolean, val articles: Boolean)

/** What the user set up, as one file: to keep, or to bring to another phone. Blocks are not in it. */
data class SavedCopy(
    val at: Long, val plans: PlanData, val sessions: List<Session>, val favorites: Set<String>, val goal: Int,
    val sites: List<String>?, val dark: Boolean, val reason: String, val look: String?, val payment: Set<String>,
    val own: ClockStyle? = null, val cards: Boolean? = null, val hiddenCards: Set<String> = emptySet(),
    /** Null in a copy from before there was a choice, empty for the phone's usual voice. */
    val voice: String? = null, val words: WordOptions? = null,
    /** Null in a copy from before the theme could follow the time of day. */
    val theme: Look? = null,
    /** Null in a copy from before there was screen time. */
    val screen: ScreenRules? = null,
    /** Null in a copy from before there were blends. */
    val blend: Blend? = null,
    /** Null in a copy from before the clock showed the time of day. */
    val format: ClockFormat? = null,
    /** Null in a copy from before there was a closing countdown. */
    val countdown: CountdownStyle? = null,
    val font: AppFont? = null,
    /** The user's sentences and how far they are. */
    val sentences: JSONObject? = null,
    /** The habits and their days; null in a copy without them. */
    val habits: JSONObject? = null
)

object Backup {
    /** The app's first name, kept so older copies can still be read. */
    private const val NAME = "StrictFocus"
    internal const val MAX_SIZE = 5_000_000

    fun write(context: Context, now: Long = System.currentTimeMillis()): String {
        val favorites = context.getSharedPreferences("strictfocus_favorites", Context.MODE_PRIVATE)
        return JSONObject()
            .put("app", NAME).put("version", 1).put("at", now)
            .put("plans", JSONObject(writePlans(Plans.data.value)))
            .put("sessions", JSONArray(writeSessions(Sessions.all.value)))
            .put("favorites", JSONArray(favorites.getStringSet("favorite_packages", emptySet()).orEmpty()))
            .put("goal", favorites.getInt("goal_minutes", 120))
            .put("sites", JSONArray(Extras.sites.value))
            .put("countdown", Closing.style(context).name).put("font", AppFont.now.name)
            .put("dark", Look.isDark(context)).put("theme", Look.chosen(context).name).put("blend", Blend.now.name)
            .put("reason", Reason.get(context))
            .put("look", FocusTimer.clockLook.value.name).put("own_clock", FocusTimer.ownClock.value.write()).put("clock_format", FocusTimer.clockFormat.value.write())
            .put("payment", JSONArray(PaymentPause.apps))
            .put("flashcards", Flashcards.on.value).put("hidden_flashcards", JSONArray(Flashcards.hidden.value))
            .put("voice", Speech.chosen.value.orEmpty())
            .put("words", JSONObject().put("goal", Flashcards.goal.value).put("first", Flashcards.first.value.name).put("say", Flashcards.sayItself.value).put("articles", Flashcards.askArticle.value))
            .put("screen", ScreenTime.rules.value.let { JSONObject().put("goal", it.goal).put("remind", it.remind).put("quiet", JSONArray(it.quiet)) })
            .apply { Sentences.write()?.let { put("sentences", it) } }
            .apply { Habits.write()?.let { put("habits", it) } }
            .toString(2)
    }

    /** Reads all of it before anything is changed; null when it isn't a copy of Fokus. */
    fun read(text: String): SavedCopy? = runCatching {
        val all = JSONObject(text)
        if (all.getString("app") != NAME || all.getInt("version") != 1) return null
        fun apps(name: String) = all.getJSONArray(name).let { list -> (0 until list.length()).map { list.getString(it) }.toSet() }
        val plans = readPlans(all.getJSONObject("plans").toString())
        SavedCopy(
            at = all.getLong("at"),
            plans = plans.copy(
                weekly = plans.weekly.filter { plan -> plan.start in 0..1439 && plan.end in 0..1439 && plan.days.all { it in 1..7 } },
                limits = plans.limits.filterValues { it in 1..1440 },
                opens = plans.opens.filterValues { it in 1..99 }
            ),
            sessions = readSessions(all.getJSONArray("sessions").toString()).filter { it.amount in 0..1440 },
            favorites = apps("favorites"), sites = if (all.has("sites")) apps("sites").toList() else null, goal = all.getInt("goal").coerceIn(60, 240), dark = all.getBoolean("dark"),
            reason = all.optString("reason").take(Reason.LENGTH), look = all.optString("look"), payment = apps("payment"),
            own = ClockStyle.read(all.optString("own_clock")), format = ClockFormat.read(all.optString("clock_format")),
            cards = if (all.has("flashcards")) all.getBoolean("flashcards") else null,
            hiddenCards = if (all.has("hidden_flashcards")) apps("hidden_flashcards") else emptySet(),
            theme = Look.entries.find { it.name == all.optString("theme") },
            blend = Blend.entries.find { it.name == all.optString("blend") },
            countdown = CountdownStyle.entries.find { it.name == all.optString("countdown") },
            font = AppFont.entries.find { it.name == all.optString("font") },
            sentences = all.optJSONObject("sentences"),
            habits = all.optJSONObject("habits")?.also { readHabits(it) },
            voice = if (all.has("voice")) all.getString("voice") else null,
            screen = all.optJSONObject("screen")?.let { screen ->
                val quiet = screen.getJSONArray("quiet")
                ScreenRules(
                    screen.getInt("goal").takeIf { it in ScreenTime.GOALS } ?: 0, screen.getInt("remind").takeIf { it in ScreenTime.REMINDERS } ?: 0,
                    (0 until quiet.length()).map { quiet.getString(it) }.toSet()
                )
            },
            words = all.optJSONObject("words")?.let { words ->
                WordOptions(words.getInt("goal").coerceIn(Flashcards.GOALS.first(), Flashcards.GOALS.last()), FirstSide.valueOf(words.getString("first")), words.getBoolean("say"), words.optBoolean("articles", true))
            }
        )
    }.getOrNull()

    /** Never ends or weakens a schedule that is blocking now, and never starts a block by itself. */
    fun restore(context: Context, copy: SavedCopy) {
        Plans.restore(copy.plans)
        Sessions.restore(copy.sessions)
        copy.sites?.let { Extras.setSites(it) } // an old copy has none, and takes none away
        context.getSharedPreferences("strictfocus_favorites", Context.MODE_PRIVATE).edit()
            .putStringSet("favorite_packages", copy.favorites).putInt("goal_minutes", copy.goal).commit()
        Look.choose(context, copy.theme ?: if (copy.dark) Look.Dark else Look.Light)
        copy.blend?.let { Blend.choose(context, it) }
        Reason.set(context, copy.reason)
        copy.countdown?.let { Closing.choose(context, it) }
        copy.font?.let { AppFont.choose(context, it) }
        copy.sentences?.let { runCatching { Sentences.restore(it) } }
        copy.habits?.let { Habits.restore(it) }
        copy.own?.let { FocusTimer.setOwnClock(it) }
        copy.format?.let { FocusTimer.setClockFormat(it) }
        copy.cards?.let {
            Flashcards.setOn(it)
            Flashcards.hide(copy.hiddenCards)
        }
        copy.words?.let {
            Flashcards.setGoal(it.goal)
            Flashcards.setFirst(it.first)
            Flashcards.setSayItself(it.say)
            Flashcards.setAskArticle(it.articles)
        }
        copy.screen?.let { ScreenTime.setRules(it) }
        copy.voice?.let { Speech.choose(it.ifEmpty { null }) }
        ClockLook.entries.find { it.name == copy.look }?.let { FocusTimer.chooseLook(it) }
        PaymentPause.choose(context, copy.payment)
        FocusWidget.update(context)
    }
}

/** The user's own words, shown when a blocked app is opened. */
object Reason {
    const val LENGTH = 80
    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_preferences", Context.MODE_PRIVATE)
    fun get(context: Context): String = prefs(context).getString("reason", null).orEmpty()
    fun set(context: Context, text: String) = prefs(context).edit().putString("reason", text.take(LENGTH)).apply()
}
