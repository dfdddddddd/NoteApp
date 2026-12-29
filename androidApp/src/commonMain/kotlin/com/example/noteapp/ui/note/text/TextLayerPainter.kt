package com.example.noteapp.ui.note.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.StackedInk
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.text.TextRange

/**
 * Draws the typed-text layer of one page: tables, boxes and the flowing body.
 *
 * Under the same canvas transform as the ink, so zoom and pan cost two floats here as they do
 * there. The order is deliberate: tables and boxes draw their own backgrounds and borders, then
 * their text; the body's text goes down last of the three so that a box dragged over it covers it.
 */
fun DrawScope.drawTextLayer(
    page: PlacedPage,
    pageViewport: Viewport,
    visiblePage: RectPt,
    cache: TextFrameCache,
    metrics: FontGlyphMetrics,
    /** The frame the caret is in, drawn with a selection and a caret. */
    activeFrame: PlacedTextFrame?,
    selection: TextRange?,
    composing: TextRange?,
    caretVisible: Boolean,
    selectionColor: ArgbColor,
    boxOutlineColor: ArgbColor,
    /** The note's pictures, drawn in the stacking order among the boxes and tables. */
    images: com.example.noteapp.ui.note.image.ImageLayer? = null,
    /** The floating objects of this page, bottom first. See [TextLayerState.floatingOrder]. */
    floatingOrder: List<ObjectId> = emptyList(),
    /** Draws PDF pages placed as objects, where their turn in the stacking order comes. */
    pdf: com.example.noteapp.ui.note.pdf.PdfLayer? = null,
    /** The recordings on this page. Null leaves them out, which is what an export does. */
    recordings: com.example.noteapp.ui.note.audio.RecordingLayer? = null,
    /** The graphs of equations on this page. */
    graphs: com.example.noteapp.ui.note.graph.GraphLayer? = null,
    /**
     * False to leave out everything that is *typed* - the body, boxes, sticky notes, tables - and
     * draw only pictures and PDF pages. For the picture of a page's drawing that goes in a Word
     * file, where the typed text is carried as text.
     */
    includeTyped: Boolean = true,
    /** A selection on this page that is being dragged: what is grouped with its ink is drawn where it is by now. */
    dragged: com.example.noteapp.core.ink.SelectionSession? = null,
    /** The ink that was sent to the back, which lies among all this. [drawInk] draws it, in page points. */
    stackedInk: StackedInk = StackedInk.NONE,
    drawInk: DrawScope.(List<LoadedStroke>) -> Unit = {},
) {
    val tables = if (includeTyped) cache.tablesOn(page.id) else emptyList()
    val frames = if (includeTyped) cache.framesOn(page.id) else emptyList()
    val pictures = images?.imagesOn(page.id).orEmpty()
    val placedPdfs = pdf?.placedOn(page.id).orEmpty()
    val recorded = recordings?.recordingsOn(page.id).orEmpty()
    val graphed = graphs?.graphsOn(page.id).orEmpty()
    if (tables.isEmpty() && frames.isEmpty() && pictures.isEmpty() && placedPdfs.isEmpty() && recorded.isEmpty() && graphed.isEmpty() && stackedInk.isEmpty) return

    val tableById = tables.associateBy { it.id }
    val boxById = frames.filter { it.kind == TextFrameKind.BOX }.associateBy { it.id }
    val pictureById = pictures.associateBy { it.id }
    val pdfById = placedPdfs.associateBy { it.id }
    val recordingById = recorded.associateBy { it.id }
    val graphById = graphed.associateBy { it.id }
    // Anything the order does not name - an object added since it was read - still draws, on top.
    val ordered = floatingOrder.filter { it in tableById || it in boxById || it in pictureById || it in pdfById || it in recordingById || it in graphById || it in stackedInk.over } +
        (tableById.keys + boxById.keys + pictureById.keys + pdfById.keys + recordingById.keys + graphById.keys).filterNot { it in floatingOrder.toSet() }

    withTransform({
        translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
        scale(pageViewport.scale, pageViewport.scale, pivot = Offset.Zero)
    }) {
        if (stackedInk.lowest.isNotEmpty()) drawInk(stackedInk.lowest)
        // The page's own text first: everything that floats goes over it.
        for (frame in frames.filter { it.kind == TextFrameKind.BODY }) {
            drawFrame(frame, metrics, activeFrame, selection, composing, caretVisible, selectionColor, visiblePage)
        }
        // Then boxes, tables and pictures in one stacking order, so any of them can be in front.
        val draw: DrawScope.(ObjectId, RectPt) -> Unit = { id, visiblePage ->
            tableById[id]?.let { table ->
                if (table.bounds.intersects(visiblePage)) {
                    drawTable(table, metrics, activeFrame, selection, composing, caretVisible, selectionColor)
                }
            }
            boxById[id]?.let { frame ->
                if (frame.outer.intersects(visiblePage)) {
                    frame.spec.fill?.let { fill -> drawSticky(frame.outer, fill) }
                    // A box gets a faint outline only while it is being edited: a permanent one
                    // would put a rectangle round every label on the page.
                    if (frame.id == activeFrame?.id) {
                        drawRect(
                            color = Color(boxOutlineColor.packed).copy(alpha = 0.5f),
                            topLeft = Offset(frame.outer.left, frame.outer.top),
                            size = Size(frame.outer.width, frame.outer.height),
                            style = Stroke(width = BOX_OUTLINE_POINTS),
                        )
                    }
                    drawFrame(frame, metrics, activeFrame, selection, composing, caretVisible, selectionColor, visiblePage)
                }
            }
            pictureById[id]?.let { picture ->
                drawIntoCanvas { images?.drawOne(it.nativeCanvas, picture, visiblePage, pageViewport.scale) }
            }
            pdfById[id]?.let { placed ->
                drawIntoCanvas { pdf?.drawPlaced(it.nativeCanvas, placed, pageViewport.scale, visiblePage) }
            }
            recordingById[id]?.let { recording ->
                drawIntoCanvas { recordings?.drawOne(it.nativeCanvas, recording, visiblePage) }
            }
            graphById[id]?.let { graph ->
                drawIntoCanvas { graphs?.drawOne(it.nativeCanvas, graph, visiblePage) }
            }
        }
        val moving = dragged?.movingObjects.orEmpty()
        for (id in ordered) {
            if (id !in moving) {
                draw(id, visiblePage)
            } else {
                val by = dragged!!.pendingTransform
                withTransform({ translate(by.tx, by.ty) }) { draw(id, visiblePage.movedBy(-by.tx, -by.ty)) }
            }
            stackedInk.over[id]?.let { drawInk(it) }
        }
    }
}

/** A filled box: a soft shadow, then the colour, so it reads as a note lying on the paper. */
private fun DrawScope.drawSticky(outer: RectPt, fill: ArgbColor) {
    drawRect(
        color = Color.Black.copy(alpha = STICKY_SHADOW_ALPHA),
        topLeft = Offset(outer.left + STICKY_SHADOW_DX, outer.top + STICKY_SHADOW_DY),
        size = Size(outer.width, outer.height),
    )
    drawRect(
        color = Color(fill.packed),
        topLeft = Offset(outer.left, outer.top),
        size = Size(outer.width, outer.height),
    )
}

private const val STICKY_SHADOW_ALPHA = 0.18f
private const val STICKY_SHADOW_DX = 2f
private const val STICKY_SHADOW_DY = 3f

private fun DrawScope.drawFrame(
    frame: PlacedTextFrame,
    metrics: FontGlyphMetrics,
    activeFrame: PlacedTextFrame?,
    selection: TextRange?,
    composing: TextRange?,
    caretVisible: Boolean,
    selectionColor: ArgbColor,
    visiblePage: RectPt,
) {
    if (frame.layout.isEmpty) return
    val isActive = frame.id == activeFrame?.id && frame.container == activeFrame.container
    val localSelection = if (isActive) selection?.let { frame.localise(it) } else null
    val localComposing = if (isActive) composing?.let { frame.localise(it) } else null
    val caret = if (isActive && caretVisible && selection != null && selection.isEmpty) {
        frame.fromContainerPosition(selection.focus)?.let { frame.layout.caretRect(it) }
    } else {
        null
    }

    drawTextFrame(
        layout = frame.layout,
        metrics = metrics,
        originX = frame.textOriginX,
        originY = frame.textOriginY,
        visible = RectPt(
            visiblePage.left - frame.textOriginX,
            visiblePage.top - frame.textOriginY,
            visiblePage.right - frame.textOriginX,
            visiblePage.bottom - frame.textOriginY,
        ),
        selection = localSelection,
        selectionColor = selectionColor,
        caret = caret,
        caretColor = frame.ink,
        composing = localComposing,
    )
}

/**
 * One table on its own, with no caret, no selection and nothing else of the note.
 *
 * For exporting a table as a picture. It is the *same* drawing code the canvas uses, which is the
 * only way a picture of a table can be trusted to look like the table: a second renderer for
 * export would drift from this one the first time a border setting changed.
 */
fun DrawScope.drawTableForExport(
    table: PlacedTable,
    metrics: FontGlyphMetrics,
) = drawTable(
    table = table,
    metrics = metrics,
    activeFrame = null,
    selection = null,
    composing = null,
    caretVisible = false,
    selectionColor = ArgbColor.BLACK,
)

private fun DrawScope.drawTable(
    table: PlacedTable,
    metrics: FontGlyphMetrics,
    activeFrame: PlacedTextFrame?,
    selection: TextRange?,
    composing: TextRange?,
    caretVisible: Boolean,
    selectionColor: ArgbColor,
) {
    val spec = table.spec

    for (cell in table.cells) {
        val fill = spec.fillOf(cell.style, cell.position)
        if (fill != null) {
            drawRect(
                color = Color(fill.packed),
                topLeft = Offset(cell.frame.outer.left, cell.frame.outer.top),
                size = Size(cell.frame.outer.width, cell.frame.outer.height),
            )
        }
    }

    if (spec.borderWidthPoints > 0f) {
        val borderColor = Color(spec.borderColor.packed)
        if (spec.innerBorders) {
            for (cell in table.cells) {
                val borders = cell.style.borders ?: spec.borders
                drawCellBorders(cell.frame.outer, borders, borderColor, spec.borderWidthPoints)
            }
        } else {
            drawRect(
                color = borderColor,
                topLeft = Offset(table.bounds.left, table.bounds.top),
                size = Size(table.bounds.width, table.bounds.height),
                style = Stroke(width = spec.borderWidthPoints),
            )
        }
    }

    for (cell in table.cells) {
        drawFrame(
            frame = cell.frame,
            metrics = metrics,
            activeFrame = activeFrame,
            selection = selection,
            composing = composing,
            caretVisible = caretVisible,
            selectionColor = selectionColor,
            visiblePage = table.bounds,
        )
    }
}

private fun DrawScope.drawCellBorders(
    rect: RectPt,
    borders: com.example.noteapp.core.text.Borders,
    color: Color,
    width: Float,
) {
    if (borders.top) {
        drawLine(color, Offset(rect.left, rect.top), Offset(rect.right, rect.top), width)
    }
    if (borders.bottom) {
        drawLine(color, Offset(rect.left, rect.bottom), Offset(rect.right, rect.bottom), width)
    }
    if (borders.left) {
        drawLine(color, Offset(rect.left, rect.top), Offset(rect.left, rect.bottom), width)
    }
    if (borders.right) {
        drawLine(color, Offset(rect.right, rect.top), Offset(rect.right, rect.bottom), width)
    }
}

/**
 * A chain selection as a selection in this frame's own coordinates.
 *
 * Clipped to what this frame shows, so a selection spanning a page break highlights the part on
 * each page rather than nothing on either.
 */
private fun PlacedTextFrame.localise(range: TextRange): TextRange? {
    val lastParagraph = layout.paragraphs.lastIndex
    if (lastParagraph < 0) return null
    val start = fromContainerPosition(range.start)
        ?: com.example.noteapp.core.text.TextPosition(0, 0).takeIf {
            range.start.paragraph < firstParagraph ||
                (range.start.paragraph == firstParagraph && range.start.offset < firstOffset)
        }
        ?: return null
    val end = fromContainerPosition(range.end)
        ?: com.example.noteapp.core.text.TextPosition(
            lastParagraph,
            layout.paragraphs[lastParagraph].length,
        ).takeIf { range.end > toContainerPosition(it) }
        ?: return null
    return TextRange(start, end)
}

/** Marker for which object a tap hit, so the input handler can tell text from ink. */
class TextHit(val frame: PlacedTextFrame, val pageId: ObjectId)

private const val BOX_OUTLINE_POINTS = 0.75f
