package com.example.noteapp.export

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.StackedInk
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.toBitmap
import com.example.noteapp.ui.note.canvas.frameIn
import com.example.noteapp.ui.note.canvas.viewportIn
import com.example.noteapp.ui.note.canvas.visibleRectIn
import com.example.noteapp.ui.note.ink.ComposePaintTarget
import com.example.noteapp.ui.note.ink.InkPathCache
import com.example.noteapp.ui.note.ink.drawInkInPoints
import com.example.noteapp.ui.note.ink.drawInkLayer
import com.example.noteapp.ui.note.ink.highlightGroundOf
import com.example.noteapp.ui.note.pdf.drawPdfLayer
import com.example.noteapp.ui.note.text.NoteTextController
import com.example.noteapp.ui.note.text.drawTextLayer

/** Which of a page's layers an export draws. */
data class ExportLayers(
    /** The paper and its ruling. Off for a picture with a transparent background. */
    val paper: Boolean = true,
    /** The imported PDF page that is the page's background, when it has one. */
    val pdfBackground: Boolean = true,
    /** Typed text, tables and sticky notes. */
    val typed: Boolean = true,
    /** Ink, pictures and PDF pages placed as objects. */
    val drawing: Boolean = true,
    /** Of the paper, only what was added at the sides: the rest is the original PDF page's. */
    val paperAtSides: Boolean = false,
) {
    companion object {
        val EVERYTHING = ExportLayers()

        /** The page as a picture on a transparent ground, for a Word file: no paper, no typed text. */
        val DRAWING_ONLY = ExportLayers(paper = false, pdfBackground = true, typed = false, drawing = true)

        /** What goes over an original PDF page: your marks, and nothing of the page itself. */
        val MARKS_OVER_ORIGINAL = ExportLayers(paper = false, pdfBackground = false, typed = true, drawing = true)
    }
}

/**
 * Draws part of a page - a sheet of an export - with the canvas's own painters.
 *
 * ## The same drawing as the screen
 *
 * Paper, PDF, text, pictures and ink go through exactly the functions the editor and the sidebar
 * thumbnails use, in the same order, so an export cannot disagree with what was on screen. The only
 * thing chosen here is the viewport: scale and offset are set so that [ExportSheet.source] fills
 * the target.
 *
 * Light paper unless asked. An export is a document, and a page inverted for night-time reading is
 * not what anybody wants to print; only the library's previews ask.
 */
class PageSheetRenderer(
    private val state: () -> DocumentState?,
    private val ink: PageInkCache,
    private val text: () -> NoteTextController?,
) {
    // Its own path cache, so exporting never evicts the canvas's geometry.
    private val paths = InkPathCache()

    /**
     * Draws [sheet] into [canvas], sized [widthPx] by (proportionally) [heightPx].
     *
     * The scale comes from the width, so a target rounded to whole units - a PDF page is - never
     * distorts the drawing; any rounding in the height is a sliver of paper at the bottom.
     */
    fun draw(
        canvas: Canvas,
        layout: CanvasLayout,
        sheet: ExportSheet,
        widthPx: Float,
        heightPx: Float,
        layers: ExportLayers,
        darkPaper: Boolean = false,
        /** For a picture a centimetre wide, where the shape of a pen line cannot be seen. */
        simplifyDistantInk: Boolean = false,
    ) {
        val page = layout.page(sheet.pageId) ?: return
        val source = sheet.source
        val scale = widthPx / source.width
        val canvasViewport = Viewport(
            scale = scale,
            offsetXPx = -(page.originX + source.left) * scale,
            offsetYPx = -(page.originY + source.top) * scale,
        )
        val pageViewport = page.viewportIn(canvasViewport)
        val visible = page.visibleRectIn(canvasViewport, widthPx, heightPx)
        val frame = page.frameIn(canvasViewport, widthPx, heightPx)
        val colors = page.background.resolveColors(darkTheme = darkPaper)
        val controller = text()
        val document = state()
        val inkClip = layout.inkClip(page)

        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(widthPx, heightPx)) {
            if (layers.paper) {
                PagePainter.paint(ComposePaintTarget(this), page.background, colors, frame)
            } else if (layers.paperAtSides && page.size?.hasSideSpace == true) {
                val left = pageViewport.toScreenX(0f)
                val right = pageViewport.toScreenX(page.size!!.widthPoints)
                clipRect(left, frame.topPx, right, frame.bottomPx, ClipOp.Difference) {
                    PagePainter.paint(ComposePaintTarget(this), page.background, colors, frame)
                }
            }
            // A page that is a PDF page shows the PDF beneath everything else; where the original
            // is laid under the marks afterwards, it is left out here.
            val clipped: androidx.compose.ui.graphics.drawscope.DrawScope.(() -> Unit) -> Unit = { body ->
                if (inkClip == null) {
                    body()
                } else {
                    val screen = canvasViewport.toScreenRect(inkClip)
                    clipRect(screen.left, screen.top, screen.right, screen.bottom) { body() }
                }
            }
            clipped {
                val size = page.size
                if (layers.pdfBackground && controller != null && size != null && document?.pdfPageOf(page.id) != null) {
                    drawPdfLayer(controller.pdf, page.id, size.widthPoints, size.heightPoints, pageViewport, visible)
                }
                if (controller != null && (layers.typed || layers.drawing)) {
                    drawTextLayer(
                        page = page, pageViewport = pageViewport, visiblePage = visible,
                        cache = controller.frames, metrics = controller.metrics, activeFrame = null,
                        selection = null, composing = null, caretVisible = false,
                        selectionColor = ArgbColor.BLACK, boxOutlineColor = colors.line,
                        images = if (layers.drawing) controller.images else null,
                        floatingOrder = controller.floatingOrder(page.id),
                        pdf = if (layers.drawing) controller.pdf else null,
                        graphs = if (layers.drawing) controller.graphs else null,
                        includeTyped = layers.typed,
                        stackedInk = if (layers.drawing) ink.stackedInk(page.id) else StackedInk.NONE,
                        drawInk = { drawInkInPoints(it, null, paths, pageViewport.scale, visible, simplifyDistantInk = simplifyDistantInk) },
                    )
                }
                if (layers.drawing) {
                    drawInkLayer(
                        strokes = if (controller == null) ink.strokesInDrawOrder(page.id) else ink.inkOnTop(page.id),
                        session = null,
                        cache = paths,
                        viewport = pageViewport,
                        visiblePage = visible,
                        simplifyDistantInk = simplifyDistantInk,
                        // Laid over the original PDF later, or over whatever it is pasted on, where there is no paper.
                        ground = highlightGroundOf(
                            page.id, if (layers.paper) colors.paper else ArgbColor.WHITE, controller?.highlightable, mayBeNothing = true,
                        ),
                    )
                }
            }
        }
    }

    /** [sheet] as a bitmap [widthPx] wide, on transparent where there is no paper. */
    fun bitmap(
        layout: CanvasLayout,
        sheet: ExportSheet,
        widthPx: Int,
        heightPx: Int,
        layers: ExportLayers,
    ): Bitmap {
        val image = ImageBitmap(widthPx, heightPx)
        draw(Canvas(image), layout, sheet, widthPx.toFloat(), heightPx.toFloat(), layers)
        return image.toBitmap()
    }
}
