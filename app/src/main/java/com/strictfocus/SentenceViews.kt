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
    var practising by rememberSaveable { mutableStateOf<PracticeMode?>(null) }
    practising?.let { mode ->
        BackHandler { practising = null }
        return SentencePractice(isDark, mode) { practising = null }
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

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Xlsx.TYPE)) { file ->
        if (file != null) scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(file, "wt")!!.use { it.write(Xlsx.export(Sentences.all.value)) } }.isSuccess
            }
            if (done) Toasts.show("${count(Sentences.all.value.size, "sentence")} saved.") else Toasts.show("Could not save the sentences.", isError = true)
        }
    }

    val shownAt = remember { android.os.SystemClock.uptimeMillis() }
    CompositionLocalProvider(LocalPageShownAt provides shownAt) { Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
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
                                    PracticeMode.entries.filter { it != PracticeMode.Difficult }.forEach { mode ->
                                        PracticeTile(isDark, mode, total > difficult, Modifier.slideIn(mode.ordinal)) { practising = mode }
                                    }
                                    if (difficult > 0) OneButton(isDark, "Difficult sentences ($difficult)", ButtonKind.Secondary, Modifier.fillMaxWidth()) { practising = PracticeMode.Difficult }
                                }
                                OneButton(isDark, "Import Excel", if (all.isEmpty()) ButtonKind.Primary else ButtonKind.Secondary, Modifier.fillMaxWidth()) {
                                    runCatching { open.launch(arrayOf(Xlsx.TYPE, "application/octet-stream")) }
                                        .onFailure { Toasts.show("This phone has no app to choose files.", isError = true) }
                                }
                                if (all.isNotEmpty()) OneButton(isDark, "Export Excel", ButtonKind.Secondary, Modifier.fillMaxWidth()) {
                                    runCatching { export.launch("Fokus-my-sentences.xlsx") }
                                        .onFailure { Toasts.show("This phone has no app to save files.", isError = true) }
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
    } }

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
