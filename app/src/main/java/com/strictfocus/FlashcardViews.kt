package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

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

    LaunchedEffect(hidden, card == null) {
        // Stays on the same word when the words are only read again.
        if (card?.category in hidden) card = null
        while (card == null) {
            card = Flashcards.next()
            wait = Flashcards.nextAt()
            if (card == null) delay(15_000)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Note(isDark, if (done == 1) "1 word today" else "$done words today") }
            OneButton(isDark, "Categories", ButtonKind.Secondary, icon = Lucide.Sliders, small = true, tone = Tone.Purple) { choosing = true }
        }
        Spacer(Modifier.height(8.dp))
        val shown = card
        if (shown == null) Surface(
            Modifier.fillMaxWidth().weight(1f, fill = false), shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark),
            border = androidx.compose.foundation.BorderStroke(1.dp, lineColor(isDark))
        ) {
            EmptyState(
                isDark, Lucide.CircleCheck, "All caught up",
                wait?.let { "The next word comes back in ${formatRemaining((it - System.currentTimeMillis()).coerceAtLeast(0L))}." } ?: "These categories have no words left. Choose others, or add words in Deutschly."
            )
        } else key(shown.id, round) {
            FlipWord(isDark, shown, Modifier.weight(1f, fill = false)) { grade ->
                Flashcards.answer(shown, grade)
                done = Flashcards.today()
                card = Flashcards.next()
                wait = Flashcards.nextAt()
                round++
            }
        }
    }
    if (choosing) CategoriesDialog(isDark) { choosing = false }
}

@Composable
private fun FlipWord(isDark: Boolean, card: WordCard, modifier: Modifier, onAnswer: (Grade) -> Unit) = Column(modifier) {
    val tone = wordTone(card.category)
    var turned by rememberSaveable { mutableStateOf(false) }
    val come = rememberGrow()
    val turn = remember { Animatable(if (turned) 180f else 0f) }
    LaunchedEffect(turned) { turn.animateTo(if (turned) 180f else 0f, tween(420, easing = DaybookEase)) }
    val back = turn.value > 90f
    Surface(
        Modifier.fillMaxWidth().weight(1f, fill = false).height(320.dp).graphicsLayer {
            rotationY = turn.value
            cameraDistance = 16 * density
            alpha = come.value
            translationY = (1f - come.value) * 24.dp.toPx()
        }.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Turn the card") { turned = !turned },
        shape = RoundedCornerShape(16.dp), color = surfaceColor(isDark), border = androidx.compose.foundation.BorderStroke(1.dp, toneLine(isDark, tone))
    ) {
        Column(
            Modifier.fillMaxSize().graphicsLayer { rotationY = if (back) 180f else 0f }.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.clip(CircleShape).background(toneSoft(isDark, tone)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                CardText(card.category, toneColor(isDark, tone), 12, LabelWeight)
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                val text = if (back) card.back else card.front
                CardText(text, mainTextColor(isDark), if (text.length <= 22) 30 else if (text.length <= 60) 22 else 17, HeadingWeight, DisplayFont)
                if (back) {
                    if (card.back != card.front && card.category != "Patterns" && card.category != "Prepositions") {
                        Spacer(Modifier.height(8.dp))
                        CardText(card.front, mutedColor(isDark), 15)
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
            CardText(if (back) "How well did you know it?" else "Tap to see the answer", faintColor(isDark), 12)
        }
    }
    Spacer(Modifier.height(12.dp))
    if (!turned) OneButton(isDark, "Show the answer", ButtonKind.Primary, Modifier.fillMaxWidth().height(52.dp), tone = tone) { turned = true }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val state = remember { Flashcards.stateOf(card) }
        val touch = LocalHapticFeedback.current
        var answered by remember { mutableStateOf(false) }
        Grade.entries.forEach { grade ->
            val color = when (grade) {
                Grade.Hard -> Tone.Red
                Grade.Medium -> Tone.Amber
                Grade.Easy -> Tone.Green
            }
            TapSurface(
                {
                    // Two quick taps are one answer.
                    if (!answered) {
                        answered = true
                        touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAnswer(grade)
                    }
                },
                Modifier.weight(1f).height(52.dp), color = toneColor(isDark, color)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(
                        grade.label, color = onAccentColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont
                    )
                    Text(WordPlan.returns(state, grade), color = onAccentColor(isDark), fontSize = 12.sp, fontFamily = UiFont)
                }
            }
        }
    }
}

/** Like LockText, but never cut off. */
@Composable
private fun CardText(text: String, color: Color, size: Int, weight: FontWeight = FontWeight.Normal, font: FontFamily = UiFont) = Text(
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
    if (all.isEmpty()) Note(
        isDark, when (Flashcards.source()) {
            Flashcards.Source.NoApp -> "Deutschly isn't on this phone. Until it is, you see the timer."
            Flashcards.Source.OldApp -> "Update Deutschly, then open it once. Until then you see the timer."
            else -> "Open Deutschly once, so its words can come here."
        }, warningColor(isDark)
    ) else {
        FieldLabel(isDark, "Categories")
        Categories(isDark)
        Note(isDark, "Hard words come back after ${WordPlan.HARD_MINUTES} minutes, medium ones after a day and easy ones after 4 days. Each time you know a word, it rests longer.")
    }
}
