package com.example.noteapp.core.search

import com.example.noteapp.core.math.MathText
import com.example.noteapp.core.recognition.RecognisedBlock

/**
 * Where in a piece of a note's text the words looked for are. The library's search says *which* notes
 * have them; this says where in one, so that they can be marked and gone to.
 *
 * Accents and case are ignored as everywhere, and the words have to follow each other as they were
 * typed: somebody searching a page for "second law" does not want every "law" on it.
 *
 * With [exact], accents and case do matter: for replacing `cas` without touching `čas`.
 */
class FindInNote(private val query: String, private val exact: Boolean = false) {
    private val wanted: String = SearchText.foldQuery(query).replace(SPACES, " ")
    private val wantedJoined: String = wanted.filterNot { it.isWhitespace() }

    val isEmpty: Boolean get() = wanted.isEmpty()

    /** The places in [text], as positions of its own characters. They do not overlap. */
    fun placesIn(text: String): List<IntRange> {
        if (isEmpty || text.isEmpty()) return emptyList()
        val folded = SearchText.fold(text)
        val places = ArrayList<IntRange>()
        val asTyped = query.trim().replace(SPACES, " ")
        var from = folded.folded.indexOf(wanted)
        while (from >= 0) {
            val end = from + wanted.length
            val place = folded.originalIndex(from)..folded.originalIndex(end - 1)
            if (!exact || text.substring(place) == asTyped) places += place
            from = folded.folded.indexOf(wanted, end)
        }
        return places
    }

    /**
     * Where along a line of handwriting, as parts of its width from 0 to 1.
     *
     * A recogniser says what a line says and not where each letter is, so the place is worked out from
     * the letters' share of the line and taken out to whole words. Found only in another likely
     * reading, or once the spaces are left out, it is the whole line.
     */
    fun placesIn(line: RecognisedBlock): List<ClosedFloatingPointRange<Float>> {
        if (isEmpty) return emptyList()
        val text = line.text
        val places = placesIn(text)
        if (places.isNotEmpty()) {
            return places.map { place ->
                var from = place.first
                var to = place.last + 1
                while (from > 0 && !text[from - 1].isWhitespace()) from--
                while (to < text.length && !text[to].isWhitespace()) to++
                from.toFloat() / text.length..to.toFloat() / text.length
            }.distinct()
        }
        if (exact) return emptyList()
        val otherwise = (listOf(text) + line.alternatives).any { reading ->
            val folded = SearchText.fold(reading).folded
            wanted in folded || wantedJoined in folded.filterNot { it.isWhitespace() }
        }
        return if (otherwise) listOf(0f..1f) else emptyList()
    }

    private val maths: String = MathText.key(query)

    /** Whether this is somewhere in an equation, however it was typed: `x²`, `x^2`, `2 · 3`. One letter alone is in far too many. */
    fun isIn(equation: RecognisedBlock): Boolean = maths.length > 1 && maths in MathText.key(equation.text)

    private companion object {
        val SPACES = Regex("\\s+")
    }
}
