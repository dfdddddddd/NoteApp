package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ResolvedBackgroundColors
import com.example.noteapp.core.doc.pageFingerprint
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.core.render.wholePaperFrame
import com.example.noteapp.ui.note.ink.ComposePaintTarget
import com.example.noteapp.ui.note.ink.InkPathCache
import com.example.noteapp.ui.note.ink.drawInkInPoints
import com.example.noteapp.ui.note.ink.drawInkLayer
import com.example.noteapp.ui.note.ink.highlightGroundOf
import com.example.noteapp.ui.note.pdf.drawPdfLayer
import com.example.noteapp.ui.note.text.NoteTextController
import com.example.noteapp.ui.note.text.drawTextLayer
import kotlin.math.roundToInt

/** A page drawn small, and whether everything on it had loaded when it was drawn. */
class Thumbnail(val bitmap: ImageBitmap, val complete: Boolean)

/**
 * The pages of a note, drawn small for the sidebar - with what is on them.
 *
 * ## The same drawing as the canvas
 *
 * Paper, PDF, typed text, pictures and ink are drawn by the canvas's own painters at thumbnail
 * scale, so a thumbnail cannot disagree with the page. Ink at that scale is drawn through the level
 * of detail the canvas uses when zoomed far out, which is what keeps a densely written page cheap
 * to draw a centimetre tall.
 *
 * ## Redrawn only when its page changes
 *
 * Each thumbnail is kept with its page's [pageFingerprint]; asked again, a page whose fingerprint
 * has not moved returns the one it has. A stroke on page 3 redraws page 3 and nothing else. A
 * thumbnail drawn while a picture or a PDF page was still loading is marked incomplete and drawn
 * again the next time it is asked for.
 */
class PageThumbnailRenderer(
    private val state: () -> DocumentState?,
    private val ink: PageInkCache,
    private val text: () -> NoteTextController?,
) {
    // Its own path cache, so drawing thumbnails never evicts the canvas's geometry.
    private val paths = InkPathCache()
    private val held = HashMap<ObjectId, Pair<Long, Thumbnail>>()

    fun thumbnail(page: PlacedPage, widthPx: Int, colors: ResolvedBackgroundColors): Thumbnail? {
        val document = state() ?: return null
        val size = page.size ?: return null
        if (widthPx <= 0) return null
        val key = document.pageFingerprint(page.id) * 31 + widthPx * 7 + colors.hashCode()
        held[page.id]?.let { (heldKey, thumbnail) -> if (heldKey == key && thumbnail.complete) return thumbnail }

        val visible = size.paper
        val scale = widthPx / visible.width
        val heightPx = (visible.height * scale).roundToInt().coerceAtLeast(1)
        val bitmap = ImageBitmap(widthPx, heightPx)
        val viewport = Viewport(scale = scale, offsetXPx = -visible.left * scale)
        val controller = text()
        // Judged *before* drawing: a picture whose decode finishes during the draw was still drawn
        // as a placeholder, and a thumbnail that called itself complete would keep it for good.
        val complete = controller == null || (
            controller.images.imagesOn(page.id).all {
                controller.images.isSettled(it.asset, com.example.noteapp.ui.note.image.ImageLayer.shownEdge(it, scale))
            } &&
                controller.pdf.placedOn(page.id).all {
                    val bounds = it.transform.bounds
                    controller.pdf.isReadyAt(it.ref, bounds.width, bounds.height, scale)
                } &&
                (document.pdfPageOf(page.id)?.let {
                    controller.pdf.isReadyAt(it, size.widthPoints, size.heightPoints, scale)
                } ?: true)
            )
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(widthPx.toFloat(), heightPx.toFloat())) {
            PagePainter.paint(ComposePaintTarget(this), page.background, colors, size.wholePaperFrame(scale))
            controller?.pdf?.let { pdf ->
                drawPdfLayer(pdf, page.id, size.widthPoints, size.heightPoints, viewport, visible)
            }
            val stacked = ink.stackedInk(page.id)
            if (controller != null) {
                drawTextLayer(
                    page = page, pageViewport = viewport, visiblePage = visible,
                    cache = controller.frames, metrics = controller.metrics, activeFrame = null,
                    selection = null, composing = null, caretVisible = false,
                    selectionColor = ArgbColor.BLACK, boxOutlineColor = colors.line,
                    images = controller.images, floatingOrder = controller.floatingOrder(page.id), pdf = controller.pdf,
                    recordings = controller.recordings,
                    graphs = controller.graphs,
                    stackedInk = stacked, drawInk = { drawInkInPoints(it, null, paths, viewport.scale, visible) },
                )
            }
            drawInkLayer(
                strokes = if (controller == null) ink.strokesInDrawOrder(page.id) else ink.inkOnTop(page.id),
                session = null,
                cache = paths,
                viewport = viewport,
                visiblePage = visible,
                simplifyDistantInk = true,
                ground = highlightGroundOf(page.id, colors.paper, controller?.highlightable),
            )
        }
        return Thumbnail(bitmap, complete).also { held[page.id] = key to it }
    }

    /** Forgets everything held, for a note that is closing. */
    fun clear() = held.clear()
}
