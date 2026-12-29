package com.strictfocus

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/*
 * Says the German words of the cards with the phone's own speech. Works without internet, except for
 * voices that say otherwise.
 */

/** One speaker. [id] stays the same whether the phone has the voice itself or gets it from the internet. */
data class GermanVoice(val id: String, val name: String, val country: String, val online: Boolean)

private fun Voice.isMissing() = features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true

/** Some speech apps write "deu" and "DEU" instead of "de" and "DE". */
private fun countryOf(locale: Locale): String {
    val short = locale.country.let { long -> if (long.length != 3) long else Locale.getISOCountries().find { Locale("", it).isO3Country == long } ?: long }
    return Locale("", short).getDisplayCountry(Locale.ENGLISH)
}

/** The German speakers of the phone, each once, those from Germany first. */
internal fun germanVoices(all: Collection<Voice>): List<GermanVoice> {
    val german = all.filter { it.locale.language in setOf("de", "deu", "ger") }
    // Google also lists "de-DE-language", which is only its usual voice again.
    return german.filterNot { it.name.endsWith("-language") }.ifEmpty { german }
        .groupBy { it.name.removeSuffix("-local").removeSuffix("-network") }
        .map { (id, same) ->
            val best = same.minBy { if (it.isMissing()) 2 else if (it.isNetworkConnectionRequired) 1 else 0 }
            GermanVoice(id, best.name, countryOf(best.locale), best.isNetworkConnectionRequired || best.isMissing())
        }
        .sortedWith(compareBy({ it.country != "Germany" }, { it.country }, { it.id }))
}

/** What is said for the side of [card] in sight; null when there is no German on it, or it would give the answer away. */
internal fun germanOn(card: WordCard, back: Boolean, germanFirst: Boolean = false): String? = when {
    card.category == "Prepositions" -> card.back.substringBefore(" + ")
    !back && !germanFirst -> null
    // "die" alone says little: the examples of the pattern do.
    card.category == "Patterns" -> card.detail.substringAfterLast(" · ", card.back)
    else -> card.back
}?.replace(Regex("\\s*/\\s*"), ", ")?.trim()?.ifEmpty { null }

object Speech {
    enum class State { Off, Starting, Ready, NoGerman }

    private const val RATE = 0.9f // as in Deutschly
    private const val SLOW = 0.55f

    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("strictfocus_flashcards", Context.MODE_PRIVATE)

    // Everything that touches the speech app runs here, one after another, never on the screen's thread.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val lane = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var speech: TextToSpeech? = null
    private var found: List<Voice> = emptyList()
    private val tried = mutableSetOf<String>()
    private var start = 0
    private var waiting: (() -> Unit)? = null
    private val users = AtomicInteger()
    private val latest = AtomicInteger()

    private val stateNow = MutableStateFlow(State.Off)
    val state: StateFlow<State> = stateNow
    private val list = MutableStateFlow<List<GermanVoice>>(emptyList())
    val voices: StateFlow<List<GermanVoice>> = list
    private val chosenId = MutableStateFlow<String?>(null)
    /** The [GermanVoice.id] the user chose; null for the phone's usual German voice. */
    val chosen: StateFlow<String?> = chosenId
    private val speakingNow = MutableStateFlow<String?>(null)
    /** The tag of what is being said. */
    val speaking: StateFlow<String?> = speakingNow
    private val trouble = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = trouble

    fun init(context: Context) {
        app = context.applicationContext
        chosenId.value = prefs.getString("voice", null)
    }

    fun choose(id: String?) {
        chosenId.value = id
        prefs.edit().putString("voice", id).apply()
    }

    /** Gets the speech ready before the first tap. Every [open] needs a [close]. */
    fun open() {
        users.incrementAndGet()
        lane.launch { if (stateNow.value == State.Off || stateNow.value == State.NoGerman) begin() }
    }

    fun close() {
        if (users.decrementAndGet() > 0) return
        stop()
        lane.launch {
            if (users.get() > 0) return@launch
            start++
            runCatching { speech?.shutdown() }
            speech = null
            stateNow.value = State.Off
        }
    }

    /** Says [text] at once, in place of what is being said. */
    fun say(text: String, tag: String, voice: String? = chosenId.value, slow: Boolean = false) {
        val number = latest.incrementAndGet()
        val sound = app.getSystemService(AudioManager::class.java)
        trouble.value = if (sound.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) "Turn up the media volume to hear it." else null
        speakingNow.value = tag
        lane.launch {
            val speak = { if (number == latest.get()) speak(text, number, voice, slow) }
            if (stateNow.value == State.Ready) return@launch speak()
            waiting = speak
            if (stateNow.value != State.Starting) begin() // the German voice may have been added since
        }
    }

    fun stop() {
        latest.incrementAndGet()
        speakingNow.value = null
        trouble.value = null
        lane.launch {
            waiting = null
            runCatching { speech?.stop() }
        }
    }

    /** The phone's own page to get voices. */
    fun getVoices(context: Context) {
        val opened = listOf(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA), Intent("com.android.settings.TTS_SETTINGS"))
            .any { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        if (!opened) trouble.value = "Open the phone's settings and search for Text-to-speech."
    }

    private fun begin() {
        tried.clear()
        connect(null)
    }

    private fun connect(engine: String?) {
        stateNow.value = State.Starting
        val mine = ++start
        val listener = TextToSpeech.OnInitListener { status -> lane.launch { if (mine == start) connected(status == TextToSpeech.SUCCESS) } }
        speech = if (engine == null) TextToSpeech(app, listener) else TextToSpeech(app, listener, engine)
        engine?.let { tried += it }
    }

    private fun connected(works: Boolean) {
        val now = speech ?: return
        found = if (works) runCatching { now.voices }.getOrNull().orEmpty().filterNotNull() else emptyList()
        list.value = germanVoices(found)
        val speaksGerman = works && (list.value.isNotEmpty() || runCatching { now.isLanguageAvailable(Locale.GERMANY) }.getOrDefault(-1) >= TextToSpeech.LANG_AVAILABLE)
        if (speaksGerman) {
            now.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            now.setOnUtteranceProgressListener(progress)
            stateNow.value = State.Ready
            waiting?.invoke()
            waiting = null
            return
        }
        // The phone's usual speech app may know no German while another one on the phone does.
        runCatching { now.defaultEngine }.getOrNull()?.let { tried += it }
        val other = runCatching { now.engines.map { it.name } }.getOrDefault(emptyList()).firstOrNull { it !in tried }
        runCatching { now.shutdown() }
        speech = null
        if (other != null) return connect(other)
        stateNow.value = State.NoGerman
        if (waiting != null) {
            waiting = null
            speakingNow.value = null
            trouble.value = "This phone has no German voice yet. You get one under Words, Categories and voice."
        }
    }

    private fun speak(text: String, number: Int, voice: String?, slow: Boolean) {
        val now = speech ?: return
        val pick = list.value.find { it.id == voice }
        val said = runCatching {
            if (!use(pick) && now.setLanguage(Locale.GERMANY) < TextToSpeech.LANG_AVAILABLE) use(list.value.firstOrNull())
            now.setSpeechRate(if (slow) SLOW else RATE)
            now.speak(text, TextToSpeech.QUEUE_FLUSH, null, "$number")
        }.getOrDefault(TextToSpeech.ERROR)
        if (said != TextToSpeech.SUCCESS) ended("$number", failed = true)
    }

    private fun use(voice: GermanVoice?): Boolean =
        found.find { it.name == voice?.name }?.let { speech?.setVoice(it) } == TextToSpeech.SUCCESS

    private fun ended(id: String?, failed: Boolean = false) {
        if (id != latest.get().toString()) return // something newer is being said
        speakingNow.value = null
        if (failed) trouble.value = if (list.value.find { it.id == chosenId.value }?.online == true) "This voice needs internet. Choose another one." else "The phone couldn't say it. Choose another voice."
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit
        override fun onDone(id: String?) = ended(id)
        override fun onStop(id: String?, interrupted: Boolean) = ended(id)
        @Deprecated("Deprecated in Java") override fun onError(id: String?) = ended(id, failed = true)
        override fun onError(id: String?, code: Int) = ended(id, failed = true)
    }
}
