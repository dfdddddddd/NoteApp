package com.example.noteapp.core.doc

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.jsonOrNull
import com.example.noteapp.core.oplog.longOrNull
import com.example.noteapp.core.oplog.refOrNull
import com.example.noteapp.core.oplog.stringOrNull
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextFrameSpec
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Typed reads of the text objects, in the same style as [NoteViews]: total, and defaulting rather
 * than throwing.
 *
 * A note written by a newer build has to stay openable, so a paragraph whose style this build
 * cannot parse renders as body text rather than failing the load. The text itself is a plain
 * string field, which is the one part that is never lost whatever happens to the formatting.
 */

/** Text frames on a page, in draw order: flowing bodies and floating boxes. */
fun DocumentState.textBlocksOn(page: ObjectId): List<ObjectId> =
    children(page, ObjectTypes.TEXT_BLOCK)

fun DocumentState.textBoxesOn(page: ObjectId): List<ObjectId> =
    children(page, ObjectTypes.TEXT_BOX)

fun DocumentState.tablesOn(page: ObjectId): List<ObjectId> =
    children(page, ObjectTypes.TABLE)

/**
 * The flowing body of a page, if it has one.
 *
 * At most one per page: a page with two bodies would have no answer to "where does typing go".
 * Floating boxes are the mechanism for more than one block of text on a page.
 */
fun DocumentState.bodyOf(page: ObjectId): ObjectId? = textBlocksOn(page).firstOrNull()

/** The chain head this frame continues, or null when it is itself a head. */
fun DocumentState.continuesFrom(frame: ObjectId): ObjectId? =
    field(frame, Fields.CONTINUES_FROM).refOrNull()?.takeIf { !isDeleted(it) }

/** Whether this frame owns its paragraphs rather than showing another frame's. */
fun DocumentState.isChainHead(frame: ObjectId): Boolean = continuesFrom(frame) == null

/**
 * The frame that owns the paragraphs [frame] displays.
 *
 * One hop, because a continuation always points at the head rather than at its predecessor -
 * which keeps this O(1) and means breaking a chain in the middle cannot orphan its tail.
 */
fun DocumentState.chainHeadOf(frame: ObjectId): ObjectId = continuesFrom(frame) ?: frame

/**
 * Every frame of a chain, in page order.
 *
 * Walks the whole document rather than a stored list of children: the continuations live on
 * different pages, so there is no single parent to ask, and a stored list would be a second thing
 * to keep in step with the pages.
 */
fun DocumentState.chainOf(head: ObjectId): List<ObjectId> {
    val continuations = mutableListOf<ObjectId>()
    for (page in pages()) {
        for (frame in textBlocksOn(page)) {
            if (frame != head && continuesFrom(frame) == head) continuations += frame
        }
    }
    return listOf(head) + continuations
}

fun DocumentState.textFrameOf(frame: ObjectId): TextFrameSpec =
    spec(frame, Fields.TEXT_FRAME, TextFrameSpec.PAGE_BODY)

/**
 * Whether an object is locked against being moved, resized, reshaped or typed into.
 *
 * Asked by every edit that would change one of those, so a lock cannot be honoured by the UI and
 * forgotten by a keyboard shortcut.
 */
fun DocumentState.isLocked(target: ObjectId): Boolean =
    (field(target, Fields.LOCKED) as? FieldValue.Bool)?.value == true

fun DocumentState.transformOfObject(target: ObjectId): Transform =
    spec(target, Fields.TRANSFORM, Transform())

/** The paragraph objects of a text frame or table cell, in order. */
fun DocumentState.paragraphIdsOf(container: ObjectId): List<ObjectId> =
    children(container, ObjectTypes.PARAGRAPH)

/**
 * One paragraph, decoded.
 *
 * Each of the three fields falls back independently: unreadable runs give unstyled text rather
 * than an empty paragraph, and an unreadable paragraph style gives body formatting rather than
 * losing the words. Text is the thing worth saving, so it is the thing that degrades last.
 */
fun DocumentState.richParagraph(paragraph: ObjectId): RichParagraph {
    val text = field(paragraph, Fields.TEXT).stringOrNull().orEmpty()
    val runs = field(paragraph, Fields.STYLE_RUNS).jsonOrNull()
        ?.let {
            runCatching {
                NoteJson.decodeFromJsonElement(ListSerializer(StyleRun.serializer()), it)
            }.getOrNull()
        }
        .orEmpty()
    val style = spec(paragraph, Fields.PARAGRAPH_STYLE, ParagraphStyle.BODY)
    // Normalising on the way in is what lets everything above assume the invariants hold, however
    // the file was written.
    return RichParagraph(text = text, runs = runs, style = style).normalised()
}

/** Every paragraph of a container, decoded and in order. */
fun DocumentState.richParagraphsOf(container: ObjectId): List<RichParagraph> =
    paragraphIdsOf(container).map { richParagraph(it) }

/**
 * The paragraphs a frame displays: its own when it is a head, its head's when it is not.
 *
 * The single accessor the editor and the renderer both use, so neither needs to know whether the
 * frame it is looking at is the start of its chain.
 */
fun DocumentState.displayedParagraphsOf(frame: ObjectId): List<RichParagraph> =
    richParagraphsOf(chainHeadOf(frame))

fun DocumentState.displayedParagraphIdsOf(frame: ObjectId): List<ObjectId> =
    paragraphIdsOf(chainHeadOf(frame))

// --- tables ---

fun DocumentState.tableSpecOf(table: ObjectId): TableSpec =
    spec(table, Fields.TABLE_SPEC, TableSpec.DEFAULT)

fun DocumentState.cellIdsOf(table: ObjectId): List<ObjectId> =
    children(table, ObjectTypes.TABLE_CELL)

fun DocumentState.cellRowOf(cell: ObjectId): Int =
    field(cell, Fields.CELL_ROW).longOrNull()?.toInt() ?: 0

fun DocumentState.cellColumnOf(cell: ObjectId): Int =
    field(cell, Fields.CELL_COLUMN).longOrNull()?.toInt() ?: 0

fun DocumentState.cellRowSpanOf(cell: ObjectId): Int =
    (field(cell, Fields.CELL_ROW_SPAN).longOrNull()?.toInt() ?: 1).coerceAtLeast(1)

fun DocumentState.cellColumnSpanOf(cell: ObjectId): Int =
    (field(cell, Fields.CELL_COLUMN_SPAN).longOrNull()?.toInt() ?: 1).coerceAtLeast(1)

fun DocumentState.cellStyleOf(cell: ObjectId): CellStyle =
    spec(cell, Fields.CELL_STYLE, CellStyle())

/**
 * The cell at a row and column, following spans.
 *
 * A merged cell is stored once, at its top-left, so asking for a position inside the merge has to
 * find the cell that covers it rather than the one whose row and column match. Storing a
 * placeholder per covered position would be the alternative and would need every span edit to
 * rewrite them all.
 */
fun DocumentState.cellAt(table: ObjectId, row: Int, column: Int): ObjectId? =
    cellIdsOf(table).firstOrNull { cell ->
        val top = cellRowOf(cell)
        val left = cellColumnOf(cell)
        row >= top && row < top + cellRowSpanOf(cell) &&
            column >= left && column < left + cellColumnSpanOf(cell)
    }

/** Whether a position is covered by a merge whose top-left is elsewhere. */
fun DocumentState.isCoveredByMerge(table: ObjectId, row: Int, column: Int): Boolean {
    val cell = cellAt(table, row, column) ?: return false
    return cellRowOf(cell) != row || cellColumnOf(cell) != column
}

// --- counts, for the library and for tests ---

fun DocumentState.totalParagraphCount(): Int =
    objectIds().count { typeOf(it) == ObjectTypes.PARAGRAPH && !isDeleted(it) }

/**
 * Every character of typed text in the note, for the library's preview and for search.
 *
 * Walks pages in order so the result reads as the document does.
 */
fun DocumentState.plainText(separator: String = "\n"): String {
    val parts = mutableListOf<String>()
    for (page in pages()) {
        for (frame in children(page, listOf(ObjectTypes.TEXT_BLOCK, ObjectTypes.TEXT_BOX, ObjectTypes.TABLE))) {
            when (typeOf(frame)) {
                ObjectTypes.TEXT_BLOCK -> {
                    // Only a chain head: a continuation shows the same words again.
                    if (isChainHead(frame)) {
                        parts += richParagraphsOf(frame).map { it.text }
                    }
                }
                ObjectTypes.TEXT_BOX -> parts += richParagraphsOf(frame).map { it.text }
                ObjectTypes.TABLE -> {
                    for (cell in cellIdsOf(frame).sortedWith(
                        compareBy({ cellRowOf(it) }, { cellColumnOf(it) }),
                    )) {
                        parts += richParagraphsOf(cell).map { it.text }
                    }
                }
                else -> Unit
            }
        }
    }
    return parts.filter { it.isNotEmpty() }.joinToString(separator)
}
