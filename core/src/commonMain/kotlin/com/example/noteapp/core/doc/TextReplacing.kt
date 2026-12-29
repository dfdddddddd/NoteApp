package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.text.RichParagraph

/** Words in a paragraph of typed text: `[from, to)` of its characters. */
data class TextPlace(val paragraph: ObjectId, val from: Int, val to: Int)

/** What came of replacing: how many places were, and how many were not because they are locked. */
data class Replaced(val count: Int, val locked: Int)

/**
 * Writes [with] over the words at [places], all of it one step to undo.
 *
 * The places were looked up a moment ago, and the note may have been written in since - here, in another pane or by
 * another device. So each is only replaced if [find] still finds the words exactly there: a word left standing can be
 * replaced again, one written over by mistake is lost among all the others.
 */
fun NoteDocument.replaceText(places: List<TextPlace>, find: FindInNote, with: String): Replaced = edit("Replace") {
    var count = 0
    var locked = 0
    for ((paragraph, wanted) in places.distinct().groupBy { it.paragraph }) {
        val lock = state.typingIn(paragraph)
        if (lock == Typing.GONE) continue
        val before = state.richParagraph(paragraph)
        val there = find.placesIn(before.text).mapTo(HashSet()) { it.first to it.last + 1 }
        val still = wanted.filter { (it.from to it.to) in there }
        if (lock == Typing.LOCKED) {
            locked += still.size
            continue
        }
        if (still.isEmpty()) continue
        // From the last to the first, so that none moves the ones yet to come.
        writeParagraph(paragraph, still.sortedByDescending { it.from }.fold(before) { text, place -> text.withWords(place, with) })
        count += still.size
    }
    Replaced(count, locked)
}

/** With [words] in the look of the first letter they replace, whatever is on either side. */
private fun RichParagraph.withWords(place: TextPlace, words: String): RichParagraph {
    // An accent stored as a sign of its own belongs to the letter before it.
    var end = place.to
    while (end < text.length && text[end].category == CharCategory.NON_SPACING_MARK) end++
    val look = styleAt(place.from)
    return insert(end, words, look).restyle(end, end + words.length) { look }.delete(place.from, end)
}

private enum class Typing { POSSIBLE, LOCKED, GONE }

/** Whether a paragraph can be typed into. A cell is locked with its table. */
private fun DocumentState.typingIn(paragraph: ObjectId): Typing {
    var at: ObjectId? = paragraph
    var locked = false
    while (at != null && at != DocumentState.ROOT) {
        if (isDeleted(at)) return Typing.GONE
        if (isLocked(at)) locked = true
        at = parentOf(at)
    }
    return if (locked) Typing.LOCKED else Typing.POSSIBLE
}
