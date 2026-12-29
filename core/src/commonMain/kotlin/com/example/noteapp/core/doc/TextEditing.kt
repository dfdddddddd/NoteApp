package com.example.noteapp.core.doc

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FractionalIndex
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CellSpan
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextFrameSpec
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.encodeToJsonElement

/**
 * The editing vocabulary for typed text: frames, paragraphs, tables.
 *
 * Each function is one transaction and so one undo step, with the single exception of
 * [setParagraph], which takes a coalesce key so that a burst of typing collapses into one. The
 * split matters: durability is per transaction, so every keystroke still reaches the journal
 * before the call returns, while undo goes back a word at a time rather than a letter at a time.
 */

/** A flowing body for a page, with its first, empty paragraph. */
fun NoteDocument.addTextBlock(
    page: ObjectId,
    frame: TextFrameSpec = TextFrameSpec.PAGE_BODY,
    continuesFrom: ObjectId? = null,
): ObjectId = edit(if (continuesFrom == null) "Add text" else "Continue text") {
    val block = create(type = ObjectTypes.TEXT_BLOCK, parent = page)
    setSpec(block, Fields.TEXT_FRAME, frame)
    if (continuesFrom != null) {
        set(block, Fields.CONTINUES_FROM, FieldValue.Ref(continuesFrom))
    } else {
        // A chain head always holds at least one paragraph, so the caret has somewhere to go the
        // moment the block exists. A continuation holds none: it shows its head's.
        createParagraph(block, RichParagraph.EMPTY)
    }
    block
}

/**
 * A floating text box at [bounds].
 *
 * Boxes are the only text container on an infinite canvas, and work in the other two modes as
 * well - a labelled diagram on a lined page is a box, not a body.
 */
fun NoteDocument.addTextBox(
    page: ObjectId,
    bounds: RectPt,
    frame: TextFrameSpec = TextFrameSpec.BOX,
    initial: RichParagraph = RichParagraph.EMPTY,
    more: List<RichParagraph> = emptyList(),
): ObjectId = edit("Add text box") { addTextBoxIn(page, bounds, listOf(initial) + more, frame) }

/** The same as a part of a larger edit. [paragraphs] is one at least. */
internal fun NoteDocument.Editor.addTextBoxIn(
    page: ObjectId, bounds: RectPt, paragraphs: List<RichParagraph>, frame: TextFrameSpec = TextFrameSpec.BOX,
): ObjectId {
    val box = create(type = ObjectTypes.TEXT_BOX, parent = page)
    setSpec(
        box,
        Fields.TRANSFORM,
        Transform(
            x = bounds.left,
            y = bounds.top,
            width = bounds.width,
            height = bounds.height,
        ),
    )
    setSpec(box, Fields.TEXT_FRAME, frame)
    paragraphs.drop(1).fold(createParagraph(box, paragraphs.first())) { above, next -> createParagraph(box, next, after = above) }
    return box
}

fun NoteDocument.setTextFrame(frame: ObjectId, spec: TextFrameSpec) = edit("Change text frame") {
    setSpec(frame, Fields.TEXT_FRAME, spec)
}

/**
 * Moves or resizes a box or table.
 *
 * [coalesceKey] is what makes a *drag* one undo step rather than one per pointer event: a handle
 * reports a new transform several times a frame, and without a key each of those would be its own
 * entry on the undo stack. One key per drag, so two separate drags stay two steps.
 */
fun NoteDocument.setObjectTransform(
    target: ObjectId,
    transform: Transform,
    coalesceKey: String? = null,
) {
    if (state.isLocked(target)) return
    val before = state.transformOfObject(target)
    // Ink drawn on a sticky note is carried by the note: moved by the same amount, in the same
    // transaction, so one undo (or one drag) is one step for both.
    val ink = if (state.stickyColorOf(target) != null) state.inkAttachedTo(target) else emptyList()
    // How far it is moved as it is seen: a turned picture that is stretched changes its stored corner too.
    val dx = transform.asShown().x - before.asShown().x
    val dy = transform.asShown().y - before.asShown().y
    val group = state.carriedWith(ink + target)
    edit("Move", coalesceKey) {
        setSpec(target, Fields.TRANSFORM, transform)
        if (dx != 0f || dy != 0f) carry(group, dx, dy, moved = ink + target)
        if (ink.isNotEmpty() && (dx != 0f || dy != 0f)) {
            val shift = StrokeTransform.translate(dx, dy)
            for (stroke in ink) {
                setSpec(stroke, Fields.TRANSFORM, state.transformOf(stroke).then(shift))
                state.boundsOf(stroke)?.let { setSpec(stroke, Fields.BOUNDS, shift.apply(it)) }
            }
        }
    }
}

/**
 * Pins an object against being moved, resized, reshaped or typed into - or releases it.
 *
 * Checked here, in the edits themselves, rather than only where the handles are drawn. A lock
 * honoured by the UI and forgotten by a keyboard shortcut is not a lock, and this layer is the
 * only one both of those go through.
 *
 * Locking is itself an edit, so it is undoable like anything else, and a locked object can always
 * be unlocked - a one-way door would be a way of losing work.
 */
fun NoteDocument.setObjectLocked(target: ObjectId, locked: Boolean) =
    edit(if (locked) "Lock" else "Unlock") {
        setBool(target, Fields.LOCKED, locked)
    }

/**
 * Deletes a text box or a table.
 *
 * Refused for a locked object. Delete is the most destructive thing the object menu offers, and a
 * lock that stopped you nudging a table but let you remove it would protect the wrong half. The
 * menu disables the item too, but this is the check that holds for every caller.
 *
 * Undoable like any edit: the object is tombstoned, not erased.
 */
fun NoteDocument.deleteTextObject(target: ObjectId, label: String = "Delete text") {
    if (state.isLocked(target)) return
    // A sticky note takes the ink drawn on it with it; undo brings both back together.
    val ink = if (state.stickyColorOf(target) != null) state.inkAttachedTo(target) else emptyList()
    edit(label) {
        delete(target)
        ink.forEach { delete(it) }
    }
}

/**
 * Appends a paragraph to a container, or inserts one after [after].
 *
 * The container is a text block, a text box or a table cell; all three hold paragraphs and none of
 * them needs to know that the others do.
 */
fun NoteDocument.addParagraph(
    container: ObjectId,
    paragraph: RichParagraph = RichParagraph.EMPTY,
    after: ObjectId? = null,
): ObjectId = edit("Add paragraph") {
    createParagraph(container, paragraph, after)
}

/**
 * Writes a paragraph's text, runs and style.
 *
 * The one hot path in this file: it is called on every keystroke. Three things make that
 * affordable. Only fields that actually changed are written, so moving the caret or restyling does
 * not rewrite the text. [coalesceKey] folds a typing burst into one undo step. And the whole thing
 * touches exactly one object, whatever else is in the note.
 */
fun NoteDocument.setParagraph(
    paragraph: ObjectId,
    content: RichParagraph,
    label: String = "Type",
    coalesceKey: String? = null,
) = edit(label, coalesceKey) {
    val normalised = content.normalised()
    val existingText = state.field(paragraph, Fields.TEXT)
    if (existingText?.let { (it as? FieldValue.Text)?.value } != normalised.text) {
        setText(paragraph, Fields.TEXT, normalised.text)
    }
    val existing = state.richParagraph(paragraph)
    if (existing.runs != normalised.runs) {
        if (normalised.runs.isEmpty()) {
            // Clearing rather than writing an empty list: an absent field is the cheaper and more
            // honest representation of "no formatting here", and unstyled text is the common case.
            clear(paragraph, Fields.STYLE_RUNS)
        } else {
            set(
                paragraph,
                Fields.STYLE_RUNS,
                FieldValue.Json(
                    NoteJson.encodeToJsonElement(
                        ListSerializer(StyleRun.serializer()),
                        normalised.runs,
                    ),
                ),
            )
        }
    }
    if (existing.style != normalised.style) {
        // Replaced rather than merged: a paragraph style is a complete description, and merging
        // would make it impossible to clear an override back to the role's default.
        set(
            paragraph,
            Fields.PARAGRAPH_STYLE,
            FieldValue.Json(NoteJson.encodeToJsonElement(normalised.style)),
        )
    }
}

fun NoteDocument.setParagraphStyle(paragraphs: Collection<ObjectId>, style: ParagraphStyle) =
    edit("Change paragraph style") {
        for (paragraph in paragraphs) {
            set(
                paragraph,
                Fields.PARAGRAPH_STYLE,
                FieldValue.Json(NoteJson.encodeToJsonElement(style)),
            )
        }
    }

/**
 * Splits a paragraph in two at [offset]. What pressing Return does.
 *
 * One transaction: the first half is rewritten and the second created, so undo puts the paragraph
 * back whole rather than leaving an empty one behind.
 */
fun NoteDocument.splitParagraph(
    container: ObjectId,
    paragraph: ObjectId,
    offset: Int,
): ObjectId = edit("New paragraph") {
    val content = state.richParagraph(paragraph)
    val (head, tail) = content.splitAt(offset)
    writeParagraph(paragraph, head)
    createParagraph(container, tail, after = paragraph)
}

/**
 * Joins [paragraph] onto the end of [into] and removes it. What backspace at a paragraph start does.
 *
 * Returns the offset the caret should land on, which is where the join happened - the caller
 * cannot compute it afterwards, because by then the two lengths have become one.
 */
fun NoteDocument.mergeParagraphs(into: ObjectId, paragraph: ObjectId): Int =
    edit("Join paragraphs") {
        val first = state.richParagraph(into)
        val second = state.richParagraph(paragraph)
        val joinAt = first.length
        writeParagraph(into, first.append(second))
        delete(paragraph)
        joinAt
    }

fun NoteDocument.deleteParagraphs(paragraphs: Collection<ObjectId>) = edit("Delete paragraphs") {
    paragraphs.forEach { delete(it) }
}

/**
 * Replaces a container's whole paragraph list.
 *
 * What a multi-paragraph paste or a multi-paragraph delete needs. Existing objects are reused
 * where the counts allow, so pasting over a selection does not churn through object ids - which
 * keeps the caret, and any other device's view of these paragraphs, pointing at the same things.
 */
fun NoteDocument.setParagraphs(
    container: ObjectId,
    content: List<RichParagraph>,
    label: String = "Replace text",
): List<ObjectId> = edit(label) {
    val existing = state.paragraphIdsOf(container)
    val result = mutableListOf<ObjectId>()
    // A container must never be left with no paragraph: the caret would have nowhere to sit.
    val wanted = content.ifEmpty { listOf(RichParagraph.EMPTY) }
    for ((index, paragraph) in wanted.withIndex()) {
        val id = existing.getOrNull(index)
        result += if (id != null) {
            writeParagraph(id, paragraph)
            id
        } else {
            createParagraph(container, paragraph, after = result.lastOrNull())
        }
    }
    for (index in wanted.size until existing.size) delete(existing[index])
    result
}

// --- tables ---

/**
 * A table at [bounds], with every cell created up front.
 *
 * Creating the cells eagerly rather than on demand is the right trade here: a cell that does not
 * exist has no identity, so two devices typing into "the empty cell at 2,3" would create two of
 * them and the table would gain a column. The cost is bounded by [TableSpec.MAX_ROWS] and
 * [TableSpec.MAX_COLUMNS].
 */
fun NoteDocument.addTable(
    page: ObjectId,
    bounds: RectPt,
    spec: TableSpec = TableSpec.DEFAULT,
): ObjectId = edit("Add table") {
    val table = create(type = ObjectTypes.TABLE, parent = page)
    setSpec(
        table,
        Fields.TRANSFORM,
        Transform(
            x = bounds.left,
            y = bounds.top,
            width = spec.totalWidthPoints,
            height = bounds.height,
        ),
    )
    setSpec(table, Fields.TABLE_SPEC, spec)
    for (row in 0 until spec.rowCount) {
        for (column in 0 until spec.columnCount) {
            createCell(table, row, column)
        }
    }
    table
}

fun NoteDocument.setTableSpec(
    table: ObjectId,
    spec: TableSpec,
    coalesceKey: String? = null,
) {
    if (state.isLocked(table)) return
    edit("Change table", coalesceKey) { setSpec(table, Fields.TABLE_SPEC, spec) }
}

/** Inserts a row at [at], shifting the rows below it down and creating its cells. */
fun NoteDocument.insertTableRow(table: ObjectId, at: Int) {
    if (state.isLocked(table)) return
    edit("Insert row") {
        val spec = state.tableSpecOf(table)
        val index = at.coerceIn(0, spec.rowCount)
        if (spec.rowCount >= TableSpec.MAX_ROWS) return@edit
        for (cell in state.cellIdsOf(table)) {
            val row = state.cellRowOf(cell)
            if (row >= index) setLong(cell, Fields.CELL_ROW, (row + 1).toLong())
        }
        setSpec(table, Fields.TABLE_SPEC, spec.withRowInserted(index))
        for (column in 0 until spec.columnCount) createCell(table, index, column)
    }
}

/**
 * Inserts a column at [at].
 *
 * With [within], the table is kept on that page: its columns are scaled down together if the new
 * one would push it past the page's width, and it is slid back from the right edge if it would
 * still overhang. This is the one place the table's *shape* and *position* change in the same
 * transaction, which is why it is here and not a second edit - a column that widened the table and
 * a correction that pulled it back would otherwise be two undo steps for one tap.
 */
fun NoteDocument.insertTableColumn(table: ObjectId, at: Int, within: RectPt? = null) {
    if (state.isLocked(table)) return
    edit("Insert column") {
        val spec = state.tableSpecOf(table)
        val index = at.coerceIn(0, spec.columnCount)
        if (spec.columnCount >= TableSpec.MAX_COLUMNS) return@edit
        for (cell in state.cellIdsOf(table)) {
            val column = state.cellColumnOf(cell)
            if (column >= index) setLong(cell, Fields.CELL_COLUMN, (column + 1).toLong())
        }
        val inserted = spec.withColumnInserted(index)
        val updated = if (within == null) {
            inserted
        } else {
            TableConfinement.fittedWidth(inserted, within.width)
        }
        setSpec(table, Fields.TABLE_SPEC, updated)
        val sized = tableTransformFor(state, table, updated)
        val placed = TableConfinement.confined(
            sized,
            updated.totalWidthPoints,
            sized.height,
            within,
        )
        // Only the horizontal position: the table's height is measured, not stored, so moving it
        // vertically here would be pulling it by a number this edit does not know.
        setSpec(table, Fields.TRANSFORM, sized.copy(x = placed.x))
        for (row in 0 until spec.rowCount) createCell(table, row, index)
    }
}

fun NoteDocument.deleteTableRow(table: ObjectId, at: Int) {
    if (state.isLocked(table)) return
    edit("Delete row") {
        val spec = state.tableSpecOf(table)
        if (spec.rowCount <= 1 || at < 0 || at >= spec.rowCount) return@edit
        for (cell in state.cellIdsOf(table)) {
            val row = state.cellRowOf(cell)
            when {
                row == at -> delete(cell)
                row > at -> setLong(cell, Fields.CELL_ROW, (row - 1).toLong())
            }
        }
        setSpec(table, Fields.TABLE_SPEC, spec.withRowRemoved(at))
    }
}

fun NoteDocument.deleteTableColumn(table: ObjectId, at: Int) {
    if (state.isLocked(table)) return
    edit("Delete column") {
        val spec = state.tableSpecOf(table)
        if (spec.columnCount <= 1 || at < 0 || at >= spec.columnCount) return@edit
        for (cell in state.cellIdsOf(table)) {
            val column = state.cellColumnOf(cell)
            when {
                column == at -> delete(cell)
                column > at -> setLong(cell, Fields.CELL_COLUMN, (column - 1).toLong())
            }
        }
        val updated = spec.withColumnRemoved(at)
        setSpec(table, Fields.TABLE_SPEC, updated)
        setSpec(table, Fields.TRANSFORM, tableTransformFor(state, table, updated))
    }
}

/**
 * Merges the rectangle from [from] to [to] into its top-left cell.
 *
 * The other cells are tombstoned rather than emptied, and their text is appended to the survivor
 * as extra paragraphs: a merge that silently discarded what was typed in the cells it swallowed
 * would be a data loss the user did not ask for.
 */
fun NoteDocument.mergeTableCells(
    table: ObjectId,
    from: CellPosition,
    to: CellPosition,
) = edit("Merge cells") {
    val top = minOf(from.row, to.row)
    val left = minOf(from.column, to.column)
    val bottom = maxOf(from.row, to.row)
    val right = maxOf(from.column, to.column)
    if (top == bottom && left == right) return@edit

    val survivor = state.cellAt(table, top, left) ?: return@edit
    val kept = mutableListOf<RichParagraph>()
    kept += state.richParagraphsOf(survivor)

    for (cell in state.cellIdsOf(table)) {
        if (cell == survivor) continue
        val row = state.cellRowOf(cell)
        val column = state.cellColumnOf(cell)
        if (row in top..bottom && column in left..right) {
            kept += state.richParagraphsOf(cell).filter { it.text.isNotEmpty() }
            delete(cell)
        }
    }
    setLong(survivor, Fields.CELL_ROW_SPAN, (bottom - top + 1).toLong())
    setLong(survivor, Fields.CELL_COLUMN_SPAN, (right - left + 1).toLong())

    val existing = state.paragraphIdsOf(survivor)
    for ((index, paragraph) in kept.withIndex()) {
        val id = existing.getOrNull(index)
        if (id != null) writeParagraph(id, paragraph) else createParagraph(survivor, paragraph)
    }
}

/** Undoes a merge, recreating the cells it covered. Their text stays in the survivor. */
fun NoteDocument.splitTableCell(table: ObjectId, position: CellPosition) = edit("Split cell") {
    val cell = state.cellAt(table, position.row, position.column) ?: return@edit
    val top = state.cellRowOf(cell)
    val left = state.cellColumnOf(cell)
    val rowSpan = state.cellRowSpanOf(cell)
    val columnSpan = state.cellColumnSpanOf(cell)
    if (rowSpan == 1 && columnSpan == 1) return@edit
    clear(cell, Fields.CELL_ROW_SPAN)
    clear(cell, Fields.CELL_COLUMN_SPAN)
    for (row in top until top + rowSpan) {
        for (column in left until left + columnSpan) {
            if (row == top && column == left) continue
            createCell(table, row, column)
        }
    }
}

fun NoteDocument.setCellStyle(cells: Collection<ObjectId>, style: CellStyle) =
    edit("Change cells") {
        for (cell in cells) setSpec(cell, Fields.CELL_STYLE, style)
    }

/** Every cell's position and extent, for [com.example.noteapp.core.text.TableLayout]. */
fun DocumentState.cellSpansOf(table: ObjectId): List<CellSpan> =
    cellIdsOf(table).map { cell ->
        CellSpan(
            position = CellPosition(cellRowOf(cell), cellColumnOf(cell)),
            rowSpan = cellRowSpanOf(cell),
            columnSpan = cellColumnSpanOf(cell),
        )
    }

// --- internals ---

/**
 * Creates a paragraph object and writes its content.
 *
 * Takes the editor rather than the document so that callers can put several paragraph writes in
 * one transaction - which is what makes a paste, a split and a merge each one undo step.
 */
internal fun NoteDocument.Editor.createParagraph(
    container: ObjectId,
    content: RichParagraph,
    after: ObjectId? = null,
): ObjectId {
    val order = after?.let { previous ->
        val siblings = state.paragraphIdsOf(container)
        val index = siblings.indexOf(previous)
        if (index < 0) {
            null
        } else {
            FractionalIndex.between(
                state.orderOf(previous),
                siblings.getOrNull(index + 1)?.let { state.orderOf(it) },
            )
        }
    }
    val paragraph = create(type = ObjectTypes.PARAGRAPH, parent = container, order = order)
    writeParagraph(paragraph, content)
    return paragraph
}

/** Writes all three paragraph fields unconditionally. For creation and for whole replacements. */
internal fun NoteDocument.Editor.writeParagraph(paragraph: ObjectId, content: RichParagraph) {
    val normalised = content.normalised()
    setText(paragraph, Fields.TEXT, normalised.text)
    if (normalised.runs.isEmpty()) {
        clear(paragraph, Fields.STYLE_RUNS)
    } else {
        set(
            paragraph,
            Fields.STYLE_RUNS,
            FieldValue.Json(
                NoteJson.encodeToJsonElement(
                    ListSerializer(StyleRun.serializer()),
                    normalised.runs,
                ),
            ),
        )
    }
    if (normalised.style == ParagraphStyle.BODY) {
        clear(paragraph, Fields.PARAGRAPH_STYLE)
    } else {
        set(
            paragraph,
            Fields.PARAGRAPH_STYLE,
            FieldValue.Json(NoteJson.encodeToJsonElement(normalised.style)),
        )
    }
}

private fun NoteDocument.Editor.createCell(
    table: ObjectId,
    row: Int,
    column: Int,
): ObjectId {
    val cell = create(type = ObjectTypes.TABLE_CELL, parent = table)
    setLong(cell, Fields.CELL_ROW, row.toLong())
    setLong(cell, Fields.CELL_COLUMN, column.toLong())
    createParagraph(cell, RichParagraph.EMPTY)
    return cell
}

/** A table's transform with its width brought back in step with its columns. */
private fun tableTransformFor(
    state: DocumentState,
    table: ObjectId,
    spec: TableSpec,
): Transform {
    val existing = state.transformOfObject(table)
    return existing.copy(width = spec.totalWidthPoints)
}
