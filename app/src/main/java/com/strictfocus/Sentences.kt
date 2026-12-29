package com.strictfocus

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One sentence of the user's own list. */
data class Sentence(val category: String, val german: String, val english: String, val level: String = "", val note: String = "") {
    /** The same sentence with other capitals, spaces or end mark is the same one. */
    val id: String = german.lowercase().replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?', ' ')
}

/**
 * How one sentence went: missed [wrong] times, right in round [done], to be asked again from answer number [due],
 * and right [streak] times in a row while it is a difficult one.
 */
data class SentenceState(val wrong: Int = 0, val done: Int = 0, val due: Int = 0, val streak: Int = 0) {
    val difficult get() = wrong >= SentencePlan.DIFFICULT
    fun seen(round: Int) = difficult || due > 0 || done == round
    fun write() = "$wrong|$done|$due|$streak"

    companion object {
        fun read(text: String?): SentenceState = runCatching {
            val p = text!!.split('|').map { it.toInt() }
            SentenceState(p[0], p[1], p[2], p[3])
        }.getOrDefault(SentenceState())
    }
}

/**
 * Which sentence is asked. A right one waits until all the others were seen; a missed one comes back once after
 * [APART] others; one missed [DIFFICULT] times leaves and is only practised among the difficult ones.
 */
object SentencePlan {
    const val APART = 20
    const val DIFFICULT = 3
    /** A difficult one is let back after so many right answers in a row. */
    const val BACK = 2

    /** [turn] is the number of answers so far. */
    fun answer(state: SentenceState, right: Boolean, round: Int, turn: Int): SentenceState = when {
        state.difficult && !right -> state.copy(streak = 0)
        state.difficult -> if (state.streak + 1 >= BACK) SentenceState(done = round) else state.copy(streak = state.streak + 1)
        right -> state.copy(done = round, due = 0)
        state.wrong + 1 >= DIFFICULT -> SentenceState(wrong = state.wrong + 1)
        else -> state.copy(wrong = state.wrong + 1, done = 0, due = turn + APART)
    }

    /** The round to go on with and its next sentence; null when there is none outside the difficult ones. */
    fun next(list: List<Sentence>, state: (String) -> SentenceState, round: Int, turn: Int, last: String? = null): Pair<Int, Sentence?> {
        val open = list.map { it to state(it.id) }.filterNot { it.second.difficult }
        if (open.isEmpty()) return round to null
        val missed = open.filter { it.second.due > 0 }.sortedBy { it.second.due }
        missed.firstOrNull { it.second.due <= turn }?.let { return round to it.first }
        // Mixed, but the same way every time the page is opened.
        val fresh = open.filter { it.second.due == 0 && it.second.done != round }
        if (fresh.isNotEmpty()) return round to fresh.minBy { "$round ${it.first.id}".hashCode() * -1640531535 }.first
        if (missed.isNotEmpty()) return round to (missed.firstOrNull { it.first.id != last } ?: missed.first()).first
        // All were seen: they start again.
        val again = open.filter { it.first.id != last }.ifEmpty { open }
        return round + 1 to again.minBy { "${round + 1} ${it.first.id}".hashCode() * -1640531535 }.first
    }
}

/** What an Excel file holds: [new] ones, those [known] already and rows with something missing. */
data class SentenceImport(val new: List<Sentence>, val known: Int, val incomplete: Int)

/** The user's sentences, in a file of their own, and how each went. */
object Sentences {
    private val items = MutableStateFlow<List<Sentence>>(emptyList())
    val all: StateFlow<List<Sentence>> = items
    private val counter = MutableStateFlow(0)
    /** Goes up whenever an answer or a setting changes what a page shows. */
    val changed: StateFlow<Int> = counter
    private lateinit var app: Context
    private val prefs get() = app.getSharedPreferences("strictfocus_sentences", Context.MODE_PRIVATE)
    private val file get() = File(app.filesDir, "sentences.json")

    fun init(context: Context) {
        app = context.applicationContext
        items.value = runCatching { read(JSONArray(file.readText())) }.getOrDefault(emptyList())
    }

    private fun read(list: JSONArray) = (0 until list.length()).map {
        val s = list.getJSONObject(it)
        Sentence(s.getString("category"), s.getString("german"), s.getString("english"), s.optString("level"), s.optString("note"))
    }

    private fun json(list: List<Sentence>) = JSONArray(list.map {
        JSONObject().put("category", it.category).put("german", it.german).put("english", it.english).put("level", it.level).put("note", it.note)
    })

    private fun save(list: List<Sentence>) {
        // Written beside it first: a phone that stops halfway keeps the old list.
        val next = File(app.filesDir, "sentences.new")
        next.writeText(json(list).toString())
        check(next.renameTo(file) || (file.delete() && next.renameTo(file)))
        items.value = list
        counter.value++
    }

    fun add(new: List<Sentence>) {
        val known = items.value.map { it.id }.toSet()
        save(items.value + new.filter { it.id !in known })
    }

    fun removeAll() {
        prefs.edit().clear().apply()
        save(emptyList())
    }

    val off: Set<String> get() = prefs.getStringSet("off", null).orEmpty()
    fun show(category: String, on: Boolean) {
        prefs.edit().putStringSet("off", if (on) off - category else off + category).apply()
        counter.value++
    }

    fun chosen(): List<Sentence> = off.let { off -> items.value.filter { it.category !in off } }
    val round get() = prefs.getInt("round", 1)
    private val turn get() = prefs.getInt("turn", 0)
    fun state(id: String) = SentenceState.read(prefs.getString("s_$id", null))
    fun difficult(): List<Sentence> = chosen().filter { state(it.id).difficult }
    fun seen(): Int = round.let { round -> chosen().count { state(it.id).seen(round) } }

    fun next(last: String? = null): Sentence? {
        val (now, sentence) = SentencePlan.next(chosen(), ::state, round, turn, last)
        if (now != round) prefs.edit().putInt("round", now).apply()
        return sentence
    }

    /** A difficult one to practise, another one than the [last] if there is one. */
    fun nextDifficult(last: String? = null): Sentence? = difficult().let { list -> list.filter { it.id != last }.ifEmpty { list }.randomOrNull() }

    fun answer(sentence: Sentence, right: Boolean) {
        val turn = turn + 1
        prefs.edit().putInt("turn", turn).putString("s_${sentence.id}", SentencePlan.answer(state(sentence.id), right, round, turn).write()).apply()
        counter.value++
    }

    /** For the backup: the list and how far the user is; null without sentences. */
    fun write(): JSONObject? = items.value.takeIf { it.isNotEmpty() }?.let { list ->
        JSONObject().put("list", json(list)).put("round", round).put("turn", turn)
            .put("states", JSONObject().apply { list.forEach { s -> prefs.getString("s_${s.id}", null)?.let { put(s.id, it) } } })
    }

    /** Adds what the copy has and takes none away. */
    fun restore(copy: JSONObject) {
        add(read(copy.getJSONArray("list")).distinctBy { it.id })
        val states = copy.getJSONObject("states")
        prefs.edit().apply {
            putInt("round", copy.getInt("round"))
            putInt("turn", copy.getInt("turn"))
            states.keys().forEach { putString("s_$it", states.getString(it)) }
        }.apply()
        counter.value++
    }

    /** What importing [rows] would do. */
    fun sort(rows: List<Sentence>, incomplete: Int): SentenceImport {
        val have = items.value.map { it.id }.toMutableSet()
        val new = rows.filter { have.add(it.id) }
        return SentenceImport(new, rows.size - new.size, incomplete)
    }
}

/** The few parts of an .xlsx file that are needed, without a library. */
object Xlsx {
    const val TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val MOST = 8_000_000 // of one part, unpacked
    private val HEADINGS = listOf("Category", "German sentence", "English", "Level", "Note")

    /** The sentences of every sheet that has columns named German and English, and how many rows lack one of the two. */
    fun read(input: InputStream): Pair<List<Sentence>, Int> {
        val parts = mutableMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name != "xl/sharedStrings.xml" && !(name.startsWith("xl/worksheets/") && name.endsWith(".xml"))) continue
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 3 * MOST && out.size() + n <= MOST) { "too large" }
                    out.write(buffer, 0, n)
                }
                parts[name] = out.toByteArray()
            }
        }
        val shared = parts["xl/sharedStrings.xml"]?.let(::strings).orEmpty()
        val sheets = parts.keys.filter { it.startsWith("xl/worksheets/") }.sortedWith(compareBy({ it.length }, { it }))
        val found = mutableListOf<Sentence>()
        var incomplete = 0
        var readable = false
        for (name in sheets) {
            val rows = rows(parts.getValue(name), shared)
            val head = rows.indexOfFirst { row -> row.values.any { it.startsWith("German", true) } && row.values.any { it.startsWith("English", true) } }
            if (head < 0) continue
            readable = true
            fun column(title: String) = rows[head].entries.firstOrNull { it.value.startsWith(title, true) }?.key
            val at = listOf("Category", "German", "English", "Level", "Note").map(::column)
            rows.drop(head + 1).forEach { row ->
                val cell = at.map { column -> column?.let { row[it] }.orEmpty().trim() }
                if (cell.all { it.isEmpty() }) return@forEach
                if (cell[1].isEmpty() || cell[2].isEmpty()) incomplete++
                else found += Sentence(cell[0].ifEmpty { "General" }, cell[1], cell[2], cell[3], cell[4])
            }
        }
        require(readable) { "no German and English columns" }
        return found to incomplete
    }

    private fun parser(bytes: ByteArray) = Xml.newPullParser().apply { setInput(ByteArrayInputStream(bytes), "UTF-8") }

    private fun XmlPullParser.tag() = name.substringAfter(':')

    private fun strings(bytes: ByteArray): List<String> {
        val xml = parser(bytes)
        val list = mutableListOf<String>()
        val text = StringBuilder()
        var reading = false
        var sound = 0 // inside the reading aid of some languages, which is not the text
        while (xml.next() != XmlPullParser.END_DOCUMENT) when (xml.eventType) {
            XmlPullParser.START_TAG -> when (xml.tag()) {
                "si" -> text.clear()
                "rPh" -> sound++
                "t" -> reading = sound == 0
            }
            XmlPullParser.TEXT -> if (reading) text.append(xml.text)
            XmlPullParser.END_TAG -> when (xml.tag()) {
                "si" -> list += text.toString()
                "rPh" -> sound--
                "t" -> reading = false
            }
        }
        return list
    }

    /** Each row as column number to text. */
    private fun rows(bytes: ByteArray, shared: List<String>): List<Map<Int, String>> {
        val xml = parser(bytes)
        val rows = mutableListOf<Map<Int, String>>()
        var row = mutableMapOf<Int, String>()
        var column = -1
        var type: String? = null
        var reading = false
        val text = StringBuilder()
        while (xml.next() != XmlPullParser.END_DOCUMENT) when (xml.eventType) {
            XmlPullParser.START_TAG -> when (xml.tag()) {
                "row" -> { row = mutableMapOf(); column = -1 }
                "c" -> {
                    column = xml.getAttributeValue(null, "r")?.takeWhile { it.isLetter() }?.fold(0) { n, c -> n * 26 + (c.uppercaseChar() - 'A' + 1) }?.minus(1) ?: (column + 1)
                    type = xml.getAttributeValue(null, "t")
                    text.clear()
                }
                "v", "t" -> reading = true
            }
            XmlPullParser.TEXT -> if (reading) text.append(xml.text)
            XmlPullParser.END_TAG -> when (xml.tag()) {
                "v", "t" -> reading = false
                "c" -> (if (type == "s") text.toString().toIntOrNull()?.let { shared.getOrNull(it) } else text.toString())?.let { if (it.isNotBlank()) row[column] = it }
                "row" -> rows += row
            }
        }
        return rows
    }

    /** An empty list to fill in, with three rows that show how. */
    fun template(): ByteArray = write(
        listOf(
            HEADINGS,
            listOf("Work", "Ich habe heute eine Besprechung.", "I have a meeting today.", "A2", ""),
            listOf("Travel", "Wo ist der Bahnhof?", "Where is the station?", "A1", ""),
            listOf("Doctor", "Ich habe seit gestern Kopfschmerzen.", "I have had a headache since yesterday.", "B1", "seit + present tense")
        )
    )

    /** The user's own list, in the columns of the template, so the file can be imported again. */
    fun export(list: List<Sentence>): ByteArray =
        write(listOf(HEADINGS) + list.map { listOf(it.category, it.german, it.english, it.level, it.note) })

    internal fun write(rows: List<List<String>>): ByteArray {
        fun esc(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val rels = "http://schemas.openxmlformats.org/package/2006/relationships"
        val cells = rows.mapIndexed { r, row ->
            "<row r=\"${r + 1}\">" + row.mapIndexed { c, v -> "<c r=\"${'A' + c}${r + 1}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>" }.joinToString("") + "</row>"
        }.joinToString("")
        val widths = listOf(16, 48, 48, 8, 30).mapIndexed { i, w -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>" }.joinToString("")
        val parts = listOf(
            "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>",
            "_rels/.rels" to "<Relationships xmlns=\"$rels\"><Relationship Id=\"rId1\" Type=\"$office/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to "<workbook xmlns=\"$main\" xmlns:r=\"$office\"><sheets><sheet name=\"Sentences\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"$rels\"><Relationship Id=\"rId1\" Type=\"$office/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to "<worksheet xmlns=\"$main\"><cols>$widths</cols><sheetData>$cells</sheetData></worksheet>"
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            parts.forEach { (name, xml) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write((head + xml).toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
