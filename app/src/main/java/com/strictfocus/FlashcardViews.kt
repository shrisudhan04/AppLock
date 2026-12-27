package com.strictfocus

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Each of the words [ids] once. */
internal class WordRound(val ids: List<String>, left: List<String> = ids) {
    var left by mutableStateOf(left)
        private set

    /** The next word that is still there. */
    fun take(): WordCard? {
        while (left.isNotEmpty()) {
            val id = left.first()
            left = left.drop(1)
            Flashcards.take(id)?.let { return it }
        }
        return null
    }

    fun again() {
        left = ids
    }

    companion object {
        val Saver = listSaver<WordRound, List<String>>({ listOf(ArrayList(it.ids), ArrayList(it.left)) }, { WordRound(it[0], it[1]) })
    }
}

/**
 * The words of the chosen categories, one after another, or [just] those of a round. Every answer decides when that word returns.
 * [onArticle] gets to know the article in sight, [onCount] how many cards were answered today, and [onCard] where the card begins and [onGround] where the plain ground does, both from the top of the screen.
 */
@Composable
internal fun WordDeck(isDark: Boolean, modifier: Modifier, onCard: (Float) -> Unit = {}, onGround: (Float) -> Unit = {}, onArticle: (String?) -> Unit = {}, onCount: (Int) -> Unit = {}, just: WordRound? = null) {
    val hidden by Flashcards.hidden.collectAsState()
    var round by rememberSaveable { mutableIntStateOf(0) }
    var kept by rememberSaveable { mutableStateOf<String?>(null) }
    // Chosen before the first picture, so that no empty card is seen.
    var card by remember { mutableStateOf(Flashcards.chosen().find { it.id == kept } ?: if (just != null) just.take() else Flashcards.next()) }
    kept = card?.id // the same word after the phone was turned
    var wait by remember { mutableStateOf(Flashcards.nextAt()) }
    var done by remember { mutableIntStateOf(Flashcards.today()) }
    var goesOn by remember { mutableStateOf(false) } // more practice while every word rests
    var reached by remember { mutableStateOf(false) }
    var party by remember { mutableStateOf(false) }
    var isBack by remember { mutableStateOf(false) } // came again after Undo
    val undoable by Flashcards.undoable.collectAsState()
    LaunchedEffect(done) { onCount(done) }

    fun take() {
        card = if (just != null) just.take() else Flashcards.next() ?: if (goesOn) Flashcards.more() else null
        wait = Flashcards.nextAt()
    }

    // The speech is ready before the first word is turned.
    DisposableEffect(Unit) {
        Speech.open()
        onDispose {
            Speech.close()
            Flashcards.settle()
        }
    }
    LaunchedEffect(hidden, card == null) {
        // Stays on the same word when the words are only read again.
        if (card?.category in hidden) card = null
        while (card == null) {
            take()
            if (card == null) delay(15_000)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val shown = card
        val panel = party || shown == null
        Box(Modifier.weight(1f).onGloballyPositioned { onCard(it.positionInRoot().y); if (panel) onGround(it.positionInRoot().y + it.size.height) }) {
            if (party) DeckPanel(isDark, Modifier) { roomy -> GoalReached(isDark, roomy, done) { party = false } }
            else if (shown == null && just != null) DeckPanel(isDark, Modifier) { roomy ->
                val known = just.ids.count { id -> Flashcards.cards.value.find { it.id == id }?.let { !Flashcards.stateOf(it).hard } == true }
                EmptyState(
                    isDark, Lucide.CircleCheck, "That's all of them", "You knew $known of ${just.ids.size}.",
                    scene = if (roomy) ({ CardsDone(isDark, Modifier.fillMaxWidth().height(130.dp)) }) else null
                ) {
                    OneButton(isDark, "Once more", ButtonKind.Primary, Modifier.padding(top = 8.dp), icon = Lucide.Repeat) {
                        just.again()
                        take()
                    }
                }
            } else if (shown == null) DeckPanel(isDark, Modifier) { roomy ->
                EmptyState(
                    isDark, Lucide.CircleCheck, "All caught up",
                    wait?.let { "The next word comes back ${comesBack(it)}." } ?: "These categories have no words left. Choose others, or add words in Deutschly.",
                    scene = if (roomy) ({ CardsDone(isDark, Modifier.fillMaxWidth().height(130.dp)) }) else null
                ) {
                    if (wait != null) OneButton(isDark, "Practise more", ButtonKind.Primary, Modifier.padding(top = 8.dp), icon = Lucide.Repeat, tone = Tone.Green) {
                        goesOn = true
                        take()
                    }
                }
            } else key(shown.id, round) {
                FlipWord(isDark, shown!!, isBack, Modifier, onGround, onArticle, onAnswer = { grade ->
                    reached = Flashcards.answer(shown, grade)
                    done = Flashcards.today()
                }) {
                    isBack = false
                    party = reached
                    reached = false
                    take()
                    round++
                }
            }
            // In the corner of the cards, so that nothing moves when it comes and goes.
            if (undoable) OneIconButton(isDark, Lucide.RotateCcw, "Undo", Modifier.align(Alignment.TopEnd).padding(6.dp), tint = mutedColor(isDark)) {
                Flashcards.undo()?.let {
                    card = it
                    done = Flashcards.today()
                    party = false
                    reached = false
                    isBack = true
                    round++
                }
            }
        }
    }
}

/** "in 25 min" on the same day, and then the day. */
internal fun comesBack(at: Long, now: Long = System.currentTimeMillis()): String {
    val midnight = nextMidnight(now)
    val days = ((at - midnight + 43_200_000L) / 86_400_000L).toInt() + 1
    return if (at < midnight) "in ${formatRemaining((at - now).coerceAtLeast(0L))}" else if (days == 1) "tomorrow" else "in $days days"
}

/** What stands in the place of a card. It gets to know whether there is room for a drawing. */
@Composable
private fun DeckPanel(isDark: Boolean, modifier: Modifier, content: @Composable (Boolean) -> Unit) = Surface(
    modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = surfaceColor(isDark)
) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val roomy = maxHeight >= 300.dp
        Box(Modifier.verticalScroll(rememberScrollState())) { content(roomy) }
    }
}

@Composable
private fun GoalReached(isDark: Boolean, roomy: Boolean, done: Int, onOn: () -> Unit) = Box {
    Confetti(isDark, Modifier.matchParentSize())
    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (roomy) {
            Plant(isDark, 1f, Modifier.size(130.dp))
            Spacer(Modifier.height(10.dp))
        }
        CardText("Goal reached", mainTextColor(isDark), 22, HeadingWeight)
        Spacer(Modifier.height(4.dp))
        val streak = remember { Flashcards.streak() }
        CardText("$done cards today" + if (streak > 1) ", and $streak days in a row." else ".", mutedColor(isDark), 15)
        Spacer(Modifier.height(16.dp))
        OneButton(isDark, "Keep going", ButtonKind.Primary, tone = Tone.Green, onClick = onOn)
    }
}

/** Der, die or das: which one is [right], and which was [chosen]; empty for "I don't know". */
private class ArticleQuestion(val right: String, val chosen: String?, val onChoose: (String) -> Unit)

/** How far a card is swiped before it counts: left is hard, up is medium, right is easy. */
private val SWIPE = 96.dp

@Composable
private fun FlipWord(isDark: Boolean, card: WordCard, startsTurned: Boolean, modifier: Modifier, onGround: (Float) -> Unit, onArticle: (String?) -> Unit, onAnswer: (Grade) -> Unit, onGone: () -> Unit) = Column(modifier) {
    val tone = wordTone(card.category)
    val side by Flashcards.first.collectAsState()
    val state = remember { Flashcards.stateOf(card) }
    // Without a German voice such a word is asked in writing, like the others.
    val voice by Speech.state.collectAsState()
    val listens = remember { WordPlan.isStrong(card, state) } && voice != Speech.State.NoGerman
    val faces = remember(side, listens) { if (listens) Faces(card.front, card.back, false) else facesOf(card, side, state) }
    var turned by rememberSaveable { mutableStateOf(startsTurned) }
    // The article is asked before the card turns, but not where the German stands or sounds first, nor again after Undo.
    val wanted = rememberSaveable { Flashcards.askArticle.value && !startsTurned }
    val right = articleOf(card).takeIf { wanted && !listens && !faces.germanFirst }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val open = right != null && chosen == null
    // A wrong article is a forgotten word: that was counted at once, and only the way on is left.
    val wrong by rememberUpdatedState(right != null && chosen != null && chosen != right)
    val come = remember { Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, tween(320, easing = DaybookEase)) }
    val turn = remember { Animatable(if (turned) 180f else 0f) }
    LaunchedEffect(turned) { turn.animateTo(if (turned) 180f else 0f, tween(420, easing = DaybookEase)) }
    val back = turn.value > 90f
    val german = germanOn(card, back || listens, faces.germanFirst)
    // Only with the German in sight, or it would give the answer away.
    val article = articleOf(card).takeIf { if (listens) back else back || faces.germanFirst }
    LaunchedEffect(article) { onArticle(article) }
    val problem by Speech.problem.collectAsState()
    DisposableEffect(Unit) { onDispose { Speech.stop(); onArticle(null) } }
    val saysItself by Flashcards.sayItself.collectAsState()
    LaunchedEffect(german) { if (saysItself && german != null) Speech.say(german, WORD) }

    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val density = LocalDensity.current
    var given by remember { mutableStateOf<Grade?>(null) }
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    var pull by remember { mutableStateOf(Offset.Zero) } // while the finger is on the card
    var felt by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // It counts at once; the card only leaves in its own time. Two quick taps are one answer.
    val give = { grade: Grade ->
        if (given == null) {
            given = grade
            if (!felt) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (!wrong) onAnswer(grade)
            scope.launch {
                val away = tween<Float>(240, easing = DaybookEase)
                when (grade) {
                    Grade.Hard -> x.animateTo(-size.width * 1.4f, away)
                    Grade.Easy -> x.animateTo(size.width * 1.4f, away)
                    Grade.Medium -> y.animateTo(-size.height * 1.3f, away)
                }
                onGone()
            }
        }
    }
    val choose = { article: String ->
        if (chosen == null) {
            touch.performHapticFeedback(if (article == right) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress)
            chosen = article
            if (article != right) onAnswer(Grade.Hard)
            turned = true
        }
    }
    val far = with(density) { SWIPE.toPx() }
    val flick = with(density) { 900.dp.toPx() } // a second
    // What the card is on its way to, and how sure that is.
    val way = { val at = Offset(x.value, y.value) + pull; if (-at.y > abs(at.x)) Grade.Medium else if (at.x > 0f) Grade.Easy else if (at.x < 0f) Grade.Hard else null }
    val sure = { val at = Offset(x.value, y.value) + pull; (maxOf(abs(at.x), -at.y) / far).coerceIn(0f, 1f) }
    // The finger feels the moment it counts.
    LaunchedEffect(Unit) {
        snapshotFlow { pull != Offset.Zero && sure() >= 1f }.collect { counts ->
            if (counts) touch.performHapticFeedback(HapticFeedbackType.LongPress)
            if (given == null) felt = counts
        }
    }
    val letGo: suspend (Orientation, Float) -> Unit = { along, speed ->
        val to = Offset(x.value, y.value) + pull
        x.snapTo(to.x)
        y.snapTo(to.y)
        pull = Offset.Zero
        val at = if (along == Orientation.Vertical) to.y else to.x
        val grade = if (along == Orientation.Vertical) Grade.Medium else if (at > 0) Grade.Easy else Grade.Hard
        if (at != 0f && (abs(at) >= far || (abs(at) >= far / 3 && abs(speed) >= flick && speed > 0 == at > 0))) {
            give(grade)
        } else {
            scope.launch { x.animateTo(0f, tween(260, easing = DaybookEase)) }
            y.animateTo(0f, tween(260, easing = DaybookEase))
        }
    }
    // Down goes nowhere.
    val lift = { by: Float -> pull = pull.copy(y = (pull.y + by).coerceAtMost(-y.value.coerceAtMost(0f))) }
    // A long text scrolls first. Once it is at its end, the next swipe up takes the card along.
    val lifts = remember {
        object : NestedScrollConnection {
            private var scrolled = false

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || pull.y >= 0f || available.y <= 0f) return Offset.Zero
                val down = minOf(available.y, -pull.y)
                lift(down)
                return Offset(0f, down)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || !turned || wrong || given != null) return Offset.Zero
                if (consumed.y != 0f) scrolled = true
                if (scrolled || available.y >= 0f) return Offset.Zero
                lift(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                scrolled = false
                if (pull.y >= 0f) return Velocity.Zero
                scope.launch { letGo(Orientation.Vertical, available.y) }
                return available
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().weight(1f).cardsBelow(isDark).padding(bottom = 10.dp).onSizeChanged { size = it }
    ) {
        val now = remember { System.currentTimeMillis() }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val at = x.value + pull.x
                translationX = at
                translationY = y.value + pull.y + (1f - come.value) * 10.dp.toPx()
                rotationZ = at / size.width.coerceAtLeast(1) * 9f
                val grown = 0.94f + 0.06f * come.value
                scaleX = grown
                scaleY = grown
                alpha = come.value * (1f - abs(y.value) / (size.height * 1.3f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
            // The phone's own "back" swipe starts near the same edge.
            .then(if (turned) Modifier.systemGestureExclusion() else Modifier)
            .draggable(
                rememberDraggableState { pull = pull.copy(x = (pull.x + it).let { to -> if (wrong) to.coerceAtMost(-x.value) else to }) }, Orientation.Horizontal, enabled = turned && given == null,
                onDragStopped = { letGo(Orientation.Horizontal, it) }
            ).draggable(
                rememberDraggableState { if (!wrong) lift(it) }, Orientation.Vertical, enabled = turned && given == null, // or the swipe would count as a tap
                onDragStopped = { letGo(Orientation.Vertical, it) }
            ).nestedScroll(lifts)
        ) {
            WordFace(isDark, card, faces, tone, turn.value, german, article, problem, listens, right?.let { ArticleQuestion(it, chosen, choose) }, { way()?.let { toneFill(isDark, gradeTone(it)) to sure() } }) { if (given == null) turned = !turned }
            val grade by remember { derivedStateOf { way() } }
            grade?.let {
                Box(
                    Modifier.align(if (it == Grade.Easy) Alignment.TopStart else if (it == Grade.Hard) Alignment.TopEnd else Alignment.BottomCenter).padding(14.dp)
                        .graphicsLayer { alpha = sure(); rotationZ = if (it == Grade.Easy) -8f else if (it == Grade.Hard) 8f else 0f }
                        .clip(CircleShape).background(toneFill(isDark, gradeTone(it))).padding(horizontal = 12.dp, vertical = 5.dp)
                ) { CardText("${it.label} · ${WordPlan.returns(state, it, now)}", toneOn(isDark, gradeTone(it)), 15, LabelWeight) }
            }
        }
    }
    // Small words instead of buttons: the arrows say which way to swipe, and a tap does the same.
    val roomy = density.fontScale < 1.5f
    Spacer(Modifier.height(if (size.height > with(density) { 260.dp.toPx() }) 34.dp else 8.dp))
    val today = remember { System.currentTimeMillis() }
    Row(Modifier.fillMaxWidth().onGloballyPositioned { onGround(it.positionInRoot().y) }.heightIn(min = 54.dp).height(IntrinsicSize.Min)) {
        if (open) TapSurface({ choose("") }, Modifier.weight(1f).fillMaxHeight(), shape = CircleShape) {
            Box(contentAlignment = Alignment.Center) { CardText("I don't know", mainTextColor(isDark), 15, LabelWeight) }
        } else if (turned && wrong) TapSurface({ give(Grade.Hard) }, Modifier.weight(1f).fillMaxHeight(), shape = CircleShape) {
            Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CardText("Next word", mainTextColor(isDark), 15, LabelWeight)
                CardText("This one comes back in ${WordPlan.returns(state, Grade.Hard, today)}", mutedColor(isDark), 12)
            }
        } else if (!turned && !listens) TapSurface({ turned = true }, Modifier.weight(1f).fillMaxHeight(), shape = CircleShape) {
            Box(contentAlignment = Alignment.Center) { CardText("Show the answer", mainTextColor(isDark), 15, LabelWeight) }
        } else if (turned) Grade.entries.forEach { grade ->
            TapSurface(
                { give(grade) }, Modifier.weight(if (grade != Grade.Medium) 1f else if (roomy) 1.3f else 1.5f).fillMaxHeight().clearAndSetSemantics {
                    text = AnnotatedString(grade.label)
                    stateDescription = "comes back " + WordPlan.returns(state, grade, today)
                    role = Role.Button
                    onClick { give(grade); true }
                }
            ) {
                Column(
                    Modifier.padding(horizontal = if (roomy) 4.dp else 0.dp), verticalArrangement = if (roomy) Arrangement.Center else Arrangement.Top,
                    horizontalAlignment = if (grade == Grade.Hard) Alignment.Start else if (grade == Grade.Easy) Alignment.End else Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val color = toneColor(isDark, gradeTone(grade))
                        val arrow = @Composable { icon: androidx.compose.ui.graphics.vector.ImageVector -> if (roomy) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(15.dp)) }
                        if (grade == Grade.Hard) arrow(Lucide.ArrowLeft) else if (grade == Grade.Medium) arrow(Lucide.ArrowUp)
                        CardText(grade.label, color, 15, LabelWeight)
                        if (grade == Grade.Easy) arrow(Lucide.ArrowRight)
                    }
                    CardText(WordPlan.returns(state, grade, today), mutedColor(isDark), 12)
                }
            }
        }
    }
}

/** Two more cards look out below the one on top. */
private fun Modifier.cardsBelow(isDark: Boolean) = drawBehind {
    val high = size.height - 10.dp.toPx()
    val round = CornerRadius(28.dp.toPx())
    for (i in 2 downTo 1) {
        val inset = 9.dp.toPx() * i
        val at = Offset(inset, 5.dp.toPx() * i)
        val wide = Size(size.width - inset * 2, high)
        drawRoundRect(surfaceColor(isDark), at, wide, round, alpha = if (i == 2) 0.35f else 0.6f)
    }
}

private fun gradeTone(grade: Grade) = when (grade) {
    Grade.Hard -> Tone.Red
    Grade.Medium -> Tone.Amber
    Grade.Easy -> Tone.Green
}

private val ARTICLE = Regex("\\b(der|die|das)\\b")
internal val FIRST_ARTICLES = Regex("^(der|die|das)(\\s*[/,]\\s*(der|die|das))*\\b")

/** Der is blue, die red and das green, as in Deutschly: in front of a German noun, and wherever a pattern names them. */
internal fun inArticleColors(isDark: Boolean, category: String, text: String, isGerman: Boolean): AnnotatedString = buildAnnotatedString {
    append(text)
    val part = if (category == "Patterns") text else if (category == "Nouns" && isGerman) FIRST_ARTICLES.find(text)?.value.orEmpty() else ""
    ARTICLE.findAll(part).forEach {
        val tone = when (it.value) { "der" -> Tone.Blue; "die" -> Tone.Red; else -> Tone.Green }
        addStyle(SpanStyle(color = toneColor(isDark, tone)), it.range.first, it.range.last + 1)
    }
}

/** The card itself, turned by [angle] degrees. [wash] is the color it takes on while it is swiped, and how much of it. */
@Composable
private fun WordFace(isDark: Boolean, card: WordCard, faces: Faces, tone: Tone, angle: Float, german: String?, article: String?, problem: String?, listens: Boolean, question: ArticleQuestion?, wash: () -> Pair<Color, Float>?, onTurn: () -> Unit) {
    val back = angle > 90f
    Surface(
        Modifier.fillMaxSize().graphicsLayer {
            rotationY = angle
            cameraDistance = 16 * density
            val small = 1f - 0.05f * sin(angle / 180f * PI.toFloat())
            scaleX = small
            scaleY = small
        }.clip(RoundedCornerShape(28.dp)).clickable(enabled = question == null || question.chosen != null, onClickLabel = "Turn the card", onClick = onTurn),
        shape = RoundedCornerShape(28.dp), color = surfaceColor(isDark)
    ) { BoxWithConstraints(Modifier.drawBehind {
        wash()?.let { (color, much) ->
            drawRect(color, alpha = (if (isDark) 0.3f else 0.55f) * much)
        }
    }) {
        // On a small phone the word matters more than what stands around it.
        val short = maxHeight < 230.dp
        val tight = maxHeight < 350.dp
        val roomy = maxHeight >= 290.dp
        val round = if (short) 48.dp else if (tight) 60.dp else 92.dp
        Column(
            Modifier.fillMaxSize().graphicsLayer { rotationY = if (back) 180f else 0f }.padding(horizontal = if (short) 12.dp else 20.dp).padding(top = 34.dp, bottom = if (short) 12.dp else 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            val scroll = rememberScrollState()
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (listens && !back) ListenFace(isDark, german.orEmpty(), if (tight) 72.dp else 108.dp, if (tight) 12.dp else 32.dp, onTurn)
                else key(back) {
                    if (article != null) Box(Modifier.clearAndSetSemantics { }) { ArticleSun(isDark, article, round) } // the word is read with it
                    else if (roomy && !back && question == null) WordSun(isDark, round)
                    if (back && !question?.chosen.isNullOrEmpty()) Verdict(isDark, question!!.chosen!!, question.right)
                    if (article != null || (roomy && !back && question == null)) Spacer(Modifier.height(if (tight) 12.dp else 22.dp))
                    val text = if (back) faces.back else faces.front
                    // The article stands in the circle; what is left is the word, or for a pattern the ending it is about.
                    val rest = if (article != null && back != faces.germanFirst) text.trim().removePrefix(article).trim().ifEmpty { faces.front.substringBefore(':').trim() }
                    else if (question != null && card.category == "Patterns") text.substringBefore(':').trim() // the suns ask the rest
                    else text
                    CardText(
                        inArticleColors(isDark, card.category, rest, back != faces.germanFirst), mainTextColor(isDark), if (rest.length <= (if (short) 12 else 22)) 30 else if (rest.length <= 60) 22 else 17, HeadingWeight,
                        modifier = Modifier.comesUp(if (back) 60 else 0).then(if (rest == text) Modifier else Modifier.clearAndSetSemantics { this.text = AnnotatedString(text) })
                    )
                }
                if (question != null && !back) {
                    Spacer(Modifier.height(if (short) 10.dp else if (tight) 18.dp else 36.dp))
                    val gap = if (short) 10.dp else 14.dp
                    ArticleChoice(isDark, minOf(if (short) 52.dp else if (tight) 64.dp else 84.dp, (this@BoxWithConstraints.maxWidth - 40.dp - gap * 2) / 3), gap, question.chosen, question.onChoose)
                    Spacer(Modifier.height(8.dp)) // room for the one that grows
                }
                if (back) Column(Modifier.comesUp(180), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (card.category != "Patterns" && card.category != "Prepositions") {
                        Spacer(Modifier.height(8.dp))
                        CardText(inArticleColors(isDark, card.category, faces.front, faces.germanFirst), mutedColor(isDark), 15)
                    }
                    if (card.detail.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        CardText(card.detail, mainTextColor(isDark), 13)
                    }
                    if (card.example.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        CardText(card.example, mutedColor(isDark), 13)
                    }
                }
            }
            if (german != null && (back || !listens)) {
                Spacer(Modifier.height(if (short) 8.dp else 20.dp))
                SpeakButton(isDark, german, article?.let(::articleTone) ?: tone)
            }
            if (problem != null) {
                Spacer(Modifier.height(8.dp))
                CardText(problem, warningColor(isDark), 12)
            }
        }
    } }
}

/** Whether the article was right, under its sun. */
@Composable
private fun Verdict(isDark: Boolean, chosen: String, right: String) = Row(
    Modifier.padding(top = 10.dp).comesUp(60).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
) {
    val color = toneColor(isDark, if (chosen == right) Tone.Green else Tone.Red)
    Icon(if (chosen == right) Lucide.Check else Lucide.X, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
    CardText(if (chosen == right) "Right" else "You chose $chosen", color, 13, LabelWeight)
}

/** Asks a word by its sound: only the sun to tap, and the way to the answer. */
@Composable
private fun ListenFace(isDark: Boolean, german: String, sun: Dp, gap: Dp, onShow: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    CardText("What do you hear?", mutedColor(isDark), 15)
    Spacer(Modifier.height(gap))
    ListenButton(isDark, german, sun)
    Spacer(Modifier.height(gap))
    OneButton(isDark, "Show the word", ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = onShow)
}

@Composable
private fun CardText(text: String, color: Color, size: Int, weight: FontWeight = FontWeight.Normal, font: FontFamily = UiFont) =
    CardText(AnnotatedString(text), color, size, weight, font)

/** Like LockText, but never cut off. */
@Composable
private fun CardText(text: AnnotatedString, color: Color, size: Int, weight: FontWeight = FontWeight.Normal, font: FontFamily = UiFont, modifier: Modifier = Modifier) = Text(
    text, modifier, color = color, fontSize = size.sp, lineHeight = 1.35.em, letterSpacing = if (size >= 22) (-0.01).em else 0.em, fontWeight = weight,
    fontFamily = font, textAlign = TextAlign.Center
)

/** Every kind of word has its color. */
private fun wordTone(category: String) = when (category) {
    "Verbs" -> Tone.Orange
    "Patterns" -> Tone.Purple
    "Prepositions" -> Tone.Teal
    "Time" -> Tone.Pink
    "Adverbs" -> Tone.Green
    "Adjectives" -> Tone.Amber
    else -> Tone.Blue
}

/** Which of Deutschly's categories come on the block screen, and the voice that says them. */
@Composable
internal fun CardOptions(isDark: Boolean, onClose: () -> Unit) {
    var voice by remember { mutableStateOf(false) }
    if (voice) return VoiceDialog(isDark, SAMPLE, onClose)
    OneDialog(isDark, "Word cards", onClose, footer = { OneButton(isDark, "Done", ButtonKind.Primary, onClick = onClose) }) {
        SettingLine(isDark, "Voice", "Says the German words.") {
            OneButton(isDark, "Choose", ButtonKind.Secondary, icon = Lucide.AudioLines, small = true) { voice = true }
        }
        HorizontalDivider(color = lineColor(isDark))
        FieldLabel(isDark, "Categories")
        Categories(isDark)
    }
}

private const val SAMPLE = "Guten Tag! Ich lerne Deutsch."

@Composable
private fun Categories(isDark: Boolean) {
    val all by Flashcards.cards.collectAsState()
    val hidden by Flashcards.hidden.collectAsState()
    val counts = remember(all) { all.groupingBy { it.category }.eachCount().toList() }
    Column {
        counts.forEachIndexed { i, (category, count) ->
            if (i > 0) HorizontalDivider(color = lineColor(isDark))
            val on = category !in hidden
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) {
                    if (on && counts.count { it.first !in hidden } == 1) Toasts.show("Keep at least one category.")
                    else Flashcards.hide(if (on) hidden + category else hidden - category)
                },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.weight(1f)) { RowTitle(isDark, category) }
                Note(isDark, if (count == 1) "1 word" else "$count words")
                TickBox(isDark, on)
            }
        }
    }
}

/** The panel on the Settings page. */
@Composable
internal fun FlashcardSettings(isDark: Boolean) {
    val all by Flashcards.cards.collectAsState()
    val on by Flashcards.on.collectAsState()
    LaunchedEffect(Unit) { Flashcards.refresh() }
    SettingLine(isDark, "Show flashcards", "German words from Deutschly when you open a blocked app. When off, you see the timer.") {
        OneSwitch(isDark, on, "Show flashcards") { Flashcards.setOn(it) }
    }
    HorizontalDivider(color = lineColor(isDark))
    var choosing by remember { mutableStateOf(false) }
    SettingLine(isDark, "Voice", "Says the German words when you tap the speaker.") {
        OneButton(isDark, "Choose", ButtonKind.Secondary, icon = Lucide.AudioLines, small = true) { choosing = true }
    }
    if (choosing) VoiceDialog(isDark, SAMPLE) { choosing = false }
    HorizontalDivider(color = lineColor(isDark))
    if (all.isEmpty()) Note(
        isDark, when (Flashcards.source()) {
            Flashcards.Source.NoApp -> "Deutschly isn't on this phone. Until it is, you see the timer."
            Flashcards.Source.OldApp -> "Update Deutschly, then open it once. Until then you see the timer."
            else -> "Open Deutschly once, so its words can come here."
        }, warningColor(isDark)
    ) else {
        val goal by Flashcards.goal.collectAsState()
        val first by Flashcards.first.collectAsState()
        val says by Flashcards.sayItself.collectAsState()
        val asks by Flashcards.askArticle.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(isDark, "Cards a day")
            Segmented(isDark, Flashcards.GOALS.map { Segment(it, "$it") }, goal, fill = true) { Flashcards.setGoal(it) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(isDark, "Shown first")
            Segmented(isDark, FirstSide.entries.map { Segment(it, it.label) }, first, fill = true) { Flashcards.setFirst(it) }
        }
        HorizontalDivider(color = lineColor(isDark))
        SettingLine(isDark, "Pronounce by itself", "Says the German as soon as you see it.") {
            OneSwitch(isDark, says, "Pronounce by itself") { Flashcards.setSayItself(it) }
        }
        HorizontalDivider(color = lineColor(isDark))
        SettingLine(isDark, "Ask for the article", "You choose der, die or das before the card turns. Not when German is shown first.") {
            OneSwitch(isDark, asks, "Ask for the article") { Flashcards.setAskArticle(it) }
        }
        HorizontalDivider(color = lineColor(isDark))
        FieldLabel(isDark, "Categories")
        Categories(isDark)
        Note(isDark, "Hard words come back after ${WordPlan.HARD_MINUTES} minutes, medium ones after a day and easy ones after 4 days. Each time you know a word, it rests longer; one you forgot starts again. At most ${WordPlan.NEW_PER_DAY} new words come each day. Words you have known twice in a row are asked by their sound.")
    }
}
