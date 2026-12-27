package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.NoteJsonComplete
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.jsonMergeInto
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FractionalIndex
import com.example.noteapp.core.oplog.LamportClock
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.StructuralFields
import com.example.noteapp.core.oplog.TxId
import com.example.noteapp.core.oplog.jsonOrNull
import com.example.noteapp.core.undo.OpIntent
import com.example.noteapp.core.undo.RecordedTransaction
import com.example.noteapp.core.undo.UndoManager
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * An open note: materialised state, the clock that stamps new edits, and the only door through
 * which edits are allowed.
 *
 * Every change goes through [edit], which bundles the resulting operations into one transaction.
 * That boundary is doing real work:
 *
 * * it is the unit of undo, so one stroke is one undo step rather than six field writes;
 * * it is the unit of **durability** - [OperationSink.commit] is called once per transaction and
 *   flushes the journal, which is what bounds a crash to "at most the stroke in progress";
 * * it will be the unit of review when sync or AI proposes a change (milestones 13-14).
 *
 * One note has one writer at a time, and that is now *enforced* rather than assumed: every
 * transaction, undo and redo runs under [lock], the same lock the store's snapshot and the ink
 * cache take. The structures themselves stay unsynchronised - the lock is per note and reentrant,
 * so the pen path pays one uncontended acquisition per transaction, not one per register write.
 * Readers that fill derived caches (the sorted-children cache, the ink cache) must take [lock]
 * too; [withDocumentLock] is the door.
 */
class NoteDocument(
    val noteId: NoteId,
    val state: DocumentState,
    private val lamport: LamportClock,
    private val wallClock: Clock,
    private val sink: OperationSink,
    val undoManager: UndoManager = UndoManager(),
    private val random: Random = Random.Default,
    /**
     * Mutual exclusion for this note. Shared with the [com.example.noteapp.core.format.NoteStore]
     * handle that owns the journal, so an edit, a snapshot and a compaction can never interleave.
     */
    val lock: NoteLock = NoOpNoteLock,
) {

    /** Where committed operations go: the journal in production, a list in tests. */
    fun interface OperationSink {
        fun commit(operations: List<Operation>)
    }

    val actor: ActorId get() = lamport.actor

    /** Greatest stamp this document has seen. The snapshot writer records it as a watermark. */
    val highestOpId get() = state.highestOpId

    private val _revision = MutableStateFlow(0)

    /**
     * How many times this document has changed, as observable state.
     *
     * One writer is shared by everything looking at a note - see `NoteSessions` - and since
     * milestone 5 that can be two editors at once: the same note open in two panes, so that page
     * one can be read while page ten is written. The second pane has its own derived
     * state - the page list, the stroke count, the canvas extent - and nothing told it to
     * recompute, so a stroke drawn in one pane did not appear in the other.
     *
     * A counter rather than the operations themselves, because what a viewer needs to know is
     * "something changed, look again" and its caches already diff against the document
     * ([com.example.noteapp.core.ink.PageInkCache]). It is a [kotlinx.coroutines.flow.StateFlow]
     * rather than a listener list so that an observer coalesces naturally: an editor that caused
     * the change has already refreshed by the time the collector runs, and skips.
     *
     * Undo and redo bump it too. They are changes to the document like any other.
     */
    val revision: StateFlow<Int> get() = _revision.asStateFlow()

    /** Says "look again" when a file the note already names has arrived. */
    fun noticeArrival() { _revision.value += 1 }

    fun newObjectId(): ObjectId = Ids.obj(random)

    fun nowMillis(): Long = wallClock.nowMillis()

    /**
     * Runs [block] as one transaction and commits whatever it changed.
     *
     * Reads inside the block see earlier writes from the same block, because each mutation is
     * applied as it is issued. A block that changes nothing commits nothing and leaves undo
     * history untouched.
     */
    fun <T> edit(
        label: String,
        /**
         * Folds this transaction into the previous one for undo, when both carry the same key.
         *
         * Only typing uses it. See [RecordedTransaction.coalesceKey] for why it exists and why
         * the caller rather than the undo stack decides where a burst ends.
         */
        coalesceKey: String? = null,
        /**
         * False for bookkeeping the person did not ask to be able to undo - starting and finishing
         * an audio recording. Written to the journal like any edit, but kept off the undo stack, so
         * undo after stopping a recording undoes the last stroke, not the recording.
         */
        undoable: Boolean = true,
        block: Editor.() -> T,
    ): T = lock.withNoteLock {
        val editor = Editor(this, TxId(Base62.random(TX_ID_LENGTH, random)))
        val result = editor.block()
        if (editor.operations.isNotEmpty()) {
            sink.commit(editor.operations.toList())
            if (undoable) undoManager.record(
                RecordedTransaction(
                    label = label,
                    forward = editor.forward.toList(),
                    inverse = editor.inverse.toList(),
                    coalesceKey = coalesceKey,
                ),
            )
            // Last: whoever is told may look at once, and what can be undone is part of what they show.
            _revision.value += 1
        }
        result
    }

    /**
     * Runs [block] holding this note's lock, for reads that must not interleave with a writer.
     *
     * Derived state is not innocent: [DocumentState.children] fills a cache, the ink cache loads
     * geometry, and a snapshot walks every object - all of which corrupt or tear if a writer runs
     * under them. Reentrant, so taking it around a block that also edits is fine.
     */
    fun <T> withDocumentLock(block: () -> T): T = lock.withNoteLock(block)

    /**
     * Takes in changes made on another device.
     *
     * Written to the journal like any edit and kept off the undo stack: undo takes back what was
     * done here. Changes already in the document do nothing, and are not written again.
     *
     * @return how many of [operations] changed anything.
     */
    fun merge(operations: List<Operation>): Int = lock.withNoteLock {
        val news = operations.filter { op ->
            lamport.observe(op.id)
            val before = state.registerOf(op)
            state.apply(op) || before != state.registerOf(op)
        }
        if (news.isNotEmpty()) {
            sink.commit(news)
            _revision.value += 1
        }
        news.size
    }

    /** Reverts the most recent transaction by appending its inverse. */
    fun undo(): Boolean = lock.withNoteLock {
        val transaction = undoManager.takeUndo() ?: return@withNoteLock false
        // Reversed: a transaction that wrote the same field twice must unwind to the value it
        // held before the first write.
        applyIntents(transaction.inverse.asReversed())
        undoManager.pushRedo(transaction)
        _revision.value += 1
        true
    }

    fun redo(): Boolean = lock.withNoteLock {
        val transaction = undoManager.takeRedo() ?: return@withNoteLock false
        applyIntents(transaction.forward)
        undoManager.pushUndo(transaction)
        _revision.value += 1
        true
    }

    private fun applyIntents(intents: List<OpIntent>) {
        if (intents.isEmpty()) return
        val tx = TxId(Base62.random(TX_ID_LENGTH, random))
        val operations = intents.map { intent ->
            when (intent) {
                is OpIntent.Create -> Operation.CreateObject(
                    id = lamport.tick(),
                    tx = tx,
                    target = intent.target,
                    type = intent.type,
                    fields = intent.fields,
                )

                is OpIntent.Set -> Operation.SetField(
                    id = lamport.tick(),
                    tx = tx,
                    target = intent.target,
                    field = intent.field,
                    value = intent.value,
                )
            }
        }
        operations.forEach(state::apply)
        sink.commit(operations)
    }

    /**
     * Collects the operations of one transaction.
     *
     * Obtained only from [edit]; it applies each mutation to [NoteDocument.state] immediately and
     * records both the redo recipe and the undo recipe as it goes.
     */
    class Editor internal constructor(
        val document: NoteDocument,
        val txId: TxId,
    ) {
        internal val operations = mutableListOf<Operation>()
        internal val forward = mutableListOf<OpIntent>()
        internal val inverse = mutableListOf<OpIntent>()

        val state: DocumentState get() = document.state

        /**
         * Creates an object and parents it.
         *
         * Pass [id] when the caller has already used the id for something else - a stroke's point
         * file is written as `strokes/<id>.stroke` *before* the object is created, so that an
         * operation referring to a file is never durable before the file is.
         *
         * The redo recipe carries an extra `deleted = false` write that the first application does
         * not emit. Undo tombstones the object, so redo has to lift the tombstone; without it,
         * redrawing an undone stroke would silently do nothing. Keeping that write out of the
         * first application avoids storing a redundant `deleted = false` register on every one of
         * the 10 000 strokes a large note may hold.
         */
        fun create(
            type: String,
            parent: ObjectId? = null,
            order: FractionalIndex? = null,
            fields: Map<String, FieldValue> = emptyMap(),
            id: ObjectId = document.newObjectId(),
        ): ObjectId {
            val opId = document.lamport.tick()
            // No explicit position means "append". The key comes from this operation's Lamport
            // counter, which keeps it short however many siblings there are - see
            // FractionalIndex.ofOrdinal. Callers that need a specific position pass [order].
            val resolvedOrder = order ?: parent?.let { parentId ->
                FractionalIndex.append(
                    last = state.children(parentId).lastOrNull()?.let(state::orderOf),
                    ordinal = opId.lamport,
                )
            }
            val structural = buildMap {
                putAll(fields)
                if (parent != null) put(StructuralFields.PARENT, FieldValue.Ref(parent))
                if (resolvedOrder != null) {
                    put(StructuralFields.ORDER, FieldValue.Order(resolvedOrder))
                }
            }
            val operation = Operation.CreateObject(
                id = opId,
                tx = txId,
                target = id,
                type = type,
                fields = structural,
            )
            record(operation)
            forward += OpIntent.Create(id, type, structural)
            forward += OpIntent.Set(id, StructuralFields.DELETED, FieldValue.Bool(false))
            inverse += OpIntent.Set(id, StructuralFields.DELETED, FieldValue.Bool(true))
            return id
        }

        /** Last-writer-wins write of one field. */
        fun set(target: ObjectId, field: String, value: FieldValue) {
            // Captured before the write, so the inverse restores the right value.
            val previous = state.register(target, field)?.value ?: FieldValue.Absent
            val operation = Operation.SetField(
                id = document.lamport.tick(),
                tx = txId,
                target = target,
                field = field,
                value = value,
            )
            record(operation)
            forward += OpIntent.Set(target, field, value)
            inverse += OpIntent.Set(target, field, previous)
        }

        fun setText(target: ObjectId, field: String, value: String) =
            set(target, field, FieldValue.Text(value))

        fun setLong(target: ObjectId, field: String, value: Long) =
            set(target, field, FieldValue.Integer(value))

        fun setFloat(target: ObjectId, field: String, value: Float) =
            set(target, field, FieldValue.Decimal(value.toDouble()))

        fun setBool(target: ObjectId, field: String, value: Boolean) =
            set(target, field, FieldValue.Bool(value))

        fun setOrder(target: ObjectId, value: FractionalIndex) =
            set(target, StructuralFields.ORDER, FieldValue.Order(value))

        fun setParent(target: ObjectId, parent: ObjectId) =
            set(target, StructuralFields.PARENT, FieldValue.Ref(parent))

        /** Clears a field. Reads then report it as missing. */
        fun clear(target: ObjectId, field: String) = set(target, field, FieldValue.Absent)

        /** Tombstones an object. Reversible, and converges with a concurrent edit to it. */
        fun delete(target: ObjectId) =
            set(target, StructuralFields.DELETED, FieldValue.Bool(true))

        fun restore(target: ObjectId) =
            set(target, StructuralFields.DELETED, FieldValue.Bool(false))

        /**
         * Writes a compound value, merging over whatever is stored.
         *
         * Merging rather than replacing is what keeps a newer build's unknown properties alive:
         * changing the spacing of a background on an old build must not drop a pattern setting
         * that build has never heard of. See [jsonMergeInto].
         *
         * [updates] must name every property the writer knows about, including ones holding their
         * default value - encode it with
         * [com.example.noteapp.core.common.NoteJsonComplete], which is what [setSpec] does. An
         * update that omits a property means "leave it alone" here, so an omitted default is a
         * change that silently does not happen.
         */
        fun setMergedJson(target: ObjectId, field: String, updates: JsonElement) {
            val merged = jsonMergeInto(state.field(target, field).jsonOrNull(), updates)
            set(target, field, FieldValue.Json(merged))
        }

        private fun record(operation: Operation) {
            document.state.apply(operation)
            operations += operation
        }
    }

    companion object {
        private const val TX_ID_LENGTH = 10
    }
}

/**
 * Encodes [value] and merges it into [field]. The typed counterpart of
 * [NoteDocument.Editor.setMergedJson].
 */
inline fun <reified T> NoteDocument.Editor.setSpec(
    target: ObjectId,
    field: String,
    value: T,
) = setMergedJson(target, field, NoteJsonComplete.encodeToJsonElement(value))
