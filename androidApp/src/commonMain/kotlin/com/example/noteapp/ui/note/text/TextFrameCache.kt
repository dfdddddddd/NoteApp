package com.example.noteapp.ui.note.text

import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Units
import com.example.noteapp.core.doc.cellColumnOf
import com.example.noteapp.core.doc.cellIdsOf
import com.example.noteapp.core.doc.cellRowOf
import com.example.noteapp.core.doc.cellSpansOf
import com.example.noteapp.core.doc.cellStyleOf
import com.example.noteapp.core.doc.chainHeadOf
import com.example.noteapp.core.doc.chainOf
import com.example.noteapp.core.doc.isChainHead
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.textBlocksOn
import com.example.noteapp.core.doc.textFrameOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.FlowFrame
import com.example.noteapp.core.text.FrameSizing
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.TableLayout
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextConstraints
import com.example.noteapp.core.text.TextFlow
import com.example.noteapp.core.text.TextFrameSpec
import com.example.noteapp.core.text.TextLayout
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.core.text.TextPosition

/**
 * A text frame, placed on a page and laid out.
 *
 * [outer] is in the page's own points, so the same page-to-canvas-to-screen composition that ink
 * uses applies unchanged. [textOrigin] is where the first line's left edge sits inside it, after
 * insets and vertical alignment.
 */
class PlacedTextFrame(
    val id: ObjectId,
    val pageId: ObjectId,
    val kind: TextFrameKind,
    val outer: RectPt,
    val spec: TextFrameSpec,
    val layout: TextLayout,
    val textOriginX: Float,
    val textOriginY: Float,
    /** The object that owns the paragraphs: this frame, or its chain head. */
    val container: ObjectId,
    /** Where in the chain's paragraph list this frame begins. */
    val firstParagraph: Int,
    val firstOffset: Int,
    /** The colour of text nobody coloured, and of the caret: what can be read on what is behind it. */
    val ink: ArgbColor,
) {
    val textArea: RectPt get() = spec.textAreaIn(outer)

    /** A point in page coordinates as a point in this frame's layout coordinates. */
    fun toFrameX(pageX: Float): Float = pageX - textOriginX
    fun toFrameY(pageY: Float): Float = pageY - textOriginY

    fun containsPagePoint(x: Float, y: Float): Boolean = outer.contains(x, y)

    /** A caret position inside this frame, as a position in the chain's paragraph list. */
    fun toContainerPosition(position: TextPosition): TextPosition = TextPosition(
        paragraph = position.paragraph + firstParagraph,
        offset = if (position.paragraph == 0) position.offset + firstOffset else position.offset,
    )

    /** The reverse, or null when the position is not shown here. */
    fun fromContainerPosition(position: TextPosition): TextPosition? {
        val local = position.paragraph - firstParagraph
        if (local < 0 || local >= layout.paragraphs.size) return null
        val offset = if (local == 0) position.offset - firstOffset else position.offset
        if (offset < 0) return null
        return TextPosition(local, offset)
    }

    /** The position under a point given in page coordinates. */
    fun positionAtPagePoint(x: Float, y: Float): TextPosition =
        toContainerPosition(layout.positionAt(toFrameX(x), toFrameY(y)))
}

enum class TextFrameKind { BODY, BOX, TABLE_CELL }

/** A table, placed and measured, with its cells' text already laid out. */
class PlacedTable(
    val id: ObjectId,
    val pageId: ObjectId,
    /** Top-left in the page's own points. */
    val originX: Float,
    val originY: Float,
    val spec: TableSpec,
    val layout: TableLayout,
    val cells: List<PlacedTableCell>,
) {
    val bounds: RectPt
        get() = RectPt(
            originX,
            originY,
            originX + layout.widthPoints,
            originY + layout.heightPoints,
        )

    fun cellAtPagePoint(x: Float, y: Float): PlacedTableCell? =
        cells.firstOrNull { it.frame.containsPagePoint(x, y) }
}

/** What a cell is filled with: its own colour, or the heading row's. */
internal fun TableSpec.fillOf(style: CellStyle, position: CellPosition): ArgbColor? =
    style.fill ?: headerFill?.takeIf { headerRow && position.row == 0 }

class PlacedTableCell(
    val id: ObjectId,
    val position: CellPosition,
    val style: CellStyle,
    val frame: PlacedTextFrame,
)

/**
 * Lays out every text frame and table in a note, and keeps the result until something changes.
 *
 * ## Why this is a cache rather than a computation
 *
 * Laying out a page of text is the most expensive thing on the frame path in a note that has any,
 * and nothing about it changes between frames unless the document or the page width does. So the
 * early-out is the same one [com.example.noteapp.core.ink.PageInkCache] uses: compare the
 * document's applied-operation count, and if it has not moved, hand back what was computed last
 * time. That is what makes asking for the layout on every frame affordable.
 *
 * The width is part of the key too, because changing the paper size or converting the canvas mode
 * reflows everything without touching a paragraph.
 */
class TextFrameCache(
    private val engine: TextLayoutEngine,
    /** The style every paragraph role resolves against: the note's body font. */
    private val base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    /** Whether white paper is shown dark. */
    private val darkPaper: Boolean = false,
) {
    /** [base] in a colour that can be read on each page's paper. */
    private var bases: Map<ObjectId, ResolvedCharacterStyle> = emptyMap()

    private fun baseOn(page: ObjectId): ResolvedCharacterStyle = bases[page] ?: base

    private class Entry(
        val appliedOperations: Long,
        val signature: String,
        val frames: Map<ObjectId, List<PlacedTextFrame>>,
        val tables: Map<ObjectId, List<PlacedTable>>,
        val overflowingChains: Set<ObjectId>,
    )

    private var cached: Entry? = null

    /** True when the last build found text running past the last page of a chain. */
    var overflowingChains: Set<ObjectId> = emptySet()
        private set

    private var frames: Map<ObjectId, List<PlacedTextFrame>> = emptyMap()
    private var tables: Map<ObjectId, List<PlacedTable>> = emptyMap()

    /**
     * Brings the cache up to date with the document and the page layout.
     *
     * Cheap to call per frame: on an unchanged note it compares two numbers and a short string.
     */
    fun sync(note: NoteDocument, canvas: CanvasLayout) {
        val signature = signatureOf(canvas)
        val entry = cached
        if (entry != null &&
            entry.appliedOperations == note.state.appliedOperations &&
            entry.signature == signature
        ) {
            return
        }
        val built = build(note.state, canvas)
        cached = Entry(
            appliedOperations = note.state.appliedOperations,
            signature = signature,
            frames = built.frames,
            tables = built.tables,
            overflowingChains = built.overflowing,
        )
        frames = built.frames
        tables = built.tables
        overflowingChains = built.overflowing
    }

    fun framesOn(page: ObjectId): List<PlacedTextFrame> = frames[page].orEmpty()

    fun tablesOn(page: ObjectId): List<PlacedTable> = tables[page].orEmpty()

    /** Every frame on a page, tables' cells included, for hit-testing. */
    fun editableFramesOn(page: ObjectId): List<PlacedTextFrame> =
        framesOn(page) + tablesOn(page).flatMap { table -> table.cells.map { it.frame } }

    /** The frame under a point in page coordinates, innermost first. */
    fun frameAt(page: ObjectId, x: Float, y: Float): PlacedTextFrame? {
        // A cell beats the table and a box beats the body: the innermost thing the point is in is
        // the one the user is aiming at.
        tablesOn(page).forEach { table ->
            table.cellAtPagePoint(x, y)?.let { return it.frame }
        }
        framesOn(page)
            .filter { it.kind == TextFrameKind.BOX }
            .lastOrNull { it.containsPagePoint(x, y) }
            ?.let { return it }
        return framesOn(page).firstOrNull {
            it.kind == TextFrameKind.BODY && it.containsPagePoint(x, y)
        }
    }

    /** The frame showing a position of a chain, for putting the caret on the right page. */
    fun frameShowing(container: ObjectId, position: TextPosition): PlacedTextFrame? {
        for (list in frames.values) {
            for (frame in list) {
                if (frame.container != container) continue
                val local = frame.fromContainerPosition(position) ?: continue
                if (frame.layout.lineOf(local) != null) return frame
            }
        }
        for (list in tables.values) {
            for (table in list) {
                for (cell in table.cells) {
                    if (cell.frame.container == container) return cell.frame
                }
            }
        }
        return null
    }

    fun invalidate() {
        cached = null
    }

    // --- building ---

    private class Built(
        val frames: Map<ObjectId, List<PlacedTextFrame>>,
        val tables: Map<ObjectId, List<PlacedTable>>,
        val overflowing: Set<ObjectId>,
    )

    private fun build(state: DocumentState, canvas: CanvasLayout): Built {
        val byPage = mutableMapOf<ObjectId, MutableList<PlacedTextFrame>>()
        val tablesByPage = mutableMapOf<ObjectId, MutableList<PlacedTable>>()
        val overflowing = mutableSetOf<ObjectId>()
        val flow = TextFlow(engine)
        val pagesById = canvas.pages.associateBy { it.id }
        bases = canvas.pages.associate { page ->
            // An imported PDF page covers the paper, and is white whatever the theme.
            val onPdf = state.pdfPageOf(page.id) != null
            page.id to if (onPdf) base else base.copy(color = page.background.resolveColors(darkTheme = darkPaper).text)
        }

        // Chains first, because one chain spans several pages and the slice each page shows
        // depends on every page before it.
        for (page in canvas.pages) {
            for (frame in state.textBlocksOn(page.id)) {
                if (!state.isChainHead(frame)) continue
                val placed = layOutChain(state, frame, pagesById, flow) ?: continue
                for (one in placed.frames) {
                    byPage.getOrPut(one.pageId) { mutableListOf() } += one
                }
                if (placed.overflows) overflowing += frame
            }
        }

        for (page in canvas.pages) {
            for (child in state.children(page.id, listOf(ObjectTypes.TEXT_BOX, ObjectTypes.TABLE))) {
                when (state.typeOf(child)) {
                    ObjectTypes.TEXT_BOX -> {
                        byPage.getOrPut(page.id) { mutableListOf() } += layOutBox(state, child, page)
                    }
                    ObjectTypes.TABLE -> {
                        tablesByPage.getOrPut(page.id) { mutableListOf() } +=
                            layOutTable(state, child, page)
                    }
                    else -> Unit
                }
            }
        }

        return Built(byPage, tablesByPage, overflowing)
    }

    private class ChainResult(val frames: List<PlacedTextFrame>, val overflows: Boolean)

    private fun layOutChain(
        state: DocumentState,
        head: ObjectId,
        pagesById: Map<ObjectId, PlacedPage>,
        flow: TextFlow,
    ): ChainResult? {
        val chain = state.chainOf(head)
        val spec = state.textFrameOf(head)
        val outers = chain.mapNotNull { frame ->
            val pageId = state.field(frame, com.example.noteapp.core.oplog.StructuralFields.PARENT)
                ?.let { (it as? com.example.noteapp.core.oplog.FieldValue.Ref)?.value }
                ?: return@mapNotNull null
            val page = pagesById[pageId] ?: return@mapNotNull null
            Triple(frame, page, bodyRectFor(page))
        }
        if (outers.isEmpty()) return null

        val paragraphs = state.richParagraphsOf(head)
        val constraints = outers.map { (_, page, outer) -> spec.constraintsIn(outer, baseOn(page.id)) }
        val result = flow.flow(paragraphs, constraints)

        val placed = result.frames.mapIndexedNotNull { index, flowFrame ->
            val (frameId, page, outer) = outers.getOrNull(index) ?: return@mapIndexedNotNull null
            placedFrom(
                id = frameId,
                pageId = page.id,
                kind = TextFrameKind.BODY,
                outer = outer,
                spec = spec,
                container = head,
                flowFrame = flowFrame,
            )
        }
        return ChainResult(placed, result.hasOverflow)
    }

    /**
     * The area a page's flowing body occupies.
     *
     * The paper inset by a printing margin, which is what makes typed text look like a document
     * rather than like text stuck to the edge of the paper. An unbounded page keeps its own rect,
     * since there is no far edge to inset from.
     */
    private fun bodyRectFor(page: PlacedPage): RectPt {
        // Between the spaces at the sides, if it has any: making room there must not reflow the page.
        val rect = page.size?.let { RectPt(0f, 0f, it.widthPoints, it.heightPoints) } ?: RectPt(
            page.toPageX(page.rect.left),
            page.toPageY(page.rect.top),
            page.toPageX(page.rect.right),
            page.toPageY(page.rect.bottom),
        )
        if (page.isUnbounded) return rect
        return RectPt(
            left = rect.left + BODY_MARGIN_POINTS,
            top = rect.top + BODY_MARGIN_POINTS,
            right = (rect.right - BODY_MARGIN_POINTS).coerceAtLeast(rect.left + BODY_MARGIN_POINTS),
            bottom = (rect.bottom - BODY_MARGIN_POINTS)
                .coerceAtLeast(rect.top + BODY_MARGIN_POINTS),
        )
    }

    private fun layOutBox(
        state: DocumentState,
        box: ObjectId,
        page: PlacedPage,
    ): PlacedTextFrame {
        val transform = state.transformOfObject(box)
        val spec = state.textFrameOf(box)
        val paragraphs = state.richParagraphsOf(box)
        var outer = transform.bounds
        // A filled box keeps its own dark ink: the theme's text colour is chosen for the *paper*,
        // and pale text on a yellow square is unreadable in a dark theme.
        val base = if (spec.fill != null) ResolvedCharacterStyle.DEFAULT else baseOn(page.id)
        val constraints = spec.constraintsIn(outer, base)
        var layout = engine.layout(paragraphs, constraints)
        if (spec.sizing != FrameSizing.FIXED) {
            // A growing box is as tall as its text, which is the whole point of one: typing into a
            // label must not hide what was typed.
            val needed = spec.outerHeightFor(layout.heightPoints)
            if (needed > outer.height) {
                outer = RectPt(outer.left, outer.top, outer.right, outer.top + needed)
                layout = engine.layout(paragraphs, spec.constraintsIn(outer, base))
            }
        }
        val area = spec.textAreaIn(outer)
        return PlacedTextFrame(
            id = box,
            pageId = page.id,
            kind = TextFrameKind.BOX,
            outer = outer,
            spec = spec,
            layout = layout,
            textOriginX = area.left,
            textOriginY = area.top + spec.verticalOffsetIn(outer, layout.heightPoints),
            container = box,
            firstParagraph = 0,
            firstOffset = 0,
            ink = base.color,
        )
    }

    private fun layOutTable(
        state: DocumentState,
        table: ObjectId,
        page: PlacedPage,
    ): PlacedTable {
        val spec = state.tableSpecOf(table)
        val transform = state.transformOfObject(table)
        val cellIds = state.cellIdsOf(table)
        val spans = state.cellSpansOf(table)

        // Each cell's text is laid out at its column width to find out how tall its row has to be,
        // then the table geometry is computed, then each cell is placed in the rect it got. Two
        // passes, because a row's height depends on every cell in it.
        val heights = mutableMapOf<CellPosition, Float>()
        val paragraphsByCell = mutableMapOf<ObjectId, List<com.example.noteapp.core.text.RichParagraph>>()
        for (cell in cellIds) {
            val position = CellPosition(state.cellRowOf(cell), state.cellColumnOf(cell))
            val span = spans.firstOrNull { it.position == position }
            var width = 0f
            val columns = position.column until
                (position.column + (span?.columnSpan ?: 1)).coerceAtMost(spec.columnCount)
            for (column in columns) width += spec.columnWidth(column)
            val paragraphs = state.richParagraphsOf(cell)
            paragraphsByCell[cell] = paragraphs
            val textHeight = engine.measureHeight(
                paragraphs,
                TextConstraints(
                    widthPoints = width - spec.cellFrame.insetLeftPoints -
                        spec.cellFrame.insetRightPoints,
                    base = baseOn(page.id),
                ),
            )
            heights[position] = spec.cellFrame.outerHeightFor(textHeight)
        }

        val layout = TableLayout.of(spec, spans, heights)
        val placedCells = cellIds.mapNotNull { cell ->
            val position = CellPosition(state.cellRowOf(cell), state.cellColumnOf(cell))
            val placed = layout.cellAt(position) ?: return@mapNotNull null
            val outer = RectPt(
                transform.x + placed.bounds.left,
                transform.y + placed.bounds.top,
                transform.x + placed.bounds.right,
                transform.y + placed.bounds.bottom,
            )
            val cellSpec = spec.cellFrame.copy(
                verticalAlign = state.cellStyleOf(cell).verticalAlign ?: spec.cellFrame.verticalAlign,
            )
            val style = state.cellStyleOf(cell)
            val cellBase = spec.fillOf(style, position)
                ?.let { base.copy(color = PaperColors.inkOn(it)) } ?: baseOn(page.id)
            val cellLayout = engine.layout(
                paragraphsByCell[cell].orEmpty(),
                cellSpec.constraintsIn(outer, cellBase),
            )
            val area = cellSpec.textAreaIn(outer)
            PlacedTableCell(
                id = cell,
                position = position,
                style = style,
                frame = PlacedTextFrame(
                    id = cell,
                    pageId = page.id,
                    kind = TextFrameKind.TABLE_CELL,
                    outer = outer,
                    spec = cellSpec,
                    layout = cellLayout,
                    textOriginX = area.left,
                    textOriginY = area.top +
                        cellSpec.verticalOffsetIn(outer, cellLayout.heightPoints),
                    container = cell,
                    firstParagraph = 0,
                    firstOffset = 0,
                    ink = cellBase.color,
                ),
            )
        }
        return PlacedTable(
            id = table,
            pageId = page.id,
            originX = transform.x,
            originY = transform.y,
            spec = spec,
            layout = layout,
            cells = placedCells,
        )
    }

    private fun placedFrom(
        id: ObjectId,
        pageId: ObjectId,
        kind: TextFrameKind,
        outer: RectPt,
        spec: TextFrameSpec,
        container: ObjectId,
        flowFrame: FlowFrame,
    ): PlacedTextFrame {
        val area = spec.textAreaIn(outer)
        return PlacedTextFrame(
            id = id,
            pageId = pageId,
            kind = kind,
            outer = outer,
            spec = spec,
            layout = flowFrame.layout,
            textOriginX = area.left,
            textOriginY = area.top +
                spec.verticalOffsetIn(outer, flowFrame.layout.heightPoints),
            container = container,
            firstParagraph = flowFrame.firstParagraph,
            firstOffset = flowFrame.firstOffset,
            ink = baseOn(pageId).color,
        )
    }

    /**
     * What, apart from the document, the layout depends on.
     *
     * The page rectangles: changing paper size or canvas mode reflows every frame without touching
     * a paragraph, so the operation count alone would not notice.
     */
    private fun signatureOf(canvas: CanvasLayout): String = buildString {
        append(canvas.mode.name)
        for (page in canvas.pages) {
            append('|')
            append(page.rect.left).append(',').append(page.rect.top)
            append(',').append(page.rect.right).append(',').append(page.rect.bottom)
            // The paper decides the colour of the text, which is part of its layout.
            append(',').append(page.background.paperColor.packed).append(page.background.invertInDarkTheme)
        }
    }

    companion object {
        /** Printing margin for a page's flowing body. 20 mm, as a word processor defaults to. */
        val BODY_MARGIN_POINTS: Float = Units.mmToPoints(20.0)

        /** Where a new text box goes when one is asked for without a size. */
        val DEFAULT_BOX_SIZE_POINTS: Float = Units.mmToPoints(60.0)
    }
}

/** The field name a frame's chain head is stored under. Re-exported for the editor. */
internal val CONTINUES_FROM_FIELD: String = Fields.CONTINUES_FROM

/** Convenience for the editor: the chain head of whatever frame the caret is in. */
internal fun DocumentState.containerOf(frame: ObjectId): ObjectId =
    if (typeOf(frame) == ObjectTypes.TEXT_BLOCK) chainHeadOf(frame) else frame
