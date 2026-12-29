package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue

/**
 * The stacking order of the things that float on a page.
 *
 * Text boxes (sticky notes among them), tables, pictures and placed PDF pages share one order:
 * their order among the page's children. The page's own flowing text is always beneath them and
 * ink above - a picture brought to the front still has handwriting written over it, which
 * is what annotating one means.
 *
 * The exception is ink that was sent to the back. It is [isStacked]: it lies at its own place in this same
 * order, under whatever comes after it.
 *
 * One order for all of them, not one per kind, because the question a person asks is "put this
 * picture on top of that note", and a picture that could only ever go above other pictures would
 * answer a different question.
 */
private val FLOATING_TYPES = setOf(ObjectTypes.TEXT_BOX, ObjectTypes.TABLE, ObjectTypes.IMAGE, ObjectTypes.GRAPH, ObjectTypes.AUDIO_TRACK)

/** True for a PDF marker that has its own placement, rather than being the whole page. */
fun DocumentState.isPlacedPdf(target: ObjectId): Boolean =
    typeOf(target) == ObjectTypes.PDF_PAGE && field(target, Fields.TRANSFORM) != null

/** The floating objects of [page], bottom first. */
fun DocumentState.floatingObjectsOn(page: ObjectId): List<ObjectId> =
    children(page, FLOATING_TYPES + ObjectTypes.PDF_PAGE).filter { typeOf(it) != ObjectTypes.PDF_PAGE || isPlacedPdf(it) }

/** Whether [stroke] lies among the floating objects, at its place in the order, and not over all of them. */
fun DocumentState.isStacked(stroke: ObjectId): Boolean = (field(stroke, Fields.STACKED) as? FieldValue.Bool)?.value == true

/**
 * Moves [target] one step up the stack, past the floating object directly above it. False when it
 * is already on top, is locked, or does not float. Strokes that lie directly over each other are one step.
 */
fun NoteDocument.bringForward(target: ObjectId): Boolean = restack(target, up = true)

/** Moves [target] one step down the stack. False when it is already at the bottom, or locked. */
fun NoteDocument.sendBackward(target: ObjectId): Boolean = restack(target, up = false)

private fun NoteDocument.restack(target: ObjectId, up: Boolean): Boolean {
    if (state.isLocked(target)) return false
    val page = state.field(target, com.example.noteapp.core.oplog.StructuralFields.PARENT)
        ?.let { (it as? com.example.noteapp.core.oplog.FieldValue.Ref)?.value } ?: return false
    val floating = state.floatingObjectsOn(page).toSet()
    if (target !in floating) return false
    val stack = state.children(page).filter { it in floating || state.isStacked(it) }
    val step = if (up) 1 else -1
    var at = stack.indexOf(target) + step
    var neighbour = stack.getOrNull(at) ?: return false
    // A drawing is many strokes, and nobody would press the button once for each.
    while (neighbour !in floating) {
        at += step
        neighbour = stack.getOrNull(at)?.takeIf { it !in floating } ?: break
    }
    // Positions are among *all* the page's children - strokes and paragraphs share the keys - so
    // the move is expressed against the neighbour's place in that list, minus the target itself.
    val others = state.children(page).filterNot { it == target }
    val place = others.indexOf(neighbour)
    moveWithinParent(target, page, if (up) place + 1 else place)
    return true
}
