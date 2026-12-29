package com.strictfocus

import kotlin.random.Random

/** The kinds of question a sentence can be asked as. */
enum class Ask { Build, Gap, Dictation }

/** A sentence with one word taken out and the words to pick from. */
data class Gap(val words: List<String>, val at: Int, val choices: List<String>) {
    val answer get() = words[at]
}

/** The rules of the practice, without a screen. */
object Practice {
    /** Questions in one round. */
    const val ROUND = 10
    private const val CHOICES = 4

    /** The words of a sentence; an end mark would give the last word away. */
    fun words(german: String): List<String> = german.trim().trimEnd('.', '!', '?', ' ').split(Regex("\\s+"))

    private fun bare(word: String) = word.trim { !it.isLetterOrDigit() }

    /** Takes a word out, a longer one if there is one, with others from [other] sentences to choose from; null if there are none. */
    fun gap(german: String, other: List<String>, random: Random = Random): Gap? {
        val words = words(german).map(::bare).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        // Numbers are not words to guess.
        val written = words.indices.filter { words[it].any(Char::isLetter) }
        val at = written.filter { words[it].length >= 3 }.ifEmpty { written }.ifEmpty { return null }.random(random)
        val answer = words[at]
        val own = words.map { it.lowercase() }.toSet()
        val wrong = other.flatMap { words(it) }.map(::bare).filter { it.any(Char::isLetter) && it.lowercase() !in own }.distinctBy { it.lowercase() }
        // Words that look alike make a better question: the same kind of first letter, about as long.
        val picked = wrong.shuffled(random)
            .sortedBy { (if (it.first().isUpperCase() == answer.first().isUpperCase()) 0 else 100) + kotlin.math.abs(it.length - answer.length) }
            .take(CHOICES - 1)
        if (picked.isEmpty()) return null
        return Gap(words, at, (picked + answer).shuffled(random))
    }

    /** As it is compared: no capitals, no punctuation, and ae, oe, ue, ss count like the German letters. */
    private fun plain(text: String) = text.lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .filter { it.isLetterOrDigit() || it.isWhitespace() }.trim().replace(Regex("\\s+"), " ")

    /** Whether the typed sentence is the one that was said. */
    fun same(typed: String, german: String) = plain(typed) == plain(german)

    /** Which letters of [a] and of [b] the two have in common, in order, capitals aside. */
    fun common(a: String, b: String): Pair<BooleanArray, BooleanArray> {
        val inA = BooleanArray(a.length)
        val inB = BooleanArray(b.length)
        if (a.length > 500 || b.length > 500) return inA to inB
        fun match(i: Int, j: Int) = a[i].lowercaseChar() == b[j].lowercaseChar()
        val most = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed())
            most[i][j] = if (match(i, j)) most[i + 1][j + 1] + 1 else maxOf(most[i + 1][j], most[i][j + 1])
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (match(i, j)) { inA[i] = true; inB[j] = true; i++; j++ }
            else if (most[i + 1][j] >= most[i][j + 1]) i++
            else j++
        }
        return inA to inB
    }

    /** What question [turn] of a daily mix is: the three kinds in turn, without listening if the phone can't speak German. */
    fun mix(turn: Int, canSpeak: Boolean): Ask {
        val kinds = if (canSpeak) listOf(Ask.Build, Ask.Gap, Ask.Dictation) else listOf(Ask.Build, Ask.Gap)
        return kinds[turn % kinds.size]
    }

    /** One to three stars for a round. */
    fun stars(right: Int, of: Int) = when {
        right * 10 >= of * 9 -> 3
        right * 10 >= of * 6 -> 2
        else -> 1
    }
}
