package com.example.noteapp.core.text

import kotlinx.serialization.Serializable

/**
 * A caret position: which paragraph, and how far into it.
 *
 * Two numbers rather than one offset into a joined string, because paragraphs are separate objects
 * in the document. A single global offset would have to be recomputed against every preceding
 * paragraph's length on each keystroke, and would silently point somewhere else when another
 * device inserted a paragraph above.
 *
 * [offset] is in UTF-16 code units, the same indices [RichParagraph.text] uses. The editor only
 * ever puts it on a grapheme cluster boundary (see [GraphemeBreaker]); the type permits any index
 * so that an IME's own offsets can be carried without translation.
 */
@Serializable
data class TextPosition(
    val paragraph: Int,
    val offset: Int,
) : Comparable<TextPosition> {

    override fun compareTo(other: TextPosition): Int {
        val byParagraph = paragraph.compareTo(other.paragraph)
        return if (byParagraph != 0) byParagraph else offset.compareTo(other.offset)
    }

    fun withOffset(value: Int): TextPosition = copy(offset = value)

    /** Clamped into [paragraphs], so a stale caret cannot index past the end of a shortened one. */
    fun coercedInto(paragraphs: List<RichParagraph>): TextPosition {
        if (paragraphs.isEmpty()) return START
        val index = paragraph.coerceIn(0, paragraphs.lastIndex)
        return TextPosition(index, offset.coerceIn(0, paragraphs[index].length))
    }

    companion object {
        val START = TextPosition(0, 0)
    }
}

/**
 * A span of text between two positions, which may run backwards.
 *
 * [anchor] is where the selection started and [focus] is where the caret is now, so dragging
 * backwards and extending with Shift both work without the caller tracking direction separately.
 * [start] and [end] give the same span in document order, which is what every consumer wants.
 */
@Serializable
data class TextRange(
    val anchor: TextPosition,
    val focus: TextPosition,
) {
    val isEmpty: Boolean get() = anchor == focus
    val isCollapsed: Boolean get() = isEmpty

    val start: TextPosition get() = if (anchor <= focus) anchor else focus
    val end: TextPosition get() = if (anchor <= focus) focus else anchor

    val isReversed: Boolean get() = focus < anchor

    /** Whether this selection stays inside a single paragraph - the common and cheap case. */
    val isWithinOneParagraph: Boolean get() = start.paragraph == end.paragraph

    fun collapsedToStart(): TextRange = collapsed(start)
    fun collapsedToEnd(): TextRange = collapsed(end)

    /** Moves the caret, keeping the anchor. What Shift-arrow does. */
    fun extendedTo(position: TextPosition): TextRange = copy(focus = position)

    operator fun contains(position: TextPosition): Boolean =
        position >= start && position <= end

    /** The part of [paragraph]'s index range this selection covers, for a paragraph at [index]. */
    fun rangeIn(index: Int, paragraph: RichParagraph): IntRange? {
        val from = start
        val to = end
        if (index < from.paragraph || index > to.paragraph) return null
        val lower = if (index == from.paragraph) from.offset else 0
        val upper = if (index == to.paragraph) to.offset else paragraph.length
        return lower.coerceIn(0, paragraph.length)..upper.coerceIn(0, paragraph.length)
    }

    fun coercedInto(paragraphs: List<RichParagraph>): TextRange = TextRange(
        anchor = anchor.coercedInto(paragraphs),
        focus = focus.coercedInto(paragraphs),
    )

    companion object {
        val EMPTY = TextRange(TextPosition.START, TextPosition.START)

        fun collapsed(position: TextPosition): TextRange = TextRange(position, position)

        fun of(from: TextPosition, to: TextPosition): TextRange = TextRange(from, to)

        /** Everything, given the paragraph list. */
        fun all(paragraphs: List<RichParagraph>): TextRange {
            if (paragraphs.isEmpty()) return EMPTY
            return TextRange(
                anchor = TextPosition.START,
                focus = TextPosition(paragraphs.lastIndex, paragraphs.last().length),
            )
        }
    }
}
