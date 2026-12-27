package com.example.noteapp.core.text

import com.example.noteapp.core.doc.RectPt

/**
 * Which typed text a gesture landed on.
 *
 * Pure geometry over a laid-out frame, kept here and not in the Android layer because "what does a
 * scribble cover" is the part that is easy to get subtly wrong - half a word, a line above, a
 * trailing space - and none of it needs a screen. Everything is in the layout's own (frame-local)
 * coordinates; turning a page point into one is the caller's job.
 *
 * ## Whole words
 *
 * Both a double-tap and a scribble act on *words*, not on whatever characters happen to lie under
 * the pen. A scribble that begins half way through a word and ends half way through another is
 * almost always meant to take both, and deleting "ello wor" would be a worse answer than either
 * reading. So a range that ends inside a word is widened to the word's edges, and whitespace at
 * either end is trimmed off, so striking out a word does not leave it glued to its neighbour.
 */
object TextTargets {

    /** How far outside a line's text a point may be and still count as on it, in points. */
    const val POINT_SLOP_POINTS: Float = 4f

    /**
     * How much of a line's height a scribble must reach for the line to count.
     *
     * Not any overlap at all: a scribble over one line routinely clips the descenders of the line
     * above or the ascenders of the line below, and those are not what it was aimed at.
     */
    const val LINE_OVERLAP_FRACTION: Float = 0.4f

    /**
     * The word at a point, or null when the point is not on one.
     *
     * "On" a word, not merely nearest one: the layout's own lookup clamps, so a tap in the margin
     * below the text would otherwise act on the last word - fine for putting a caret down, and
     * wrong for a gesture that deletes.
     */
    fun wordAt(layout: TextLayout, x: Float, y: Float): TextRange? {
        if (layout.lines.none { !it.isEmpty && it.bounds.inflate(POINT_SLOP_POINTS).contains(x, y) }) {
            return null
        }
        val word = layout.wordAt(x, y)
        if (word.isEmpty) return null
        val text = layout.paragraphs.getOrNull(word.start.paragraph)?.text ?: return null
        return word.takeIf { text.substring(word.start.offset, word.end.offset).isNotBlank() }
    }

    /**
     * The words a scribble over [area] covers, as one contiguous range, or null when it covers none.
     *
     * Selection is contiguous, so a scribble over several lines takes everything from where it
     * starts on the first to where it ends on the last - which is what dragging a selection over
     * the same area would do.
     */
    fun rangeUnder(layout: TextLayout, area: RectPt): TextRange? {
        val lines = layout.lines.filter { overlaps(it, area) }
        if (lines.isEmpty()) return null
        val first = lines.first()
        val last = lines.last()

        var start = TextPosition(
            first.paragraphIndex,
            first.offsetAt(area.left, textOf(layout, first.paragraphIndex)),
        )
        var end = TextPosition(
            last.paragraphIndex,
            last.offsetAt(area.right, textOf(layout, last.paragraphIndex)),
        )
        if (end <= start) return null

        start = start.withOffset(widenedStart(textOf(layout, start.paragraph), start.offset))
        end = end.withOffset(widenedEnd(textOf(layout, end.paragraph), end.offset))
        start = start.withOffset(skipSpaceForward(textOf(layout, start.paragraph), start.offset))
        end = end.withOffset(skipSpaceBack(textOf(layout, end.paragraph), end.offset))
        if (end <= start) return null
        return TextRange(anchor = start, focus = end)
    }

    // ------------------------------------------------------------------ the detail

    private fun overlaps(line: LaidOutLine, area: RectPt): Boolean {
        if (line.isEmpty) return false
        val box = line.bounds
        val vertical = minOf(box.bottom, area.bottom) - maxOf(box.top, area.top)
        if (vertical < line.heightPoints * LINE_OVERLAP_FRACTION) return false
        return area.right > box.left && area.left < box.right
    }

    private fun textOf(layout: TextLayout, paragraph: Int): String =
        layout.paragraphs.getOrNull(paragraph)?.text.orEmpty()

    /** An offset inside a word moves to the word's start; one at a boundary stays. */
    private fun widenedStart(text: String, offset: Int): Int =
        if (insideWord(text, offset)) WordBoundary.startOfWord(text, offset) else offset

    private fun widenedEnd(text: String, offset: Int): Int =
        if (insideWord(text, offset)) WordBoundary.endOfWord(text, offset) else offset

    private fun insideWord(text: String, offset: Int): Boolean =
        offset in 1 until text.length &&
            text[offset - 1].isLetterOrDigit() && text[offset].isLetterOrDigit()

    private fun skipSpaceForward(text: String, offset: Int): Int {
        var at = offset
        while (at < text.length && text[at].isWhitespace()) at += 1
        return at
    }

    private fun skipSpaceBack(text: String, offset: Int): Int {
        var at = offset.coerceAtMost(text.length)
        while (at > 0 && text[at - 1].isWhitespace()) at -= 1
        return at
    }
}
