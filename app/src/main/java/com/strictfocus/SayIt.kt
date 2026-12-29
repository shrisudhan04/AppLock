package com.strictfocus

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale

enum class Said { Right, Article, Wrong }

private val ARTICLES = listOf("der", "die", "das")

private fun plain(text: String) = text.lowercase(Locale.GERMANY).replace("ß", "ss").replace(Regex("[^\\p{L}\\p{Nd} ]"), " ").trim().replace(Regex(" +"), " ")

/** How what was [heard] fits the word [wanted]. The phone offers several readings; the best one counts. */
internal fun judge(wanted: String, heard: List<String>): Said {
    val goal = plain(wanted).split(' ')
    val article = goal.first().takeIf { it in ARTICLES && goal.size > 1 }
    val word = goal.drop(if (article != null) 1 else 0).joinToString(" ")
    var best = Said.Wrong
    for (reading in heard) {
        val said = " ${plain(reading)} "
        if (" $word " !in said) continue
        if (article == null || " $article $word " in said) return Said.Right
        best = Said.Article
    }
    return best
}

/** English on the screen, German into the phone. Practice only: it doesn't move the day a word comes back. */
@Composable
internal fun SayPage(isDark: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val cards by Flashcards.cards.collectAsState()
    val hidden by Flashcards.hidden.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    var only by remember { mutableStateOf<List<WordCard>?>(null) } // those that were missed
    val words = remember(round, cards.isNotEmpty(), hidden) {
        only ?: Flashcards.chosen().filter { it.category in listOf("Nouns", "Verbs", "Adverbs", "Adjectives") }
            .shuffled().sortedByDescending { it.known.at > 0 || Flashcards.stateOf(it).at > 0 }.take(10).shuffled()
    }
    var at by remember(round, words) { mutableIntStateOf(0) }
    val missed = remember(round, words) { mutableStateListOf<Pair<WordCard, String>>() }
    var listening by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Said?>(null) }
    var heard by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var gaveUp by remember { mutableStateOf(false) }
    val card = words.getOrNull(at)
    val wanted = card?.let(::germanWord).orEmpty()
    val now by rememberUpdatedState(wanted)

    val ears = remember { if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null }
    DisposableEffect(Unit) {
        ears?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                listening = false
                val all = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val verdict = judge(now, all)
                // The reading that decided it, so that what is shown fits what is said about it.
                heard = all.firstOrNull { judge(now, listOf(it)) == verdict }.orEmpty()
                result = verdict
                if (result == Said.Right) Cheer.play(context)
            }

            override fun onError(error: Int) {
                listening = false
                problem = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear a word. Try again."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech needs internet on this phone."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Fokus may not use the microphone. Allow it in the phone's settings."
                    else -> "The phone couldn't listen. German may be missing in its speech settings."
                }
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rms: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partial: Bundle?) = Unit
            override fun onEvent(type: Int, params: Bundle?) = Unit
        })
        onDispose {
            ears?.destroy()
        }
    }

    fun listen() {
        val phone = ears ?: run { problem = "This phone has no speech recognition."; return }
        Speech.stop()
        problem = null
        result = null
        listening = true
        phone.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        if (yes) listen() else problem = "Without the microphone there is nothing to hear."
    }

    fun clear() {
        ears?.cancel()
        Speech.stop()
        listening = false
        result = null
        problem = null
        gaveUp = false
    }

    if (words.isNotEmpty() && card == null) return RoundEnd(
        isDark, words.size - missed.size, words.size, missed.map { (word, yours) -> Again(germanWord(word), word.front, yours, germanOn(word, back = true)) }, onDone, cheers = only == null,
        onMissed = { only = missed.map { it.first }; round++ }
    ) { only = null; round++ }

    val said = result
    val answer = if (said == null && !gaveUp) null else Answer(
        said == Said.Right, AnnotatedString(wanted), if (gaveUp) null else AnnotatedString(heard),
        if (said == Said.Article) "The word is right. Look at the article." else null, say = card?.let { germanOn(it, back = true) }
    )
    PracticePage(
        isDark, if (card == null) "" else "${at + 1} of ${words.size}", if (card == null) 0f else (at + if (answer != null) 1 else 0) / words.size.toFloat(), onDone, question = Triple(round, words, at),
        answer = answer, next = if (at == words.size - 1) "See the result" else "Next",
        onNext = {
            if (card != null && said != Said.Right) missed.add(card to if (gaveUp) "" else heard)
            clear()
            at++
        },
        foot = {
            if (card != null) OneButton(isDark, "I don't know", ButtonKind.Ghost, Modifier.fillMaxWidth()) {
                clear()
                gaveUp = true
            }
        }
    ) {
        if (card == null) return@PracticePage Helper(isDark, "No words yet. Add some in Deutschly.")
        Helper(isDark, if (wanted.substringBefore(' ') in ARTICLES) "Say it in German, with der, die or das" else "Say it in German")
        Large(isDark, card.front)
        if (said == Said.Right) LockText(wanted, successColor(isDark), 28, HeadingWeight, align = TextAlign.Start)
        Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (said != Said.Right && !gaveUp) {
                MicButton(isDark, listening, if (said == null) "Tap and speak" else "Try again") {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                    else ask.launch(Manifest.permission.RECORD_AUDIO)
                }
                LockText(
                    problem ?: if (listening) "Listening…" else if (said == null) "Tap and speak" else "Try again", if (problem != null) warningColor(isDark) else mutedColor(isDark), 15, lines = 6,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
    }
}

/** A sun with a microphone; a ring goes out from it while the phone listens. */
@Composable
private fun MicButton(isDark: Boolean, listening: Boolean, label: String, onClick: () -> Unit) = Box(contentAlignment = Alignment.Center) {
    val sun = skyOf(isDark, Hour.Morning).sun
    if (listening) {
        val out by rememberInfiniteTransition(label = "listening").animateFloat(0f, 1f, infiniteRepeatable(tween(1_300, easing = LinearEasing)), label = "ring")
        Canvas(Modifier.size(112.dp)) { drawCircle(sun, size.minDimension / 2 * (1f + 0.35f * out), alpha = 0.5f * (1f - out)) }
    }
    TapSurface(onClick, Modifier.size(112.dp).semantics { contentDescription = if (listening) "Listening" else label }, !listening, CircleShape, color = sun) {
        Box(contentAlignment = Alignment.Center) { Icon(Lucide.Mic, contentDescription = null, tint = onSunColor(isDark), modifier = Modifier.size(38.dp)) }
    }
}
