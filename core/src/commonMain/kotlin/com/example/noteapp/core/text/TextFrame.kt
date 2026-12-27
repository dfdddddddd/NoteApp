package com.example.noteapp.core.text

import com.example.noteapp.core.doc.RectPt
import kotlinx.serialization.Serializable

/** How a text frame sizes itself when its contents do not fill it, or overflow it. */
@Serializable
enum class FrameSizing {
    /**
     * The frame keeps its size; text that does not fit overflows.
     *
     * A page's body. The overflow goes to the next frame in the chain, or is reported so the
     * editor can add one.
     */
    FIXED,

    /** The frame grows downwards to hold its text. A text box, and a table cell. */
    GROW_HEIGHT,

    /** The frame grows downwards without bound and has no overflow. An infinite-scroll body. */
    UNBOUNDED,
}

/** Where text sits when it is shorter than its frame. */
@Serializable
enum class VerticalAlign { TOP, MIDDLE, BOTTOM }

/**
 * A text frame's geometry, independent of what is in it.
 *
 * Insets rather than a smaller rectangle, because the frame's outer rectangle is what the user
 * drags and what a background or border is drawn on, while the text has to stay clear of that
 * border. Keeping them separate means resizing a box does not silently change its padding.
 */
@Serializable
data class TextFrameSpec(
    val insetLeftPoints: Float = DEFAULT_INSET_POINTS,
    val insetTopPoints: Float = DEFAULT_INSET_POINTS,
    val insetRightPoints: Float = DEFAULT_INSET_POINTS,
    val insetBottomPoints: Float = DEFAULT_INSET_POINTS,
    val sizing: FrameSizing = FrameSizing.FIXED,
    val verticalAlign: VerticalAlign = VerticalAlign.TOP,
    /**
     * The colour the frame is filled with, or null for none.
     *
     * What makes a text box a sticky note. A filled frame is drawn on its own colour whatever the
     * paper does, so its text is laid out in the default dark ink rather than the theme's: pale
     * text on a yellow square is unreadable in a dark theme.
     */
    val fill: com.example.noteapp.core.doc.ArgbColor? = null,
) {
    /** The area text may occupy inside [outer]. */
    fun textAreaIn(outer: RectPt): RectPt = RectPt(
        left = outer.left + insetLeftPoints,
        top = outer.top + insetTopPoints,
        right = (outer.right - insetRightPoints).coerceAtLeast(outer.left + insetLeftPoints),
        bottom = (outer.bottom - insetBottomPoints).coerceAtLeast(outer.top + insetTopPoints),
    )

    /**
     * Constraints for laying text out in [outer].
     *
     * A growing or unbounded frame passes no height, so the engine never reports overflow for one
     * - which is the difference between a text box that gets taller and one that hides what you
     * typed.
     */
    fun constraintsIn(
        outer: RectPt,
        base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    ): TextConstraints {
        val area = textAreaIn(outer)
        return TextConstraints(
            widthPoints = area.width,
            maxHeightPoints = if (sizing == FrameSizing.FIXED) area.height else null,
            base = base,
            originXPoints = area.left,
            originYPoints = area.top,
        )
    }

    /** Outer height needed to hold text of [textHeightPoints]. */
    fun outerHeightFor(textHeightPoints: Float): Float =
        textHeightPoints + insetTopPoints + insetBottomPoints

    /** Vertical offset of the text inside [outer] once its height is known. */
    fun verticalOffsetIn(outer: RectPt, textHeightPoints: Float): Float {
        val area = textAreaIn(outer)
        val slack = (area.height - textHeightPoints).coerceAtLeast(0f)
        return when (verticalAlign) {
            VerticalAlign.TOP -> 0f
            VerticalAlign.MIDDLE -> slack / 2f
            VerticalAlign.BOTTOM -> slack
        }
    }

    companion object {
        /** Breathing room between a box's border and its text. About 3.5 mm. */
        const val DEFAULT_INSET_POINTS: Float = 10f

        /** A page's flowing body: fixed, so it overflows onto the next page. */
        val PAGE_BODY = TextFrameSpec(sizing = FrameSizing.FIXED)

        /** An infinite-scroll body: no bound, so nothing ever overflows. */
        val SCROLL_BODY = TextFrameSpec(sizing = FrameSizing.UNBOUNDED)

        /** A floating box: grows downwards as it is typed into. */
        val BOX = TextFrameSpec(sizing = FrameSizing.GROW_HEIGHT)

        /** A sticky note: a box that is filled, with room round its text, growing as it is typed. */
        fun sticky(fill: com.example.noteapp.core.doc.ArgbColor): TextFrameSpec = TextFrameSpec(
            insetLeftPoints = STICKY_INSET_POINTS,
            insetTopPoints = STICKY_INSET_POINTS,
            insetRightPoints = STICKY_INSET_POINTS,
            insetBottomPoints = STICKY_INSET_POINTS,
            sizing = FrameSizing.GROW_HEIGHT,
            fill = fill,
        )

        const val STICKY_INSET_POINTS: Float = 12f

        /** A table cell: tight insets, and grows to set its row height. */
        val CELL = TextFrameSpec(
            insetLeftPoints = 4f,
            insetTopPoints = 3f,
            insetRightPoints = 4f,
            insetBottomPoints = 3f,
            sizing = FrameSizing.GROW_HEIGHT,
        )
    }
}

/**
 * One frame of a flowing chain, and the slice of the text it shows.
 *
 * [firstParagraph] and [firstOffset] say where in the *chain's* paragraph list this frame starts,
 * so a caret inside it can be translated back to a document position. [toDocument] and
 * [fromDocument] are that translation, and they are the only places the shift is applied - which
 * is what stops a caret on page three being recorded as a caret on page one.
 */
class FlowFrame(
    val layout: TextLayout,
    val firstParagraph: Int,
    val firstOffset: Int,
) {
    val isEmpty: Boolean get() = layout.isEmpty

    /** A position inside this frame, as a position in the chain's paragraph list. */
    fun toDocument(position: TextPosition): TextPosition = TextPosition(
        paragraph = position.paragraph + firstParagraph,
        offset = if (position.paragraph == 0) position.offset + firstOffset else position.offset,
    )

    /** A chain position as a position inside this frame, or null when it is not in this frame. */
    fun fromDocument(position: TextPosition): TextPosition? {
        val local = position.paragraph - firstParagraph
        if (local < 0 || local >= layout.paragraphs.size) return null
        val offset = if (local == 0) position.offset - firstOffset else position.offset
        if (offset < 0) return null
        return TextPosition(local, offset)
    }

    /** Whether a chain position falls inside this frame. */
    operator fun contains(position: TextPosition): Boolean {
        val local = fromDocument(position) ?: return false
        return layout.lineOf(local) != null
    }
}

/**
 * Text flowed through a chain of frames.
 *
 * ## Linked frames, not moving paragraphs
 *
 * A paged note's body overflows from one page to the next. The obvious implementation - move the
 * paragraph that no longer fits to the next page's block - is the wrong one: it turns one keystroke
 * into a reparenting operation, and a paragraph typed near a page break would bounce between two
 * parents as it grew. So the chain's *head* owns every paragraph and each continuation frame
 * renders a later slice of the same list. Typing is always one field write, however near a page
 * boundary it happens.
 *
 * ## How a partial paragraph is laid out
 *
 * A frame usually begins in the middle of a paragraph. Rather than teaching the layout engine to
 * start at an offset, the first paragraph of each continuation is *sliced* at that offset and the
 * shift is recorded on the [FlowFrame]. The engine stays simple and the slicing is the same
 * operation [RichParagraph.substring] already provides.
 */
class TextFlow(private val engine: TextLayoutEngine) {

    /**
     * Lays [paragraphs] through [frames] in order.
     *
     * Returns one [FlowFrame] per frame given, plus - as [FlowResult.remaining] - where the text
     * ran off the end of the last frame, if it did. A caller holding that non-null knows it needs
     * another page.
     */
    fun flow(
        paragraphs: List<RichParagraph>,
        frames: List<TextConstraints>,
    ): FlowResult {
        if (frames.isEmpty()) {
            return FlowResult(emptyList(), if (paragraphs.isEmpty()) null else TextPosition.START)
        }
        val result = mutableListOf<FlowFrame>()
        var startParagraph = 0
        var startOffset = 0

        for (constraints in frames) {
            if (startParagraph >= paragraphs.size) {
                // The text ran out before the frames did. An empty frame still exists - a blank
                // second page is a real page - so it is laid out empty rather than omitted.
                result += FlowFrame(
                    layout = engine.layout(emptyList(), constraints),
                    firstParagraph = startParagraph,
                    firstOffset = 0,
                )
                continue
            }
            val slice = sliceFrom(paragraphs, startParagraph, startOffset)
            val layout = engine.layout(slice, constraints)
            result += FlowFrame(layout, startParagraph, startOffset)

            val overflow = layout.overflowFrom
            if (overflow == null) {
                startParagraph = paragraphs.size
                startOffset = 0
                continue
            }
            val nextParagraph = startParagraph + overflow.paragraph
            val nextOffset = if (overflow.paragraph == 0) {
                overflow.offset + startOffset
            } else {
                overflow.offset
            }
            // The engine guarantees at least one line per frame, so this always advances; without
            // that, a page shorter than its own first line would loop here forever.
            if (nextParagraph == startParagraph && nextOffset <= startOffset) {
                startParagraph += 1
                startOffset = 0
            } else {
                startParagraph = nextParagraph
                startOffset = nextOffset
            }
        }

        val remaining = if (startParagraph < paragraphs.size) {
            TextPosition(startParagraph, startOffset)
        } else {
            null
        }
        return FlowResult(result, remaining)
    }

    /**
     * How many frames of [constraints] the text needs.
     *
     * What "add pages until the text fits" asks. Capped, so a single paragraph that somehow cannot
     * be placed cannot ask for a million pages.
     */
    fun frameCountFor(
        paragraphs: List<RichParagraph>,
        constraints: TextConstraints,
        limit: Int = MAX_FRAMES,
    ): Int {
        if (paragraphs.isEmpty()) return 1
        var count = 0
        var frames = 1
        while (frames <= limit) {
            val result = flow(paragraphs, List(frames) { constraints })
            count = frames
            if (result.remaining == null) break
            frames += 1
        }
        return count
    }

    private fun sliceFrom(
        paragraphs: List<RichParagraph>,
        fromParagraph: Int,
        fromOffset: Int,
    ): List<RichParagraph> {
        val tail = paragraphs.subList(fromParagraph, paragraphs.size)
        if (fromOffset <= 0) return tail
        val first = tail.first()
        val sliced = first.substring(fromOffset, first.length)
        // A continuation of a wrapped paragraph is not a new paragraph, so it keeps neither the
        // space before it nor its list marker - both already appeared on the page it started on.
        val continued = sliced.copy(
            style = sliced.style.copy(
                spaceBeforePoints = 0f,
                listKind = ListKind.NONE,
                firstLineIndentPoints = 0f,
                indentPoints = sliced.style.metrics().indentPoints,
            ),
        )
        return listOf(continued) + tail.drop(1)
    }

    companion object {
        /** Guard on [frameCountFor]. Two hundred pages is the spec's stated large note. */
        const val MAX_FRAMES: Int = 400
    }
}

/** The frames a flow produced, and where the text overran them. */
class FlowResult(
    val frames: List<FlowFrame>,
    /** Where the text ran past the last frame, or null when it all fit. */
    val remaining: TextPosition?,
) {
    val hasOverflow: Boolean get() = remaining != null

    /** Total height of the text placed, for a frame set that grows. */
    val heightPoints: Float get() = frames.sumOf { it.layout.heightPoints.toDouble() }.toFloat()

    /** The frame holding [position], or null. */
    fun frameOf(position: TextPosition): FlowFrame? = frames.firstOrNull { position in it }
}
