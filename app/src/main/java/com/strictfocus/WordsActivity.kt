package com.strictfocus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The words at any time, without a blocked app. Opened from the Today page. */
class WordsActivity : ComponentActivity() {
    private var isDark by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readTheme()
        setContent { StrictFocusTheme(isDark) { WordsPage(isDark, ::finish) } }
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
}

/** The sun crosses the sky while the day's goal comes closer. */
@Composable
internal fun WordsPage(isDark: Boolean, onDone: () -> Unit) {
    LaunchedEffect(Unit) { Flashcards.refresh() }
    val goal by Flashcards.goal.collectAsState()
    var done by remember { mutableIntStateOf(Flashcards.today()) }
    var article by remember { mutableStateOf<String?>(null) } // of the word in sight
    var choosing by remember { mutableStateOf(false) }
    val sky = rememberSky(article?.let { articleSky(isDark, it) } ?: skyOf(isDark, Hour.Morning))
    val sun by animateFloatAsState(160f - 140f * (done.toFloat() / goal).coerceAtMost(1f), tween(900), label = "sun")
    if (choosing) CardOptions(isDark) { choosing = false }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        CardStage(isDark, sky, sun, onArticle = { article = it }, onCount = { done = it }, top = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    LockText("Words", mainTextColor(isDark), 17, LabelWeight, align = TextAlign.Start)
                    LockText(cardsToday(done, goal), mutedColor(isDark), 13, align = TextAlign.Start)
                }
                TopIcon(isDark, Lucide.Sliders, "Categories and voice", null) { choosing = true }
            }
        }) { OneButton(isDark, "Done", ButtonKind.Secondary, Modifier.fillMaxWidth(), onClick = onDone) }
    }
}

/** "4 of 10 cards today", and only the number once the goal is reached. */
internal fun cardsToday(done: Int, goal: Int) = if (done < goal) "$done of $goal cards today" else if (done == 1) "1 card today" else "$done cards today"

/** The part on the Today page that opens them. */
@Composable
internal fun WordsCard(isDark: Boolean, done: Int, goal: Int, ready: Int, next: Long?, onOpen: () -> Unit) = TimerCard(isDark) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTitle(isDark, "Words", Lucide.Cards)
            Note(isDark, cardsToday(done, goal) + ". " + if (ready > 1) "$ready words are ready." else if (ready == 1) "1 word is ready." else next?.let { "The next one comes back ${comesBack(it)}." } ?: "All of them rest.")
        }
        OneButton(isDark, "Practise", ButtonKind.Primary, onClick = onOpen)
    }
}
