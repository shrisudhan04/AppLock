package com.strictfocus

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The ways to practise sentences. All but the difficult ones start from a button of their own. */
internal enum class PracticeMode(val title: String, val text: String, val round: Boolean) {
    Mix("Daily mix", "10 questions of all kinds", true),
    Build("Build the sentence", "Tap the words into order", false),
    Gap("Fill the gap", "Pick the missing word", true),
    Dictation("Dictation", "Listen, then type it", true),
    Mistake("Find the mistake", "Tap the one wrong word", true),
    TrueFalse("True or false", "Swipe for 60 seconds", false),
    Difficult("Difficult sentences", "The ones you missed often", false)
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
                // A speaker and its waves.
                else -> { bar(10, 21, 8, 11, ink); bar(18, 14, 7, 25, ink); bar(30, 19, 4, 15, soft); bar(38, 13, 4, 27, soft) }
            }
        }
    }
}

/** One way to practise, to tap. */
@Composable
internal fun PracticeTile(isDark: Boolean, mode: PracticeMode, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = TapSurface(
    onClick, modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.5f }, enabled, TileShape, color = fieldColor(isDark)
) {
    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Drawing(isDark, mode)
        Column(Modifier.weight(1f)) {
            LockText(mode.title, mainTextColor(isDark), 16, LabelWeight, align = TextAlign.Start)
            Note(isDark, mode.text)
        }
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
    }
}

/** One word of an answer, coloured by how it did. */
@Composable
private fun WordMark(isDark: Boolean, word: String, tone: Tone, said: String) =
    Box(
        Modifier.clip(ButtonShape).background(toneFill(isDark, tone)).heightIn(min = 44.dp).semantics(mergeDescendants = true) { stateDescription = said }.padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) { LockText(word, toneOn(isDark, tone), 15, LabelWeight) }

/**
 * The practice. A round has [Practice.ROUND] questions, a sun that rises with them and a result at its end;
 * building and the difficult sentences go on for as long as wished.
 */
@Composable
internal fun SentencePractice(isDark: Boolean, mode: PracticeMode, onDone: () -> Unit) {
    if (mode == PracticeMode.TrueFalse) return TrueOrFalse(isDark, onDone)
    var round by rememberSaveable { mutableIntStateOf(0) }
    var turn by rememberSaveable(round) { mutableIntStateOf(0) }
    var score by rememberSaveable(round) { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<String?>(null) }
    if (mode.round && turn >= Practice.ROUND) return Result(isDark, mode, score, { round++ }, onDone)

    val listens = mode == PracticeMode.Mix || mode == PracticeMode.Dictation
    if (listens) DisposableEffect(Unit) {
        Speech.open()
        onDispose {
            Speech.stop()
            Speech.close()
        }
    }
    val speech by Speech.state.collectAsState()

    val sentence = remember(round, turn) { if (mode == PracticeMode.Difficult) Sentences.nextDifficult(last) else Sentences.next(last) }
    val gap = remember(round, turn) { sentence?.let { s -> Practice.gap(s.german, Sentences.all.value.filter { it.id != s.id }.shuffled().take(40).map { it.german }) } }
    val mistake = remember(round, turn) { sentence?.let { s -> Practice.mistake(s.german, Sentences.all.value.filter { it.id != s.id }.shuffled().take(40).map { it.german }) } }
    // Kept from the start of the question: a voice that turns out to be missing must not swap it half way.
    val kind = remember(round, turn) {
        val asked = when (mode) {
            PracticeMode.Mix -> Practice.mix(turn, speech != Speech.State.NoGerman)
            PracticeMode.Gap -> Ask.Gap
            PracticeMode.Dictation -> Ask.Dictation
            PracticeMode.Mistake -> Ask.Mistake
            else -> Ask.Build
        }
        if (asked == Ask.Gap && gap == null || asked == Ask.Mistake && mistake == null) Ask.Build else asked
    }
    var right by remember(round, turn) { mutableStateOf<Boolean?>(null) } // null until answered
    val context = LocalContext.current
    val shake = remember { Animatable(0f) }
    fun answer(value: Boolean) {
        val asked = sentence ?: return
        if (right != null) return
        right = value
        if (value) score++
        Sentences.answer(asked, value)
        if (value) Cheer.play(context)
    }
    LaunchedEffect(right) {
        if (right == false) shake.animateTo(0f, keyframes { durationMillis = 420; -14f at 60; 12f at 140; -8f at 220; 5f at 300 })
    }
    // The next question turns up like a card.
    val flip = remember(round, turn) { Animatable(0f) }
    LaunchedEffect(flip) { flip.animateTo(1f, tween(380, easing = DaybookEase)) }
    val sun by animateFloatAsState((turn + if (right != null) 1 else 0) / Practice.ROUND.toFloat(), tween(700, easing = DaybookEase), label = "sun")

    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars).imePadding()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (mode.round) SkyHeader(isDark, Hour.Morning, mode.title, "${turn + 1} of ${Practice.ROUND}", sunny = sun)
                    else Box(Modifier.padding(start = 22.dp, end = 22.dp, top = statusHeight() + 22.dp)) { LockText(mode.title, mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start) }
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp).graphicsLayer {
                            rotationY = (1f - flip.value) * -70f
                            alpha = flip.value
                            translationX = shake.value.dp.toPx()
                            cameraDistance = 16f * density
                        },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (sentence == null) Note(isDark, if (mode == PracticeMode.Difficult) "No difficult sentences left." else "Nothing to practise. Switch a category on or import sentences.")
                        else key(round, turn) {
                            Note(isDark, listOf(sentence.category, sentence.level).filter { it.isNotBlank() }.joinToString(" · "))
                            when (kind) {
                                Ask.Build -> BuildQuestion(isDark, sentence, right, ::answer)
                                Ask.Gap -> GapQuestion(isDark, sentence, gap!!, right, ::answer)
                                Ask.Mistake -> MistakeQuestion(isDark, sentence, mistake!!, right, ::answer)
                                Ask.Dictation -> DictationQuestion(isDark, sentence, right, ::answer)
                            }
                            if (right != null) {
                                if (sentence.note.isNotBlank()) Note(isDark, sentence.note)
                                if (right == false && Sentences.state(sentence.id).difficult && mode != PracticeMode.Difficult) Note(isDark, "Missed ${SentencePlan.DIFFICULT} times: it moves to your difficult sentences.")
                            }
                        }
                    }
                }
                Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sentence != null) {
                        if (right == null) OneButton(isDark, "I don't know", ButtonKind.Secondary, Modifier.fillMaxWidth()) { answer(false) }
                        else OneButton(isDark, if (mode.round && turn == Practice.ROUND - 1) "See the result" else "Next", ButtonKind.Primary, Modifier.fillMaxWidth()) {
                            Speech.stop()
                            last = sentence.id
                            turn++
                        }
                    }
                    OneButton(isDark, "Done", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone)
                }
            }
            if (right == true) key(round, turn) { Confetti(isDark, Modifier.matchParentSize()) }
        }
    }
}

/** "Right!" or what it should have been. */
@Composable
private fun Verdict(isDark: Boolean, right: Boolean) =
    LockText(if (right) "Right!" else "Not quite. The correct sentence:", if (right) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, align = TextAlign.Start)

/** The English sentence is shown; the German words are tapped into order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuildQuestion(isDark: Boolean, sentence: Sentence, right: Boolean?, answer: (Boolean) -> Unit) {
    val words = remember { Practice.words(sentence.german) }
    val tiles = remember { words.indices.shuffled() }
    val built = remember { mutableStateListOf<Int>() }
    // The same word twice may stand either way round.
    fun tap(i: Int) {
        built.add(i)
        if (built.size == words.size) answer(built.map { words[it] } == words)
    }
    LockText(sentence.english, mainTextColor(isDark), 22, HeadingWeight, align = TextAlign.Start, lines = 12)
    // After a miss each word of the answer says whether it stood in its place.
    val missed = words.indices.filter { built.getOrNull(it)?.let { i -> words[i] } != words[it] }.toSet()
    if (right == false && built.isNotEmpty()) Note(isDark, "Your answer")
    FlowRow(Modifier.fillMaxWidth().heightIn(min = if (right == false) 0.dp else 96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        built.forEachIndexed { at, i ->
            if (right == null) OneButton(isDark, words[i], ButtonKind.Secondary) { built.remove(i) }
            else WordMark(isDark, words[i], if (at in missed) Tone.Red else Tone.Green, if (at in missed) "wrong" else "right")
        }
    }
    HorizontalDivider(color = lineColor(isDark))
    if (right == null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.filter { it !in built }.forEach { i -> OneButton(isDark, words[i], ButtonKind.Secondary) { tap(i) } }
    } else {
        Verdict(isDark, right)
        if (!right) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Green where the answer had something else or nothing.
            words.forEachIndexed { at, word -> WordMark(isDark, word, if (at in missed) Tone.Green else Tone.Gray, if (at in missed) "the correct word here" else "") }
        }
    }
}

/** The German sentence with one word missing, and four to pick from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GapQuestion(isDark: Boolean, sentence: Sentence, gap: Gap, right: Boolean?, answer: (Boolean) -> Unit) {
    var picked by remember { mutableStateOf<String?>(null) }
    LockText(sentence.english, mutedColor(isDark), 15, align = TextAlign.Start, lines = 12)
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        gap.words.forEachIndexed { at, word ->
            Box(Modifier.align(Alignment.CenterVertically)) {
                if (at != gap.at) LockText(word, mainTextColor(isDark), 22, HeadingWeight)
                else if (right == null) Box(Modifier.size(width = 84.dp, height = 36.dp).clip(ButtonShape).background(fieldColor(isDark)).semantics { contentDescription = "missing word" })
                else WordMark(isDark, word, Tone.Green, "the missing word")
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        gap.choices.forEach { choice ->
            if (right == null) OneButton(isDark, choice, ButtonKind.Secondary) {
                picked = choice
                answer(choice == gap.answer)
            }
            else if (choice == picked && right == false) WordMark(isDark, choice, Tone.Red, "your answer, wrong")
        }
    }
    if (right != null) LockText(if (right) "Right!" else "Not quite.", if (right) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, align = TextAlign.Start)
}

/** One word of the German sentence is wrong; it has to be found. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeQuestion(isDark: Boolean, sentence: Sentence, mistake: Mistake, right: Boolean?, answer: (Boolean) -> Unit) {
    var picked by remember { mutableIntStateOf(-1) }
    LockText(sentence.english, mutedColor(isDark), 15, align = TextAlign.Start, lines = 12)
    Note(isDark, "One word is wrong. Tap it.", mainTextColor(isDark))
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        mistake.words.forEachIndexed { at, word ->
            if (right == null) OneButton(isDark, word, ButtonKind.Secondary) {
                picked = at
                answer(at == mistake.at)
            }
            else WordMark(
                isDark, word, if (at == mistake.at) Tone.Green else if (at == picked) Tone.Red else Tone.Gray,
                if (at == mistake.at) "the wrong word" else if (at == picked) "your answer" else ""
            )
        }
    }
    if (right != null) {
        LockText(if (right) "Right!" else "Not quite.", if (right) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, align = TextAlign.Start)
        Note(isDark, "${mistake.words[mistake.at]} should be ${mistake.correct}.", mainTextColor(isDark))
    }
}

private const val SECONDS = 60

/** Does the meaning fit the sentence? Swiped right or left, as many as fit into a minute. It doesn't move the plan. */
@Composable
private fun TrueOrFalse(isDark: Boolean, onDone: () -> Unit) {
    val sentences = remember { Sentences.chosen() }
    var round by remember { mutableIntStateOf(0) }
    var left by remember(round) { mutableIntStateOf(SECONDS) }
    var asked by remember(round) { mutableIntStateOf(0) }
    var score by remember(round) { mutableIntStateOf(0) }
    var said by remember(round) { mutableStateOf<Boolean?>(null) } // how the last one went
    val claim = remember(round, asked) { sentences.randomOrNull()?.let { Practice.claim(it, List(20) { sentences.random() }) } }
    LaunchedEffect(round) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    val drag = remember(round, asked) { Animatable(0f) }
    val enter = remember(round, asked) { Animatable(0.9f) }
    LaunchedEffect(enter) { enter.animateTo(1f, tween(180, easing = DaybookEase)) }
    val scope = rememberCoroutineScope()
    var busy by remember(round, asked) { mutableStateOf(false) }
    val context = LocalContext.current
    fun put(truth: Boolean) {
        val now = claim ?: return
        if (busy || left == 0) return
        busy = true
        val good = truth == now.truth
        said = good
        if (good) score++
        if (good) Cheer.play(context)
        scope.launch {
            drag.animateTo(if (truth) 1200f else -1200f, tween(220))
            asked++
        }
    }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(top = statusHeight() + 22.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LockText("True or false", mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start)
                Note(isDark, if (claim == null) "Nothing to practise. Switch a category on or import sentences." else if (left > 0) "$left seconds · $score right" else "Time is up.")
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (claim != null && left > 0) Column(
                        Modifier.fillMaxWidth().graphicsLayer {
                            translationX = drag.value
                            rotationZ = drag.value / 60f
                            scaleX = enter.value
                            scaleY = enter.value
                        }.pointerInput(round, asked) {
                            detectHorizontalDragGestures(onDragEnd = {
                                if (drag.value > 90.dp.toPx()) put(true)
                                else if (drag.value < -90.dp.toPx()) put(false)
                                else scope.launch { drag.animateTo(0f, tween(180)) }
                            }) { change, amount ->
                                change.consume()
                                if (!busy) scope.launch { drag.snapTo(drag.value + amount) }
                            }
                        }.clip(TileShape).background(fieldColor(isDark)).padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        LockText(claim.german, mainTextColor(isDark), 22, HeadingWeight, lines = 12)
                        HorizontalDivider(color = lineColor(isDark))
                        LockText(claim.english, mutedColor(isDark), 17, lines = 12)
                    }
                    if (claim != null && left == 0) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LockText("$score of $asked", mainTextColor(isDark), 40, NumberWeight)
                        Note(isDark, "right in one minute")
                    }
                }
                said?.let { if (left > 0) LockText(if (it) "Right!" else "Wrong", if (it) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, modifier = Modifier.fillMaxWidth()) }
                if (claim != null) {
                    if (left > 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OneButton(isDark, "False", ButtonKind.Secondary, Modifier.weight(1f), tone = Tone.Red) { put(false) }
                        OneButton(isDark, "True", ButtonKind.Secondary, Modifier.weight(1f), tone = Tone.Green) { put(true) }
                    } else OneButton(isDark, "Again", ButtonKind.Primary, Modifier.fillMaxWidth()) { round++ }
                }
                OneButton(isDark, "Done", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone)
            }
            if (left == 0 && score > 0 && score == asked) Confetti(isDark, Modifier.matchParentSize())
        }
    }
}

/** The German sentence is said and has to be typed. */
@Composable
private fun DictationQuestion(isDark: Boolean, sentence: Sentence, right: Boolean?, answer: (Boolean) -> Unit) {
    var typed by remember { mutableStateOf("") }
    val speaking by Speech.speaking.collectAsState()
    val problem by Speech.problem.collectAsState()
    fun say() = Speech.say(sentence.german, sentence.id)
    LaunchedEffect(Unit) { say() }
    OneButton(isDark, if (speaking == sentence.id) "Playing…" else "Play the sentence", ButtonKind.Secondary, Modifier.fillMaxWidth(), icon = Lucide.Volume) { say() }
    problem?.let { Note(isDark, it, warningColor(isDark)) }
    if (right == null) {
        OneField(isDark, typed, "Type what you hear", "Your sentence") { typed = it }
        OneButton(isDark, "Check", ButtonKind.Primary, Modifier.fillMaxWidth(), enabled = typed.isNotBlank()) { answer(Practice.same(typed, sentence.german)) }
    } else {
        val marks = remember { Practice.common(typed.trim(), sentence.german) }
        if (!right && typed.isNotBlank()) {
            Note(isDark, "Your answer, wrong letters in red")
            Marked(isDark, typed.trim(), marks.first, toneColor(isDark, Tone.Red))
        }
        Verdict(isDark, right)
        Marked(isDark, sentence.german, if (right) BooleanArray(sentence.german.length) { true } else marks.second, successColor(isDark))
        Note(isDark, sentence.english)
    }
}

/** Text with the letters that are not [shared] standing out. */
@Composable
private fun Marked(isDark: Boolean, text: String, shared: BooleanArray, color: androidx.compose.ui.graphics.Color) {
    val line = buildAnnotatedString {
        text.forEachIndexed { i, c ->
            if (shared[i] || !c.isLetterOrDigit()) append(c)
            else withStyle(SpanStyle(color = color, fontWeight = NumberWeight, background = color.copy(alpha = 0.18f))) { append(c) }
        }
    }
    Text(line, color = mainTextColor(isDark), fontSize = 20.sp, fontFamily = UiFont)
}

/** The end of a round: the score counts up and the stars come one by one. */
@Composable
private fun Result(isDark: Boolean, mode: PracticeMode, score: Int, again: () -> Unit, onDone: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val count by animateIntAsState(if (shown) score else 0, tween(900, easing = DaybookEase), label = "score")
    val stars = Practice.stars(score, Practice.ROUND)
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    SkyHeader(isDark, Hour.Morning, "Round finished", mode.title, sunny = score / Practice.ROUND.toFloat())
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$stars of 3 stars" }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(3) { i ->
                                val grow = remember { Animatable(0f) }
                                LaunchedEffect(Unit) { grow.animateTo(1f, tween(420, 500 + i * 260, DaybookEase)) }
                                Icon(
                                    if (i < stars) Lucide.StarFilled else Lucide.Star, contentDescription = null,
                                    tint = if (i < stars) sunColor(isDark) else faintColor(isDark),
                                    modifier = Modifier.size(52.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value; rotationZ = (1f - grow.value) * -90f }
                                )
                            }
                        }
                        LockText("$count of ${Practice.ROUND}", mainTextColor(isDark), 40, NumberWeight)
                        Note(isDark, when (stars) { 3 -> "Excellent work."; 2 -> "Good round."; else -> "The missed ones come back, so you get another go." })
                    }
                }
                Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OneButton(isDark, "Another round", ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = again)
                    OneButton(isDark, "Done", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone)
                }
            }
            if (stars == 3) Confetti(isDark, Modifier.matchParentSize())
        }
    }
}
