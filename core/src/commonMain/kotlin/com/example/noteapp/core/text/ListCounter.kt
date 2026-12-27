package com.example.noteapp.core.text

/**
 * Running list numbers over a run of paragraphs.
 *
 * Numbering is computed rather than stored. Storing "3." on the third item means inserting an item
 * above it leaves it saying three, and renumbering on insert would rewrite every item below -
 * turning one keystroke into a hundred operations in the journal. Computing it costs one counter
 * per nesting level.
 *
 * It lives apart from the layout so that the screen, a PDF, a Word file and a plain-text export
 * all number a list the same way: one decision, made once, instead of one per exporter.
 */
class ListCounter {
    /** One list item's marker: [text] is empty for a checkbox, which is drawn rather than set. */
    data class Item(val level: Int, val number: Int, val text: String, val kind: ListKind, val checked: Boolean)

    private val counters = IntArray(ParagraphStyle.MAX_LIST_LEVEL + 2)
    private var previousLevel = -1

    /** The marker for the next paragraph in order, or null when it is not a list item. */
    fun next(style: ParagraphStyle): Item? {
        if (style.listKind == ListKind.NONE) {
            // Leaving a list resets it: a numbered list interrupted by a paragraph of prose starts
            // again at one, which is what a user who wanted two lists means.
            counters.fill(0)
            previousLevel = -1
            return null
        }
        val level = style.listLevel.coerceIn(0, ParagraphStyle.MAX_LIST_LEVEL)
        // Coming back out to a shallower level ends the deeper lists.
        if (level < previousLevel) {
            for (deeper in level + 1 until counters.size) counters[deeper] = 0
        }
        previousLevel = level

        if (style.listKind == ListKind.NUMBERED) {
            val restart = style.listRestartAt
            counters[level] = if (restart != null && counters[level] == 0) {
                restart
            } else {
                counters[level] + 1
            }
        }
        // What the marker says is a shared, tested decision: roman numerals, letter sequences past
        // z and the enclosed numerals' twenty-item limit are all small arithmetic that is easy to
        // get subtly wrong and impossible to notice in review.
        val text = ListMarkers.text(
            kind = style.listKind,
            style = style.listMarker,
            level = level,
            number = counters[level],
        )
        return Item(level, counters[level], text, style.listKind, style.checked)
    }
}
