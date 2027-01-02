package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.max

/**
 * How much of a stroke is worth drawing at the current zoom.
 *
 * ## Why this exists
 *
 * The acceptance criteria name a note with 10 000 strokes panning at 60 fps. Culling to the
 * visible rectangle handles a paged note, because only a page or two is ever on screen - but it
 * does nothing for an infinite canvas zoomed out to find your way around, where *every* stroke is
 * legitimately visible. There, the work is dominated by strokes that occupy two pixels and are
 * being rendered as two-hundred-point filled outlines.
 *
 * So the geometry is chosen to match what can actually be seen:
 *
 * * **[Detail.SKIP]** - smaller than a pixel. Drawing it changes nothing.
 * * **[Detail.DOT]** - a couple of pixels across. One dot says everything the shape could.
 * * **[Detail.HAIRLINE]** - thinner than about a pixel and a half when drawn. The outline's width
 *   is invisible at that size, so the centre line is stroked instead of the silhouette being
 *   filled - and the centre line is simplified to the point where its deviation is sub-pixel.
 * * **[Detail.FULL]** - the real silhouette, with pressure, tilt and the nib. Everything a user
 *   is actually reading or writing is drawn this way.
 *
 * ## Why it is a decision in shared code
 *
 * The thresholds are the whole substance, they are expressed in pixels against a scale, and
 * getting them wrong is either a visible quality regression or no speed-up at all. Both renderers
 * ask this the same question so they cannot disagree about what a stroke looks like at a given
 * zoom - the same property that makes the two ink surfaces interchangeable.
 */
object LevelOfDetail {

    /** Below this drawn width in pixels, the silhouette's width cannot be seen. */
    const val HAIRLINE_WIDTH_PX: Float = 1.5f

    /** Below this extent in pixels, a stroke carries no shape worth drawing. */
    const val DOT_EXTENT_PX: Float = 2.5f

    /** Below this extent in pixels, it carries nothing at all. */
    const val SKIP_EXTENT_PX: Float = 0.75f

    /**
     * Allowed deviation when simplifying a centre line, in pixels.
     *
     * Three quarters of a pixel: a departure no display can show, which is what makes the
     * simplification free rather than a trade.
     */
    const val SIMPLIFY_TOLERANCE_PX: Float = 0.75f

    enum class Detail {
        SKIP,
        DOT,
        HAIRLINE,
        FULL,
        ;

        val drawsGeometry: Boolean get() = this != SKIP
    }

    /**
     * @param scale pixels per point.
     * @param bounds the stroke's bounds, already including its drawn width.
     * @param drawnWidthPoints the stroke's widest drawn width.
     */
    fun detailFor(bounds: RectPt, drawnWidthPoints: Float, scale: Float): Detail {
        val extentPx = max(bounds.width, bounds.height) * scale
        if (extentPx < SKIP_EXTENT_PX) return Detail.SKIP
        if (extentPx < DOT_EXTENT_PX) return Detail.DOT
        if (drawnWidthPoints * scale < HAIRLINE_WIDTH_PX) return Detail.HAIRLINE
        return Detail.FULL
    }

    fun detailFor(stroke: LoadedStroke, scale: Float): Detail =
        detailFor(stroke.bounds, stroke.halfWidth * 2f, scale).let { detail ->
            if (detail == Detail.HAIRLINE && isMoreThanItsLine(stroke.brush, scale)) Detail.FULL else detail
        }

    /**
     * For ink that is still being worked on: the stroke under the pen, or what an eraser is leaving.
     *
     * Never less than its line, however short it is, but a line thinner than a pixel is a hairline
     * here too. Filled as thin as it is, it could not be seen until it was finished.
     */
    fun detailInProgress(points: StrokePoints, brush: BrushSpec, scale: Float): Detail {
        val isThin = StrokeSplitter.maxHalfWidth(points, brush.sizePoints) * 2f * scale < HAIRLINE_WIDTH_PX
        return if (isThin && !isMoreThanItsLine(brush, scale)) Detail.HAIRLINE else Detail.FULL
    }

    /** The centre line stroked whole would close the gaps of a dashed line, and leave a filled tape empty. */
    private fun isMoreThanItsLine(brush: BrushSpec, scale: Float) = brush.isFilledTape || LineDasher.isVisibleAt(brush, scale)

    /** Simplification tolerance in points for the given zoom. */
    fun toleranceFor(scale: Float): Float =
        if (scale <= 0f) SIMPLIFY_TOLERANCE_PX else SIMPLIFY_TOLERANCE_PX / scale

    /**
     * The centre line with sub-pixel detail removed.
     *
     * Returns the original array when nothing can be dropped, so the common case allocates
     * nothing. Only x and y are kept: a hairline is drawn as a line of constant width, so
     * pressure, tilt and timing have nothing left to say.
     */
    fun simplifiedCentreLine(points: StrokePoints, tolerancePoints: Float): StrokePoints {
        if (points.size <= 2) return points
        val kept = ShapeSnapper.simplify(points, tolerancePoints)
        if (kept.size >= points.size) return points
        return StrokePoints(
            x = FloatArray(kept.size) { points.x[kept[it]] },
            y = FloatArray(kept.size) { points.y[kept[it]] },
            startTimeMillis = points.startTimeMillis,
        )
    }

    /** Where to put the one dot that stands in for a stroke too small to draw. */
    fun dotCentre(bounds: RectPt): Pair<Float, Float> =
        (bounds.left + bounds.right) / 2f to (bounds.top + bounds.bottom) / 2f
}
