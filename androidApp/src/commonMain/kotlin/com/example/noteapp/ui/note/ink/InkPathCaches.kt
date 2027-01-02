package com.example.noteapp.ui.note.ink

import androidx.compose.ui.graphics.PathFillType
import com.example.noteapp.core.canvas.ZoomBuckets
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.AlphaBands
import com.example.noteapp.core.ink.CoverTapes
import com.example.noteapp.core.ink.GrainLayer
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LineDasher
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.RenderStroke
import com.example.noteapp.core.ink.StrokeOutline
import com.example.noteapp.core.ink.StrokeOutlineBuilder
import com.example.noteapp.core.ink.StrokeSmoother
import com.example.noteapp.core.ink.slice
import androidx.compose.ui.graphics.Path as ComposePath
import com.example.noteapp.platform.mapByUse

/**
 * Built paths for finished strokes, keyed by stroke.
 *
 * ## Page space, not screen space
 *
 * Paths are built in page points and the viewport is applied as a canvas transform when drawing.
 * That is the difference between panning being free and panning rebuilding every path on screen:
 * a pan or a zoom changes the transform, not the geometry. Only an edit to a stroke invalidates
 * its entry.
 *
 * ## Why this is generic
 *
 * Two renderers need the same paths in two incompatible platform types - Compose's `Path` for the
 * ordinary page, `android.graphics.Path` for the low-latency surface. Everything except the final
 * object construction is identical, and all of the *decisions* (smoothing, widths, nib angle,
 * opacity banding) come from shared code, so the two renderers cannot disagree about what a stroke
 * looks like. That is the property that makes the low-latency path safe: there is no hand-off
 * between two different rasterisers, only one description drawn on two surfaces.
 */
abstract class InkBandCache<B>(
    private val maxFullEntries: Int = DEFAULT_MAX_FULL_ENTRIES,
    private val maxSimplifiedEntries: Int = DEFAULT_MAX_SIMPLIFIED_ENTRIES,
) {
    /**
     * One built stroke, and what it was built for.
     *
     * The level of detail is part of the identity, not just the geometry: a stroke drawn as a
     * hairline at 10% and as a full silhouette at 100% is two different sets of paths, and reusing
     * one for the other would either waste the saving or draw the wrong thing.
     *
     * [bucket] is the power-of-two zoom band the simplification tolerance was chosen in. Keying on
     * the exact scale would throw the cache away on every frame of a pinch; not keying on it at all
     * would let geometry simplified for 5% be drawn at 40%, where its sub-pixel shortcuts are two
     * pixels wide. An octave bounds the error at about a pixel and a half.
     */
    private class Entry<B>(
        val dataId: String,
        val transform: StrokeTransform,
        val brush: BrushSpec,
        val detail: LevelOfDetail.Detail,
        val bucket: Int,
        val bands: List<B>,
    )

    /**
     * Built geometry, in two pools with very different costs and very different populations.
     *
     * **Why two.** A full silhouette is kilobytes; a hairline simplified to sub-pixel tolerance is
     * a handful of points. At writing zoom a screenful of silhouettes is a few hundred strokes, so
     * a small pool is never full. Zoomed out on an infinite canvas *every* stroke is legitimately
     * on screen as a hairline or a dot, which is tens of thousands - and one pool sized for that
     * would hold tens of thousands of silhouettes after a pan across a long note, which is tens of
     * megabytes. Separating them lets the cheap pool be large and the expensive one stay small.
     *
     * **Why access-ordered.** These were insertion-ordered, and eviction took the *oldest* entry -
     * which, part way through drawing a screenful, is the stroke at the top of the screen, i.e.
     * the one about to be needed again on the next frame. Past the cap the hit rate collapsed to
     * nothing and every frame rebuilt every path on screen: the note did not have to be large, it
     * had to be larger than the cap. Access order makes the victim the least recently *used* one,
     * which is off screen.
     */
    private val fullEntries = mapByUse<ObjectId, Entry<B>>()
    private val simplifiedEntries = mapByUse<ObjectId, Entry<B>>()

    private fun poolFor(detail: LevelOfDetail.Detail): MutableMap<ObjectId, Entry<B>> =
        if (detail == LevelOfDetail.Detail.FULL) fullEntries else simplifiedEntries

    private fun capacityFor(detail: LevelOfDetail.Detail): Int =
        if (detail == LevelOfDetail.Detail.FULL) maxFullEntries else maxSimplifiedEntries

    var hits: Int = 0
        private set
    var misses: Int = 0
        private set

    val size: Int get() = fullEntries.size + simplifiedEntries.size

    protected abstract fun build(
        points: StrokePoints,
        brush: BrushSpec,
        detail: LevelOfDetail.Detail,
        tolerancePoints: Float,
    ): List<B>

    /**
     * Built geometry for a stroke at a given zoom.
     *
     * Only [LevelOfDetail.Detail.FULL] and [LevelOfDetail.Detail.HAIRLINE] come through here. A
     * stroke small enough to be a dot is one circle, which is cheaper to emit per frame than to
     * cache, and a skipped stroke has no geometry at all.
     */
    fun bandsFor(
        stroke: LoadedStroke,
        detail: LevelOfDetail.Detail = LevelOfDetail.Detail.FULL,
        scale: Float = 1f,
    ): List<B> {
        val bucket = if (detail == LevelOfDetail.Detail.FULL) 0 else ZoomBuckets.bucketFor(scale)
        val pool = poolFor(detail)
        val cached = pool[stroke.id]
        // The same three things that make a stroke worth loading again, see PageInkCache: its samples,
        // where it was moved or how it was resized, and its pen. The samples used to be the only one
        // asked about, and moved ink went on being drawn where it had been until the note was reopened.
        if (cached != null &&
            cached.dataId == stroke.dataId &&
            cached.transform == stroke.transform &&
            cached.brush == stroke.storedBrush &&
            cached.detail == detail &&
            cached.bucket == bucket
        ) {
            hits += 1
            return cached.bands
        }
        misses += 1
        val bands = build(
            points = stroke.points,
            brush = stroke.brush,
            detail = detail,
            tolerancePoints = LevelOfDetail.toleranceFor(ZoomBuckets.scaleOf(bucket)),
        )
        val capacity = capacityFor(detail)
        while (pool.size >= capacity) {
            // Access-ordered, so the first key is the least recently used one.
            val victim = pool.keys.firstOrNull() ?: break
            pool.remove(victim)
        }
        pool[stroke.id] = Entry(stroke.dataId, stroke.transform, stroke.storedBrush, detail, bucket, bands)
        return bands
    }

    fun invalidate(strokeId: ObjectId) {
        fullEntries.remove(strokeId)
        simplifiedEntries.remove(strokeId)
    }

    fun clear() {
        fullEntries.clear()
        simplifiedEntries.clear()
    }

    companion object {
        /**
         * Full silhouettes kept. Several screens of a densely written page.
         *
         * Deliberately modest: each entry is kilobytes, and at a zoom where silhouettes are drawn
         * only a few hundred strokes fit on the screen at once.
         */
        const val DEFAULT_MAX_FULL_ENTRIES: Int = 2_048

        /**
         * Hairlines and simplified centre lines kept.
         *
         * Large, because this is the population that gets big: an infinite canvas zoomed out has
         * every stroke in the note on screen at once, and each entry here is a few points rather
         * than a silhouette. Sized so a note of a few tens of thousands of strokes still redraws
         * from the cache instead of rebuilding every frame.
         */
        const val DEFAULT_MAX_SIMPLIFIED_ENTRIES: Int = 32_768

        /**
         * Walks a stroke's opacity bands, handing each one's outline to [emit].
         *
         * The single place either renderer turns a stored stroke into geometry: smoothing, widths,
         * the chisel nib and the banding all come from shared code.
         */
        inline fun forEachBandOutline(
            points: StrokePoints,
            brush: BrushSpec,
            emit: (outline: StrokeOutline, alpha: Float, grain: GrainLayer?) -> Unit,
        ) {
            val render = StrokeSmoother.toRenderStroke(points, brush)
            if (brush.isTape && CoverTapes.isRectangle(points)) {
                emit(StrokeOutlineBuilder.rectangle(render), 1f, null)
            } else if (brush.isFilledTape) {
                emit(StrokeOutlineBuilder.filled(render), 1f, null)
            } else {
                forEachRenderBandOutline(render = render, brush = brush, emit = emit)
            }
        }

        /**
         * As [forEachBandOutline], but for geometry that has *already* been smoothed.
         *
         * The low-latency path needs this: it smooths the whole live stroke once to find out which
         * samples have settled, then draws a slice of that result. Passing the slice back through
         * the smoother would filter it a second time, narrowing and shifting the segment so it no
         * longer lined up with what came before it in the buffer.
         */
        inline fun forEachRenderBandOutline(
            render: RenderStroke,
            brush: BrushSpec,
            /**
             * Whether this geometry begins where the stroke begins. False for a slice that
             * continues ink already on the surface - see [StrokeOutlineBuilder.build].
             */
            startsTheStroke: Boolean = true,
            endsTheStroke: Boolean = true,
            /** How far along its stroke this geometry starts: where in the pattern of a dashed line it is. */
            distanceBefore: Float = 0f,
            /** Whether the stroke goes no further, whatever is said of its end's shape. */
            isLast: Boolean = true,
            emit: (outline: StrokeOutline, alpha: Float, grain: GrainLayer?) -> Unit,
        ) {
            if (render.isEmpty) return
            for (grain in passesOf(brush)) {
                val pass = grain?.of(render) ?: render
                if (brush.line != null) {
                    forEachMarkOutline(pass, brush, startsTheStroke, endsTheStroke, distanceBefore, isLast) { outline, alpha -> emit(outline, alpha, grain) }
                } else {
                    forEachWholeOutline(pass, brush, startsTheStroke, endsTheStroke) { outline, alpha -> emit(outline, alpha, grain) }
                }
            }
        }

        /** The outline of a tape less its border, or null for anything else and for a tape all border. */
        fun insideOfTape(points: StrokePoints, brush: BrushSpec): StrokeOutline? {
            val width = brush.sizePoints - 2 * TAPE_BORDER_POINTS
            if (!brush.isTape || width <= 0f) return null
            val render = StrokeSmoother.toRenderStroke(points, brush.copy(sizePoints = width))
            return when {
                CoverTapes.isRectangle(points) -> StrokeOutlineBuilder.rectangle(render)
                brush.filled -> StrokeOutlineBuilder.filled(render)
                else -> StrokeOutlineBuilder.build(render)
            }
        }

        const val TAPE_BORDER_POINTS: Float = 1.2f

        /** What a stroke is laid down in: once, or for a pencil in passes of growing density. */
        fun passesOf(brush: BrushSpec): List<GrainLayer?> = if (brush.textured) GrainLayer.entries else UNTEXTURED

        private val UNTEXTURED: List<GrainLayer?> = listOf(null)

        inline fun forEachWholeOutline(
            render: RenderStroke,
            brush: BrushSpec,
            startsTheStroke: Boolean,
            endsTheStroke: Boolean,
            emit: (outline: StrokeOutline, alpha: Float) -> Unit,
        ) {
            val nib = StrokeOutlineBuilder.nibAngleDegreesFor(brush)
            val last = render.size - 1
            for (band in AlphaBands.bandsFor(render)) {
                val outline = StrokeOutlineBuilder.build(
                    stroke = render.slice(band.from, band.to),
                    nibAngleDegrees = nib,
                    // Bands overlap by one sample, so a cap at an inner boundary would be laid
                    // down twice - invisible for ink, a darker blob where a pencil is
                    // translucent. Only the stroke's own two ends get one.
                    roundStart = startsTheStroke && band.from == 0,
                    roundEnd = endsTheStroke && band.to == last,
                )
                if (!outline.isEmpty) emit(outline, band.alpha)
            }
        }

        /**
         * As [forEachRenderBandOutline], for a line that is dashes or dots. All the marks of one
         * opacity are one outline, so that a dotted line costs as many draw calls as an unbroken one.
         */
        inline fun forEachMarkOutline(
            render: RenderStroke,
            brush: BrushSpec,
            joinsAtStart: Boolean,
            joinsAtEnd: Boolean,
            distanceBefore: Float,
            isLast: Boolean,
            emit: (outline: StrokeOutline, alpha: Float) -> Unit,
        ) {
            val nib = StrokeOutlineBuilder.nibAngleDegreesFor(brush)
            val lastSample = render.size - 1
            for (band in AlphaBands.bandsFor(render)) {
                val inner = band.from > 0
                val pieces = LineDasher.cut(
                    render.slice(band.from, band.to), brush,
                    before = distanceBefore + LineDasher.distanceTo(render, band.from),
                    last = isLast && band.to == lastSample,
                )
                val marks = pieces.map { piece ->
                    StrokeOutlineBuilder.build(
                        piece.stroke, nib,
                        roundStart = piece.starts || (!inner && joinsAtStart),
                        roundEnd = piece.ends || (band.to == lastSample && joinsAtEnd),
                    )
                }
                val outline = StrokeOutline.together(marks)
                if (!outline.isEmpty) emit(outline, band.alpha)
            }
        }
    }
}

/**
 * A piece of a stroke for the Compose renderer.
 *
 * [strokeWidthPoints] is null for the usual case - a filled silhouette. It is set only for a
 * hairline, where the silhouette's width is below a pixel and the centre line is stroked instead;
 * the renderer holds it to at least one device pixel so a hairline never disappears.
 */
class InkBand(
    val path: ComposePath,
    val alpha: Float,
    val strokeWidthPoints: Float? = null,
    /** Which pass of a pencil line this is; null for a pen that leaves an even line. */
    val grain: GrainLayer? = null,
    /** For a cover tape, all of it but the border that is left while it is lifted. */
    val inside: ComposePath? = null,
)

/** Compose paths, for the ordinary page surface. */
class InkPathCache(
    maxFullEntries: Int = DEFAULT_MAX_FULL_ENTRIES,
    maxSimplifiedEntries: Int = DEFAULT_MAX_SIMPLIFIED_ENTRIES,
) : InkBandCache<InkBand>(maxFullEntries, maxSimplifiedEntries) {

    override fun build(
        points: StrokePoints,
        brush: BrushSpec,
        detail: LevelOfDetail.Detail,
        tolerancePoints: Float,
    ): List<InkBand> = buildBands(points, brush, detail, tolerancePoints)

    companion object {
        /** For ink that is still being worked on, at [scale] pixels to the point. */
        fun buildBandsInProgress(points: StrokePoints, brush: BrushSpec, scale: Float): List<InkBand> =
            buildBands(points, brush, LevelOfDetail.detailInProgress(points, brush, scale), LevelOfDetail.toleranceFor(scale))

        fun buildBands(
            points: StrokePoints,
            brush: BrushSpec,
            detail: LevelOfDetail.Detail = LevelOfDetail.Detail.FULL,
            tolerancePoints: Float = 0f,
        ): List<InkBand> {
            if (detail == LevelOfDetail.Detail.HAIRLINE) {
                val simplified = LevelOfDetail.simplifiedCentreLine(points, tolerancePoints)
                return listOf(
                    InkBand(
                        path = simplified.toComposePolyline(),
                        alpha = 1f,
                        strokeWidthPoints = brush.sizePoints,
                    ),
                )
            }
            val bands = mutableListOf<InkBand>()
            val inside = insideOfTape(points, brush)
            forEachBandOutline(points, brush) { outline, alpha, grain ->
                bands += InkBand(outline.toComposePath(), alpha, grain = grain, inside = inside?.toComposePath())
            }
            return bands
        }
    }
}

/**
 * Converts a page-space outline into a Compose path, one subpath per contour.
 *
 * The fill rule is stated rather than assumed: the outline's contours are all wound the same way
 * precisely so that non-zero winding unions them. Under even-odd they would cancel instead, and a
 * stroke crossing itself would show the paper through the overlap.
 */
internal fun StrokeOutline.toComposePath(into: ComposePath = ComposePath()): ComposePath {
    into.reset()
    into.fillType = PathFillType.NonZero
    if (isEmpty) return into
    for (contour in 0 until contourCount) {
        val start = contourStart(contour)
        val end = contourEnd(contour)
        if (end - start < 3) continue
        into.moveTo(x[start], y[start])
        for (index in start + 1 until end) into.lineTo(x[index], y[index])
        into.close()
    }
    return into
}

/** A stroke's centre line as an open path, for drawing it as a hairline. */
internal fun StrokePoints.toComposePolyline(into: ComposePath = ComposePath()): ComposePath {
    into.reset()
    if (size == 0) return into
    into.moveTo(x[0], y[0])
    for (index in 1 until size) into.lineTo(x[index], y[index])
    return into
}

