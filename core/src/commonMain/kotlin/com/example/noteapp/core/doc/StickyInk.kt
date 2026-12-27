package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue

/**
 * Ink that belongs to a sticky note.
 *
 * Whatever is drawn on a sticky note is attached to it: moving the note carries the drawing along,
 * deleting the note deletes the drawing, and one undo puts either back. The attachment is a
 * reference from the stroke to the note, decided when the stroke is committed - and decided again
 * whenever the stroke is moved by a selection, so ink dragged off a note stops following it and ink
 * dropped onto one starts.
 *
 * ## Which note, and what "on" means
 *
 * The note whose body contains the **centre of the stroke's bounds**; where notes overlap, the one
 * highest in the stacking order. The centre, not the first point or any point, because a word
 * written across a note belongs to it even if a tail of the last letter runs over the edge, and a
 * line scored along the edge from outside does not.
 *
 * Ink drawn before this existed, or on the bare page, is not attached and nothing changes for it.
 */
object InkAttachment {

    /**
     * The note a stroke with [bounds] was drawn on, from [candidates] - each a note's id and where
     * its body is, bottom of the stacking order first - or null for the bare page.
     */
    fun targetFor(bounds: RectPt, candidates: List<Pair<ObjectId, RectPt>>): ObjectId? {
        val x = (bounds.left + bounds.right) / 2f
        val y = (bounds.top + bounds.bottom) / 2f
        return candidates.lastOrNull { (_, body) -> body.contains(x, y) }?.first
    }
}

/** The live sticky note [stroke] is attached to, or null. A deleted or missing note attaches nothing. */
fun DocumentState.attachedNoteOf(stroke: ObjectId): ObjectId? {
    val note = (field(stroke, Fields.ATTACHED_TO) as? FieldValue.Ref)?.value ?: return null
    return note.takeIf { exists(it) && !isDeleted(it) }
}

/** The live strokes attached to the sticky note [note], bottom first. */
fun DocumentState.inkAttachedTo(note: ObjectId): List<ObjectId> {
    val page = parentOf(note) ?: return emptyList()
    return strokesOn(page).filter { attachedNoteOf(it) == note }
}
