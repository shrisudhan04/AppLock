package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/* What every practice looks like: a strip of sky with the way of the sun, one large question, and an answer that comes up from below. */

/** How a question went. [yours] is what was answered, null for nothing; [say] is the German to hear. */
internal class Answer(
    val right: Boolean, val correct: AnnotatedString, val yours: AnnotatedString? = null, val why: String? = null, val more: String? = null, val say: String? = null
)

/** Something that was missed, for the end of the round. */
internal class Again(val correct: String, val meaning: String, val yours: String, val say: String? = correct)

/**
 * The page of a practice. [place] says how far the round is, "4 of 10", and [way] the same from 0 to 1 for the sun.
 * With an [answer] the panel takes the place of the [foot]; it [covers] the page where that must not move.
 * What appears for a new [asked] question or its answer can't be tapped for a moment, so a second tap on Next doesn't answer the one after it;
 * a game against the clock is [quick] and doesn't wait.
 */
@Composable
internal fun PracticePage(
    isDark: Boolean, place: String, way: Float, onBack: (() -> Unit)?, question: Any = Unit, asked: Any = question, quick: Boolean = false, scrolls: Boolean = true, speaks: Boolean = true,
    answer: Answer? = null, next: String = "Next", onNext: () -> Unit = {}, covers: Boolean = false,
    foot: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit
) {
    if (speaks) DisposableEffect(Unit) {
        Speech.open()
        onDispose {
            Speech.stop()
            Speech.close()
        }
    }
    var settled by remember(asked, answer != null) { mutableStateOf(quick) }
    LaunchedEffect(asked, answer != null) {
        delay(350)
        settled = true
    }
    val calm = if (settled) Modifier else Modifier.untouched()
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val most = maxHeight * 0.62f
            Column(Modifier.fillMaxSize()) {
                Strip(isDark, place, way, onBack)
                key(question) {
                    val come = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { come.animateTo(1f, tween(260, easing = DaybookEase)) }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().then(calm).then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 10.dp)
                            .graphicsLayer { alpha = come.value; translationX = (1f - come.value) * 24.dp.toPx() },
                        verticalArrangement = Arrangement.spacedBy(12.dp), content = content
                    )
                }
                if (answer != null && !covers) AnswerPanel(isDark, answer, next, calm.heightIn(max = most), onNext)
                else Column(
                    calm.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) { foot?.invoke(this) }
            }
            if (answer != null && covers) AnswerPanel(isDark, answer, next, Modifier.align(Alignment.BottomCenter).then(calm).heightIn(max = most), onNext)
        }
    }
}

/** Takes every touch before anything in it does. */
private fun Modifier.untouched() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

/** Back, the way of the sun, and how far it is. */
@Composable
private fun Strip(isDark: Boolean, place: String, way: Float, onBack: (() -> Unit)?) {
    val sky = skyOf(isDark, Hour.Morning)
    val ground = backgroundColor(isDark)
    val at by animateFloatAsState(way.coerceIn(0f, 1f), tween(700, easing = DaybookEase), label = "way")
    val line = mutedColor(isDark).copy(alpha = 0.3f)
    Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(Brush.verticalGradient(listOf(sky.air, sky.airTo, ground))) }
            .padding(start = if (onBack == null) 22.dp else 10.dp, end = 22.dp, top = statusHeight() + 4.dp, bottom = 12.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onBack != null) OneIconButton(isDark, Lucide.ArrowLeft, "Back", Modifier.size(40.dp), size = 22.dp, tint = mainTextColor(isDark), onClick = onBack)
        Canvas(Modifier.weight(1f).height(20.dp)) {
            val r = 7.dp.toPx()
            val y = size.height / 2
            val x = r + (size.width - 2 * r) * at
            drawLine(line, Offset(r, y), Offset(size.width - r, y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(sky.sun, Offset(r, y), Offset(x, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(sky.sun, r, Offset(x, y))
        }
        if (place.isNotEmpty()) LockText(place, mainTextColor(isDark), 13, LabelWeight)
    }
}

/** What to do, or the other language, small above the question. */
@Composable
internal fun Helper(isDark: Boolean, text: String, color: Color = mutedColor(isDark)) = LockText(text, color, 15, align = TextAlign.Start, lines = 12)

/** The larger the shorter the text is. */
internal fun questionSize(text: String) = if (text.length <= 28) 34 else if (text.length <= 80) 28 else 22

/** The question itself. */
@Composable
internal fun Large(isDark: Boolean, text: AnnotatedString, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) = Text(
    // It is large already: very large letters would push the answers off the page.
    text, modifier.fillMaxWidth(), color = mainTextColor(isDark), fontSize = (questionSize(text.text) * (1.4f / LocalDensity.current.fontScale).coerceAtMost(1f)).sp, lineHeight = 1.35.em, letterSpacing = (-0.01).em,
    fontWeight = HeadingWeight, fontFamily = UiFont, textAlign = align
)

@Composable
internal fun Large(isDark: Boolean, text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) = Large(isDark, AnnotatedString(text), modifier, align)

/** Text in which the letters that are not [shared] stand out, also without color. */
internal fun marked(text: String, shared: (Int) -> Boolean, color: Color): AnnotatedString = buildAnnotatedString {
    text.forEachIndexed { i, c ->
        if (shared(i) || !c.isLetterOrDigit()) append(c)
        else withStyle(SpanStyle(color = color, fontWeight = NumberWeight, textDecoration = TextDecoration.Underline)) { append(c) }
    }
}

/** Comes up when a question is answered and stays until it is read. */
@Composable
private fun AnswerPanel(isDark: Boolean, answer: Answer, next: String, modifier: Modifier, onNext: () -> Unit) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(280, easing = DaybookEase)) }
    val tone = if (answer.right) Tone.Green else Tone.Amber
    val problem by Speech.problem.collectAsState()
    Column(
        modifier.fillMaxWidth().graphicsLayer { translationY = (1f - rise.value) * size.height }
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(toneSoft(isDark, tone))
            .windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (answer.right) Lucide.CircleCheck else Lucide.Lightbulb, contentDescription = null, tint = toneColor(isDark, tone), modifier = Modifier.size(22.dp))
                LockText(
                    if (answer.right) "Right" else if (answer.yours == null) "Here is the answer" else "Not quite", toneColor(isDark, tone), 20, HeadingWeight,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, align = TextAlign.Start
                )
                answer.say?.let { SpeakButton(isDark, it, Tone.Blue) }
            }
            if (!answer.right && answer.yours != null) PanelLine(isDark, "You", answer.yours)
            if (!answer.right) PanelLine(isDark, "Correct", answer.correct)
            answer.why?.let { LockText(it, mainTextColor(isDark), 15, align = TextAlign.Start, lines = 12) }
            answer.more?.let { Note(isDark, it) }
            problem?.let { Note(isDark, it, warningColor(isDark)) }
        }
        OneButton(isDark, next, ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = onNext)
    }
}

@Composable
private fun PanelLine(isDark: Boolean, name: String, text: AnnotatedString) = Text(
    buildAnnotatedString {
        withStyle(SpanStyle(color = mutedColor(isDark))) { append("$name: ") }
        append(text)
    }, color = mainTextColor(isDark), fontSize = 17.sp, lineHeight = 1.35.em, fontFamily = UiFont
)

/** The end of a round: how many were right, and the others to look at again. [onMissed] starts a round with only those. */
@Composable
internal fun RoundEnd(
    isDark: Boolean, right: Int, of: Int, missed: List<Again>, onBack: () -> Unit, text: String? = null, again: String = "Another round",
    cheers: Boolean = true, speaks: Boolean = true, onMissed: (() -> Unit)? = null, onAgain: () -> Unit
) = Box {
    val full = of > 0 && right == of
    PracticePage(isDark, "", if (of == 0) 0f else right / of.toFloat(), onBack, question = "end", speaks = speaks, foot = {
        if (missed.isNotEmpty() && onMissed != null) {
            OneButton(isDark, "Practise ${missed.size} missed", ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = onMissed)
            OneButton(isDark, again, ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onAgain)
        } else OneButton(isDark, again, ButtonKind.Primary, Modifier.fillMaxWidth(), onClick = onAgain)
    }) {
        LockText("$right of $of", mainTextColor(isDark), 48, NumberWeight, modifier = Modifier.semantics { heading() }, align = TextAlign.Start)
        Helper(isDark, text ?: if (full) "All of them right." else if (of == 0) "Nothing answered this time." else "right in this round")
        if (missed.isNotEmpty()) {
            val problem by Speech.problem.collectAsState()
            LockText("Look at these again", mainTextColor(isDark), 17, LabelWeight, modifier = Modifier.padding(top = 10.dp), align = TextAlign.Start)
            problem?.let { Note(isDark, it, warningColor(isDark)) }
            Column {
                missed.forEachIndexed { i, one ->
                    if (i > 0) HorizontalDivider(color = lineColor(isDark))
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            LockText(one.correct, mainTextColor(isDark), 17, LabelWeight, align = TextAlign.Start, lines = 12)
                            if (one.meaning.isNotBlank()) Note(isDark, one.meaning)
                            Note(isDark, if (one.yours.isBlank()) "You didn't know it" else "You: ${one.yours}", warningColor(isDark))
                        }
                        if (speaks) one.say?.let { SpeakButton(isDark, it, Tone.Blue, tag = "again $i") }
                    }
                }
            }
        }
    }
    if (full && cheers) Confetti(isDark, Modifier.matchParentSize())
}
