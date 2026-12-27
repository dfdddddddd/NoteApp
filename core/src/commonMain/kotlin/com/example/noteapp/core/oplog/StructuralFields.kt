package com.example.noteapp.core.oplog

/**
 * The three field names [DocumentState] itself understands.
 *
 * Everything else is opaque to the reducer - it stores and resolves values without caring what
 * they mean. These three are different because the reducer derives document *structure* from
 * them: which object belongs to which, in what order, and whether it still counts.
 *
 * Semantic field names (title, colour, brush, page size, ...) live in
 * `com.example.noteapp.core.doc.Fields` instead, and the reducer never looks at them.
 */
object StructuralFields {
    /** [FieldValue.Ref] to the owning object. Absent means the object is unparented. */
    const val PARENT: String = "parent"

    /** [FieldValue.Order] position among its siblings. See [FractionalIndex]. */
    const val ORDER: String = "order"

    /**
     * [FieldValue.Bool] tombstone.
     *
     * Deletion is an ordinary last-writer-wins field rather than a separate operation, which is
     * what makes delete/undelete and concurrent delete-while-editing converge without any
     * special case: the newest write wins, exactly like a colour change.
     */
    const val DELETED: String = "deleted"
}
