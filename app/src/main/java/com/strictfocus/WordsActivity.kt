package com.strictfocus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The words at any time, without a blocked app, or the difficult ones. Opened from the Today page. */
class WordsActivity : ComponentActivity() {
    private var isDark by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readTheme()
        val difficult = intent.getBooleanExtra(DIFFICULT, false)
        val say = intent.getBooleanExtra(SAY, false)
        val game = Game.entries.find { it.name == intent.getStringExtra(GAME) }
        val sentences = intent.getBooleanExtra(SENTENCES, false)
        setContent { StrictFocusTheme(isDark) { if (sentences) SentencesPage(isDark, ::finish) else if (game != null) GameScreen(isDark, game, ::finish) else if (say) SayPage(isDark, ::finish) else if (difficult) DifficultWords(isDark, ::finish) else WordsPage(isDark, onDone = ::finish) } }
    }

    override fun onResume() {
        super.onResume()
        readTheme()
    }

    private fun readTheme() {
        isDark = Look.isDark(this)
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { isDark }
        enableEdgeToEdge(bars, bars)
        paintWindow(isDark)
    }

    companion object {
        private const val DIFFICULT = "difficult"

        private const val SAY = "say"
        private const val GAME = "game"
        private const val SENTENCES = "sentences"

        fun sentences(context: Context): Intent = Intent(context, WordsActivity::class.java).putExtra(SENTENCES, true)

        fun game(context: Context, game: Game): Intent = Intent(context, WordsActivity::class.java).putExtra(GAME, game.name)

        fun intent(context: Context, difficult: Boolean = false, say: Boolean = false): Intent =
            Intent(context, WordsActivity::class.java).putExtra(DIFFICULT, difficult).putExtra(SAY, say)
    }
}

/** The sun crosses the sky while the day's goal comes closer, or the end of the round with [only] some words. */
@Composable
internal fun WordsPage(isDark: Boolean, only: List<String>? = null, onDone: () -> Unit) {
    val round = if (only != null) rememberSaveable(saver = WordRound.Saver) { WordRound(only) } else null
    LaunchedEffect(Unit) { Flashcards.refresh() }
    val goal by Flashcards.goal.collectAsState()
    var done by remember { mutableIntStateOf(Flashcards.today()) }
    var article by remember { mutableStateOf<String?>(null) } // of the word in sight
    var choosing by remember { mutableStateOf(false) }
    val sky = rememberSky(article?.let { articleSky(isDark, it) } ?: skyOf(isDark, Hour.Morning))
    val sun by animateFloatAsState(160f - 140f * (if (round != null) 1f - round.left.size.toFloat() / round.ids.size.coerceAtLeast(1) else done.toFloat() / goal).coerceAtMost(1f), tween(900), label = "sun")
    if (choosing) CardOptions(isDark) { choosing = false }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        CardStage(isDark, sky, sun, onArticle = { article = it }, onCount = { done = it }, just = round, top = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    LockText(if (round != null) "Difficult words" else "Words", mainTextColor(isDark), 17, LabelWeight, align = TextAlign.Start)
                    LockText(if (round != null) "${round.ids.size - round.left.size} of ${round.ids.size}" else cardsToday(done, goal), mutedColor(isDark), 13, align = TextAlign.Start)
                }
                TopIcon(isDark, Lucide.Sliders, "Categories and voice", null) { choosing = true }
            }
        }) { OneButton(isDark, "Done", ButtonKind.Secondary, Modifier.fillMaxWidth(), onClick = onDone) }
    }
}

/** "4 of 10 cards today", and only the number once the goal is reached. */
internal fun cardsToday(done: Int, goal: Int) = if (done < goal) "$done of $goal cards today" else if (done == 1) "1 card today" else "$done cards today"

/** The words that were forgotten again and again, and a round with just those. */
@Composable
internal fun DifficultWords(isDark: Boolean, onDone: () -> Unit) {
    var practising by rememberSaveable { mutableStateOf(false) }
    val all by Flashcards.cards.collectAsState()
    val hidden by Flashcards.hidden.collectAsState()
    val words = remember(all, hidden, practising) { Flashcards.difficult() }
    LaunchedEffect(Unit) { Flashcards.refresh() }
    if (practising) {
        BackHandler { practising = false }
        return WordsPage(isDark, remember { words.map { it.first.id } }) { practising = false }
    }
    DisposableEffect(Unit) {
        Speech.open()
        onDispose {
            Speech.stop()
            Speech.close()
        }
    }
    val problem by Speech.problem.collectAsState()
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(Modifier.fillMaxSize()) {
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                item { SkyHeader(isDark, Hour.Evening, "Difficult words", if (words.isEmpty()) null else if (words.size == 1) "1 word to win back" else "${words.size} words to win back") }
                if (words.isEmpty()) item {
                    EmptyState(isDark, Lucide.CircleCheck, "No difficult words", RULE)
                } else {
                    itemsIndexed(words, key = { _, word -> word.first.id }) { i, (card, state) ->
                        Column(Modifier.padding(horizontal = 22.dp)) {
                            if (i > 0) HorizontalDivider(color = lineColor(isDark))
                            DifficultWord(isDark, card, state)
                        }
                    }
                    item { Box(Modifier.padding(horizontal = 22.dp, vertical = 12.dp)) { Note(isDark, RULE) } }
                }
            }
            TopCover(isDark, list)
            }
            if (problem != null) Box(Modifier.padding(horizontal = 22.dp)) { Note(isDark, problem!!, warningColor(isDark)) }
            Row(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OneButton(isDark, "Done", ButtonKind.Secondary, Modifier.weight(1f), onClick = onDone)
                if (words.isNotEmpty()) OneButton(isDark, "Practise", ButtonKind.Primary, Modifier.weight(1f)) { practising = true }
            }
        }
    }
}

private const val RULE = "A word you forget ${WordPlan.DIFFICULT} times comes here. It leaves when you know it ${WordPlan.DIFFICULT} times in a row."

@Composable
private fun DifficultWord(isDark: Boolean, card: WordCard, state: WordState) = Row(
    Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
) {
    val article = articleOf(card)
    // A rule is "der" for "-ling: der, die or das?"
    val isRule = card.category == "Patterns" && article != null
    val explained = isRule || card.category == "Prepositions"
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        val german = if (isRule) "$article " + card.front.substringBefore(':').trim() else card.back
        Text(inArticleColors(isDark, if (isRule) "Nouns" else card.category, german, true), color = mainTextColor(isDark), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont)
        Note(isDark, (if (explained) card.detail else card.front).let { if (it.isBlank()) "" else "$it · " } + "forgotten ${state.forgot} times")
        if (card.example.isNotBlank()) Note(isDark, card.example, mainTextColor(isDark))
    }
    germanOn(card, back = true)?.let { SpeakButton(isDark, it, article?.let(::articleTone) ?: Tone.Blue, tag = card.id) }
}

/** The part on the Today page that opens them. */
@Composable
internal fun WordsCard(isDark: Boolean, done: Int, goal: Int, ready: Int, next: Long?, difficult: Int, onDifficult: () -> Unit, onSay: () -> Unit = {}, onOpen: () -> Unit) = TimerCard(isDark) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTitle(isDark, "Words", Lucide.Cards, Tone.Purple)
            Note(isDark, cardsToday(done, goal) + ". " + if (ready > 1) "$ready words are ready." else if (ready == 1) "1 word is ready." else next?.let { "The next one comes back ${comesBack(it)}." } ?: "All of them rest.")
        }
        OneButton(isDark, "Practise", ButtonKind.Primary, onClick = onOpen)
    }
    Row(
        Modifier.padding(top = 6.dp).fillMaxWidth().clickable(role = Role.Button, onClick = onDifficult).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.weight(1f)) { RowTitle(isDark, "Difficult words") }
        Note(isDark, if (difficult == 0) "None" else "$difficult")
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSay).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.weight(1f)) { RowTitle(isDark, "Say it aloud") }
        Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    Game.entries.forEach { game ->
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { context.startActivity(WordsActivity.game(context, game)) }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.weight(1f)) { RowTitle(isDark, game.title) }
            Icon(Lucide.ChevronRight, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(18.dp))
        }
    }
}
