package com.example.noteapp.core.search

import com.example.noteapp.core.common.isLetterOrNumber
import com.example.noteapp.core.common.piecesOf

/**
 * Text prepared for searching: lower case, accents removed, with a map back to the original.
 *
 * Searching "cesky" has to find "český" and "uber" has to find "Über" - people type what is on a
 * tablet keyboard, and half the notes in this app's languages carry diacritics. The shared core has
 * no platform text-normalisation to call, so the fold is a table, covering the Latin letters of the
 * languages the app supports and their neighbours (Czech, Slovak, German, Polish, French, Spanish,
 * the Nordic languages).
 *
 * [origin] maps each character of [folded] to the index in the original it came from, which is what
 * lets a result show the *original* text around a match rather than the folded one.
 */
class FoldedText(val folded: String, private val origin: IntArray) {
    /** The index in the original text of the character at [foldedIndex]. */
    fun originalIndex(foldedIndex: Int): Int =
        if (origin.isEmpty()) 0 else origin[foldedIndex.coerceIn(0, origin.size - 1)]
}

object SearchText {

    // Written as "plain letter: the lower-case letters that fold to it", so a mistake is one wrong
    // group, not a table out of step by one character somewhere in the middle.
    private val GROUPS = listOf(
        'a' to "àáâãäåāăą",
        'c' to "çćĉċč",
        'd' to "ďđ",
        'e' to "èéêëēĕėęě",
        'g' to "ĝğġģ",
        'h' to "ĥħ",
        'i' to "ìíîïĩīĭįı",
        'j' to "ĵ",
        'k' to "ķ",
        'l' to "ĺļľŀł",
        'n' to "ñńņň",
        'o' to "òóôõöøōŏő",
        'r' to "ŕŗř",
        's' to "śŝşš",
        't' to "ţťŧ",
        'u' to "ùúûüũūŭůűų",
        'w' to "ŵ",
        'y' to "ýÿŷ",
        'z' to "źżž",
    )

    // Letters that fold to two: the fold stays one-to-one for everything else, so that a position
    // in the folded text is a position in the original.
    private val DOUBLES = mapOf('æ' to "ae", 'œ' to "oe", 'ß' to "ss")

    private val table: Map<Char, Char> = buildMap {
        for ((plain, marked) in GROUPS) for (c in marked) put(c, plain)
    }

    fun fold(text: String): FoldedText {
        val out = StringBuilder(text.length + 4)
        val origin = ArrayList<Int>(text.length + 4)
        for ((i, original) in text.withIndex()) {
            val lower = original.lowercaseChar()
            val double = DOUBLES[lower]
            if (double != null) {
                for (c in double) { out.append(c); origin += i }
                continue
            }
            out.append(table[lower] ?: lower)
            origin += i
        }
        return FoldedText(out.toString(), origin.toIntArray())
    }

    /** Just the folded string, for matching a query. */
    fun foldQuery(query: String): String = fold(query.trim()).folded

    /** The words of a folded query: split on anything that is not a letter or digit. */
    fun terms(query: String): List<String> =
        foldQuery(query).piecesOf { it.isLetterOrNumber() }.distinct()
}
