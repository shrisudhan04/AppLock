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
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    val words = remember(cards.isNotEmpty(), hidden) {
        Flashcards.chosen().filter { it.category in listOf("Nouns", "Verbs", "Adverbs", "Adjectives") }
            .shuffled().sortedByDescending { it.known.at > 0 || Flashcards.stateOf(it).at > 0 }.take(10).shuffled()
    }
    var at by remember { mutableIntStateOf(0) }
    var listening by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Said?>(null) }
    var heard by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var right by remember { mutableIntStateOf(0) }
    val card = words.getOrNull(at)
    val wanted = card?.let(::germanWord).orEmpty()
    val now by rememberUpdatedState(wanted)

    val ears = remember { if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null }
    DisposableEffect(Unit) {
        Speech.open()
        ears?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                listening = false
                val all = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                heard = all.firstOrNull().orEmpty()
                val said = judge(now, all)
                if (said == Said.Right && result != Said.Right) right++
                result = said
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
            Speech.stop()
            Speech.close()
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

    fun next() {
        ears?.cancel()
        listening = false
        result = null
        problem = null
        at++
    }

    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(Modifier.fillMaxSize()) {
            SkyHeader(isDark, Hour.Morning, "Say it aloud", if (card != null) "${at + 1} of ${words.size}" else null)
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 22.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                if (card == null) LockText(if (words.isEmpty()) "No words yet. Add some in Deutschly." else "You said $right of ${words.size} right.", mainTextColor(isDark), 22, HeadingWeight)
                else {
                    LockText(card.front, mainTextColor(isDark), 30, NumberWeight)
                    LockText(
                        when (result) {
                            Said.Right -> "Right: $wanted"
                            Said.Article -> "Right word, check the article: $wanted"
                            Said.Wrong -> "I heard \"$heard\". It is $wanted."
                            null -> problem ?: if (listening) "Listening…" else if (wanted.substringBefore(' ') in ARTICLES) "Say it in German, with der, die or das." else "Say it in German."
                        },
                        if (result == Said.Right) successColor(isDark) else if (result != null || problem != null) warningColor(isDark) else mutedColor(isDark), 15
                    )
                    if (result != null) germanOn(card, back = true)?.let { SpeakButton(isDark, it, Tone.Blue, tag = card.id) }
                }
            }
            Column(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (card != null) {
                    OneButton(isDark, if (listening) "Listening…" else "Tap and speak", ButtonKind.Primary, Modifier.fillMaxWidth().height(56.dp), enabled = !listening) {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                        else ask.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    OneButton(isDark, if (result == null) "Skip" else "Next word", ButtonKind.Secondary, Modifier.fillMaxWidth()) { next() }
                }
                OneButton(isDark, "Done", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone)
            }
        }
    }
}
