package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue

/**
 * A number that changes when anything drawn on [page] changes, and not otherwise.
 *
 * What a page thumbnail is keyed on: drawing a stroke on page 3 must redraw page 3's thumbnail and
 * leave the other two hundred alone. Built from the stamp of every field of the page and of
 * everything under it - strokes, boxes, their paragraphs, pictures - so an undo, which restores an
 * older value with a new stamp, changes it too. A text frame continued from an earlier page
 * includes its chain's head, because the words it shows are stored there.
 *
 * The note's own defaults are included, since a page without its own paper or size shows them.
 */
fun DocumentState.pageFingerprint(page: ObjectId): Long {
    var hash = 1_125_899_906_842_597L
    fun mix(value: Long) {
        hash = hash * 31 + value
    }
    fun visit(target: ObjectId, depth: Int) {
        mix(target.value.hashCode().toLong())
        for (name in fieldNames(target).sorted()) {
            val register = register(target, name) ?: continue
            mix(name.hashCode().toLong())
            mix(register.stamp.hashCode().toLong())
        }
        if (depth < MAX_DEPTH) {
            (field(target, Fields.CONTINUES_FROM) as? FieldValue.Ref)?.value?.let { visit(it, depth + 1) }
            for (child in children(target)) visit(child, depth + 1)
        }
    }
    visit(page, 0)
    for (name in listOf(Fields.DEFAULT_BACKGROUND, Fields.DEFAULT_PAGE_SIZE)) {
        register(DocumentState.ROOT, name)?.let { mix(it.stamp.hashCode().toLong()) }
    }
    return hash
}

/** Deep enough for page, table, cell, paragraph; a continuation adds one more hop. */
private const val MAX_DEPTH = 8
