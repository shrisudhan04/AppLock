package com.strictfocus

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun count(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

/** The part on the Today page that opens the sentences. */
@Composable
internal fun SentencesCard(isDark: Boolean, total: Int, seen: Int, onOpen: () -> Unit) = TimerCard(isDark) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTitle(isDark, "Sentences", Lucide.Quote, Tone.Teal)
            Note(isDark, if (total == 0) "Bring your own from an Excel file." else "$seen of $total seen.")
        }
        OneButton(isDark, "Open", ButtonKind.Primary, onClick = onOpen)
    }
}

/** The list, the categories, the Excel file in and the template out, and from here the practice. */
@Composable
internal fun SentencesPage(isDark: Boolean, onDone: () -> Unit) {
    var practising by rememberSaveable { mutableStateOf<Boolean?>(null) } // true: the difficult ones
    practising?.let { difficult ->
        BackHandler { practising = null }
        return SentencePractice(isDark, difficult) { practising = null }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by Sentences.all.collectAsState()
    val changed by Sentences.changed.collectAsState()
    var found by remember { mutableStateOf<SentenceImport?>(null) }
    var removing by remember { mutableStateOf(false) }
    val categories = remember(all) { all.groupingBy { it.category }.eachCount().toSortedMap(String.CASE_INSENSITIVE_ORDER).toList() }
    val off = remember(changed) { Sentences.off }
    val total = remember(all, changed) { Sentences.chosen().size }
    val seen = remember(all, changed) { Sentences.seen() }
    val difficult = remember(all, changed) { Sentences.difficult().size }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) scope.launch {
            found = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(file)!!.use { Xlsx.read(it) } }.getOrNull()
            }?.let { (rows, incomplete) -> Sentences.sort(rows, incomplete) }
            if (found == null) Toasts.show("That file has no German and English columns.", isError = true)
        }
    }
    val template = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Xlsx.TYPE)) { file ->
        if (file != null) scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(file, "wt")!!.use { it.write(Xlsx.template()) } }.isSuccess
            }
            if (done) Toasts.show("The template is saved.") else Toasts.show("Could not save the template.", isError = true)
        }
    }

    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                val list = rememberLazyListState()
                Box(Modifier.weight(1f)) {
                    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                        item {
                            SkyHeader(isDark, Hour.Morning, "Sentences", if (all.isEmpty()) null else "$seen of $total seen" + if (Sentences.round > 1) ", round ${Sentences.round}" else "")
                        }
                        item {
                            Column(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (all.isEmpty()) Note(isDark, "Get the template, fill in your sentences in Excel, then import the file.")
                                else {
                                    OneButton(isDark, "Practise", ButtonKind.Primary, Modifier.fillMaxWidth(), enabled = total > difficult) { practising = false }
                                    if (difficult > 0) OneButton(isDark, "Difficult sentences ($difficult)", ButtonKind.Secondary, Modifier.fillMaxWidth()) { practising = true }
                                }
                                OneButton(isDark, "Import Excel", if (all.isEmpty()) ButtonKind.Primary else ButtonKind.Secondary, Modifier.fillMaxWidth()) {
                                    runCatching { open.launch(arrayOf(Xlsx.TYPE, "application/octet-stream")) }
                                        .onFailure { Toasts.show("This phone has no app to choose files.", isError = true) }
                                }
                                OneButton(isDark, "Get the template", ButtonKind.Secondary, Modifier.fillMaxWidth()) {
                                    runCatching { template.launch("Fokus-sentences.xlsx") }
                                        .onFailure { Toasts.show("This phone has no app to save files.", isError = true) }
                                }
                            }
                        }
                        items(categories, key = { it.first }) { (category, size) ->
                            Column(Modifier.padding(horizontal = 22.dp)) {
                                HorizontalDivider(color = lineColor(isDark))
                                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        LockText(category, mainTextColor(isDark), 15, LabelWeight, align = TextAlign.Start)
                                        Note(isDark, count(size, "sentence"))
                                    }
                                    OneSwitch(isDark, category !in off, category) { Sentences.show(category, it) }
                                }
                            }
                        }
                        if (all.isNotEmpty()) item {
                            Box(Modifier.padding(horizontal = 22.dp, vertical = 8.dp)) {
                                OneButton(isDark, "Remove all sentences", ButtonKind.Ghost, tone = Tone.Red) { removing = true }
                            }
                        }
                    }
                    TopCover(isDark, list)
                }
                OneButton(
                    isDark, "Done", ButtonKind.Secondary,
                    Modifier.windowInsetsPadding(WindowInsets.navigationBars).fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 18.dp), onClick = onDone
                )
            }
            ToastHost(isDark, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
        }
    }

    found?.let { file ->
        OneDialog(isDark, "Import sentences?", { found = null }, footer = {
            OneButton(isDark, "Cancel", ButtonKind.Ghost) { found = null }
            OneButton(isDark, "Import", ButtonKind.Primary, enabled = file.new.isNotEmpty()) {
                found = null
                runCatching { Sentences.add(file.new) }
                    .onSuccess { Toasts.show("${count(file.new.size, "sentence")} added.") }
                    .onFailure { Toasts.show("Could not save the sentences.", isError = true) }
            }
        }) {
            Note(isDark, "${file.new.size} new", mainTextColor(isDark))
            Note(isDark, "${file.known} already there or twice in the file, skipped")
            Note(isDark, "${file.incomplete} without German or English, skipped")
        }
    }
    if (removing) OneDialog(isDark, "Remove all sentences?", { removing = false }, footer = {
        OneButton(isDark, "Cancel", ButtonKind.Ghost) { removing = false }
        OneButton(isDark, "Remove", ButtonKind.Danger) {
            removing = false
            Sentences.removeAll()
        }
    }) { Note(isDark, "All ${count(all.size, "sentence")} and your progress are deleted. This can't be undone.") }
}

/** One word of an answer, coloured by how it did. */
@Composable
private fun WordMark(isDark: Boolean, word: String, tone: Tone, said: String) =
    Box(
        Modifier.clip(ButtonShape).background(toneFill(isDark, tone)).heightIn(min = 44.dp).semantics(mergeDescendants = true) { stateDescription = said }.padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) { LockText(word, toneOn(isDark, tone), 15, LabelWeight) }

/** The English sentence is shown; the German words are tapped into order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SentencePractice(isDark: Boolean, difficult: Boolean, onDone: () -> Unit) {
    var turn by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<String?>(null) }
    val sentence = remember(turn) { if (difficult) Sentences.nextDifficult(last) else Sentences.next(last) }
    // An end mark would give the last word away.
    val words = remember(turn) { sentence?.german?.trim()?.trimEnd('.', '!', '?', ' ')?.split(Regex("\\s+")).orEmpty() }
    val tiles = remember(turn) { words.indices.shuffled() }
    val built = remember(turn) { mutableStateListOf<Int>() }
    var right by remember(turn) { mutableStateOf<Boolean?>(null) } // null until answered
    val context = LocalContext.current
    fun answer(value: Boolean) {
        val asked = sentence ?: return
        if (right != null) return
        right = value
        Sentences.answer(asked, value)
        if (value) Cheer.play(context)
    }
    // The same word twice may stand either way round.
    fun tap(i: Int) {
        built.add(i)
        if (built.size == words.size) answer(built.map { words[it] } == words)
    }
    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        Column(
            Modifier.fillMaxSize().padding(top = statusHeight() + 22.dp).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LockText(if (difficult) "Difficult sentences" else "Sentences", mainTextColor(isDark), 26, NumberWeight, align = TextAlign.Start)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sentence == null) Note(isDark, if (difficult) "No difficult sentences left." else "Nothing to practise. Switch a category on or import sentences.")
                else {
                    Note(isDark, listOf(sentence.category, sentence.level).filter { it.isNotBlank() }.joinToString(" · "))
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
                        LockText(if (right == true) "Right!" else "Not quite. The correct sentence:", if (right == true) successColor(isDark) else warningColor(isDark), 17, HeadingWeight, align = TextAlign.Start)
                        if (right == false) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Green where the answer had something else or nothing.
                            words.forEachIndexed { at, word -> WordMark(isDark, word, if (at in missed) Tone.Green else Tone.Gray, if (at in missed) "the correct word here" else "") }
                        }
                        if (sentence.note.isNotBlank()) Note(isDark, sentence.note)
                        if (right == false && Sentences.state(sentence.id).difficult && !difficult) Note(isDark, "Missed ${SentencePlan.DIFFICULT} times: it moves to your difficult sentences.")
                    }
                }
            }
            if (sentence != null) {
                if (right == null) OneButton(isDark, "I don't know", ButtonKind.Secondary, Modifier.fillMaxWidth()) { answer(false) }
                else OneButton(isDark, "Next sentence", ButtonKind.Primary, Modifier.fillMaxWidth()) { last = sentence.id; turn++ }
            }
            OneButton(isDark, "Done", ButtonKind.Ghost, Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}
