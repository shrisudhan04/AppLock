package com.strictfocus

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The words of the chosen categories, one after another. Every answer decides when that word returns. */
@Composable
internal fun WordDeck(isDark: Boolean, modifier: Modifier) {
    val hidden by Flashcards.hidden.collectAsState()
    var round by rememberSaveable { mutableIntStateOf(0) }
    var kept by rememberSaveable { mutableStateOf<String?>(null) }
    var card by remember { mutableStateOf(Flashcards.chosen().find { it.id == kept }) }
    kept = card?.id // the same word after the phone was turned
    var wait by remember { mutableStateOf<Long?>(null) }
    var done by remember { mutableIntStateOf(Flashcards.today()) }
    var choosing by remember { mutableStateOf(false) }
    var goesOn by remember { mutableStateOf(false) } // more practice while every word rests
    var reached by remember { mutableStateOf(false) }
    var party by remember { mutableStateOf(false) }
    var isBack by remember { mutableStateOf(false) } // came again after Undo
    val undoable by Flashcards.undoable.collectAsState()

    fun take() {
        card = Flashcards.next() ?: if (goesOn) Flashcards.more() else null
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
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayCount(isDark, done, Modifier.weight(1f))
            if (undoable) OneIconButton(isDark, Lucide.RotateCcw, "Undo", tint = accentTextColor(isDark)) {
                Flashcards.undo()?.let {
                    card = it
                    done = Flashcards.today()
                    party = false
                    reached = false
                    isBack = true
                    round++
                }
            }
            OneButton(isDark, "Categories", ButtonKind.Secondary, icon = Lucide.Sliders, small = true, tone = Tone.Purple) { choosing = true }
        }
        Spacer(Modifier.height(6.dp))
        DayBar(isDark, done)
        Spacer(Modifier.height(10.dp))
        val shown = card
        if (party) DeckPanel(isDark, Tone.Green, Modifier.weight(1f, fill = false)) { roomy -> GoalReached(isDark, roomy, done) { party = false } }
        else if (shown == null) DeckPanel(isDark, null, Modifier.weight(1f, fill = false)) { roomy ->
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
            FlipWord(isDark, shown, isBack, Modifier.weight(1f, fill = false), onAnswer = { grade ->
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
    }
    if (choosing) CategoriesDialog(isDark) { choosing = false }
}

/** "in 25 min" on the same day, and then the day. */
internal fun comesBack(at: Long, now: Long = System.currentTimeMillis()): String {
    val midnight = nextMidnight(now)
    val days = ((at - midnight + 43_200_000L) / 86_400_000L).toInt() + 1
    return if (at < midnight) "in ${formatRemaining((at - now).coerceAtLeast(0L))}" else if (days == 1) "tomorrow" else "in $days days"
}

/** "3 of 10 today", and the days in a row the goal was reached. */
@Composable
private fun DayCount(isDark: Boolean, done: Int, modifier: Modifier) {
    val goal by Flashcards.goal.collectAsState()
    val streak = remember(done) { Flashcards.streak() }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f, fill = false)) { Note(isDark, if (done < goal) "$done of $goal today" else if (done == 1) "1 word today" else "$done words today") }
        if (streak > 0) Row(
            Modifier.pop(streak).semantics(mergeDescendants = true) { contentDescription = if (streak == 1) "Goal reached 1 day in a row" else "Goal reached $streak days in a row" },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Lucide.Flame, contentDescription = null, tint = toneColor(isDark, Tone.Orange), modifier = Modifier.size(16.dp))
            Note(isDark, "$streak", toneColor(isDark, Tone.Orange))
        }
    }
}

@Composable
private fun DayBar(isDark: Boolean, done: Int) {
    val goal by Flashcards.goal.collectAsState()
    val part by animateFloatAsState((done.toFloat() / goal).coerceIn(0f, 1f), tween(500, easing = DaybookEase), label = "day")
    val color by animateColorAsState(toneColor(isDark, if (done >= goal) Tone.Green else Tone.Blue), tween(500), label = "day color")
    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(raisedColor(isDark))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(CircleShape).background(color))
    }
}

/** What stands in the place of a card. It gets to know whether there is room for a drawing. */
@Composable
private fun DeckPanel(isDark: Boolean, tone: Tone?, modifier: Modifier, content: @Composable (Boolean) -> Unit) = Surface(
    modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark),
    border = androidx.compose.foundation.BorderStroke(1.dp, if (tone == null) lineColor(isDark) else toneLine(isDark, tone))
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
        CardText("Goal reached", mainTextColor(isDark), 22, HeadingWeight, DisplayFont)
        Spacer(Modifier.height(4.dp))
        val streak = remember { Flashcards.streak() }
        CardText("$done words today" + if (streak > 1) ", and $streak days in a row." else ".", mutedColor(isDark), 15)
        Spacer(Modifier.height(16.dp))
        OneButton(isDark, "Keep going", ButtonKind.Primary, tone = Tone.Green, onClick = onOn)
    }
}

/** How far a card is swiped before it counts: left is hard, up is medium, right is easy. */
private val SWIPE = 96.dp

@Composable
private fun FlipWord(isDark: Boolean, card: WordCard, startsTurned: Boolean, modifier: Modifier, onAnswer: (Grade) -> Unit, onGone: () -> Unit) = Column(modifier) {
    val tone = wordTone(card.category)
    val side by Flashcards.first.collectAsState()
    val state = remember { Flashcards.stateOf(card) }
    val faces = remember(side) { facesOf(card, side, state) }
    var turned by rememberSaveable { mutableStateOf(startsTurned) }
    val come = remember { Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, tween(320, easing = DaybookEase)) }
    val turn = remember { Animatable(if (turned) 180f else 0f) }
    LaunchedEffect(turned) { turn.animateTo(if (turned) 180f else 0f, tween(420, easing = DaybookEase)) }
    val back = turn.value > 90f
    val german = germanOn(card, back, faces.germanFirst)
    val problem by Speech.problem.collectAsState()
    DisposableEffect(Unit) { onDispose { Speech.stop() } }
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
            onAnswer(grade)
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
            if (grade == Grade.Medium) Flashcards.swipedUp = true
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
                if (source != NestedScrollSource.UserInput || !turned || given != null) return Offset.Zero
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
        Modifier.fillMaxWidth().weight(1f, fill = false).height(480.dp).cardsBelow(isDark).padding(bottom = 10.dp).onSizeChanged { size = it }
    ) {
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
                rememberDraggableState { pull = pull.copy(x = pull.x + it) }, Orientation.Horizontal, enabled = turned && given == null,
                onDragStopped = { letGo(Orientation.Horizontal, it) }
            ).draggable(
                rememberDraggableState { lift(it) }, Orientation.Vertical, enabled = turned && given == null,
                onDragStopped = { letGo(Orientation.Vertical, it) }
            ).nestedScroll(lifts)
        ) {
            WordFace(isDark, card, faces, tone, turn.value, german, problem, { way()?.let { toneColor(isDark, gradeTone(it)) to sure() } }) { if (given == null) turned = !turned }
            val grade by remember { derivedStateOf { way() } }
            grade?.let {
                Box(
                    Modifier.align(if (it == Grade.Easy) Alignment.TopStart else if (it == Grade.Hard) Alignment.TopEnd else Alignment.TopCenter).padding(14.dp)
                        .graphicsLayer { alpha = sure(); rotationZ = if (it == Grade.Easy) -8f else if (it == Grade.Hard) 8f else 0f }
                        .clip(RoundedCornerShape(6.dp)).background(toneColor(isDark, gradeTone(it))).padding(horizontal = 12.dp, vertical = 5.dp)
                ) { CardText(it.label, onAccentColor(isDark), 15, LabelWeight) }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    if (!turned) OneButton(isDark, "Show the answer", ButtonKind.Primary, Modifier.fillMaxWidth().height(52.dp), tone = tone) { turned = true }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val now = remember { System.currentTimeMillis() }
        Grade.entries.forEachIndexed { i, grade ->
            val rise = remember { Animatable(0f) }
            LaunchedEffect(Unit) { rise.animateTo(1f, tween(260, i * 50, DaybookEase)) }
            TapSurface(
                { give(grade) },
                Modifier.weight(1f).height(52.dp).graphicsLayer {
                    translationY = (1f - rise.value) * 12.dp.toPx()
                    alpha = 0.4f + 0.6f * rise.value
                }, color = toneColor(isDark, gradeTone(grade))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(
                        grade.label, color = onAccentColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont
                    )
                    Text(WordPlan.returns(state, grade, now), color = onAccentColor(isDark), fontSize = 12.sp, fontFamily = UiFont)
                }
            }
        }
    }
}

/** Two more cards look out below the one on top. */
private fun Modifier.cardsBelow(isDark: Boolean) = drawBehind {
    val high = size.height - 10.dp.toPx()
    val round = CornerRadius(16.dp.toPx())
    for (i in 2 downTo 1) {
        val inset = 9.dp.toPx() * i
        val at = Offset(inset, 5.dp.toPx() * i)
        val wide = Size(size.width - inset * 2, high)
        drawRoundRect(if (i == 2) raisedColor(isDark) else surfaceColor(isDark), at, wide, round)
        drawRoundRect(lineColor(isDark), at, wide, round, Stroke(1.dp.toPx()))
    }
}

private fun gradeTone(grade: Grade) = when (grade) {
    Grade.Hard -> Tone.Red
    Grade.Medium -> Tone.Amber
    Grade.Easy -> Tone.Green
}

private val ARTICLE = Regex("\\b(der|die|das)\\b")
private val FIRST_ARTICLES = Regex("^(der|die|das)(\\s*[/,]\\s*(der|die|das))*\\b")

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
private fun WordFace(isDark: Boolean, card: WordCard, faces: Faces, tone: Tone, angle: Float, german: String?, problem: String?, wash: () -> Pair<Color, Float>?, onTurn: () -> Unit) {
    val back = angle > 90f
    Surface(
        Modifier.fillMaxSize().graphicsLayer {
            rotationY = angle
            cameraDistance = 16 * density
            val small = 1f - 0.05f * sin(angle / 180f * PI.toFloat())
            scaleX = small
            scaleY = small
        }.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Turn the card", onClick = onTurn),
        shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = androidx.compose.foundation.BorderStroke(1.dp, toneLine(isDark, tone))
    ) { BoxWithConstraints(Modifier.drawBehind {
        wash()?.let { (color, much) ->
            drawRect(color, alpha = 0.2f * much)
            drawRoundRect(color, cornerRadius = CornerRadius(16.dp.toPx()), style = Stroke(5.dp.toPx()), alpha = much)
        }
    }) {
        // On a small phone the word matters more than what stands around it.
        val short = maxHeight < 230.dp
        val roomy = maxHeight >= 290.dp
        val drawing = if (maxHeight >= 400.dp) 124.dp else 84.dp
        Column(
            Modifier.fillMaxSize().graphicsLayer { rotationY = if (back) 180f else 0f }.padding(if (short) 12.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!short) Box(Modifier.clip(CircleShape).background(toneSoft(isDark, tone)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                CardText(card.category, toneColor(isDark, tone), 12, LabelWeight)
            }
            val scroll = rememberScrollState()
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                if (roomy && !back) {
                    WordScene(isDark, card, Modifier.fillMaxWidth().height(drawing))
                    Spacer(Modifier.height(18.dp))
                }
                val text = if (back) faces.back else faces.front
                CardText(inArticleColors(isDark, card.category, text, back != faces.germanFirst), mainTextColor(isDark), if (text.length <= (if (short) 12 else 22)) 30 else if (text.length <= 60) 22 else 17, HeadingWeight, DisplayFont)
                if (back) {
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
            if (german != null) {
                Spacer(Modifier.height(8.dp))
                PronounceRow(isDark, german, tone)
                if (!short) Spacer(Modifier.height(8.dp))
            }
            val hint = remember { if (Flashcards.swipedUp) "How well did you know it?" else "Swipe left for hard, up for medium, right for easy" }
            if (!short || problem != null) CardText(
                problem ?: if (back) hint else "Tap to see the answer", if (problem != null) warningColor(isDark) else faintColor(isDark), 12
            )
        }
    } }
}

@Composable
private fun CardText(text: String, color: Color, size: Int, weight: FontWeight = FontWeight.Normal, font: FontFamily = UiFont) =
    CardText(AnnotatedString(text), color, size, weight, font)

/** Like LockText, but never cut off. */
@Composable
private fun CardText(text: AnnotatedString, color: Color, size: Int, weight: FontWeight = FontWeight.Normal, font: FontFamily = UiFont) = Text(
    text, color = color, fontSize = size.sp, lineHeight = 1.35.em, letterSpacing = if (size >= 22) (-0.01).em else 0.em, fontWeight = weight,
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

/** Which of Deutschly's categories come on the block screen. */
@Composable
internal fun CategoriesDialog(isDark: Boolean, onClose: () -> Unit) {
    OneDialog(isDark, "Categories", onClose, footer = { OneButton(isDark, "Done", ButtonKind.Primary, onClick = onClose) }) { Categories(isDark) }
}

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
                CompositionLocalProvider(LocalTone provides wordTone(category)) { TickBox(isDark, on) }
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
    SettingLine(isDark, "Voice", "Says the German words when you tap Pronounce.") {
        OneButton(isDark, "Choose", ButtonKind.Secondary, icon = Lucide.AudioLines, small = true) { choosing = true }
    }
    if (choosing) VoiceDialog(isDark, "Guten Tag! Ich lerne Deutsch.") { choosing = false }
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
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldLabel(isDark, "Words a day")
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
        FieldLabel(isDark, "Categories")
        Categories(isDark)
        Note(isDark, "Hard words come back after ${WordPlan.HARD_MINUTES} minutes, medium ones after a day and easy ones after 4 days. Each time you know a word, it rests longer.")
    }
}
