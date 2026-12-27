package com.example.noteapp.core.oplog

import com.example.noteapp.core.common.ObjectId
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Groups the operations produced by one user-visible action.
 *
 * One pen stroke, one "insert page", one "move selection" is one transaction, and undo works a
 * transaction at a time. Transaction ids are also what lets a sync peer (milestone 13) present a
 * remote change as a single reviewable unit rather than a hail of field writes.
 */
@Serializable
@JvmInline
value class TxId(val value: String) {
    override fun toString(): String = value
}

/**
 * The only way a document ever changes.
 *
 * There are exactly two state-changing operations, and that is the point. Everything a user does -
 * drawing, erasing, moving, recolouring, reordering pages, retitling - reduces to *creating an
 * object* and *writing fields on it*. Deletion is a field (`deleted = true`), parenting is a field,
 * ordering is a field. The whole document is therefore a map of objects, each a map of
 * last-writer-wins registers, which is a well-understood convergent structure: apply the same set
 * of operations in any order on any device and you land in the same state. [DocumentState] proves
 * this with a permutation test rather than asking the reader to take it on trust.
 *
 * The practical consequence for ink: a stroke's geometry is written once, at creation, and never
 * mutated, so the large and interesting data can never be in conflict. Erasing tombstones it;
 * partial erasing tombstones it and creates fragments.
 *
 * What this does **not** give us is character-level merging of two people typing in the same
 * paragraph. That needs a sequence CRDT and arrives with the rich-text work; see
 * docs/ARCHITECTURE.md ("Known limits of the model").
 */
sealed interface Operation {
    val id: OpId
    val tx: TxId?

    /**
     * Keys found on this operation that this build does not recognise, kept so they can be
     * written back out. A newer build may add a key to an operation we otherwise understand
     * perfectly well; dropping it would corrupt the note the first time an older build saved.
     */
    val ext: JsonObject

    /**
     * Brings an object into existence with a type and an optional batch of initial fields.
     *
     * The initial fields are written at the same [OpId] as the create, which keeps a stroke down
     * to one operation instead of six. Replaying a create twice is a no-op.
     */
    data class CreateObject(
        override val id: OpId,
        override val tx: TxId?,
        val target: ObjectId,
        val type: String,
        val fields: Map<String, FieldValue> = emptyMap(),
        override val ext: JsonObject = EMPTY_EXT,
    ) : Operation

    /** Last-writer-wins write of one field. */
    data class SetField(
        override val id: OpId,
        override val tx: TxId?,
        val target: ObjectId,
        val field: String,
        val value: FieldValue,
        override val ext: JsonObject = EMPTY_EXT,
    ) : Operation

    /**
     * An operation kind this build does not implement, carried through unchanged.
     *
     * It contributes nothing to state - an old build cannot act on an instruction it does not
     * understand - but it is written back out on save, so opening a note on an old device and
     * editing it does not silently discard a newer device's work.
     */
    data class Unsupported(
        override val id: OpId,
        override val tx: TxId?,
        val kind: String,
        val raw: JsonObject,
    ) : Operation {
        /** The whole operation is already preserved verbatim in [raw]. */
        override val ext: JsonObject get() = EMPTY_EXT
    }
}

/** Shared empty bag, so the common case allocates nothing. */
val EMPTY_EXT: JsonObject = JsonObject(emptyMap())
