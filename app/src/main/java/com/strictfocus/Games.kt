package com.strictfocus

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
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
private fun GamePage(isDark: Boolean, title: String, line: String, onDone: () -> Unit, done: String = "Done", content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(
            Modifier.fillMaxSize().padding(top = statusHeight() + 22.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LockText(title, mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start)
            LockText(line, mutedColor(isDark), 15, align = TextAlign.Start)
            Column(Modifier.weight(1f).fillMaxWidth(), content = content)
            OneButton(isDark, done, ButtonKind.Secondary, Modifier.fillMaxWidth(), onClick = onDone)
        }
    }

@Composable
internal fun GameScreen(isDark: Boolean, game: Game, onDone: () -> Unit) = when (game) {
    Game.Match -> WordMatch(isDark, onDone)
    Game.Sentence -> SentenceBuilder(isDark, onDone)
    Game.Falling -> FallingWords(isDark, onDone = onDone)
    Game.Sort -> ArticleSort(isDark, onDone)
}

private const val SORTED = 10

/** A woven basket with its article on it; the words sorted into it peek out at the top, the newest in front. */
@Composable
private fun Basket(isDark: Boolean, name: String, tone: Tone, words: List<String>, modifier: Modifier, onClick: () -> Unit) {
    val ink = toneColor(isDark, tone)
    val hop = remember { Animatable(1f) }
    LaunchedEffect(words.size) {
        if (words.isEmpty()) return@LaunchedEffect
        hop.snapTo(1.08f)
        hop.animateTo(1f, tween(320, easing = DaybookEase))
    }
    TapSurface(onClick, modifier.graphicsLayer { scaleX = hop.value; scaleY = hop.value }, shape = TileShape) {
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
                    drawPath(body, ink.copy(alpha = 0.16f))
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

/** Nouns are dragged into the der, die or das basket; a tap on a basket does the same. */
@Composable
internal fun ArticleSort(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    val words = remember(round, cards.isNotEmpty()) { fallingWords(Flashcards.chosen()).shuffled().take(SORTED) }
    var at by remember(words) { mutableIntStateOf(0) }
    var right by remember(words) { mutableIntStateOf(0) }
    var picked by remember(words, at) { mutableStateOf<Int?>(null) }
    val filled = remember(words) { List(3) { mutableStateListOf<String>() } }
    val move = remember(words, at) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val grow = remember(words, at) { Animatable(0f) }
    LaunchedEffect(grow) { grow.animateTo(1f, tween(260, easing = DaybookEase)) }
    val baskets = remember { mutableStateMapOf<Int, Rect>() }
    var home by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val context = LocalContext.current
    val card = words.getOrNull(at)
    val article = card?.let { germanWord(it).substringBefore(' ') }
    val noun = card?.let { germanWord(it).substringAfter(' ') }.orEmpty()
    val names = listOf("der" to Tone.Blue, "die" to Tone.Red, "das" to Tone.Green)

    fun put(basket: Int) {
        if (card == null || picked != null) return
        picked = basket
        val good = names[basket].first == article
        if (good) { right++; filled[basket].add(noun); Cheer.play(context) }
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            // Into its basket, also when the answer was wrong: there it can be seen where it was put.
            baskets[basket]?.let { move.animateTo(it.center - home, tween(260, easing = DaybookEase)) }
            delay(if (good) 450L else 1_600L)
            at++
        }
    }

    val over = words.isNotEmpty() && card == null
    GamePage(
        isDark, "Article sort",
        if (words.isEmpty()) "No nouns yet. Add some in Deutschly." else if (over) "All sorted." else "${at + 1} of ${words.size} · drag it into its basket", onDone
    ) {
        // Above the baskets, so the word goes over them.
        Box(Modifier.weight(1f).fillMaxWidth().zIndex(1f).onGloballyPositioned { home = it.boundsInRoot().center }, contentAlignment = Alignment.Center) {
            if (card != null) {
                Box(
                    Modifier.offset { IntOffset(move.value.x.toInt(), move.value.y.toInt()) }
                        .graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                        .pointerInput(words, at) {
                            detectDragGestures(onDragEnd = {
                                val here = home + move.value
                                val basket = baskets.entries.find { it.value.inflate(20.dp.toPx()).contains(here) }?.key
                                if (basket != null) put(basket) else scope.launch { move.animateTo(Offset.Zero, tween(220)) }
                            }) { change, amount ->
                                change.consume()
                                if (picked == null) scope.launch { move.snapTo(move.value + amount) }
                            }
                        }.clip(TileShape).background(fieldColor(isDark))
                ) { LockText(noun, mainTextColor(isDark), 22, HeadingWeight, modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) }
            }
            if (over) {
                LockText("$right of ${words.size}", mainTextColor(isDark), 40, NumberWeight)
                if (right == words.size) Confetti(isDark, Modifier.matchParentSize())
            }
        }
        val good = picked?.let { names[it].first == article }
        LockText(
            when (good) { true -> "Right: $article $noun"; false -> "It is $article $noun"; null -> " " },
            if (good == false) warningColor(isDark) else successColor(isDark), 17, HeadingWeight, modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            names.forEachIndexed { i, (name, tone) ->
                Basket(isDark, name, tone, filled[i], Modifier.weight(1f).onGloballyPositioned { baskets[i] = it.boundsInRoot() }) { put(i) }
            }
        }
        if (over) OneButton(isDark, "Another ten", ButtonKind.Primary, Modifier.fillMaxWidth()) { round++ }
    }
}

/** Lines are drawn from a German word to what it means. */
@Composable
internal fun WordMatch(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    val words = remember(round, cards.isNotEmpty()) { matchWords(Flashcards.chosen()) }
    val meanings = remember(words) { words.shuffled() }
    val joined = remember(words) { mutableStateListOf<String>() }
    var from by remember(words) { mutableStateOf<Int?>(null) }
    var to by remember { mutableStateOf(Offset.Zero) }
    var wrong by remember(words) { mutableStateOf(false) }
    val left = remember { mutableStateMapOf<Int, androidx.compose.ui.geometry.Rect>() }
    val right = remember { mutableStateMapOf<Int, androidx.compose.ui.geometry.Rect>() }
    val touch = LocalHapticFeedback.current
    val line = sunColor(isDark)
    val over = words.isNotEmpty() && joined.size == words.size
    GamePage(isDark, "Word match", if (words.isEmpty()) "No words yet. Add some in Deutschly." else if (over) "All joined." else if (wrong) "Not that one. Try again." else "Draw a line from each German word to its meaning.", onDone) {
        Box(Modifier.weight(1f).fillMaxWidth().drawBehind {
            words.forEachIndexed { i, card ->
                if (card.id !in joined) return@forEachIndexed
                val a = left[i] ?: return@forEachIndexed
                val b = right[meanings.indexOf(card)] ?: return@forEachIndexed
                drawLine(line, a.centerRight, b.centerLeft, 6.dp.toPx(), StrokeCap.Round)
            }
            from?.let { i -> left[i]?.let { drawLine(line, it.centerRight, to, 6.dp.toPx(), StrokeCap.Round) } }
        }.pointerInput(words) {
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
                                Modifier.fillMaxWidth(if (side == 0) 0.4f else 0.66f).onGloballyPositioned {
                                    places[i] = it.boundsInParent().translate(it.parentLayoutCoordinates?.positionInParent() ?: Offset.Zero)
                                },
                                shape = TileShape, color = if (done) toneColor(isDark, Tone.Green).copy(alpha = 0.18f) else fieldColor(isDark)
                            ) { Box(Modifier.padding(10.dp).heightIn(min = 36.dp), Alignment.Center) { LockText(text, mainTextColor(isDark), 13, LabelWeight) } }
                        }
                    }
                }
            }
        }
        if (over) OneButton(isDark, "Four more", ButtonKind.Primary, Modifier.fillMaxWidth()) { round++ }
    }
}

/** The words of an example are tapped into the right order. */
@Composable
internal fun SentenceBuilder(isDark: Boolean, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    val card = remember(round, cards.isNotEmpty()) { Flashcards.chosen().filter { sentenceOf(it) != null }.randomOrNull() }
    val words = remember(card, round) { card?.let(::sentenceOf).orEmpty() }
    val tiles = remember(words, round) { words.indices.shuffled() }
    val built = remember(words, round) { mutableStateListOf<Int>() }
    val full = words.isNotEmpty() && built.size == words.size
    // The same word twice may stand either way round.
    val right = full && built.map { words[it] } == words
    GamePage(isDark, "Build a sentence", if (card == null) "No example sentences yet. Add some in Deutschly." else "Tap the words in order. The word: ${germanWord(card)} (${card.front})", onDone) {
        @OptIn(ExperimentalLayoutApi::class)
        @Composable
        fun tileRow(list: List<Int>, onTap: (Int) -> Unit) = FlowRow(
            Modifier.fillMaxWidth().heightIn(min = 104.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { list.forEach { i -> OneButton(isDark, words[i], ButtonKind.Secondary) { onTap(i) } } }

        // Long sentences in large text scroll; the button stays in sight.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(12.dp))
            tileRow(built) { built.remove(it) }
            androidx.compose.material3.HorizontalDivider(color = lineColor(isDark))
            Spacer(Modifier.height(12.dp))
            tileRow(tiles.filter { it !in built }) { built.add(it) }
            if (full) LockText(if (right) "Right!" else "Not yet. Tap a word to take it back.", if (right) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, modifier = Modifier.fillMaxWidth())
        }
        if (card != null) OneButton(isDark, if (right) "Next sentence" else "Another one", ButtonKind.Primary, Modifier.fillMaxWidth()) { round++ }
    }
}

private const val CATCHES = 3

/** A noun falls; it goes into the der, die or das basket. With [onWon] it is the way past a pause: so many right ones. */
@Composable
internal fun FallingWords(isDark: Boolean, onWon: (() -> Unit)? = null, onDone: () -> Unit) {
    val cards by Flashcards.cards.collectAsState()
    var round by remember { mutableIntStateOf(0) }
    var right by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf("") }
    val card = remember(round, cards.isNotEmpty()) { fallingWords(Flashcards.chosen()).randomOrNull() }
    val fall = remember { Animatable(0f) }
    var slide by remember { mutableFloatStateOf(0f) }
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var busy by remember(round) { mutableStateOf(false) }
    val article = card?.let { germanWord(it).substringBefore(' ') }
    val noun = card?.let { germanWord(it).substringAfter(' ') }.orEmpty()

    LaunchedEffect(round) {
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
        val good = listOf("der", "die", "das")[basket] == article
        said = if (good) "Right: $article $noun" else "It is $article $noun"
        if (good) right++
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            delay(900)
            if (onWon != null && right >= CATCHES) onWon() else round++
        }
    }

    GamePage(
        isDark, "Falling words",
        if (card == null) "No nouns yet. Add some in Deutschly." else said.ifEmpty { "Tap the basket it belongs in." } + if (onWon != null) " · $right of $CATCHES" else " · $right right",
        onDone, if (onWon != null) "Go back" else "Done"
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth
            val tall = maxHeight
            if (card != null) Surface(
                Modifier.align(Alignment.TopCenter).offset(x = wide / 3 * slide, y = (tall - 56.dp) * if (busy) 1f else fall.value),
                shape = TileShape, color = fieldColor(isDark)
            ) { LockText(noun, mainTextColor(isDark), 22, HeadingWeight, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("der" to Tone.Blue, "die" to Tone.Red, "das" to Tone.Green).forEachIndexed { i, (name, tone) ->
                TapSurface({ put(i) }, Modifier.weight(1f).height(72.dp), shape = TileShape, color = toneColor(isDark, tone).copy(alpha = 0.2f)) {
                    Box(contentAlignment = Alignment.Center) { LockText(name, toneColor(isDark, tone), 22, HeadingWeight) }
                }
            }
        }
    }
}
