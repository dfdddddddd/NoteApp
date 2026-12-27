package com.example.noteapp.core.undo

import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.stringOrNull

/**
 * Per-note undo and redo stacks.
 *
 * Unlimited by default, as the spec requires. That is affordable because an entry stores *field
 * values*, not content: undoing a stroke needs the stroke's id and its tombstone flag, never its
 * thousands of points, which are immutable on disk and referenced rather than copied. A long
 * session of drawing therefore costs a few hundred bytes per stroke of undo history.
 *
 * History is per note and per session: it is not persisted, because restoring it would mean
 * replaying intents against a document that may have been changed elsewhere in the meantime.
 * Version history (milestone 12) is the durable mechanism, and the operation log makes it cheap.
 */
class UndoManager(private val limit: Int = UNLIMITED) {

    private val undoStack = ArrayDeque<RecordedTransaction>()
    private val redoStack = ArrayDeque<RecordedTransaction>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** For "Undo <action>" menu labels. */
    val undoLabel: String? get() = undoStack.lastOrNull()?.label
    val redoLabel: String? get() = redoStack.lastOrNull()?.label

    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    /**
     * Records a newly committed transaction. Drops the redo stack, since redoing after a new edit
     * would apply an intent against state it was never computed for.
     */
    fun record(transaction: RecordedTransaction) {
        if (transaction.isEmpty) return
        val previous = undoStack.lastOrNull()
        // A typing burst is one undo step. See RecordedTransaction.coalesceKey.
        if (previous != null &&
            transaction.coalesceKey != null &&
            previous.coalesceKey == transaction.coalesceKey
        ) {
            undoStack[undoStack.lastIndex] = previous.mergedWith(transaction)
            redoStack.clear()
            return
        }
        undoStack.addLast(transaction)
        redoStack.clear()
        trim()
    }

    fun takeUndo(): RecordedTransaction? = undoStack.removeLastOrNull()

    fun takeRedo(): RecordedTransaction? = redoStack.removeLastOrNull()

    fun pushRedo(transaction: RecordedTransaction) {
        redoStack.addLast(transaction)
    }

    /** Re-arms undo after a redo, without clearing the redo stack. */
    fun pushUndo(transaction: RecordedTransaction) {
        undoStack.addLast(transaction)
        trim()
    }

    /**
     * Forgets what could be redone, keeping what could be undone.
     *
     * For an action that took something back and then did not leave a new edit in its place: the
     * thing it took back must not stay one redo away, or pressing Redo brings back a change the
     * user never saw as a change.
     */
    fun clearRedo() {
        redoStack.clear()
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    /** Which of [names] undoing or redoing something would write into a field again. */
    fun mentionedTexts(names: Set<String>): Set<String> {
        val found = mutableSetOf<String>()
        fun look(value: FieldValue) { value.stringOrNull()?.let { if (it in names) found += it } }
        for (transaction in undoStack + redoStack) for (intent in transaction.forward + transaction.inverse) when (intent) {
            is OpIntent.Set -> look(intent.value)
            is OpIntent.Create -> intent.fields.values.forEach(::look)
        }
        return found
    }

    private fun trim() {
        if (limit <= 0) return
        while (undoStack.size > limit) undoStack.removeFirst()
    }

    companion object {
        const val UNLIMITED: Int = -1
    }
}
