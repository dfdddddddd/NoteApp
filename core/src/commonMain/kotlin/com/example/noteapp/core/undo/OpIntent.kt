package com.example.noteapp.core.undo

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.FieldValue

/**
 * A mutation described without a stamp.
 *
 * Undo cannot work by removing operations from the log: the log is append-only, and another
 * device may already have the operation being undone. So an undo *appends* the inverse mutation
 * with a fresh, higher [com.example.noteapp.core.oplog.OpId], which then wins the
 * last-writer-wins comparison. An intent is the recipe for that mutation, waiting for a stamp.
 *
 * The side benefit is that undo history and sync need no reconciliation: an undone edit is just a
 * later edit, so it merges exactly like any other.
 */
sealed interface OpIntent {
    val target: ObjectId

    data class Create(
        override val target: ObjectId,
        val type: String,
        val fields: Map<String, FieldValue>,
    ) : OpIntent

    data class Set(
        override val target: ObjectId,
        val field: String,
        val value: FieldValue,
    ) : OpIntent
}

/**
 * One user-visible action: what it did, and what would put things back.
 *
 * [forward] is the redo recipe and [inverse] the undo recipe. They are not mirror images in one
 * respect - see the note on tombstones in [com.example.noteapp.core.doc.NoteDocument.Editor.create].
 */
data class RecordedTransaction(
    val label: String,
    val forward: List<OpIntent>,
    val inverse: List<OpIntent>,
    /**
     * Groups consecutive transactions into one undo step.
     *
     * Typing is the case this exists for. Every keystroke is its own transaction, because that is
     * what makes it durable - the journal is flushed per transaction, so a crash loses at most the
     * letter in flight. But one undo per letter would make undo useless for text. A non-null key
     * says "this continues the same user action as the previous transaction with the same key", and
     * [UndoManager] folds the two together.
     *
     * Durability is unaffected: coalescing changes only how far one press of undo goes back.
     *
     * Deciding *when* a burst ends is the caller's job, not this type's. A key therefore carries
     * whatever distinguishes one burst from the next - the paragraph being typed into plus a
     * counter the editor bumps on a pause, a caret move or any other kind of edit - which keeps
     * the clock out of the undo stack.
     */
    val coalesceKey: String? = null,
) {
    val isEmpty: Boolean get() = forward.isEmpty()

    /**
     * This transaction with [next] folded into it.
     *
     * Both lists simply concatenate. Undo applies the inverse list reversed, so appending [next]'s
     * inverse puts it first on the way back out - which unwinds the later edit before the earlier
     * one, as it must.
     */
    fun mergedWith(next: RecordedTransaction): RecordedTransaction = copy(
        forward = forward + next.forward,
        inverse = inverse + next.inverse,
    )
}
