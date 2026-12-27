package com.example.noteapp.core.text

import com.example.noteapp.core.doc.RectPt
import kotlin.math.abs

/**
 * What a text frame offers: how wide it is, and how tall it may become.
 *
 * [maxHeightPoints] null means unbounded, which is the normal case for an infinite-scroll body and
 * for a text box set to grow with its contents. A bounded frame is a page: when the text does not
 * fit, [TextLayout.overflowFrom] says where the continuation has to pick up.
 */
data class TextConstraints(
    val widthPoints: Float,
    val maxHeightPoints: Float? = null,
    /** The style every paragraph role resolves against. A note-wide "body font" setting. */
    val base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    /** Where the frame's text begins, so laid-out coordinates are page coordinates. */
    val originXPoints: Float = 0f,
    val originYPoints: Float = 0f,
) {
    /** Width available to text, never negative - a frame narrower than its indents is possible. */
    val usableWidthPoints: Float get() = widthPoints.coerceAtLeast(MIN_WIDTH_POINTS)

    companion object {
        /**
         * Narrowest frame that still lays out.
         *
         * A zero or negative measure would make every line hold its forced single character and
         * grow without bound. Clamping here means a mis-sized box renders oddly rather than
         * hanging the editor.
         */
        const val MIN_WIDTH_POINTS: Float = 8f
    }
}

/** One style-homogeneous piece of a line, already positioned. */
class LineSegment(
    val from: Int,
    val to: Int,
    val style: ResolvedCharacterStyle,
    /** Left edge, in the same space as the line's own coordinates. */
    val xPoints: Float,
    val widthPoints: Float,
)

/** A bullet, number or checkbox drawn in a list item's first-line indent. */
class LineMarker(
    val text: String,
    val style: ResolvedCharacterStyle,
    val xPoints: Float,
    val widthPoints: Float,
    val kind: ListKind,
    val checked: Boolean,
)

/**
 * One line of text, measured and placed.
 *
 * [advances] holds the width of each UTF-16 code unit from [from] to [to], so turning a caret
 * offset into an x coordinate, or a tap into an offset, is a prefix sum rather than a re-measure.
 * That matters because both happen on every click, every arrow key and every frame that draws a
 * selection.
 */
class LaidOutLine(
    val paragraphIndex: Int,
    val from: Int,
    val to: Int,
    val topPoints: Float,
    val baselinePoints: Float,
    val heightPoints: Float,
    val ascentPoints: Float,
    /** Left edge of the first glyph, after indents and alignment. */
    val startXPoints: Float,
    /** Width of the glyphs, excluding spaces that hang past the margin. */
    val inkWidthPoints: Float,
    val isFirstOfParagraph: Boolean,
    val isLastOfParagraph: Boolean,
    /** Extra width given to each space by justification; zero otherwise. */
    val justifySpacePoints: Float,
    val spaceCount: Int,
    val marker: LineMarker?,
    val segments: List<LineSegment>,
    val advances: FloatArray,
) {
    val bottomPoints: Float get() = topPoints + heightPoints
    val length: Int get() = to - from
    val isEmpty: Boolean get() = to <= from

    val bounds: RectPt
        get() = RectPt(
            startXPoints,
            topPoints,
            startXPoints + inkWidthPoints + justifySpacePoints * spaceCount,
            bottomPoints,
        )

    /**
     * X coordinate of the caret at [offset] within this line.
     *
     * Includes the justification widening of any space before it, which is what keeps the caret
     * under the glyph the user is looking at on a justified line.
     */
    fun xAt(offset: Int, text: String): Float {
        val target = offset.coerceIn(from, to)
        var x = startXPoints
        var index = from
        while (index < target) {
            x += advances[index - from]
            if (justifySpacePoints != 0f && isJustifiableSpace(text, index)) {
                x += justifySpacePoints
            }
            index += 1
        }
        return x
    }

    /**
     * The offset in this line nearest to [x].
     *
     * Rounds to whichever side of a character its midpoint says, so clicking the left half of a
     * letter puts the caret before it. Lands on a grapheme cluster boundary, so a click cannot
     * split a flag emoji.
     */
    fun offsetAt(x: Float, text: String): Int {
        if (isEmpty) return from
        var cursor = startXPoints
        var index = from
        var best = from
        var bestDistance = abs(x - startXPoints)
        // Cluster by cluster, so the only offsets ever offered are ones the caret may occupy.
        while (index < to) {
            val boundary = minOf(GraphemeBreaker.next(text, index), to)
                .coerceAtLeast(index + 1)
            for (unit in index until boundary) {
                cursor += advances[unit - from]
                if (justifySpacePoints != 0f && isJustifiableSpace(text, unit)) {
                    cursor += justifySpacePoints
                }
            }
            index = boundary
            val distance = abs(x - cursor)
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        // Never offer the position after a trailing space as the caret for a click past the end:
        // that reads as a caret on the next line.
        val trailing = LineBreaker.trailingSpaceCount(text, from, to)
        val limit = if (isLastOfParagraph) to else to - trailing
        return best.coerceIn(from, maxOf(from, limit))
    }

    private fun isJustifiableSpace(text: String, index: Int): Boolean =
        index < text.length && LineBreaker.classOf(text[index]) == LineBreaker.Class.SPACE

    /** Whether [offset] falls in this line, counting the end only when the line ends a paragraph. */
    fun covers(offset: Int): Boolean = when {
        offset < from -> false
        offset < to -> true
        // The position at a wrap point belongs to the line that *starts* there, so that the caret
        // after typing the last character of a line appears at the start of the next one.
        else -> offset == to && isLastOfParagraph
    }
}

/**
 * A laid-out text frame.
 *
 * Immutable and self-contained: everything the renderer, the caret and the hit-tester need is
 * here, so a frame is laid out once per change rather than once per frame drawn.
 */
class TextLayout(
    val lines: List<LaidOutLine>,
    val paragraphs: List<RichParagraph>,
    val widthPoints: Float,
    val heightPoints: Float,
    /**
     * First position that did not fit the frame's height, or null when everything fit.
     *
     * A bounded frame always places at least one line even when that line is taller than the
     * frame, so that a chain of continuation frames always makes progress rather than looping on
     * a page too short for its own first line.
     */
    val overflowFrom: TextPosition?,
) {
    val isEmpty: Boolean get() = lines.isEmpty()
    val hasOverflow: Boolean get() = overflowFrom != null

    val bounds: RectPt get() = RectPt(0f, 0f, widthPoints, heightPoints)

    fun linesOf(paragraph: Int): List<LaidOutLine> =
        lines.filter { it.paragraphIndex == paragraph }

    /** The line holding [position], or null when it is outside what was laid out. */
    fun lineOf(position: TextPosition): LaidOutLine? {
        val inParagraph = lines.filter { it.paragraphIndex == position.paragraph }
        if (inParagraph.isEmpty()) return null
        return inParagraph.firstOrNull { it.covers(position.offset) }
            ?: inParagraph.lastOrNull { it.from <= position.offset }
            ?: inParagraph.first()
    }

    fun lineIndexOf(position: TextPosition): Int {
        val line = lineOf(position) ?: return -1
        return lines.indexOf(line)
    }

    private fun textOf(paragraph: Int): String =
        paragraphs.getOrNull(paragraph)?.text.orEmpty()

    /**
     * The caret as a thin rectangle, in frame coordinates.
     *
     * A rectangle rather than a point because the caret's height is the line's, which is what
     * makes it the right size in a heading and in a footnote without the renderer knowing either.
     */
    fun caretRect(position: TextPosition, widthPoints: Float = CARET_WIDTH_POINTS): RectPt {
        val line = lineOf(position) ?: return RectPt.EMPTY
        val x = line.xAt(position.offset, textOf(position.paragraph))
        return RectPt(x, line.topPoints, x + widthPoints, line.bottomPoints)
    }

    /**
     * Rectangles covering [range], one per line.
     *
     * A selection that spans lines is not one rectangle, and drawing it as its bounding box would
     * highlight the margins. Lines fully inside the range are extended to the frame's right edge
     * so that the selection reads as covering the line break, which is what a user expects when
     * they have selected a whole line.
     */
    fun selectionRects(range: TextRange): List<RectPt> {
        if (range.isEmpty) return emptyList()
        val from = range.start
        val to = range.end
        val result = mutableListOf<RectPt>()
        for (line in lines) {
            if (line.paragraphIndex < from.paragraph || line.paragraphIndex > to.paragraph) continue
            val text = textOf(line.paragraphIndex)
            val lower = if (line.paragraphIndex == from.paragraph) {
                maxOf(line.from, from.offset)
            } else {
                line.from
            }
            val upper = if (line.paragraphIndex == to.paragraph) {
                minOf(line.to, to.offset)
            } else {
                line.to
            }
            if (upper < lower) continue
            // An empty line inside the selection still gets a sliver, so selecting several blank
            // lines shows that they are selected.
            if (upper == lower && !(line.isEmpty && line.from >= lower)) continue
            val left = line.xAt(lower, text)
            val coversLineEnd = upper >= line.to &&
                !(line.paragraphIndex == to.paragraph && to.offset <= line.to && line.isLastOfParagraph)
            val right = if (line.isEmpty) {
                left + EMPTY_LINE_SELECTION_POINTS
            } else if (coversLineEnd) {
                maxOf(line.xAt(upper, text), line.startXPoints + line.inkWidthPoints) +
                    LINE_END_SELECTION_POINTS
            } else {
                line.xAt(upper, text)
            }
            result += RectPt(left, line.topPoints, maxOf(right, left), line.bottomPoints)
        }
        return result
    }

    /**
     * The position nearest the point ([x], [y]) in frame coordinates.
     *
     * Clamps rather than failing: a tap in the margin below the last line puts the caret at the
     * end of the text, which is what clicking in the white space under a document does everywhere
     * else.
     */
    fun positionAt(x: Float, y: Float): TextPosition {
        if (lines.isEmpty()) return TextPosition.START
        val line = lines.firstOrNull { y < it.bottomPoints } ?: lines.last()
        val offset = line.offsetAt(x, textOf(line.paragraphIndex))
        return TextPosition(line.paragraphIndex, offset)
    }

    /** The whole word under the point, for a double-click. */
    fun wordAt(x: Float, y: Float): TextRange {
        val position = positionAt(x, y)
        val text = textOf(position.paragraph)
        if (text.isEmpty()) return TextRange.collapsed(position)
        return TextRange(
            anchor = position.withOffset(WordBoundary.startOfWord(text, position.offset)),
            focus = position.withOffset(WordBoundary.endOfWord(text, position.offset)),
        )
    }

    /** The whole paragraph under the point, for a triple-click. */
    fun paragraphAt(x: Float, y: Float): TextRange {
        val position = positionAt(x, y)
        val length = paragraphs.getOrNull(position.paragraph)?.length ?: 0
        return TextRange(position.withOffset(0), position.withOffset(length))
    }

    companion object {
        const val CARET_WIDTH_POINTS: Float = 1.2f

        /** Width of the highlight shown for a selected blank line. */
        const val EMPTY_LINE_SELECTION_POINTS: Float = 4f

        /** Width added past the last glyph when a selection covers a line break. */
        const val LINE_END_SELECTION_POINTS: Float = 4f

        val EMPTY = TextLayout(
            lines = emptyList(),
            paragraphs = emptyList(),
            widthPoints = 0f,
            heightPoints = 0f,
            overflowFrom = null,
        )
    }
}
