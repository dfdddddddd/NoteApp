package com.example.noteapp.ui.note.ink

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.ink.CoverTapes
import com.example.noteapp.core.ink.EraserPath
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.graphics.LiftedTapePaint
import com.example.noteapp.graphics.PencilPaint
import com.example.noteapp.graphics.drawPath
import com.example.noteapp.graphics.fillPath
import com.example.noteapp.platform.PerThread
import com.example.noteapp.ui.note.canvas.toComposeMatrix
import kotlin.math.roundToInt

/**
 * Draws the ink layer of a page.
 *
 * ## The viewport is a transform, not a coordinate conversion
 *
 * Paths come from [InkPathCache] in page points, and the whole layer is drawn under one canvas
 * transform. Panning and zooming therefore change two floats, not every path on screen - which is
 * what makes a dense page pan smoothly.
 *
 * ## Draw order carries meaning
 *
 * [strokes] arrives already ordered with highlighter strokes first (see
 * [com.example.noteapp.core.ink.PageInkCache.strokesInDrawOrder]). That ordering, not a blend mode,
 * is how the spec's "a highlighter never darkens what it crosses" is honoured: the highlight goes
 * down on the paper and the writing goes on top of it.
 */
fun DrawScope.drawInkLayer(
    strokes: List<LoadedStroke>,
    session: InkSession?,
    cache: InkPathCache,
    viewport: Viewport,
    visiblePage: RectPt,
    /** Strokes that are being dragged, which [drawDraggedInk] draws once every page is down. */
    dragged: Set<ObjectId> = emptySet(),
    /** Whether ink too small to show its detail may be drawn simply. See [LevelOfDetail]. */
    simplifyDistantInk: Boolean = true,
    /** Which cover tapes are lifted, on every page and not only on the one that is written on. */
    tapes: CoverTapes? = session?.tapes,
    /** What the highlighters among them lie on, which makes them look as if they were under it. Null lays them over it. */
    ground: HighlightGround? = null,
) {
    withTransform({
        translate(viewport.offsetXPx, viewport.offsetYPx)
        scale(viewport.scale, viewport.scale, pivot = Offset.Zero)
    }) { drawInkInPoints(strokes, session, cache, viewport.scale, visiblePage, dragged, simplifyDistantInk, tapes, ground) }
}

/** [drawInkLayer] for a canvas that is in page points already, at [scale] pixels to the point. */
fun DrawScope.drawInkInPoints(
    strokes: List<LoadedStroke>,
    session: InkSession?,
    cache: InkPathCache,
    scale: Float,
    visiblePage: RectPt,
    dragged: Set<ObjectId> = emptySet(),
    simplifyDistantInk: Boolean = true,
    tapes: CoverTapes? = session?.tapes,
    ground: HighlightGround? = null,
) {
    if (ground != null) {
        // What was sent to the back is under all of this, and the other ink over it.
        val (stacked, above) = strokes.partition { it.isStacked }
        val (highlights, ink) = above.partition { it.drawsBeneathInk }
        drawEach(stacked, session, cache, scale, visiblePage, dragged, simplifyDistantInk, tapes, null)
        onEachGround(ground) { mix -> drawEach(highlights, session, cache, scale, visiblePage, dragged, simplifyDistantInk, tapes, mix) }
        drawEach(ink, session, cache, scale, visiblePage, dragged, simplifyDistantInk, tapes, null)
    } else {
        drawEach(strokes, session, cache, scale, visiblePage, dragged, simplifyDistantInk, tapes, null)
    }
}

private fun DrawScope.drawEach(
    strokes: List<LoadedStroke>,
    session: InkSession?,
    cache: InkPathCache,
    scale: Float,
    visiblePage: RectPt,
    dragged: Set<ObjectId>,
    simplifyDistantInk: Boolean,
    tapes: CoverTapes?,
    mix: HighlightMix?,
) {
    for (stroke in strokes) {
        if (stroke.id in dragged) continue
        // Culling in page space: cheap, and on a long note most strokes are off screen.
        if (!stroke.bounds.intersects(visiblePage)) continue
        // Already swallowed by an eraser gesture that has not been committed yet.
        if (session?.isPendingErased(stroke.id) == true) continue

        val preview = session?.previewOf(stroke.id)
        if (preview != null) {
            // Partially erased: draw what will survive, so the result is visible immediately.
            for (fragment in preview) {
                for (band in InkPathCache.buildBandsInProgress(fragment, stroke.brush, scale)) {
                    drawBand(band, stroke.brush, scale, mix)
                }
            }
            continue
        }

        drawStroke(stroke, cache, scale, simplifyDistantInk, lifted = tapes?.isLifted(stroke.id) == true, mix)
    }
}

/**
 * Draws a selection that is being dragged, through the transform that has not been written yet: the
 * document hears of a drag exactly once, when the finger lifts. [viewport] is that of the page it is from.
 *
 * Over all pages and not held to the paper, like something picked up. Drawn with its page, it went
 * under the next one, and only the box round it was left to be seen.
 */
fun DrawScope.drawDraggedInk(
    strokes: List<LoadedStroke>,
    transform: StrokeTransform,
    session: InkSession,
    cache: InkPathCache,
    viewport: Viewport,
    simplifyDistantInk: Boolean,
) = withTransform({
    translate(viewport.offsetXPx, viewport.offsetYPx)
    scale(viewport.scale, viewport.scale, pivot = Offset.Zero)
    transform(transform.toComposeMatrix())
}) {
    for (stroke in strokes) drawStroke(stroke, cache, viewport.scale, simplifyDistantInk, lifted = session.tapes.isLifted(stroke.id))
}

/**
 * Draws the stroke under the pen, on the page it belongs to.
 *
 * Apart from [drawInkLayer] because it has a layer of its own: it changes with every sample and
 * nothing else on the canvas does. See [com.example.noteapp.ui.note.canvas.CanvasRepaint].
 */
fun DrawScope.drawLiveStroke(
    session: InkSession,
    bands: LiveInkBands,
    viewport: Viewport,
    lookaheadMillis: Float,
) {
    val live = session.liveStroke ?: return
    val brush = session.liveBrush ?: return
    val key = session.liveStrokeKey ?: return
    withTransform({
        translate(viewport.offsetXPx, viewport.offsetYPx)
        scale(viewport.scale, viewport.scale, pivot = Offset.Zero)
    }) {
        // Never left out or made a dot of: it is the one thing the user is looking at.
        val shape = session.snappedShape != null || session.liveStrokeIsRedrawn
        for (band in bands.bandsFor(key, live, brush, shape, lookaheadMillis, viewport.scale)) {
            drawBand(band, brush, viewport.scale)
        }
    }
}

/**
 * Draws one finished stroke at whatever level of detail its size on screen justifies.
 *
 * The decision itself is shared ([LevelOfDetail]) so both renderers degrade identically. Dots are
 * emitted straight rather than cached: one circle is cheaper to make per frame than to look up,
 * and its radius depends on the exact zoom rather than on a cached band.
 */
internal fun DrawScope.drawStroke(
    stroke: LoadedStroke,
    cache: InkPathCache,
    scale: Float,
    simplify: Boolean,
    lifted: Boolean,
    mix: HighlightMix? = null,
) {
    if (lifted) {
        val band = cache.bandsFor(stroke).firstOrNull() ?: return
        drawIntoCanvas { liftedTapes.get().drawPath(it.nativeCanvas, band.path, band.inside, stroke.brush.color.packed) }
        return
    }
    val chosen = if (simplify) {
        LevelOfDetail.detailFor(stroke, scale)
    } else {
        LevelOfDetail.Detail.FULL
    }
    when (val detail = chosen) {
        LevelOfDetail.Detail.SKIP -> return

        LevelOfDetail.Detail.DOT -> {
            val (x, y) = LevelOfDetail.dotCentre(stroke.bounds)
            drawCircle(
                color = mix?.colourOf(stroke.brush, stroke.brush.opacity) ?: Color(stroke.brush.color.packed),
                radius = (LevelOfDetail.DOT_EXTENT_PX / 2f) / scale,
                center = Offset(x, y),
                alpha = if (mix != null) 1f else stroke.brush.opacity.coerceIn(0f, 1f),
                blendMode = mix?.blend ?: DrawScope.DefaultBlendMode,
            )
        }

        else -> for (band in cache.bandsFor(stroke, detail, scale)) {
            drawBand(band, stroke.brush, scale, mix)
        }
    }
}

private fun HighlightMix.colourOf(brush: BrushSpec, alpha: Float): Color = Color(colour(brush, alpha).packed)

/** Of the UI thread; an export draws on another and gets its own. */
private val pencils = PerThread { PencilPaint() }
private val liftedTapes = PerThread { LiftedTapePaint() }

internal fun DrawScope.drawBand(band: InkBand, brush: BrushSpec, scale: Float, mix: HighlightMix? = null) {
    // The brush's own opacity, the colour's alpha and the band's pressure-driven opacity all
    // multiply together.
    val laidOn = (brush.opacity * band.alpha).coerceIn(0f, 1f)
    val color = mix?.colourOf(brush, laidOn) ?: Color(brush.color.packed)
    val alpha = if (mix != null) 1f else laidOn
    val blend = mix?.blend ?: DrawScope.DefaultBlendMode
    val hairline = band.strokeWidthPoints
    val grain = band.grain
    if (grain != null) {
        val opacity = (brush.color.alpha * laidOn).roundToInt()
        drawIntoCanvas { pencils.get().fillPath(it.nativeCanvas, band.path, brush.color.packed, opacity, grain) }
        return
    }
    if (hairline == null) {
        drawPath(path = band.path, color = color, alpha = alpha, blendMode = blend)
        return
    }
    // Held to at least one device pixel: a hairline that rounded to zero would vanish, which looks
    // like the ink having been lost rather than having been drawn thinly.
    drawPath(
        path = band.path,
        color = color,
        alpha = alpha,
        blendMode = blend,
        // With the round ends the whole shape has.
        style = Stroke(width = maxOf(hairline, 1f / scale), cap = StrokeCap.Round),
    )
}

/**
 * Outline of the eraser, so the user can see what it will take.
 *
 * Drawn as a ring rather than a filled disc: a filled cursor would hide the very ink the user is
 * aiming at.
 */
fun DrawScope.drawEraserCursor(
    eraser: EraserPath,
    viewport: Viewport,
    color: Color,
) {
    val lastIndex = eraser.size - 1
    val centre = Offset(
        viewport.toScreenX(eraser.x[lastIndex]),
        viewport.toScreenY(eraser.y[lastIndex]),
    )
    val radius = eraser.radiusPoints * viewport.scale
    drawCircle(color = color, radius = radius, center = centre, style = Stroke(width = 2f))
}

/**
 * Preview of the pen tip under a hovering stylus.
 *
 * Shows size and colour at the actual scale, which is the point: it tells the user what mark they
 * are about to make before they commit to making it.
 */
fun DrawScope.drawHoverCursor(
    pageX: Float,
    pageY: Float,
    brush: BrushSpec,
    viewport: Viewport,
    outline: Color,
) {
    val centre = Offset(viewport.toScreenX(pageX), viewport.toScreenY(pageY))
    val radius = (brush.sizePoints * 0.5f * viewport.scale).coerceAtLeast(2f)
    drawCircle(
        color = Color(brush.color.packed),
        radius = radius,
        center = centre,
        alpha = 0.45f * brush.opacity,
    )
    drawCircle(color = outline, radius = radius, center = centre, style = Stroke(width = 1.5f))
}
