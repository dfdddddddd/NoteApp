package com.example.noteapp.core.search

import com.example.noteapp.core.math.MathText

/** One note that matched, and the words around the match to show for it. */
data class SearchHit(
    val noteId: String,
    val title: String,
    /** A few words around the first match in the note's text, original spelling, or "" for a title-only match. */
    val snippet: String,
    /** True when the match was in the title. */
    val inTitle: Boolean,
    val score: Int,
)

/**
 * All the text of all the notes, in memory, searchable as you type.
 *
 * A library is hundreds of notes and a few kilobytes of text each: small enough to keep folded in
 * memory, which makes search instant and means a query never opens a note. The index is derived -
 * rebuilt from each note's own text - and holds nothing that is not in a note.
 *
 * ## Matching
 *
 * Every word of the query must appear, anywhere, in the title or the text (accents and case
 * ignored); order does not matter. A word at the *start* of a word scores more than one in the
 * middle of it, a title match more than a body match, and a whole-word match more than a prefix.
 * Results are best first, ties by title.
 *
 * Maths (`x² + 3x = 5`) is also looked for as a whole, however it was typed, and comes before notes that only have its parts.
 *
 * Handwriting is also matched by its *other* likely readings, below every other kind of match.
 */
class SearchIndex {
    private class Entry(val id: String, val title: String, val original: String, val othersSaid: String, val foldedTitle: String, val text: FoldedText, val others: FoldedText, val maths: String)

    private val entries = LinkedHashMap<String, Entry>()

    val size: Int get() = entries.size

    fun put(noteId: String, title: String, text: String) {
        val said = text.substringBefore(NoteSearchText.OTHER_READINGS)
        val others = text.substringAfter(NoteSearchText.OTHER_READINGS, "")
        entries[noteId] = Entry(noteId, title, said, others, SearchText.fold(title).folded, SearchText.fold(said), SearchText.fold(others), text.replace(NoteSearchText.OTHER_READINGS, '\n').lineSequence().joinToString("\n", transform = MathText::key))
    }

    fun remove(noteId: String) {
        entries.remove(noteId)
    }

    fun contains(noteId: String): Boolean = noteId in entries

    fun clear() = entries.clear()

    fun search(query: String, limit: Int = 50): List<SearchHit> {
        val terms = SearchText.terms(query)
        val maths = MathText.key(query).takeIf { MathText.isMaths(query) && it.length > 1 }
        if (terms.isEmpty() && maths == null) return emptyList()
        val hits = ArrayList<SearchHit>()
        for (entry in entries.values) {
            var score = 0
            var inTitle = false
            var firstBodyMatch = -1
            var firstOtherMatch = -1
            // As one piece, and not its letters and numbers somewhere in the note.
            val isEquationThere = maths != null && maths in entry.maths
            var matchedAll = terms.isNotEmpty()
            for (term in terms) {
                val titleAt = entry.foldedTitle.indexOf(term)
                val bodyAt = entry.text.folded.indexOf(term)
                val otherAt = if (titleAt < 0 && bodyAt < 0) entry.others.folded.indexOf(term) else -1
                if (titleAt < 0 && bodyAt < 0 && otherAt < 0) { matchedAll = false; break }
                if (otherAt >= 0) {
                    // Least of all: it is only what the writing *might* say.
                    score += OTHER
                    if (firstOtherMatch < 0) firstOtherMatch = otherAt
                }
                if (titleAt >= 0) {
                    inTitle = true
                    score += TITLE + wordBonus(entry.foldedTitle, term)
                }
                if (bodyAt >= 0) {
                    score += BODY + wordBonus(entry.text.folded, term)
                    if (firstBodyMatch < 0 || bodyAt < firstBodyMatch) firstBodyMatch = bodyAt
                }
            }
            if (!matchedAll && !isEquationThere) continue
            if (isEquationThere) score += EQUATION
            val snippet = when {
                isEquationThere -> equationWith(entry, maths!!)
                firstBodyMatch >= 0 -> snippetAround(entry, firstBodyMatch)
                firstOtherMatch >= 0 -> readingAt(entry, firstOtherMatch)
                else -> ""
            }
            hits += SearchHit(entry.id, entry.title, snippet, inTitle, score)
        }
        return hits.sortedWith(compareByDescending<SearchHit> { it.score }.thenBy { it.title.lowercase() }).take(limit)
    }

    /** More for a match that begins a word, most for one that is the whole word. */
    private fun wordBonus(folded: String, term: String): Int {
        var best = 0
        var from = 0
        while (true) {
            val at = folded.indexOf(term, from)
            if (at < 0) return best
            val startsWord = at == 0 || !folded[at - 1].isLetterOrDigit()
            val end = at + term.length
            val endsWord = end == folded.length || !folded[end].isLetterOrDigit()
            if (startsWord && endsWord) return WHOLE_WORD
            if (startsWord) best = maxOf(best, WORD_START)
            from = at + 1
        }
    }

    private fun snippetAround(entry: Entry, foldedAt: Int): String {
        val text = entry.original
        val at = entry.text.originalIndex(foldedAt)
        val from = (at - CONTEXT).coerceAtLeast(0)
        val to = (at + CONTEXT).coerceAtMost(text.length)
        var piece = text.substring(from, to).replace(Regex("\\s+"), " ").trim()
        if (from > 0) piece = "…$piece"
        if (to < text.length) piece = "$piece…"
        return piece
    }

    /** The one reading that matched, without the rest of the list it stands in. */
    private fun readingAt(entry: Entry, foldedAt: Int): String {
        val folded = entry.others.folded
        val from = folded.lastIndexOf('\n', foldedAt) + 1
        val to = folded.indexOf('\n', foldedAt).let { if (it < 0) folded.length else it }
        return folded.substring(from, to)
    }

    private fun equationWith(entry: Entry, maths: String): String =
        (entry.original + "\n" + entry.othersSaid).lineSequence().firstOrNull { maths in MathText.key(it) }?.trim().orEmpty().let { if (it.length > 2 * CONTEXT) it.take(2 * CONTEXT).trimEnd() + "…" else it }

    private companion object {
        const val OTHER = 1
        const val EQUATION = 1000
        const val TITLE = 100
        const val BODY = 10
        const val WHOLE_WORD = 6
        const val WORD_START = 3
        const val CONTEXT = 40
    }
}
