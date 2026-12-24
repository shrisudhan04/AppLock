package com.strictfocus

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * German words from Deutschly on the block screen. Deutschly gives its words to apps signed with the same
 * key (its FocusCardsProvider) and takes the answers back, so both apps agree on when a word is due.
 */

/** One word with both sides of its card, and how well it is known in Deutschly. */
data class WordCard(
    val id: String, val category: String, val front: String, val back: String, val detail: String, val example: String,
    val mastered: Boolean, val known: WordState
)

/** How well a word is known: it was last answered at [at], and rests until [until]. */
data class WordState(val at: Long = 0, val until: Long = 0, val days: Int = 0, val ease: Double = 2.5, val streak: Int = 0, val hard: Boolean = false) {
    fun write() = "$at|$until|$days|$ease|$streak|$hard"

    companion object {
        fun read(text: String?): WordState? = runCatching {
            val p = text!!.split('|')
            WordState(p[0].toLong(), p[1].toLong(), p[2].toInt(), p[3].toDouble(), p[4].toInt(), p[5].toBooleanStrict())
        }.getOrNull()
    }
}

/** [name] is Deutschly's word for it. */
enum class Grade(val label: String, val sent: String) { Hard("Hard", "hard"), Medium("Medium", "good"), Easy("Easy", "easy") }

/** Which side of a card comes first. */
enum class FirstSide(val label: String) { English("English"), German("German"), Mixed("Mixed") }

/** What is asked and what is answered. */
data class Faces(val front: String, val back: String, val germanFirst: Boolean)

private val bothWays = setOf("Nouns", "Verbs", "Adverbs", "Adjectives")

/** The sides of [card] the way round it is asked now. Mixed changes it from one answer to the next, but never while it is in sight. */
internal fun facesOf(card: WordCard, side: FirstSide, state: WordState): Faces {
    val german = card.category in bothWays && when (side) {
        FirstSide.English -> false
        FirstSide.German -> true
        FirstSide.Mixed -> (card.id.hashCode().toLong() xor state.at) and 1L == 1L
    }
    return if (german) Faces(card.back, card.front, true) else Faces(card.front, card.back, false)
}

/** When which word is shown. The same steps as Deutschly's review dates (src/review/srs.js). */
object WordPlan {
    const val HARD_MINUTES = 30
    private const val KEEP_AWAY = 5
    private const val DAY = 86_400_000L

    private fun days(state: WordState, grade: Grade): Int {
        if (state.streak == 0) return if (grade == Grade.Easy) 4 else 1
        val good = if (state.streak == 1) max(3, state.days + 1) else max(state.days + 1, (state.days * state.ease).roundToInt())
        return min(365, if (grade == Grade.Easy) max(good + 1, (good * 1.3).roundToInt()) else good)
    }

    /** A hard word comes back the same day; the others rest longer every time. */
    fun answer(state: WordState, grade: Grade, now: Long): WordState {
        if (grade == Grade.Hard) return state.copy(at = now, until = now + HARD_MINUTES * 60_000L, hard = true)
        val days = days(state, grade)
        val until = Calendar.getInstance().apply {
            timeInMillis = now
            for (field in listOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND)) set(field, 0)
            add(Calendar.DAY_OF_YEAR, days)
        }.timeInMillis
        return WordState(now, until, days, if (grade == Grade.Easy) state.ease + 0.15 else state.ease, state.streak + 1)
    }

    /** Not before tomorrow, so an answer now is extra practice. */
    private fun isEarly(state: WordState, now: Long) = !state.hard && state.until >= nextMidnight(now)

    /** As [answer], but knowing a word before its day doesn't push it further away. Deutschly counts it the same way. */
    fun practise(state: WordState, grade: Grade, now: Long): WordState =
        if (grade != Grade.Hard && isEarly(state, now)) state.copy(at = now, hard = false) else answer(state, grade, now)

    /** For the buttons: "30 min", "1 day", "3 weeks". */
    fun returns(state: WordState, grade: Grade, now: Long = Long.MAX_VALUE / 2): String {
        if (grade == Grade.Hard) return "$HARD_MINUTES min"
        val days = if (state.until > now && isEarly(state, now)) ((state.until - now + DAY - 1) / DAY).toInt() else days(state, grade)
        return when {
            days == 1 -> "1 day"
            days < 14 -> "$days days"
            days < 60 -> "${(days / 7.0).roundToInt()} weeks"
            else -> "${(days / 30.0).roundToInt()} months"
        }
    }

    /** What was answered here counts until the word is practised in Deutschly after that. */
    fun stateOf(card: WordCard, answered: Map<String, WordState>): WordState =
        answered[card.id]?.takeIf { it.at >= card.known.at } ?: card.known

    /** A word that was marked as mastered and never has to be reviewed. */
    private fun isDone(card: WordCard, state: WordState) = card.mastered && state.until == 0L

    /**
     * The next word: hard ones first, then the one that has waited longest, then a new one. Null while every
     * word rests. [shown] are the words shown before, the latest last.
     */
    fun next(cards: List<WordCard>, answered: Map<String, WordState>, shown: List<String>, now: Long, random: Random = Random): WordCard? {
        val states = cards.associateWith { stateOf(it, answered) }
        val open = states.filterNot { (card, state) -> isDone(card, state) }.ifEmpty { states }
        val awake = open.filterValues { it.until <= now }
        if (awake.isEmpty()) return null
        val late = shown.takeLast(KEEP_AWAY)
        val ready = awake.filterKeys { it.id !in late }
        // Only words that were just shown and not answered: the one from longest ago.
        if (ready.isEmpty()) return awake.keys.minBy { late.lastIndexOf(it.id) }
        val (old, new) = ready.entries.partition { it.value.at > 0 || it.value.until > 0 }
        return (old.filter { it.value.hard }.ifEmpty { old }).minByOrNull { it.value.until }?.key ?: new.random(random).key
    }

    /** For more practice while every word rests: hard ones first, then those that come back soonest. */
    fun more(cards: List<WordCard>, answered: Map<String, WordState>, shown: List<String>): WordCard? {
        val late = shown.takeLast(KEEP_AWAY)
        val ready = cards.filter { it.id !in late }
        if (ready.isEmpty()) return cards.minByOrNull { late.lastIndexOf(it.id) }
        return ready.map { it to stateOf(it, answered) }.minWith(compareBy({ !it.second.hard }, { isDone(it.first, it.second) }, { it.second.until })).first
    }

    /** When the first resting word comes back. */
    fun nextAt(cards: List<WordCard>, answered: Map<String, WordState>, now: Long): Long? =
        cards.map { stateOf(it, answered).until }.filter { it > now }.minOrNull()
}

internal fun readCards(text: String): List<WordCard> {
    val list = JSONArray(text.ifBlank { "[]" })
    return (0 until list.length()).map { list.getJSONObject(it) }.map {
        WordCard(
            it.getString("id"), it.getString("category"), it.getString("front"), it.getString("back"), it.optString("detail"), it.optString("example"),
            it.optBoolean("mastered"),
            WordState(it.optLong("last"), it.optLong("next"), it.optInt("days"), it.optDouble("ease", 2.5), it.optInt("streak"))
        )
    }
}

object Flashcards {
    private const val APP = "com.deutschly.app"
    private val ADDRESS: Uri = Uri.parse("content://$APP.flashcards")
    private const val SHOWN = 20
    internal const val UNDO_MILLIS = 6_000L
    val GOALS = listOf(5, 10, 20, 30)

    /** Why there may be no words. */
    enum class Source { Ready, NoApp, OldApp, NoWords }

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = Mutex()
    private val prefs get() = app.getSharedPreferences("strictfocus_flashcards", Context.MODE_PRIVATE)
    private val answers get() = app.getSharedPreferences("strictfocus_words", Context.MODE_PRIVATE)
    private val copy get() = AtomicFile(File(app.filesDir, "flashcards.json"))

    private val words = MutableStateFlow<List<WordCard>>(emptyList())
    val cards: StateFlow<List<WordCard>> = words
    private val isOn = MutableStateFlow(true)
    /** Cards on the block screen; otherwise the timer. */
    val on: StateFlow<Boolean> = isOn
    private val off = MutableStateFlow<Set<String>>(emptySet())
    /** Categories the user doesn't want here. A new one in Deutschly is shown until it is turned off. */
    val hidden: StateFlow<Set<String>> = off
    private val aim = MutableStateFlow(10)
    /** Words to answer in a day. */
    val goal: StateFlow<Int> = aim
    private val side = MutableStateFlow(FirstSide.English)
    val first: StateFlow<FirstSide> = side
    private val says = MutableStateFlow(false)
    /** The German is said as soon as it is in sight. */
    val sayItself: StateFlow<Boolean> = says

    /** The last answer and how everything was before it. */
    private class Before(val card: WordCard, val state: String?, val day: String?, val today: Int, val goalDay: String?, val streak: Int, val grades: String)
    private var before: Before? = null
    private var waitingToSend: Job? = null
    private val canUndo = MutableStateFlow(false)
    val undoable: StateFlow<Boolean> = canUndo

    fun init(context: Context) {
        app = context.applicationContext
        isOn.value = prefs.getBoolean("on", true)
        off.value = prefs.getStringSet("hidden", emptySet()).orEmpty().toSet()
        aim.value = prefs.getInt("goal", 10)
        side.value = FirstSide.entries.find { it.name == prefs.getString("first", null) } ?: FirstSide.English
        says.value = prefs.getBoolean("say", false)
        // The copy comes first: the phone may not let Deutschly start in the background.
        scope.launch {
            busy.withLock { if (words.value.isEmpty()) runCatching { words.value = readCards(copy.readFully().decodeToString()) } }
            refresh()
        }
    }

    fun setOn(value: Boolean) {
        isOn.value = value
        prefs.edit().putBoolean("on", value).apply()
    }

    fun hide(categories: Set<String>) {
        off.value = categories
        prefs.edit().putStringSet("hidden", categories).apply()
    }

    fun setGoal(words: Int) {
        aim.value = words
        prefs.edit().putInt("goal", words).apply()
    }

    fun setFirst(value: FirstSide) {
        side.value = value
        prefs.edit().putString("first", value.name).apply()
    }

    fun setSayItself(value: Boolean) {
        says.value = value
        prefs.edit().putBoolean("say", value).apply()
    }

    fun source(): Source = when {
        words.value.isNotEmpty() -> Source.Ready
        runCatching { app.packageManager.getPackageInfo(APP, 0) }.isFailure -> Source.NoApp
        app.packageManager.resolveContentProvider("$APP.flashcards", 0) == null -> Source.OldApp
        else -> Source.NoWords
    }

    /** Sends answers that are still waiting and gets the words as they are now. Keeps the copy when Deutschly doesn't answer. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        busy.withLock {
            send()
            runCatching {
                val text = app.contentResolver.openInputStream(ADDRESS)!!.use { it.readBytes() }.decodeToString()
                val fresh = readCards(text)
                if (fresh != words.value) {
                    words.value = fresh
                    val file = copy
                    val out = file.startWrite()
                    runCatching { out.write(text.toByteArray()) }.onSuccess { file.finishWrite(out) }.onFailure { file.failWrite(out) }
                }
            }
        }
        Unit
    }

    fun chosen(): List<WordCard> = words.value.filter { it.category !in off.value }

    private fun answered(): Map<String, WordState> = answers.all.mapNotNull { (id, text) -> WordState.read(text as? String)?.let { id to it } }.toMap()

    fun stateOf(card: WordCard) = WordPlan.stateOf(card, listOfNotNull(WordState.read(answers.getString(card.id, null))?.let { card.id to it }).toMap())

    private fun shown() = prefs.getString("shown", null).orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun show(card: WordCard) = prefs.edit().putString("shown", (shown() - card.id + card.id).takeLast(SHOWN).joinToString("\n")).apply()

    /** The word to show now, or null while all of them rest. */
    fun next(now: Long = System.currentTimeMillis()): WordCard? = WordPlan.next(chosen(), answered(), shown(), now)?.also(::show)

    /** A word that still rests, for who wants to go on. */
    fun more(): WordCard? = WordPlan.more(chosen(), answered(), shown())?.also(::show)

    fun nextAt(now: Long = System.currentTimeMillis()): Long? = WordPlan.nextAt(chosen(), answered(), now)

    /** True when this answer reaches the day's goal. It can be taken back until it is sent. */
    fun answer(card: WordCard, grade: Grade, now: Long = System.currentTimeMillis()): Boolean {
        val reached = synchronized(this) {
            val day = dayKey(now)
            val goalDay = prefs.getString("goal_day", null)
            before = Before(card, answers.getString(card.id, null), prefs.getString("day", null), prefs.getInt("today", 0), goalDay, prefs.getInt("streak", 0), gradesOf(now))
            answers.edit().putString(card.id, WordPlan.practise(stateOf(card), grade, now).write()).apply()
            waiting(waiting().put(JSONObject().put("id", card.id).put("grade", grade.sent).put("at", now)))
            val count = today(now) + 1
            val done = count >= aim.value && goalDay != day
            prefs.edit().putString("grades", gradesOf(now) + grade.name.first()).putString("day", day).putInt("today", count).apply {
                if (done) putInt("streak", if (goalDay == dayBefore(now)) prefs.getInt("streak", 0) + 1 else 1).putString("goal_day", day)
            }.apply()
            canUndo.value = true
            waitingToSend?.cancel()
            waitingToSend = scope.launch {
                delay(UNDO_MILLIS)
                settle()
            }
            done
        }
        // Answers before this one can't be taken back any more.
        scope.launch { busy.withLock { send() } }
        return reached
    }

    /** Takes the last answer back and gives its word again; null when it is too late. */
    fun undo(): WordCard? = synchronized(this) {
        val was = before ?: return null
        before = null
        canUndo.value = false
        waitingToSend?.cancel()
        waiting(waiting().apply { remove(length() - 1) })
        answers.edit().putString(was.card.id, was.state).apply()
        prefs.edit().putString("day", was.day).putInt("today", was.today).putString("grades", was.grades).putString("goal_day", was.goalDay).putInt("streak", was.streak).apply()
        was.card
    }

    /** The last answer counts now, and goes to Deutschly. */
    fun settle() {
        synchronized(this) {
            before ?: return
            before = null
            canUndo.value = false
        }
        scope.launch { busy.withLock { send() } }
    }

    private fun dayBefore(now: Long) = dayKey(Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis)

    /** Days in a row with the goal reached; today may still be open. */
    fun streak(now: Long = System.currentTimeMillis()): Int = if (prefs.getString("goal_day", null) in listOf(dayKey(now), dayBefore(now))) prefs.getInt("streak", 0) else 0

    /** Words answered today. */
    fun today(now: Long = System.currentTimeMillis()): Int = if (prefs.getString("day", null) == dayKey(now)) prefs.getInt("today", 0) else 0

    /** One letter for every answer of today; "?" for those from before they were kept. */
    private fun gradesOf(now: Long): String = today(now).let { count -> prefs.getString("grades", null).orEmpty().takeIf { count > 0 }.orEmpty().takeLast(count).padStart(count, '?') }

    /** Today's answers in their order; null where it isn't known any more which one it was. */
    fun todayGrades(now: Long = System.currentTimeMillis()): List<Grade?> = gradesOf(now).map { letter -> Grade.entries.find { it.name.first() == letter } }

    private fun waiting(): JSONArray = runCatching { JSONArray(prefs.getString("waiting", null) ?: "[]") }.getOrDefault(JSONArray())
    private fun waiting(list: JSONArray) = prefs.edit().putString("waiting", list.toString()).commit()

    /** Hands the answers over one by one, oldest first, and stops at the first that isn't taken. */
    private fun send() {
        while (true) {
            val first = synchronized(this) {
                val all = waiting()
                if (before != null && all.length() == 1) null else all.optJSONObject(0)
            } ?: return
            val sent = runCatching {
                app.contentResolver.call(ADDRESS, "answer", first.getString("id"), Bundle().apply {
                    putString("grade", first.getString("grade"))
                    putLong("at", first.getLong("at"))
                })?.getBoolean("saved") == true
            }.getOrDefault(false)
            if (!sent) return
            synchronized(this) { waiting(waiting().apply { remove(0) }) }
        }
    }
}
