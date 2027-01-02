package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ResolvedBackgroundColors
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.LassoPath
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.ink.CanvasPaintTarget
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.LiveInkBands
import com.example.noteapp.ui.note.ink.drawDraggedInk
import com.example.noteapp.ui.note.ink.drawEraserCursor
import com.example.noteapp.ui.note.ink.drawHoverCursor
import com.example.noteapp.ui.note.ink.drawInkInPoints
import com.example.noteapp.ui.note.ink.drawInkLayer
import com.example.noteapp.ui.note.ink.drawLiveStroke
import com.example.noteapp.ui.note.ink.highlightGroundOf
import com.example.noteapp.ui.note.pdf.drawPdfLayer
import com.example.noteapp.ui.note.text.FontGlyphMetrics
import com.example.noteapp.ui.note.text.PlacedTextFrame
import com.example.noteapp.ui.note.text.TextFrameCache
import com.example.noteapp.ui.note.text.drawTextLayer

/**
 * Draws a whole note: paper, ruling, ink and the overlays that belong to a gesture.
 *
 * ## One canvas, three modes
 *
 * There is no per-mode drawing code. [CanvasLayout] has already placed the pages, so this walks
 * the visible ones and draws each through its own derived viewport. A paged note is a stack of
 * bounded pages, an infinite note is one unbounded page, and from here they look the same.
 *
 * ## Culling happens twice, at two scales
 *
 * Pages that are off screen are skipped, and within a page strokes that are off screen are skipped
 * by the ink layer. Both matter for different reasons: the first keeps a 200-page note cheap, the
 * second keeps a densely drawn page cheap.
 */
fun DrawScope.drawCanvas(
    layout: CanvasLayout,
    viewport: Viewport,
    controller: InkController,
    selection: SelectionSession?,
    /** The page the live gesture belongs to: its strokes may be half erased, and it has the eraser. */
    activePageId: com.example.noteapp.core.common.ObjectId?,
    colorsOf: (PlacedPage) -> ResolvedBackgroundColors,
    canvasBackground: Color,
    simplifyDistantInk: Boolean,
    /** Draws the paper. Kept from one frame to the next, for what it has made ready. */
    paper: CanvasPaintTarget = CanvasPaintTarget(),
    /**
     * The typed-text layer, or null for a note with no text in it.
     *
     * Optional so that a note that has never been typed into pays nothing for the text engine -
     * no layout pass, no metrics cache, no draw calls.
     */
    text: TextLayerState? = null,
) {
    drawRect(color = canvasBackground, topLeft = Offset.Zero, size = size)

    val visible = viewport.visiblePageRect(size.width, size.height)
    val pages = layout.visiblePages(visible)
    val dragged = selection?.takeIf { !it.pendingTransform.isIdentity }
    val pictures = controller.pictures
    val plans = pictures?.plan(
        pages, layout, viewport, size.width, size.height, controller, activePageId, selection, simplifyDistantInk,
    ).orEmpty()

    pictureFrame(text) { for (page in pages) {
        val frame = page.frameIn(viewport, size.width, size.height)
        val pageViewport = page.viewportIn(viewport)
        val colors = colorsOf(page)

        PagePainter.paint(
            target = paper.on(drawContext.canvas.nativeCanvas),
            background = page.background,
            colors = colors,
            frame = frame,
        )

        // Ink is held to the paper. A stroke that ran off the sheet keeps every sample it was
        // given - see CanvasLayout.inkClip - but it is drawn only as far as the paper goes, so a
        // mark cannot cross the gap and appear on the next page.
        withInkClip(layout.inkClip(page), viewport) {
            // Text goes over the ruling and under the ink, and it was drawn last - so a note
            // handwritten across typed text had the handwriting hidden by the glyphs, which is
            // backwards. Annotating your own typing is the whole point of having both.
            text?.pdf?.let { pdf ->
                page.size?.let { paper ->
                    drawPdfLayer(
                        pdf, page.id, paper.widthPoints, paper.heightPoints, pageViewport,
                        page.visibleRectIn(viewport, size.width, size.height),
                    )
                }
            }
            val visiblePage = page.visibleRectIn(viewport, size.width, size.height)
            val hidden = controller.hiddenStrokes
            // What an eraser has taken so far concerns only the page it is on.
            val session = if (page.id == activePageId) controller.session else null
            val draggedInk = if (page.id == dragged?.pageId) dragged.movingStrokes else emptySet()
            // Only what was sent to the back; the pictures of a crowded page are of the ink on top.
            val stacked = controller.cache.stackedInk(page.id)
            val drawStacked: DrawScope.(List<LoadedStroke>) -> Unit = { strokes ->
                drawInkInPoints(
                    if (hidden.isEmpty()) strokes else strokes.filter { it.id !in hidden }, session, controller.pathCache,
                    pageViewport.scale, visiblePage, draggedInk, simplifyDistantInk, controller.session.tapes,
                )
            }
            if (text == null && !stacked.isEmpty) {
                withTransform({
                    translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
                    scale(pageViewport.scale, pageViewport.scale, pivot = Offset.Zero)
                }) { drawStacked(controller.cache.strokesInDrawOrder(page.id).filter { it.isStacked }) }
            }
            text?.let { state ->
                drawTextLayer(
                    page = page,
                    pageViewport = pageViewport,
                    visiblePage = visiblePage,
                    cache = state.cache,
                    metrics = state.metrics,
                    activeFrame = state.activeFrame,
                    selection = state.selection,
                    composing = state.composing,
                    caretVisible = state.caretVisible,
                    selectionColor = state.selectionColor,
                    boxOutlineColor = colors.line,
                    images = state.images,
                    floatingOrder = state.floatingOrder(page.id),
                    pdf = state.pdf,
                    recordings = state.recordings,
                    graphs = state.graphs,
                    dragged = dragged?.takeIf { it.pageId == page.id },
                    stackedInk = stacked,
                    drawInk = drawStacked,
                )
            }

            controller.pageShown(page.id)
            val highlights = controller.cache.highlightsOn(page.id)
            if (highlights.isNotEmpty()) drawInkLayer(
                strokes = if (hidden.isEmpty()) highlights else highlights.filter { it.id !in hidden },
                session = session,
                cache = controller.pathCache,
                viewport = pageViewport,
                visiblePage = visiblePage,
                dragged = draggedInk,
                simplifyDistantInk = simplifyDistantInk,
                ground = highlightGroundOf(page.id, colors.paper, text?.highlightable),
            )
            val all = controller.cache.inkOverHighlights(page.id)
            val plan = plans[page.id]
            if (plan != null) drawIntoCanvas { canvas ->
                pictures!!.draw(canvas.nativeCanvas, plan, pageViewport) { strokes ->
                    drawInkLayer(strokes, null, controller.pathCache, pageViewport, visiblePage, simplifyDistantInk = simplifyDistantInk)
                }
            }
            drawInkLayer(
                strokes = when {
                    plan != null -> controller.drawnApart(all)
                    hidden.isEmpty() -> all
                    else -> all.filter { it.id !in hidden }
                },
                session = session,
                cache = controller.pathCache,
                viewport = pageViewport,
                visiblePage = visiblePage,
                dragged = draggedInk,
                simplifyDistantInk = simplifyDistantInk,
                tapes = controller.session.tapes,
            )
        }

        // A thin edge, so paper reads as paper rather than as a region of the background. Not
        // drawn for the infinite canvas, which has no edge to speak of.
        if (!page.isUnbounded) {
            val screenRect = viewport.toScreenRect(page.rect)
            drawRect(
                color = colors.line.toCompose().copy(alpha = 0.25f),
                topLeft = Offset(screenRect.left, screenRect.top),
                size = Size(screenRect.width, screenRect.height),
                style = Stroke(width = 1f),
            )
        }

        if (page.id == activePageId) {
            controller.session.liveEraser?.let { eraser ->
                drawEraserCursor(eraser, pageViewport, colors.line.toCompose())
            }
            controller.session.liveEraseLoop?.let { loop -> drawLasso(loop, pageViewport, ERASE_LOOP_COLOR) }
        }
    } }

    dragged?.pageId?.let(layout::page)?.let { page ->
        drawDraggedInk(
            strokes = controller.cache.strokesInDrawOrder(page.id).filter { it.id in dragged.movingStrokes },
            transform = dragged.pendingTransform,
            session = controller.session,
            cache = controller.pathCache,
            viewport = page.viewportIn(viewport),
            simplifyDistantInk = simplifyDistantInk,
        )
    }
}

/** The ring where the pen hovers over the canvas, [at] a place on it. */
fun DrawScope.drawHover(
    layout: CanvasLayout,
    viewport: Viewport,
    controller: InkController,
    at: Offset,
    colorsOf: (PlacedPage) -> ResolvedBackgroundColors,
) {
    if (controller.session.isActive) return
    val brush = (controller.tool as? Tool.Pen)?.brush ?: return
    val page = layout.pageForInput(at.x, at.y) ?: return
    drawHoverCursor(
        pageX = page.toPageX(at.x),
        pageY = page.toPageY(at.y),
        brush = brush,
        viewport = page.viewportIn(viewport),
        outline = colorsOf(page).line.toCompose(),
    )
}

/**
 * Runs one drawing of the whole canvas, so that its PDF pages and pictures are planned together:
 * see [ScreenPictures.frame]. Anything drawn elsewhere, like a thumbnail, must not go through this.
 */
internal inline fun pictureFrame(text: TextLayerState?, draw: () -> Unit) {
    text?.pdf?.beginFrame()
    text?.images?.beginFrame()
    try {
        draw()
    } finally {
        text?.images?.endFrame()
        text?.pdf?.endFrame()
    }
}

/**
 * Draws the stroke under the pen, over a note drawn by [drawCanvas].
 *
 * Held to the paper exactly as finished ink is, and drawn only on the page the pen went down on:
 * the samples are in that page's coordinates.
 */
fun DrawScope.drawLiveInk(
    layout: CanvasLayout,
    viewport: Viewport,
    session: InkSession,
    activePageId: com.example.noteapp.core.common.ObjectId?,
    bands: LiveInkBands,
    lookaheadMillis: Float,
) {
    val page = activePageId?.let { layout.page(it) } ?: return
    withInkClip(layout.inkClip(page), viewport) {
        drawLiveStroke(session, bands, page.viewportIn(viewport), lookaheadMillis)
    }
}

/**
 * Runs [block] with drawing held inside [clip], or unrestricted when there is none.
 *
 * The clip is applied in screen space, outside the page's own transform, so it costs one
 * rectangle rather than being folded into every path.
 */
private inline fun DrawScope.withInkClip(
    clip: RectPt?,
    viewport: Viewport,
    block: DrawScope.() -> Unit,
) {
    if (clip == null) {
        block()
        return
    }
    val screen = viewport.toScreenRect(clip)
    clipRect(
        left = screen.left,
        top = screen.top,
        right = screen.right,
        bottom = screen.bottom,
    ) { block() }
}

/**
 * The selection loop as it is being drawn, and the box round what it caught. [viewport] is the
 * selection's page's, as its positions are.
 *
 * Drawn in screen space rather than under the canvas transform, so the dashes stay the same size
 * however far the note is zoomed - a marching-ants outline that thickened with the zoom would read
 * as part of the drawing.
 */
fun DrawScope.drawSelectionOverlay(
    selection: SelectionSession,
    viewport: Viewport,
    accent: Color,
) {
    selection.liveLasso?.let { lasso -> drawLasso(lasso, viewport, accent) }

    val bounds = selection.bounds() ?: return
    val screen = viewport.toScreenRect(bounds)
    drawRect(
        color = accent,
        topLeft = Offset(screen.left, screen.top),
        size = Size(screen.width, screen.height),
        style = Stroke(width = 1.5f, pathEffect = dashes()),
    )

    if (selection.canReshape) for (corner in corners(screen)) {
        drawCircle(color = Color.White, radius = HANDLE_RADIUS_PX, center = corner)
        drawCircle(
            color = accent,
            radius = HANDLE_RADIUS_PX,
            center = corner,
            style = Stroke(width = 2f),
        )
    }

    selection.rotateHandlePosition()?.let { (x, y) ->
        val centre = Offset(viewport.toScreenX(x), viewport.toScreenY(y))
        drawLine(
            color = accent,
            start = Offset(screen.left + screen.width / 2f, screen.top),
            end = centre,
            strokeWidth = 1.5f,
        )
        drawCircle(color = Color.White, radius = HANDLE_RADIUS_PX, center = centre)
        drawCircle(
            color = accent,
            radius = HANDLE_RADIUS_PX,
            center = centre,
            style = Stroke(width = 2f),
        )
    }
}

/** The circling eraser's loop: red, because what is in it goes. */
internal val ERASE_LOOP_COLOR = Color(0xFFD93025)

private fun DrawScope.drawLasso(lasso: LassoPath, viewport: Viewport, accent: Color) {
    if (lasso.size < 2) return
    val path = ComposePath()
    path.moveTo(viewport.toScreenX(lasso.x[0]), viewport.toScreenY(lasso.y[0]))
    for (index in 1 until lasso.size) {
        path.lineTo(viewport.toScreenX(lasso.x[index]), viewport.toScreenY(lasso.y[index]))
    }
    // A line that is no loop is not joined up, so that it looks like what it will do.
    if (!lasso.isLine) {
        path.close()
        drawPath(path = path, color = accent.copy(alpha = 0.12f))
    }
    drawPath(
        path = path,
        color = accent,
        style = Stroke(width = 2f, pathEffect = dashes()),
    )
}

/**
 * The ruler: a straightedge with a grab bar and, as a protractor, its angle.
 *
 * Drawn as a translucent slab with one sharp edge, because that edge is the thing that matters -
 * it is where ink will land, and the user has to be able to see exactly where it is.
 */
fun DrawScope.drawRuler(
    ruler: RulerState,
    viewport: Viewport,
    accent: Color,
    onDetent: Boolean,
) {
    if (!ruler.visible) return
    val start = ruler.startPoint
    val end = ruler.endPoint
    val startScreen = Offset(viewport.toScreenX(start.x), viewport.toScreenY(start.y))
    val endScreen = Offset(viewport.toScreenX(end.x), viewport.toScreenY(end.y))

    // The slab sits on one side of the edge; the other side is where the pen goes.
    val dx = endScreen.x - startScreen.x
    val dy = endScreen.y - startScreen.y
    val length = kotlin.math.sqrt(dx * dx + dy * dy)
    if (length <= 0f) return
    val normalX = -dy / length
    val normalY = dx / length
    // As deep as it is for a finger that picks it up, see [RulerState.grabs].
    val depth = RulerState.DEPTH_POINTS * viewport.scale

    val slab = ComposePath()
    slab.moveTo(startScreen.x, startScreen.y)
    slab.lineTo(endScreen.x, endScreen.y)
    slab.lineTo(endScreen.x + normalX * depth, endScreen.y + normalY * depth)
    slab.lineTo(startScreen.x + normalX * depth, startScreen.y + normalY * depth)
    slab.close()

    drawPath(path = slab, color = accent.copy(alpha = 0.14f))
    drawPath(path = slab, color = accent.copy(alpha = 0.5f), style = Stroke(width = 1f))
    // The working edge, drawn solid and a shade heavier when the angle is on a detent.
    drawLine(
        color = accent,
        start = startScreen,
        end = endScreen,
        strokeWidth = if (onDetent) 3f else 1.8f,
    )

    // Centimetre ticks along the edge, so it reads as a ruler and can be measured against.
    val tickSpacingPx = com.example.noteapp.core.doc.Units.mmToPoints(10f) * viewport.scale
    if (tickSpacingPx >= 6f) {
        var travelled = tickSpacingPx
        var index = 1
        while (travelled < length) {
            val t = travelled / length
            val x = startScreen.x + dx * t
            val y = startScreen.y + dy * t
            val tick = if (index % 5 == 0) depth * 0.45f else depth * 0.25f
            drawLine(
                color = accent.copy(alpha = 0.7f),
                start = Offset(x, y),
                end = Offset(x + normalX * tick, y + normalY * tick),
                strokeWidth = 1f,
            )
            travelled += tickSpacingPx
            index += 1
        }
    }
}

private fun corners(rect: RectPt): List<Offset> = listOf(
    Offset(rect.left, rect.top),
    Offset(rect.right, rect.top),
    Offset(rect.right, rect.bottom),
    Offset(rect.left, rect.bottom),
)

private fun dashes(): PathEffect =
    PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

private fun com.example.noteapp.core.doc.ArgbColor.toCompose(): Color = Color(packed)

/** About 5 mm on a typical tablet: a finger target that does not swamp a small selection. */
private const val HANDLE_RADIUS_PX = 11f

/**
 * What the text layer needs in order to draw itself.
 *
 * Gathered into one object rather than passed as eight parameters, because it travels together and
 * because a note with no text passes null for all of it.
 */
class TextLayerState(
    val cache: TextFrameCache,
    val metrics: FontGlyphMetrics,
    val activeFrame: PlacedTextFrame?,
    val selection: com.example.noteapp.core.text.TextRange?,
    val composing: com.example.noteapp.core.text.TextRange?,
    val caretVisible: Boolean,
    val selectionColor: com.example.noteapp.core.doc.ArgbColor,
    /**
     * The caret's colour, from the theme.
     *
     * Not taken from the resolved background colours: those describe paper and ruling, and a caret
     * is neither. Text's own colour comes from its character style.
     */
    /** The note's pictures, or null when it has none. Drawn under the text, over the paper. */
    val images: com.example.noteapp.ui.note.image.ImageLayer? = null,
    /** The imported PDF pages, or null when the note has none. The first thing drawn on the paper. */
    val pdf: com.example.noteapp.ui.note.pdf.PdfLayer? = null,
    /** The recordings that have been put on a page, or null when the note has none. */
    val recordings: com.example.noteapp.ui.note.audio.RecordingLayer? = null,
    /** The graphs of equations, or null when the note has none. */
    val graphs: com.example.noteapp.ui.note.graph.GraphLayer? = null,
    /**
     * The page's floating objects - boxes, tables, pictures - bottom first. They are drawn in this
     * one order so a picture can be brought in front of a sticky note, and the other way round.
     */
    val floatingOrder: (com.example.noteapp.core.common.ObjectId) -> List<com.example.noteapp.core.common.ObjectId> = { emptyList() },
) {
    val highlightable = com.example.noteapp.ui.note.ink.HighlightedThings(cache, images, pdf, floatingOrder)
}
