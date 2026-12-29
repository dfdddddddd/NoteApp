package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.doubleOrNull

/**
 * A picture anchored to the page's text, as opposed to placed freely on the page.
 *
 * ## What "anchored to text" means here
 *
 * The picture still floats over the page - text does not make room for it - but it is pinned to a
 * paragraph of the page's flowing text and keeps its distance below that paragraph's top. Type
 * above it and it moves down with its paragraph; delete text above it and it moves up. This is
 * Word's "move with text", which is what was asked for; a picture laid out *inside* the text, with
 * lines making room for it, would be a change to the text engine and is a different feature.
 *
 * ## The stored position stays meaningful
 *
 * Where an anchored picture is *drawn* is worked out from the laid-out text each time, so it is never
 * written as the text reflows (that would put a transaction in the undo stack for every keystroke
 * above a picture). The stored transform is kept as the picture's last explicitly placed position,
 * which is where it falls back to if its paragraph is deleted or is no longer on its page - a
 * picture that loses its anchor stays where it was last put rather than vanishing.
 */
data class TextAnchor(val paragraph: ObjectId, val dy: Float)

fun DocumentState.textAnchorOf(image: ObjectId): TextAnchor? {
    val paragraph = (field(image, Fields.TEXT_ANCHOR) as? FieldValue.Ref)?.value ?: return null
    val dy = field(image, Fields.TEXT_ANCHOR_DY).doubleOrNull()?.toFloat() ?: return null
    if (!exists(paragraph) || isDeleted(paragraph)) return null
    return TextAnchor(paragraph, dy)
}

/** True when [image] is anchored to the text, whether or not its paragraph can be found right now. */
fun DocumentState.isAnchoredToText(image: ObjectId): Boolean =
    field(image, Fields.TEXT_ANCHOR) is FieldValue.Ref

object TextAnchoring {

    /** One paragraph of laid-out text on a page: its id and the top of its first line, in page points. */
    data class ParagraphTop(val paragraph: ObjectId, val top: Float)

    /**
     * The paragraph a picture whose top is at [imageTop] belongs to: the last one that starts at or
     * above it - the text it sits beside or below. A picture above all the text belongs to the first
     * paragraph. Null when there is no text.
     */
    fun paragraphFor(imageTop: Float, paragraphs: List<ParagraphTop>): ParagraphTop? {
        if (paragraphs.isEmpty()) return null
        val sorted = paragraphs.sortedBy { it.top }
        return sorted.lastOrNull { it.top <= imageTop } ?: sorted.first()
    }

    /**
     * Where a picture is drawn: its stored place, or - when it is anchored to a paragraph that is on
     * the page - that paragraph's top plus its offset. Only the vertical position follows the text.
     */
    fun resolve(stored: Transform, anchor: TextAnchor?, paragraphs: List<ParagraphTop>): Transform {
        if (anchor == null) return stored
        val top = paragraphs.firstOrNull { it.paragraph == anchor.paragraph }?.top ?: return stored
        return stored.copy(y = top + anchor.dy)
    }
}

/**
 * Locks [image] to [paragraph], keeping it exactly where it is now - [placed] is where it is
 * drawn, and the offset is measured from [paragraphTop]. One undo step.
 */
fun NoteDocument.anchorToText(image: ObjectId, placed: Transform, paragraph: ObjectId, paragraphTop: Float) {
    if (state.isLocked(image)) return
    edit("Anchor to text") {
        setSpec(image, Fields.TRANSFORM, placed)
        set(image, Fields.TEXT_ANCHOR, FieldValue.Ref(paragraph))
        setFloat(image, Fields.TEXT_ANCHOR_DY, placed.y - paragraphTop)
    }
}

/** Frees [image] to move on its own, leaving it where it is drawn now ([placed]). One undo step. */
fun NoteDocument.freeFromText(image: ObjectId, placed: Transform) {
    if (state.isLocked(image)) return
    edit("Free moving") {
        setSpec(image, Fields.TRANSFORM, placed)
        clear(image, Fields.TEXT_ANCHOR)
        clear(image, Fields.TEXT_ANCHOR_DY)
    }
}

/**
 * Moves or resizes an anchored picture: it stays locked, to whichever paragraph it is now beside, so
 * dragging it past a paragraph re-pins it there. One undo step per drag, like any move.
 */
fun NoteDocument.moveAnchoredToText(
    image: ObjectId,
    placed: Transform,
    paragraph: ObjectId,
    paragraphTop: Float,
    coalesceKey: String? = null,
    /** Where it is now, which the text decides and not what was stored last. */
    from: Transform = state.transformOfObject(image),
) {
    if (state.isLocked(image)) return
    val (dx, dy) = placed.asShown().x - from.asShown().x to placed.asShown().y - from.asShown().y
    val group = state.carriedWith(listOf(image))
    edit("Move", coalesceKey) {
        if (dx != 0f || dy != 0f) carry(group, dx, dy, moved = listOf(image))
        setSpec(image, Fields.TRANSFORM, placed)
        set(image, Fields.TEXT_ANCHOR, FieldValue.Ref(paragraph))
        setFloat(image, Fields.TEXT_ANCHOR_DY, placed.y - paragraphTop)
    }
}
