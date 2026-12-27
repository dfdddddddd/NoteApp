package com.example.noteapp.core.text

/**
 * Where the caret goes.
 *
 * Split out from the editing session because moving the caret changes no document state and so is
 * a pure function of the paragraphs, the layout and a key - which makes every one of these rules
 * a test. The rules that are easy to get wrong and that users feel immediately:
 *
 * * **Horizontal movement crosses paragraph boundaries.** Right arrow at the end of a paragraph
 *   goes to the start of the next one; it does not stop.
 * * **Vertical movement remembers the column.** Going down through a short line and back up must
 *   return to the column you left, not to the end of the short line. That is what [desiredX] is
 *   for, and it is why vertical movement returns a pair.
 * * **Home and End are line operations, not paragraph operations.** On a wrapped paragraph they
 *   go to the ends of the visual line, which is what the keys mean everywhere else.
 */
object TextNavigation {

    /** A vertical move: where the caret landed, and the column to remember for the next one. */
    data class VerticalMove(val position: TextPosition, val desiredX: Float)

    /** One grapheme cluster left, crossing into the previous paragraph at offset zero. */
    fun left(paragraphs: List<RichParagraph>, position: TextPosition): TextPosition {
        val here = position.coercedInto(paragraphs)
        if (here.offset > 0) {
            val text = paragraphs[here.paragraph].text
            return here.withOffset(GraphemeBreaker.previous(text, here.offset))
        }
        if (here.paragraph == 0) return here
        val previous = here.paragraph - 1
        return TextPosition(previous, paragraphs[previous].length)
    }

    /** One grapheme cluster right, crossing into the next paragraph at offset zero. */
    fun right(paragraphs: List<RichParagraph>, position: TextPosition): TextPosition {
        val here = position.coercedInto(paragraphs)
        val text = paragraphs[here.paragraph].text
        if (here.offset < text.length) {
            return here.withOffset(GraphemeBreaker.next(text, here.offset))
        }
        if (here.paragraph >= paragraphs.lastIndex) return here
        return TextPosition(here.paragraph + 1, 0)
    }

    /** Ctrl-left: the start of the word before the caret, crossing paragraphs when already there. */
    fun wordLeft(paragraphs: List<RichParagraph>, position: TextPosition): TextPosition {
        val here = position.coercedInto(paragraphs)
        if (here.offset == 0) return left(paragraphs, here)
        val text = paragraphs[here.paragraph].text
        return here.withOffset(WordBoundary.previousWordStart(text, here.offset))
    }

    /** Ctrl-right: the start of the next word, crossing paragraphs at the end of one. */
    fun wordRight(paragraphs: List<RichParagraph>, position: TextPosition): TextPosition {
        val here = position.coercedInto(paragraphs)
        val text = paragraphs[here.paragraph].text
        if (here.offset >= text.length) return right(paragraphs, here)
        return here.withOffset(WordBoundary.nextWordStart(text, here.offset))
    }

    /**
     * Home: the start of the visual line.
     *
     * On a wrapped paragraph this is the start of the line the caret is on, not the start of the
     * paragraph - which is what the key does in every editor and what a user pressing it on the
     * fourth line of a paragraph expects.
     */
    fun lineStart(layout: TextLayout, position: TextPosition): TextPosition {
        val line = layout.lineOf(position) ?: return position.withOffset(0)
        return position.withOffset(line.from)
    }

    /**
     * End: the end of the visual line.
     *
     * Stops before the space that caused the wrap, so that pressing End and typing puts the text
     * at the end of the words rather than after an invisible space on the next line.
     */
    fun lineEnd(layout: TextLayout, position: TextPosition): TextPosition {
        val line = layout.lineOf(position) ?: return position
        if (line.isLastOfParagraph) return position.withOffset(line.to)
        val text = layout.paragraphs.getOrNull(line.paragraphIndex)?.text.orEmpty()
        val trailing = LineBreaker.trailingSpaceCount(text, line.from, line.to)
        return position.withOffset((line.to - trailing).coerceAtLeast(line.from))
    }

    fun paragraphStart(position: TextPosition): TextPosition = position.withOffset(0)

    fun paragraphEnd(paragraphs: List<RichParagraph>, position: TextPosition): TextPosition {
        val here = position.coercedInto(paragraphs)
        return here.withOffset(paragraphs[here.paragraph].length)
    }

    fun documentStart(): TextPosition = TextPosition.START

    fun documentEnd(paragraphs: List<RichParagraph>): TextPosition {
        if (paragraphs.isEmpty()) return TextPosition.START
        return TextPosition(paragraphs.lastIndex, paragraphs.last().length)
    }

    /**
     * Up arrow.
     *
     * [desiredX] is the column to aim for, from the previous vertical move, or null to take the
     * caret's current x. Returning the column alongside the position is what makes a run of up
     * arrows through lines of differing length come back to where it started: without it, passing
     * through one short line would pull the caret left and leave it there.
     */
    fun up(
        layout: TextLayout,
        position: TextPosition,
        desiredX: Float? = null,
    ): VerticalMove = vertical(layout, position, desiredX, -1)

    /** Down arrow. See [up]. */
    fun down(
        layout: TextLayout,
        position: TextPosition,
        desiredX: Float? = null,
    ): VerticalMove = vertical(layout, position, desiredX, 1)

    /** Page Up and Page Down, by whole screens of lines. */
    fun page(
        layout: TextLayout,
        position: TextPosition,
        heightPoints: Float,
        desiredX: Float? = null,
        down: Boolean,
    ): VerticalMove {
        val index = layout.lineIndexOf(position)
        if (index < 0 || layout.lines.isEmpty()) {
            return VerticalMove(position, desiredX ?: 0f)
        }
        val current = layout.lines[index]
        val targetY = if (down) {
            current.topPoints + heightPoints
        } else {
            current.topPoints - heightPoints
        }
        val x = desiredX ?: current.xAt(
            position.offset,
            layout.paragraphs.getOrNull(position.paragraph)?.text.orEmpty(),
        )
        val target = layout.lines.minByOrNull { kotlin.math.abs(it.topPoints - targetY) }
            ?: current
        val text = layout.paragraphs.getOrNull(target.paragraphIndex)?.text.orEmpty()
        return VerticalMove(
            TextPosition(target.paragraphIndex, target.offsetAt(x, text)),
            x,
        )
    }

    private fun vertical(
        layout: TextLayout,
        position: TextPosition,
        desiredX: Float?,
        step: Int,
    ): VerticalMove {
        val index = layout.lineIndexOf(position)
        if (index < 0) return VerticalMove(position, desiredX ?: 0f)
        val current = layout.lines[index]
        val currentText = layout.paragraphs.getOrNull(current.paragraphIndex)?.text.orEmpty()
        val x = desiredX ?: current.xAt(position.offset, currentText)

        val targetIndex = index + step
        if (targetIndex !in layout.lines.indices) {
            // At the top or the bottom the caret goes to the very start or very end, which is what
            // pressing up on the first line does in a text field. The column is kept so that
            // coming back lands where it left.
            val edge = if (step < 0) {
                TextPosition(current.paragraphIndex, current.from)
            } else {
                TextPosition(
                    current.paragraphIndex,
                    layout.paragraphs.getOrNull(current.paragraphIndex)?.length ?: current.to,
                )
            }
            return VerticalMove(edge, x)
        }
        val target = layout.lines[targetIndex]
        val text = layout.paragraphs.getOrNull(target.paragraphIndex)?.text.orEmpty()
        return VerticalMove(
            TextPosition(target.paragraphIndex, target.offsetAt(x, text)),
            x,
        )
    }
}
