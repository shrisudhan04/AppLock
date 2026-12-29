package com.strictfocus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* Small games with your own words. They are practice only: they don't move the day a word comes back. */

enum class Game(val title: String) { Match("Word match"), Sentence("Build a sentence"), Falling("Falling words"), Sort("Article sort") }

/** The German of a card without plural or other forms. */
internal fun germanWord(card: WordCard): String = card.back.substringBefore('(').substringBefore(',').substringBefore('/').trim()

/** Four words to join with their English; no two read the same. */
internal fun matchWords(cards: List<WordCard>): List<WordCard> =
    cards.filter { it.category != "Patterns" && it.category != "Prepositions" && it.front.length in 1..28 && germanWord(it).length in 1..24 }
        .shuffled().distinctBy { it.front.lowercase() }.distinctBy { germanWord(it).lowercase() }.take(4)

/** The words of a short example sentence, or null when [card] has none that can be built. */
internal fun sentenceOf(card: WordCard): List<String>? =
    card.example.substringBefore(" — ").substringBefore(" (").substringBefore(" / ").trim()
        .split(Regex("\\s+")).filter { it.isNotEmpty() }.takeIf { it.size in 3..9 }

/** Nouns whose article is known, for the baskets. */
internal fun fallingWords(cards: List<WordCard>): List<WordCard> =
    cards.filter { it.category == "Nouns" && germanWord(it).substringBefore(' ') in listOf("der", "die", "das") && ' ' in germanWord(it) }

@Composable
internal fun GameScreen(isDark: Boolean, game: Game, onDone: () -> Unit) = when (game) {
    Game.Match -> WordMatch(isDark, onDone)
    Game.Sentence -> SentenceBuilder(isDark, onDone)
    Game.Falling -> FallingWords(isDark, onDone = onDone)
    Game.Sort -> ArticleSort(isDark, onDone)
}

private const val SORTED = 10
private val BASKETS = listOf("der" to Tone.Blue, "die" to Tone.Red, "das" to Tone.Green)

/** A woven basket with its article on it; the words sorted into it peek out at the top, the newest in front. It lights up while a word is [near]. */
@Composable
private fun Basket(isDark: Boolean, name: String, tone: Tone, words: List<String>, near: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink = toneColor(isDark, tone)
    val light by animateFloatAsState(if (near) 1f else 0f, tween(140, easing = DaybookEase), label = "near")
    val hop = remember { Animatable(1f) }
    LaunchedEffect(words.size) {
        if (words.isEmpty()) return@LaunchedEffect
        hop.snapTo(1.08f)
        hop.animateTo(1f, tween(320, easing = DaybookEase))
    }
    TapSurface(onClick, modifier.graphicsLayer { scaleX = hop.value + 0.06f * light; scaleY = hop.value + 0.06f * light }, shape = TileShape) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.height(58.dp).fillMaxWidth(), Arrangement.Bottom, Alignment.CenterHorizontally) {
                words.takeLast(2).forEach { LockText(it, ink, 13, LabelWeight) }
            }
            Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val rim = 12.dp.toPx()
                    // The body narrows towards the floor, with round lower corners.
                    val body = Path().apply {
                        moveTo(w * 0.06f, rim / 2)
                        lineTo(w * 0.94f, rim / 2)
                        lineTo(w * 0.85f, h * 0.86f)
                        quadraticTo(w * 0.83f, h, w * 0.72f, h)
                        lineTo(w * 0.28f, h)
                        quadraticTo(w * 0.17f, h, w * 0.15f, h * 0.86f)
                        close()
                    }
                    drawPath(body, ink.copy(alpha = 0.16f + 0.26f * light))
                    // The weave: a few slanting stakes on both sides of the name.
                    clipPath(body) {
                        for (k in 1..5) {
                            val x = w * k / 6f
                            drawLine(ink.copy(alpha = 0.22f), Offset(x, rim), Offset(w / 2 + (x - w / 2) * 0.82f, h), 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    drawRoundRect(ink, Offset.Zero, Size(w, rim), CornerRadius(rim / 2))
                }
                // A label sewn onto the front.
                Box(Modifier.padding(top = 8.dp).clip(ButtonShape).background(backgroundColor(isDark)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                    LockText(name, ink, 22, HeadingWeight)
                }
            }
        }
    }
}

/** Nouns are dragged into the der, die or das basket; a tap on a basket does the same. A right one makes room for the next by itself. */
@Composable
internal fun ArticleSort(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    var only by remember { mutableStateOf<List<WordCard>?>(null) } // those that were missed
    val words = remember(round, cards.isNotEmpty()) { only ?: fallingWords(Flashcards.chosen()).shuffled().take(SORTED) }
    var at by remember(round, words) { mutableIntStateOf(0) }
    val missed = remember(round, words) { mutableStateListOf<Pair<WordCard, String>>() }
    var picked by remember(round, words, at) { mutableStateOf<Int?>(null) }
    val filled = remember(round, words) { List(3) { mutableStateListOf<String>() } }
    val move = remember(round, words, at) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val grow = remember(round, words, at) { Animatable(0f) }
    LaunchedEffect(grow) { grow.animateTo(1f, tween(260, easing = DaybookEase)) }
    val baskets = remember { mutableStateMapOf<Int, Rect>() }
    var home by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val context = LocalContext.current
    val reach = with(LocalDensity.current) { 20.dp.toPx() }
    val card = words.getOrNull(at)
    val article = card?.let { germanWord(it).substringBefore(' ') }
    val noun = card?.let { germanWord(it).substringAfter(' ') }.orEmpty()

    fun under(): Int? = (home + move.value).let { here -> baskets.entries.find { it.value.inflate(reach).contains(here) }?.key }
    fun put(basket: Int) {
        if (card == null || picked != null) return
        picked = basket
        val good = BASKETS[basket].first == article
        if (good) { filled[basket].add(noun); Cheer.play(context) } else missed.add(card to BASKETS[basket].first)
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            baskets[basket]?.let { move.animateTo(it.center - home, tween(260, easing = DaybookEase)) }
            if (good) {
                delay(450)
                at++
            }
        }
    }

    if (words.isNotEmpty() && card == null) return RoundEnd(
        isDark, words.size - missed.size, words.size, missed.map { (word, basket) -> Again(germanWord(word), word.front, basket) }, onDone, again = "Another ten", cheers = only == null,
        onMissed = { only = missed.map { it.first }; round++ }
    ) { only = null; round++ }
    val wrong = picked?.let { BASKETS[it].first }?.takeIf { it != article }
    PracticePage(
        isDark, if (words.isEmpty()) "" else "${at + 1} of ${words.size}", if (words.isEmpty()) 0f else at / words.size.toFloat(), onDone, asked = round to at, scrolls = false, covers = true,
        answer = wrong?.let { Answer(false, AnnotatedString("$article $noun"), AnnotatedString("$it $noun"), say = "$article $noun") },
        next = if (at == words.size - 1) "See the result" else "Next", onNext = { Speech.stop(); at++ }
    ) {
        Helper(isDark, if (words.isEmpty()) "No nouns yet. Add some in Deutschly." else "Drag the word into its basket")
        // Above the baskets, so the word goes over them.
        Box(Modifier.weight(1f).fillMaxWidth().zIndex(1f).onGloballyPositioned { home = it.boundsInRoot().center }, contentAlignment = Alignment.Center) {
            if (card != null) Column(
                Modifier.offset { IntOffset(move.value.x.toInt(), move.value.y.toInt()) }
                    .graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                    .pointerInput(round, words, at) {
                        detectDragGestures(onDragEnd = {
                            // Once answered it is on its way into a basket and must get there.
                            if (picked == null) under()?.let(::put) ?: scope.launch { move.animateTo(Offset.Zero, tween(220)) }
                        }, onDragCancel = { if (picked == null) scope.launch { move.animateTo(Offset.Zero, tween(220)) } }) { change, amount ->
                            change.consume()
                            if (picked == null) scope.launch { move.snapTo(move.value + amount) }
                        }
                    }.clip(TileShape).background(fieldColor(isDark)).padding(horizontal = 24.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LockText(noun, mainTextColor(isDark), 28, HeadingWeight)
                LockText(card.front, mutedColor(isDark), 13, modifier = Modifier.widthIn(max = 160.dp))
            }
        }
        val over = if (card != null && picked == null && move.value != Offset.Zero) under() else null
        if (words.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BASKETS.forEachIndexed { i, (name, tone) ->
                Basket(isDark, name, tone, filled[i], over == i, Modifier.weight(1f).onGloballyPositioned { baskets[i] = it.boundsInRoot() }) { put(i) }
            }
        }
    }
}

/** Large, but the longest word of [text] has to fit on one line. */
internal fun matchSize(text: String) = text.split(' ').maxOf { it.length }.let { if (it <= 10) 18 else if (it <= 14) 16 else 13 }

/** Lines are drawn from a German word to what it means. */
@Composable
internal fun WordMatch(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    val words = remember(round, cards.isNotEmpty()) { matchWords(Flashcards.chosen()) }
    val meanings = remember(round, words) { words.shuffled() }
    val joined = remember(round, words) { mutableStateListOf<String>() }
    var from by remember(round, words) { mutableStateOf<Int?>(null) }
    var to by remember { mutableStateOf(Offset.Zero) }
    var wrong by remember(round, words) { mutableStateOf(false) }
    val left = remember { mutableStateMapOf<Int, androidx.compose.ui.geometry.Rect>() }
    val right = remember { mutableStateMapOf<Int, androidx.compose.ui.geometry.Rect>() }
    val touch = LocalHapticFeedback.current
    val line = sunColor(isDark)
    val over = words.isNotEmpty() && joined.size == words.size
    PracticePage(
        isDark, if (words.isEmpty()) "" else "${joined.size} of ${words.size}", if (words.isEmpty()) 0f else joined.size / words.size.toFloat(), onDone, question = round to words, scrolls = false, speaks = false,
        foot = { if (over) OneButton(isDark, "Four more", ButtonKind.Primary, Modifier.fillMaxWidth()) { round++ } }
    ) {
        Helper(
            isDark, if (words.isEmpty()) "No words yet. Add some in Deutschly." else if (over) "All joined." else if (wrong) "Not that one. Try again." else "Draw a line from each German word to its meaning.",
            if (wrong && !over) warningColor(isDark) else mutedColor(isDark)
        )
        Box(Modifier.weight(1f).fillMaxWidth().drawBehind {
            words.forEachIndexed { i, card ->
                if (card.id !in joined) return@forEachIndexed
                val a = left[i] ?: return@forEachIndexed
                val b = right[meanings.indexOf(card)] ?: return@forEachIndexed
                drawLine(line, a.centerRight, b.centerLeft, 6.dp.toPx(), StrokeCap.Round)
            }
            from?.let { i -> left[i]?.let { drawLine(line, it.centerRight, to, 6.dp.toPx(), StrokeCap.Round) } }
        }.pointerInput(round, words) {
            detectDragGestures(
                onDragStart = { at ->
                    wrong = false
                    from = left.entries.find { it.value.contains(at) && words.getOrNull(it.key)?.id !in joined }?.key
                    to = at
                },
                onDragEnd = {
                    val start = from
                    val end = right.entries.find { it.value.inflate(16.dp.toPx()).contains(to) }?.key
                    if (start != null && end != null) {
                        if (meanings[end].id == words[start].id) joined += words[start].id else wrong = true
                        touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    from = null
                },
                onDragCancel = { from = null }
            ) { change, _ -> change.consume(); to = change.position }
        }) {
            Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly) {
                words.indices.forEach { i ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        listOf(germanWord(words[i]) to left, meanings[i].front to right).forEachIndexed { side, (text, places) ->
                            val done = (if (side == 0) words[i].id else meanings[i].id) in joined
                            Surface(
                                // Placed in the box the lines are drawn in, not in its own row.
                                Modifier.fillMaxWidth(if (side == 0) 0.43f else 0.75f).onGloballyPositioned {
                                    places[i] = it.boundsInParent().translate(it.parentLayoutCoordinates?.positionInParent() ?: Offset.Zero)
                                },
                                shape = TileShape, color = if (done) toneColor(isDark, Tone.Green).copy(alpha = 0.18f) else fieldColor(isDark)
                            ) { Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp).heightIn(min = 44.dp), Alignment.Center) { LockText(text, mainTextColor(isDark), matchSize(text), LabelWeight, lines = 3) } }
                        }
                    }
                }
            }
        }
    }
}

/** The words of an example are tapped into the right order. */
@Composable
internal fun SentenceBuilder(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    var only by remember { mutableStateOf<List<WordCard>?>(null) } // those that were missed
    val list = remember(round, cards.isNotEmpty()) { only ?: Flashcards.chosen().filter { sentenceOf(it) != null }.shuffled().take(Practice.ROUND) }
    var at by remember(round, list) { mutableIntStateOf(0) }
    val missed = remember(round, list) { mutableStateListOf<Pair<WordCard, String>>() }
    val card = list.getOrNull(at)
    val words = remember(round, list, at) { card?.let(::sentenceOf).orEmpty() }
    val built = remember(round, list, at) { mutableStateListOf<Int>() }
    var answer by remember(round, list, at) { mutableStateOf<Answer?>(null) }
    val context = LocalContext.current
    val good = successColor(isDark)
    val bad = warningColor(isDark)
    if (list.isNotEmpty() && card == null) return RoundEnd(
        isDark, list.size - missed.size, list.size, missed.map { (word, yours) -> Again(sentenceOf(word).orEmpty().joinToString(" "), "${germanWord(word)}: ${word.front}", yours) }, onDone, cheers = only == null,
        onMissed = { only = missed.map { it.first }; round++ }
    ) { only = null; round++ }

    fun settle(right: Boolean, gaveUp: Boolean = false) {
        if (card == null || answer != null) return
        val yours = built.map { words[it] }
        val line = words.joinToString(" ")
        answer = Answer(
            right, marked(words) { words[it] == yours.getOrNull(it) }(good), if (gaveUp) null else marked(yours) { yours[it] == words.getOrNull(it) }(bad),
            if (gaveUp) null else Practice.whySentence(yours.joinToString(" "), line), say = line
        )
        if (right) Cheer.play(context) else missed.add(card to if (gaveUp) "" else yours.joinToString(" "))
    }
    PracticePage(
        isDark, if (card == null) "" else "${at + 1} of ${list.size}", if (card == null) 0f else (at + if (answer != null) 1 else 0) / list.size.toFloat(), onDone, question = Triple(round, list, at),
        answer = answer, next = if (at == list.size - 1) "See the result" else "Next",
        onNext = { Speech.stop(); at++ },
        foot = {
            if (card != null) {
                // The same word twice may stand either way round.
                OneButton(isDark, "Check", ButtonKind.Primary, Modifier.fillMaxWidth(), enabled = built.size == words.size) { settle(built.map { words[it] } == words) }
                OneButton(isDark, "I don't know", ButtonKind.Ghost, Modifier.fillMaxWidth()) { settle(false, gaveUp = true) }
            }
        }
    ) {
        if (card == null) Helper(isDark, "No example sentences yet. Add some in Deutschly.")
        else {
            Helper(isDark, "Make a sentence with this word")
            Large(isDark, germanWord(card))
            Helper(isDark, card.front)
            WordTiles(isDark, words, built, answer)
        }
    }
}

private const val CATCHES = 3

/** A noun falls; it goes into the der, die or das basket. With [onWon] it is the way past a pause: so many right ones. */
@Composable
internal fun FallingWords(isDark: Boolean, onWon: (() -> Unit)? = null, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var game by remember { mutableIntStateOf(0) }
    var only by remember { mutableStateOf<List<WordCard>?>(null) } // those that were missed
    var round by remember(game) { mutableIntStateOf(0) }
    var right by remember(game) { mutableIntStateOf(0) }
    var said by remember(game) { mutableStateOf("") }
    var well by remember { mutableStateOf(true) }
    val missed = remember(game) { mutableStateListOf<Pair<WordCard, String>>() }
    // Before an app there are as many as it takes, else ten.
    val list = remember(game, cards.isNotEmpty()) { if (onWon != null) null else only ?: fallingWords(Flashcards.chosen()).shuffled().take(SORTED) }
    val card = remember(game, round, cards.isNotEmpty()) { if (list != null) list.getOrNull(round) else fallingWords(Flashcards.chosen()).randomOrNull() }
    val fall = remember { Animatable(0f) }
    var slide by remember { mutableFloatStateOf(0f) }
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var busy by remember(game, round) { mutableStateOf(false) }
    val article = card?.let { germanWord(it).substringBefore(' ') }
    val noun = card?.let { germanWord(it).substringAfter(' ') }.orEmpty()

    LaunchedEffect(game, round) {
        slide = 0f
        while (true) {
            fall.snapTo(0f)
            fall.animateTo(1f, tween(6_000, easing = LinearEasing))
            // With animations off it is down at once; wait here all the same.
            delay(1_500)
        }
    }

    fun put(basket: Int) {
        if (card == null || busy) return
        busy = true
        slide = (basket - 1).toFloat()
        well = BASKETS[basket].first == article
        said = if (well) "Right: $article $noun" else "It is $article $noun"
        if (well) right++ else missed.add(card to BASKETS[basket].first)
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            delay(if (well) 900 else 1_500)
            if (onWon != null && right >= CATCHES) onWon() else round++
        }
    }

    if (!list.isNullOrEmpty() && card == null) return RoundEnd(
        isDark, right, list.size, missed.map { (word, basket) -> Again(germanWord(word), word.front, basket) }, onDone, again = "Another ten", cheers = only == null,
        onMissed = { only = missed.map { it.first }; game++ }
    ) { only = null; game++ }
    val of = list?.size ?: CATCHES
    // The way past a pause has a button that says where it goes.
    PracticePage(
        isDark, if (card == null) "" else if (onWon != null) "$right of $CATCHES" else "${round + 1} of $of", if (of == 0) 0f else (if (onWon != null) right else round) / of.toFloat(),
        if (onWon == null) onDone else null, quick = true, scrolls = false, speaks = false,
        foot = if (onWon != null) ({ OneButton(isDark, "Go back", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone) }) else null
    ) {
        Helper(
            isDark, if (card == null) "No nouns yet. Add some in Deutschly." else said.ifEmpty { "Tap the basket it belongs in" },
            if (said.isEmpty()) mutedColor(isDark) else if (well) successColor(isDark) else warningColor(isDark)
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth
            val tall = maxHeight
            // How high the card is depends on its meaning and the size of the text; it lands on the baskets, not in them.
            var high by remember { mutableIntStateOf(0) }
            val room = (tall - with(LocalDensity.current) { high.toDp() }).coerceAtLeast(0.dp)
            if (card != null) Column(
                Modifier.align(Alignment.TopCenter).offset(x = wide / 3 * slide, y = room * if (busy) 1f else fall.value)
                    .onSizeChanged { high = it.height }.clip(TileShape).background(fieldColor(isDark)).padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LockText(noun, mainTextColor(isDark), 22, HeadingWeight)
                LockText(card.front, mutedColor(isDark), 13, modifier = Modifier.widthIn(max = 160.dp))
            }
        }
        if (card != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BASKETS.forEachIndexed { i, (name, tone) ->
                TapSurface({ put(i) }, Modifier.weight(1f).height(72.dp), shape = TileShape, color = toneColor(isDark, tone).copy(alpha = if (busy && name == article) 0.42f else 0.2f)) {
                    Box(contentAlignment = Alignment.Center) { LockText(name, toneColor(isDark, tone), 22, HeadingWeight) }
                }
            }
        }
    }
}
