package com.strictfocus

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The ways to practise sentences. All but the difficult ones start from a button of their own. */
internal enum class PracticeMode(val title: String, val text: String) {
    Mix("Daily mix", "10 questions of all kinds"),
    Build("Build the sentence", "Tap the words into order"),
    Gap("Fill the gap", "Pick the missing word"),
    Dictation("Dictation", "Listen, then type it"),
    Mistake("Find the mistake", "Tap the one wrong word"),
    TrueFalse("True or false", "Swipe for 60 seconds"),
    Difficult("Difficult sentences", "The ones you missed often")
}

private val PracticeMode.tone get() = when (this) {
    PracticeMode.Mix -> Tone.Amber
    PracticeMode.Build -> Tone.Teal
    PracticeMode.Gap -> Tone.Purple
    PracticeMode.Dictation -> Tone.Blue
    PracticeMode.Mistake -> Tone.Pink
    PracticeMode.TrueFalse -> Tone.Green
    PracticeMode.Difficult -> Tone.Red
}

/** A small drawing of what the practice is about. */
@Composable
private fun Drawing(isDark: Boolean, mode: PracticeMode) {
    val ink = toneColor(isDark, mode.tone)
    val soft = toneFill(isDark, mode.tone)
    Box(Modifier.size(52.dp).clip(TileShape).background(toneSoft(isDark, mode.tone))) {
        Canvas(Modifier.matchParentSize()) {
            val u = size.width / 52
            fun bar(x: Int, y: Int, w: Int, h: Int, color: androidx.compose.ui.graphics.Color) =
                drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(3 * u))
            when (mode) {
                // The sun over a hill.
                PracticeMode.Mix -> { drawCircle(ink, 9 * u, Offset(26 * u, 21 * u)); bar(9, 33, 34, 5, soft); bar(15, 41, 22, 4, soft) }
                // Two words in place and one on its way.
                PracticeMode.Build -> { bar(9, 30, 15, 10, ink); bar(27, 30, 16, 10, ink); bar(18, 11, 17, 10, soft) }
                // A line with a hole and the word that fits.
                PracticeMode.Gap -> { bar(8, 30, 10, 4, ink); bar(34, 30, 10, 4, ink); bar(21, 38, 10, 2, soft); bar(20, 13, 13, 11, ink) }
                // Three words, one of them struck through.
                PracticeMode.Mistake -> { bar(7, 14, 17, 9, soft); bar(28, 14, 17, 9, soft); bar(15, 30, 22, 9, ink); bar(11, 34, 30, 2, ink) }
                // A card pushed to one side or the other.
                PracticeMode.TrueFalse -> { bar(17, 11, 18, 26, ink); bar(6, 19, 7, 10, soft); bar(39, 19, 7, 10, soft); bar(17, 42, 18, 3, soft) }
                // A flag.
                PracticeMode.Difficult -> { bar(15, 11, 4, 31, ink); bar(21, 12, 19, 14, soft) }
                // A speaker and its waves.
                else -> { bar(10, 21, 8, 11, ink); bar(18, 14, 7, 25, ink); bar(30, 19, 4, 15, soft); bar(38, 13, 4, 27, soft) }
            }
        }
    }
}

/** One way to practise, to tap. The daily mix stands out; the others are rows. */
@Composable
internal fun PracticeTile(isDark: Boolean, mode: PracticeMode, enabled: Boolean, modifier: Modifier = Modifier, text: String = mode.text, onClick: () -> Unit) = TapSurface(
    onClick, modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.5f }, enabled, TileShape,
    color = if (mode == PracticeMode.Mix) toneSoft(isDark, Tone.Amber) else androidx.compose.ui.graphics.Color.Transparent
) {
    Row(Modifier.padding(horizontal = if (mode == PracticeMode.Mix) 12.dp else 0.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Drawing(isDark, mode)
        Column(Modifier.weight(1f)) {
            LockText(mode.title, mainTextColor(isDark), 16, LabelWeight, align = TextAlign.Start)
            Note(isDark, text)
        }
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
    }
}

/** What went wrong in a round, as it is kept: the question's number, its kind, the sentence and what was answered. */
private class Missed(val turn: Int, val ask: Ask, val id: String, val yours: String) {
    fun write() = "$turn\n$ask\n$id\n$yours"

    companion object {
        fun read(text: String) = text.split('\n', limit = 4).let { Missed(it[0].toInt(), Ask.valueOf(it[1]), it[2], it[3]) }
    }
}

/** The difficult ones for a round, each once. */
private fun difficultRound(): List<String> = Sentences.difficult().shuffled().take(Practice.ROUND).map { "${Ask.Build}\n${it.id}" }

/**
 * The practice: a round of [Practice.ROUND] questions with the sun on its way, and at the end what was missed.
 * The missed ones can be practised once more; that doesn't count again for when they come back.
 */
@Composable
internal fun SentencePractice(isDark: Boolean, mode: PracticeMode, onDone: () -> Unit) {
    if (mode == PracticeMode.TrueFalse) return TrueOrFalse(isDark, onDone)
    var round by rememberSaveable { mutableIntStateOf(0) }
    // The questions of this round when they are known from the start: the difficult ones, or those that were missed.
    var fixed by rememberSaveable { mutableStateOf(if (mode == PracticeMode.Difficult) difficultRound() else null) }
    var again by rememberSaveable { mutableStateOf(false) }
    var turn by rememberSaveable(round) { mutableIntStateOf(0) }
    var kept by rememberSaveable(round) { mutableStateOf(listOf<String>()) }
    var last by remember { mutableStateOf<String?>(null) }
    val of = fixed?.size ?: Practice.ROUND
    val given = fixed?.getOrNull(turn)?.split('\n', limit = 2)
    val sentence = remember(round, turn) { if (fixed != null) Sentences.all.value.find { it.id == given?.get(1) } else if (turn < of) Sentences.next(last) else null }
    // Over when all were asked, or when there is nothing left to ask.
    if (turn > 0 && (turn >= of || sentence == null)) {
        val missed = remember(kept) { kept.map(Missed::read) }
        return RoundEnd(
            isDark, turn - missed.size, turn,
            missed.distinctBy { it.id }.mapNotNull { m -> Sentences.all.value.find { it.id == m.id }?.let { Again(it.german, it.english, m.yours) } }, onDone, cheers = !again,
            onMissed = {
                fixed = missed.distinctBy { it.id }.map { "${it.ask}\n${it.id}" }
                again = true
                round++
            }
        ) {
            fixed = if (mode == PracticeMode.Difficult) difficultRound() else null
            again = false
            round++
        }
    }

    val speech by Speech.state.collectAsState()
    val others = remember(round, turn) { Sentences.all.value.filter { it.id != sentence?.id }.shuffled().take(40).map { it.german } }
    val gap = remember(round, turn) { sentence?.let { Practice.gap(it.german, others) } }
    val mistake = remember(round, turn) { sentence?.let { Practice.mistake(it.german, others) } }
    // Kept from the start of the question: a voice that turns out to be missing must not swap it half way.
    val kind = remember(round, turn) {
        val asked = given?.let { Ask.valueOf(it[0]) } ?: when (mode) {
            PracticeMode.Mix -> Practice.mix(turn, speech != Speech.State.NoGerman)
            PracticeMode.Gap -> Ask.Gap
            PracticeMode.Dictation -> Ask.Dictation
            PracticeMode.Mistake -> Ask.Mistake
            else -> Ask.Build
        }
        if (asked == Ask.Gap && gap == null || asked == Ask.Mistake && mistake == null) Ask.Build else asked
    }
    var answer by remember(round, turn) { mutableStateOf<Answer?>(null) } // null until answered
    val words = remember(round, turn) { sentence?.let { Practice.words(it.german) }.orEmpty() }
    val built = remember(round, turn) { mutableStateListOf<Int>() }
    var typed by remember(round, turn) { mutableStateOf("") }
    val context = LocalContext.current
    val good = successColor(isDark)
    val bad = warningColor(isDark)

    /** [yours] is what was answered, [correct] the sentence, both with the difference marked, and [why] what tells them apart. */
    fun settle(right: Boolean, yours: AnnotatedString? = null, correct: AnnotatedString? = null, why: String? = null) {
        val asked = sentence ?: return
        if (answer != null) return
        if (!again) Sentences.answer(asked, right)
        kept = kept.filter { Missed.read(it).turn != turn } + if (right) emptyList() else listOf(Missed(turn, kind, asked.id, yours?.text.orEmpty()).write())
        val moves = !right && !again && mode != PracticeMode.Difficult && Sentences.state(asked.id).difficult
        answer = Answer(
            right, correct ?: AnnotatedString(asked.german), yours, asked.note.trim().ifEmpty { why },
            if (moves) "Missed ${SentencePlan.DIFFICULT} times: it moves to your difficult sentences." else null, asked.german
        )
        if (right) Cheer.play(context)
    }

    fun check() {
        val asked = sentence ?: return
        if (kind == Ask.Build) {
            val yours = built.map { words[it] }
            // The same word twice may stand either way round.
            settle(
                yours == words, marked(yours) { i -> yours[i] == words.getOrNull(i) }(bad), marked(words) { i -> words[i] == yours.getOrNull(i) }(good),
                Practice.whySentence(yours.joinToString(" "), asked.german)
            )
        } else {
            val said = typed.trim()
            val (mine, theirs) = Practice.common(said, asked.german)
            settle(Practice.same(said, asked.german), marked(said, { mine[it] }, bad), marked(asked.german, { theirs[it] }, good), Practice.whySentence(said, asked.german))
        }
    }

    PracticePage(
        isDark, if (sentence == null) "" else "${turn + 1} of $of", if (of == 0) 0f else (turn + if (answer != null) 1 else 0) / of.toFloat(), onDone, question = round to turn,
        answer = answer, next = if (turn == of - 1) "See the result" else "Next",
        onNext = {
            Speech.stop()
            last = sentence?.id
            turn++
        },
        foot = {
            if (sentence != null) {
                if (kind == Ask.Build) OneButton(isDark, "Check", ButtonKind.Primary, Modifier.fillMaxWidth(), enabled = built.size == words.size, onClick = ::check)
                if (kind == Ask.Dictation) OneButton(isDark, "Check", ButtonKind.Primary, Modifier.fillMaxWidth(), enabled = typed.isNotBlank(), onClick = ::check)
                OneButton(isDark, "I don't know", ButtonKind.Ghost, Modifier.fillMaxWidth()) { settle(false) }
            }
        }
    ) {
        if (sentence == null) Helper(isDark, if (mode == PracticeMode.Difficult) "No difficult sentences left." else "Nothing to practise. Switch a category on or import sentences.")
        else when (kind) {
            Ask.Build -> {
                Helper(isDark, "Put it into German")
                Large(isDark, sentence.english)
                WordTiles(isDark, words, built, answer)
            }
            Ask.Gap -> GapQuestion(isDark, sentence, gap!!, answer) { picked ->
                val right = picked == gap.answer
                fun line(word: String, color: Color) = marked(Practice.written(sentence.german, gap.at, word)) { it != gap.at }(color)
                settle(right, line(picked, bad), line(gap.answer, good), Practice.why(picked, gap.answer, spelling = false))
            }
            Ask.Mistake -> MistakeQuestion(isDark, sentence, mistake!!, answer) { at ->
                settle(
                    at == mistake.at, AnnotatedString("tapped ${mistake.words[at]}"), marked(Practice.written(sentence.german, mistake.at, mistake.correct)) { it != mistake.at }(good),
                    "Here it is ${mistake.correct}, not ${mistake.words[mistake.at]}."
                )
            }
            Ask.Dictation -> DictationQuestion(isDark, sentence, typed, answer) { typed = it }
        }
    }
}

/** The words as a line in which those that are not [right] stand out in the color given then. */
internal fun marked(words: List<String>, right: (Int) -> Boolean): (Color) -> AnnotatedString = { color ->
    buildAnnotatedString {
        words.forEachIndexed { i, word ->
            if (i > 0) append(' ')
            if (right(i)) append(word) else withStyle(SpanStyle(color = color, fontWeight = NumberWeight, textDecoration = TextDecoration.Underline)) { append(word) }
        }
    }
}

/** A word to tap. */
@Composable
private fun WordTile(isDark: Boolean, word: String, size: Int = 17, onClick: () -> Unit) = TapSurface(onClick, Modifier.heightIn(min = 46.dp), shape = ButtonShape, color = fieldColor(isDark)) {
    Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { LockText(word, mainTextColor(isDark), size, LabelWeight) }
}

/** One word of an answer, and in words too how it did. */
@Composable
private fun WordMark(isDark: Boolean, word: String, right: Boolean) = Box(
    Modifier.clip(ButtonShape).background(toneSoft(isDark, if (right) Tone.Green else Tone.Amber)).heightIn(min = 46.dp).semantics(mergeDescendants = true) { stateDescription = if (right) "in its place" else "not in its place" }
        .padding(horizontal = 14.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center
) { Text(word, color = toneColor(isDark, if (right) Tone.Green else Tone.Amber), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont, textDecoration = if (right) null else TextDecoration.Underline) }

/** The [words] are tapped from below into the line above; a tap there takes one back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordTiles(isDark: Boolean, words: List<String>, built: MutableList<Int>, answer: Answer?) {
    val tiles = remember(words) { Practice.mixed(words) }
    val row = Arrangement.spacedBy(8.dp)
    if (answer == null || built.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = if (answer == null) 46.dp else 0.dp), horizontalArrangement = row, verticalArrangement = row) {
        built.toList().forEachIndexed { at, i -> if (answer == null) WordTile(isDark, words[i]) { built.remove(i) } else WordMark(isDark, words[i], words[i] == words[at]) }
    }
    if (answer == null) {
        HorizontalDivider(color = lineColor(isDark))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = row, verticalArrangement = row) {
            tiles.filter { it !in built }.forEach { i -> WordTile(isDark, words[i]) { if (i !in built) built.add(i) } }
        }
    }
}

/** The German sentence with one word missing, and four to pick from. The answer goes into the line. */
@Composable
private fun GapQuestion(isDark: Boolean, sentence: Sentence, gap: Gap, answer: Answer?, onPick: (String) -> Unit) {
    val hole = "\u00A0".repeat(9)
    val good = successColor(isDark)
    val line = mutedColor(isDark)
    Helper(isDark, sentence.english)
    Large(
        isDark, buildAnnotatedString {
            sentence.german.trim().split(Regex("\\s+")).filter { it.any(Char::isLetterOrDigit) }.forEachIndexed { i, word ->
                if (i > 0) append(' ')
                if (i != gap.at) append(word) else {
                    append(word.substringBefore(gap.answer))
                    withStyle(SpanStyle(color = if (answer == null) line else good, textDecoration = TextDecoration.Underline)) { append(if (answer == null) hole else gap.answer) }
                    append(word.substringAfter(gap.answer))
                }
            }
        }, if (answer == null) Modifier.semantics { contentDescription = Practice.written(sentence.german, gap.at, "missing word").joinToString(" ") } else Modifier
    )
    if (answer == null) Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        gap.choices.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { choice ->
                    TapSurface({ onPick(choice) }, Modifier.weight(1f).heightIn(min = 56.dp), shape = TileShape, color = fieldColor(isDark)) {
                        Box(Modifier.padding(10.dp), contentAlignment = Alignment.Center) { LockText(choice, mainTextColor(isDark), 17, LabelWeight) }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** One word of the German sentence is wrong; it has to be found. The correct one is then written above it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeQuestion(isDark: Boolean, sentence: Sentence, mistake: Mistake, answer: Answer?, onPick: (Int) -> Unit) {
    val shown = remember { Practice.written(sentence.german, mistake.at, mistake.words[mistake.at]) }
    val size = if (sentence.german.length <= 60) 24 else 20
    Helper(isDark, "One word is wrong. Tap it.", mainTextColor(isDark))
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEachIndexed { at, word ->
            Box(Modifier.align(Alignment.Bottom)) {
                if (answer == null) WordTile(isDark, word, size) { onPick(at) }
                else Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val wrong = at == mistake.at
                    if (wrong) LockText(mistake.correct, successColor(isDark), size - 4, NumberWeight)
                    Text(
                        word, color = if (wrong) mutedColor(isDark) else mainTextColor(isDark), fontSize = size.sp, fontWeight = LabelWeight, fontFamily = UiFont,
                        textDecoration = if (wrong) TextDecoration.LineThrough else null, modifier = if (wrong) Modifier.semantics { stateDescription = "the wrong word" } else Modifier
                    )
                }
            }
        }
    }
    Helper(isDark, sentence.english)
}

/** The German sentence is said and has to be typed. */
@Composable
private fun DictationQuestion(isDark: Boolean, sentence: Sentence, typed: String, answer: Answer?, onType: (String) -> Unit) {
    if (answer != null) {
        Helper(isDark, sentence.english)
        return Large(isDark, sentence.german)
    }
    val problem by Speech.problem.collectAsState()
    LaunchedEffect(Unit) { Speech.say(sentence.german, WORD) }
    Helper(isDark, "Type what you hear")
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ListenButton(isDark, sentence.german, 104.dp)
        OneButton(isDark, "Slower", ButtonKind.Ghost) { Speech.say(sentence.german, WORD, slow = true) }
    }
    problem?.let { Note(isDark, it, warningColor(isDark)) }
    OneField(isDark, typed, "The German sentence", "Your sentence", onChange = onType)
}

private const val SECONDS = 60

/** Does the meaning fit the sentence? Swiped right or left, as many as fit into a minute. It doesn't move the plan. */
@Composable
private fun TrueOrFalse(isDark: Boolean, onDone: () -> Unit) {
    val sentences = remember { Sentences.chosen() }
    var round by remember { mutableIntStateOf(0) }
    var left by remember(round) { mutableIntStateOf(SECONDS) }
    var asked by remember(round) { mutableIntStateOf(0) }
    var given by remember(round) { mutableIntStateOf(0) }
    var said by remember(round) { mutableStateOf<String?>(null) } // how the last one went
    var well by remember(round) { mutableStateOf(false) }
    val missed = remember(round) { mutableStateListOf<Pair<Sentence, String>>() }
    // The sentence itself is kept with it: a wrong meaning is no help afterwards.
    val claim = remember(round, asked) { sentences.randomOrNull()?.let { it to Practice.claim(it, List(20) { sentences.random() }) } }
    LaunchedEffect(round) {
        while (claim != null && left > 0) {
            delay(1000)
            left--
        }
    }
    val drag = remember(round, asked) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var busy by remember(round, asked) { mutableStateOf(false) }
    val context = LocalContext.current
    fun put(truth: Boolean) {
        val (sentence, now) = claim ?: return
        if (busy || left == 0) return
        busy = true
        well = truth == now.truth
        said = if (well) "Right" else if (now.truth) "It was true" else "It was false"
        given++
        if (well) Cheer.play(context) else missed.add(sentence to if (truth) "true for \u201C${now.english}\u201D" else "false, but it fits")
        scope.launch {
            drag.animateTo(if (truth) 1200f else -1200f, tween(220))
            asked++
        }
    }
    if (claim != null && left == 0) return RoundEnd(
        isDark, given - missed.size, given, missed.distinctBy { it.first.id }.map { (sentence, yours) -> Again(sentence.german, sentence.english, yours) }, onDone,
        text = if (given == 0) null else "right in one minute"
    ) { round++ }
    PracticePage(
        isDark, if (claim == null) "" else "$left s", 1f - left / SECONDS.toFloat(), onDone, question = round to asked, quick = true, speaks = false, foot = {
            if (claim != null) {
                LockText(said ?: " ", if (well) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OneButton(isDark, "False", ButtonKind.Secondary, Modifier.weight(1f).height(56.dp)) { put(false) }
                    OneButton(isDark, "True", ButtonKind.Secondary, Modifier.weight(1f).height(56.dp)) { put(true) }
                }
            }
        }
    ) {
        if (claim == null) return@PracticePage Helper(isDark, "Nothing to practise. Switch a category on or import sentences.")
        Helper(isDark, "Does the meaning fit?")
        Column(
            Modifier.fillMaxWidth().graphicsLayer {
                translationX = drag.value
                rotationZ = drag.value / 60f
            }.pointerInput(round, asked) {
                detectHorizontalDragGestures(onDragEnd = {
                    if (drag.value > 90.dp.toPx()) put(true)
                    else if (drag.value < -90.dp.toPx()) put(false)
                    else if (!busy) scope.launch { drag.animateTo(0f, tween(180)) }
                }) { change, amount ->
                    change.consume()
                    if (!busy) scope.launch { drag.snapTo(drag.value + amount) }
                }
            }.clip(TileShape).background(fieldColor(isDark)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Large(isDark, claim.second.german)
            HorizontalDivider(color = lineColor(isDark))
            LockText(claim.second.english, mutedColor(isDark), 17, align = TextAlign.Start, lines = 12)
        }
    }
}
