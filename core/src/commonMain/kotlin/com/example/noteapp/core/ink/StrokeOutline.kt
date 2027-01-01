package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A fillable silhouette, in page points: one or more closed contours.
 *
 * ## Why more than one contour
 *
 * The obvious shape for a stroke is a single closed ribbon - out along one edge and back along the
 * other. It is also wrong, and wrong in a way that only shows up once someone writes with it. A
 * ribbon that doubles back over itself has the two passes wound in *opposite* directions, so under
 * the non-zero fill rule the winding numbers cancel in the overlap and the fill leaves a hole.
 * On paper that reads as the stroke turning white where it crosses itself.
 *
 * The calligraphy pen hits this constantly, because its offset is a fixed chisel angle rather than
 * a rotating normal: reversing direction flips the ribbon over. Round pens hit it too, wherever a
 * loop crosses back on itself.
 *
 * So the same ribbon is cut into one quad per segment, each wound the same way
 * ([contourDoubleSignedArea] positive for every contour). Overlaps then *add* instead of
 * cancelling, and the union is what gets filled. Adjacent quads share their joint edge exactly, so
 * the filled region is identical to the old ribbon wherever the old ribbon was correct - this
 * changes the winding, not the shape. It stays a single path and a single draw call, so the fill
 * is still evaluated once and translucent ink does not darken where it overlaps itself.
 */
class StrokeOutline(
    val x: FloatArray,
    val y: FloatArray,
    /**
     * Index into [x]/[y] where each closed contour begins. Each contour runs to the next start, or
     * to the end of the arrays.
     */
    val contourStarts: IntArray = intArrayOf(0),
) {
    val size: Int get() = x.size

    val isEmpty: Boolean get() = x.size < 3

    val contourCount: Int get() = if (x.isEmpty()) 0 else contourStarts.size

    fun contourStart(contour: Int): Int = contourStarts[contour]

    fun contourEnd(contour: Int): Int =
        if (contour + 1 < contourStarts.size) contourStarts[contour + 1] else x.size

    /** Signed area, twice over, of one contour. The sign is its winding. */
    fun contourDoubleSignedArea(contour: Int): Float {
        val start = contourStart(contour)
        val end = contourEnd(contour)
        var total = 0f
        for (index in start until end) {
            val next = if (index + 1 < end) index + 1 else start
            total += x[index] * y[next] - x[next] * y[index]
        }
        return total
    }

    /**
     * Signed area, twice over, of every contour summed. Zero means the outline is degenerate.
     *
     * Note that overlapping contours are counted twice, so for a stroke that crosses itself this
     * is larger than the area actually inked. It is a measure of the geometry, not of coverage.
     */
    fun doubleSignedArea(): Float {
        var total = 0f
        for (contour in 0 until contourCount) total += contourDoubleSignedArea(contour)
        return total
    }

    /**
     * The winding number at a point: how many times the contours wrap around it.
     *
     * This *is* the non-zero fill rule - a point is inked when this is not zero - so it is the
     * direct way to state the invariant that matters here: nowhere inside a stroke, however it
     * crosses itself, may the winding come to zero.
     */
    fun windingNumberAt(pointX: Float, pointY: Float): Int {
        var winding = 0
        for (contour in 0 until contourCount) {
            val start = contourStart(contour)
            val end = contourEnd(contour)
            for (index in start until end) {
                val next = if (index + 1 < end) index + 1 else start
                val x1 = x[index]
                val y1 = y[index]
                val x2 = x[next]
                val y2 = y[next]
                if (y1 <= pointY) {
                    if (y2 > pointY && isLeft(x1, y1, x2, y2, pointX, pointY) > 0f) winding++
                } else if (y2 <= pointY && isLeft(x1, y1, x2, y2, pointX, pointY) < 0f) {
                    winding--
                }
            }
        }
        return winding
    }

    private fun isLeft(x1: Float, y1: Float, x2: Float, y2: Float, px: Float, py: Float): Float =
        (x2 - x1) * (py - y1) - (px - x1) * (y2 - y1)

    companion object {
        val EMPTY = StrokeOutline(FloatArray(0), FloatArray(0), IntArray(0))

        /** Several outlines as one, filled in one go. */
        fun together(outlines: List<StrokeOutline>): StrokeOutline {
            if (outlines.size == 1) return outlines[0]
            val whole = outlines.filterNot { it.isEmpty }
            val x = FloatArray(whole.sumOf { it.size })
            val y = FloatArray(x.size)
            val starts = IntArray(whole.sumOf { it.contourCount })
            var point = 0
            var contour = 0
            for (outline in whole) {
                outline.x.copyInto(x, point)
                outline.y.copyInto(y, point)
                for (index in 0 until outline.contourCount) starts[contour++] = point + outline.contourStart(index)
                point += outline.size
            }
            return StrokeOutline(x, y, starts)
        }
    }
}

/**
 * Turns a centre line with per-point widths into a fillable outline.
 *
 * ## Why an outline rather than a thick polyline
 *
 * A platform can stroke a path with a single width, but ink does not have a single width - that is
 * the whole point of pressure. The alternatives are drawing one short segment per sample, which
 * for a note with ten thousand strokes is millions of draw calls, or stamping a circle per sample,
 * which is worse. Building the silhouette once and filling it is a single draw call per stroke
 * whatever its length, which is what makes the 60 fps target reachable.
 *
 * ## What a round nib actually lays down
 *
 * For a round tip the inked region is exactly the polyline swept by a disc. The silhouette is
 * built as one quad per segment, offset to either side of the centre line, with each sample's
 * offset *shared* by the two quads that meet there - so adjacent quads have their joint edge in
 * common and the ribbon has no seam at all. The offset's direction comes from averaging the
 * sample's two neighbours, which is the only way the two quads can agree on it.
 *
 * ## Why corners are different
 *
 * A shared offset is only right while the stroke turns gently, and it fails in two ways as the
 * turn grows.
 *
 * It *pinches*. The shared offset is half a width along the bisector of the turn, so the edge it
 * places sits `halfWidth * cos(turn / 2)` from the centre line instead of a half width from it -
 * and because a quad's edge slants from one sample's offset to the next's, the width is lost along
 * the segments either side rather than at the sample. A fifth of it goes at seventy degrees. That
 * is a stroke that gets thinner wherever the hand turns a corner, which was true of every stroke
 * this app has ever drawn.
 *
 * It *inverts*. Where the turn is sharper still the averaged direction is ill-conditioned, and at
 * a reversal it collapses: the two neighbours nearly coincide, so the averaged tangent goes to
 * zero and the offset that is supposed to lie *across* the line ends up along it. The quad then
 * self-intersects - a bowtie - and a bowtie's two lobes are wound in opposite directions whichever
 * order its corners are listed in. Under the non-zero rule the second lobe *subtracts* the first,
 * so the stroke punched a white notch in itself exactly where the pen turned, and a pen held
 * still - whose samples jitter a tenth of a point in every direction - bowtied nearly every quad
 * and came out speckled. Both were reported from a device.
 *
 * So a sample is a corner rather than a bend when sharing would pinch the ribbon by more than
 * [JOIN_TOLERANCE_POINTS], or when the turn is past [CORNER_TURN_DEGREES] whatever the width. At a
 * corner each of the two quads uses its own segment's normal, which is always across that segment,
 * so each runs at its full width right up to its butt end and neither can bowtie; the wedge of
 * paper the butt ends leave between them is covered by a round join at the sample. A round cap
 * closes each end of the stroke for the same reason - that is the shape a round nib leaves.
 *
 * ## Why not use each segment's own normal everywhere
 *
 * It is tempting, and it was tried: it makes every quad convex by construction, which is the whole
 * of the fix above, and it needs no special case. But butt-ended quads leave that wedge at *every*
 * sample, not only at corners - and a wedge is a sliver as wide as the turn, with nothing to stop
 * it reaching the full half width. At the few degrees per sample an ordinary curve turns, that is
 * a hairline crack running along the outside of every stroke in the note, which anti-aliasing
 * renders as a visible fringe. Closing it means a join at every sample, which is three times the
 * geometry for every stroke in the note. Sharing the offset wherever the pinch is too small to see
 * costs nothing and leaves nothing to close, and ordinary handwriting is almost all such samples.
 *
 * ## Nib angle
 *
 * Most pens are round: the silhouette offsets perpendicular to the direction of travel, so the line
 * is equally wide whichever way it goes. A calligraphy pen is a chisel: it offsets along a *fixed*
 * angle instead, so the line is broad across the nib and thin along it. That single difference is
 * what makes calligraphy look like calligraphy, and it costs nothing - the same loop with a
 * constant direction instead of a computed one.
 *
 * A chisel also wants no round joins and no round caps: a flat nib leaves a flat end and a mitred
 * corner. It never bowtied either, because a constant offset is parallel at both ends of every
 * quad by construction - the fault above was specific to the rotating normal of a round tip.
 */
object StrokeOutlineBuilder {

    /**
     * Orientation of the calligraphy pen's chisel edge, measured from the x-axis.
     *
     * 45 degrees is the classic italic hand: broad on downstrokes, hairline on the diagonal that
     * runs along the nib.
     */
    const val CALLIGRAPHY_NIB_DEGREES: Float = 45f

    /**
     * Shorter than this, in points, and a segment is treated as having no direction at all.
     *
     * A thousandth of a point is far below what any digitiser resolves, so nothing real is lost -
     * but a pen held still reports samples a ten-thousandth of a point apart, and a normal
     * computed from one of those is noise pointing any which way. Such a segment contributes no
     * quad; the samples at its ends get a round join instead, which is what a stationary nib
     * actually leaves on the paper.
     */
    const val MIN_SEGMENT_POINTS: Float = 1e-3f

    /**
     * How much narrower than its own width a stroke may go at a bend, in points.
     *
     * Past this the sample stops sharing its offset and becomes a corner: each of its quads runs
     * at full width to its own end and a round join covers the wedge between them. A fiftieth of a
     * point is about a tenth of a device pixel at writing zoom on a Galaxy panel and under half a
     * pixel at 400%, so a pinch below it cannot be seen at any zoom the editor offers.
     *
     * The bound is a width times an angle, which is why a thin pen can turn further before it
     * needs anything: a hairline has little width to lose. Note that a join at the sample does
     * *not* on its own repair a pinch - the width goes along the segments either side, further
     * from the sample than a join can reach - which is why the quads change as well.
     */
    const val JOIN_TOLERANCE_POINTS: Float = 0.02f

    /**
     * How much narrower a bend makes a stroke: `halfWidth * (1 - cos(turn / 2))`.
     *
     * [dot] is the cosine of the turn, so the half-angle comes from the half-angle identity rather
     * than from an inverse cosine - this runs once per sample of every stroke built.
     */
    internal fun pinchDepth(halfWidth: Float, dot: Float): Float {
        val cosine = dot.coerceIn(-1f, 1f)
        return halfWidth * (1f - sqrt((1f + cosine) * 0.5f))
    }

    /**
     * Beyond this turn, in degrees, a sample is a corner rather than a bend.
     *
     * This is the second of the two reasons to stop sharing, and the one that is purely angular:
     * whether the averaged direction can be trusted at all, which no width comes into. A quad
     * cannot bowtie while both of its offsets are within a right angle of across its segment, and
     * a shared offset at a turn of theta is within theta/2 of that, so anything under 180 degrees
     * is safe in exact arithmetic. 75 degrees keeps a wide margin for float wobble on nearly
     * coincident samples. In practice [JOIN_TOLERANCE_POINTS] has usually called a turn this sharp
     * a corner already - a fifth of the width is gone by seventy degrees - so this matters for the
     * thinnest pens, which have too little width for the pinch to show but can still invert.
     */
    const val CORNER_TURN_DEGREES: Float = 75f

    /** [CORNER_TURN_DEGREES] as a cosine, to compare the dot product of two directions with. */
    private val CORNER_TURN_COSINE: Float = cos((CORNER_TURN_DEGREES * PI / 180f).toFloat())

    /** Whether a turn whose cosine is [dot] is too sharp for a shared offset to survive. */
    internal fun isCorner(dot: Float): Boolean = dot < CORNER_TURN_COSINE

    fun nibAngleDegreesFor(brush: BrushSpec): Float? =
        if (brush.pen == PenKind.CALLIGRAPHY) CALLIGRAPHY_NIB_DEGREES else null

    /** A line that goes round a closed shape, with all that is inside it. For a filled cover tape. */
    fun filled(stroke: RenderStroke): StrokeOutline {
        if (stroke.size < 3) return build(stroke)
        return StrokeOutline.together(listOf(build(stroke), inside(stroke)))
    }

    /** What is inside the shape a line goes round, wound like every other contour. */
    fun inside(stroke: RenderStroke): StrokeOutline {
        val count = stroke.size
        val inside = StrokeOutline(stroke.x.copyOf(count), stroke.y.copyOf(count))
        if (inside.doubleSignedArea() >= 0f) return inside
        return StrokeOutline(FloatArray(count) { stroke.x[count - 1 - it] }, FloatArray(count) { stroke.y[count - 1 - it] })
    }

    /**
     * @param nibAngleDegrees orientation of a chisel edge, or null for a round tip.
     * @param roundStart whether the first sample gets a round cap. False for geometry that
     *   continues something already drawn - the next opacity band of a pencil stroke, or the next
     *   slice handed to the front buffer - where a cap would overlap what is already on the
     *   surface and show as a darker blob wherever the ink is translucent.
     * @param roundEnd as [roundStart], for the last sample.
     */
    /** The box round a line with square ends, half its width past each. See [CoverTapes.isRectangle]. */
    fun rectangle(stroke: RenderStroke): StrokeOutline {
        val dx = stroke.x[1] - stroke.x[0]
        val dy = stroke.y[1] - stroke.y[0]
        val length = sqrt(dx * dx + dy * dy)
        if (length <= 0f) return circle(stroke.x[0], stroke.y[0], stroke.widthPoints[0] * 0.5f)
        val half = stroke.widthPoints[0] * 0.5f
        val alongX = dx / length * half
        val alongY = dy / length * half
        return StrokeOutline(
            floatArrayOf(stroke.x[0] - alongX - alongY, stroke.x[1] + alongX - alongY, stroke.x[1] + alongX + alongY, stroke.x[0] - alongX + alongY),
            floatArrayOf(stroke.y[0] - alongY + alongX, stroke.y[1] + alongY + alongX, stroke.y[1] + alongY - alongX, stroke.y[0] - alongY - alongX),
        )
    }

    fun build(
        stroke: RenderStroke,
        nibAngleDegrees: Float? = null,
        roundStart: Boolean = true,
        roundEnd: Boolean = true,
    ): StrokeOutline {
        val count = stroke.size
        if (count == 0) return StrokeOutline.EMPTY
        if (count == 1) return circle(stroke.x[0], stroke.y[0], stroke.widthPoints[0] * 0.5f)
        return if (nibAngleDegrees != null) {
            chisel(stroke, nibAngleDegrees)
        } else {
            round(stroke, roundStart, roundEnd)
        }
    }

    /**
     * A round tip: a quad per segment, sharing each sample's offset where that offset can be
     * trusted, with a join where it cannot and a cap at each end.
     */
    private fun round(
        stroke: RenderStroke,
        roundStart: Boolean,
        roundEnd: Boolean,
    ): StrokeOutline {
        val count = stroke.size
        val segments = count - 1

        val half = FloatArray(count) { stroke.widthPoints[it] * 0.5f }
        val directionX = FloatArray(segments)
        val directionY = FloatArray(segments)
        val hasDirection = BooleanArray(segments)
        var anyDirection = false
        for (segment in 0 until segments) {
            val dx = stroke.x[segment + 1] - stroke.x[segment]
            val dy = stroke.y[segment + 1] - stroke.y[segment]
            val length = sqrt(dx * dx + dy * dy)
            if (length < MIN_SEGMENT_POINTS) continue
            directionX[segment] = dx / length
            directionY[segment] = dy / length
            hasDirection[segment] = true
            anyDirection = true
        }

        // A pen held still still jitters, and every segment can land below the threshold. That is
        // a tap, and a tap must leave a mark rather than an empty ribbon. The widest sample wins:
        // pressing harder while holding the pen still earns the dot it asked for.
        if (!anyDirection) {
            return circle(stroke.x[0], stroke.y[0], half.maxOrNull() ?: 0f)
        }

        // Where the two quads meeting at a sample may not share an offset. The ends are never
        // corners: their offset comes from the one segment they touch, so there is nothing to
        // disagree with.
        // Samples whose two quads must not share an offset - because sharing would pinch the
        // ribbon visibly, or because the shared direction cannot be trusted at all. Each of those
        // quads then runs at full width to its own butt end, and the wedge of paper they leave
        // between them is covered by a round join at the sample.
        val corner = BooleanArray(count)
        for (sample in 1 until count - 1) {
            val into = sample - 1
            val outOf = sample
            if (!hasDirection[into] || !hasDirection[outOf]) {
                // The pen did not move far enough here to have a direction, so one of the two
                // quads is missing and the other must not lean on a direction that is noise.
                corner[sample] = true
                continue
            }
            val dot = directionX[into] * directionX[outOf] + directionY[into] * directionY[outOf]
            corner[sample] = isCorner(dot) ||
                pinchDepth(half[sample], dot) > JOIN_TOLERANCE_POINTS
        }

        // The shared offset, for every sample that shares one.
        val sharedNormalX = FloatArray(count)
        val sharedNormalY = FloatArray(count)
        for (sample in 0 until count) {
            if (corner[sample]) continue
            val normal = normalAt(stroke, sample)
            sharedNormalX[sample] = normal[0]
            sharedNormalY[sample] = normal[1]
        }

        val join = BooleanArray(count) { corner[it] }
        if (roundStart) join[0] = true
        if (roundEnd) join[count - 1] = true

        var contours = 0
        var points = 0
        for (segment in 0 until segments) {
            if (!hasDirection[segment]) continue
            contours += 1
            points += 4
        }
        val joinSides = IntArray(count)
        for (sample in 0 until count) {
            if (!join[sample]) continue
            if (half[sample] < MIN_JOIN_RADIUS) {
                join[sample] = false
                continue
            }
            joinSides[sample] = discSidesFor(half[sample])
            contours += 1
            points += joinSides[sample]
        }

        val outlineX = FloatArray(points)
        val outlineY = FloatArray(points)
        val starts = IntArray(contours)
        var contour = 0
        var cursor = 0

        // Quads first, so the first contour is still the first segment's quad whatever joins the
        // stroke turned out to need.
        for (segment in 0 until segments) {
            if (!hasDirection[segment]) continue
            val from = segment
            val to = segment + 1
            // At a corner the segment's own normal, which is always across it; elsewhere the
            // sample's shared one, so this quad's edge is the next quad's edge exactly.
            val fromNormalX = if (corner[from]) -directionY[segment] else sharedNormalX[from]
            val fromNormalY = if (corner[from]) directionX[segment] else sharedNormalY[from]
            val toNormalX = if (corner[to]) -directionY[segment] else sharedNormalX[to]
            val toNormalY = if (corner[to]) directionX[segment] else sharedNormalY[to]

            starts[contour++] = cursor
            cursor += appendQuad(
                outlineX, outlineY, cursor,
                stroke.x[from] + fromNormalX * half[from],
                stroke.y[from] + fromNormalY * half[from],
                stroke.x[to] + toNormalX * half[to],
                stroke.y[to] + toNormalY * half[to],
                stroke.x[to] - toNormalX * half[to],
                stroke.y[to] - toNormalY * half[to],
                stroke.x[from] - fromNormalX * half[from],
                stroke.y[from] - fromNormalY * half[from],
            )
        }

        for (sample in 0 until count) {
            if (!join[sample]) continue
            starts[contour++] = cursor
            cursor += appendDisc(
                outlineX, outlineY, cursor,
                stroke.x[sample], stroke.y[sample], half[sample], joinSides[sample],
            )
        }

        return StrokeOutline(outlineX, outlineY, starts)
    }

    /**
     * Unit normal at a sample, from the direction of travel through its neighbours.
     *
     * Averaging the neighbours rather than taking one adjacent segment is what lets the two quads
     * meeting here share an edge, which is what keeps the ribbon seamless. It is only asked for at
     * samples that are not corners, so the averaged direction is within half a turn of both
     * segments and cannot be degenerate; the guard is kept all the same.
     */
    private fun normalAt(stroke: RenderStroke, index: Int): FloatArray {
        val previous = if (index > 0) index - 1 else index
        val next = if (index < stroke.size - 1) index + 1 else index
        var dx = stroke.x[next] - stroke.x[previous]
        var dy = stroke.y[next] - stroke.y[previous]
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1e-6f) {
            // Coincident neighbours give no direction; any consistent normal will do.
            return floatArrayOf(0f, 1f)
        }
        dx /= length
        dy /= length
        return floatArrayOf(-dy, dx)
    }

    /** A chisel nib: a constant offset, so the quads share their joint edges and mitre. */
    private fun chisel(stroke: RenderStroke, nibAngleDegrees: Float): StrokeOutline {
        val count = stroke.size
        val radians = (nibAngleDegrees * PI / 180f).toFloat()
        // Offset *along* the chisel edge, not across it. The mark's width is the edge projected
        // perpendicular to the direction of travel, so travelling along the edge leaves a hairline
        // and travelling across it lays down the full width. Offsetting across the edge instead
        // would swap the thick and thin strokes, which reads as left-handed italic - the classic
        // way to get this backwards.
        val normalX = cos(radians)
        val normalY = sin(radians)

        val segments = count - 1
        val outlineX = FloatArray(segments * 4)
        val outlineY = FloatArray(segments * 4)
        val starts = IntArray(segments) { it * 4 }
        var centreLineMoves = false

        for (segment in 0 until segments) {
            val from = segment
            val to = segment + 1
            if (abs(stroke.x[to] - stroke.x[from]) > 1e-6f ||
                abs(stroke.y[to] - stroke.y[from]) > 1e-6f
            ) {
                centreLineMoves = true
            }
            val halfFrom = stroke.widthPoints[from] * 0.5f
            val halfTo = stroke.widthPoints[to] * 0.5f
            appendQuad(
                outlineX, outlineY, segment * 4,
                stroke.x[from] + normalX * halfFrom, stroke.y[from] + normalY * halfFrom,
                stroke.x[to] + normalX * halfTo, stroke.y[to] + normalY * halfTo,
                stroke.x[to] - normalX * halfTo, stroke.y[to] - normalY * halfTo,
                stroke.x[from] - normalX * halfFrom, stroke.y[from] - normalY * halfFrom,
            )
        }

        if (!centreLineMoves) {
            return circle(stroke.x[0], stroke.y[0], stroke.widthPoints[0] * 0.5f)
        }
        return StrokeOutline(outlineX, outlineY, starts)
    }

    /**
     * Writes one quad, wound so its area is non-negative.
     *
     * Every contour is wound the same way, whichever direction the stroke is travelling and
     * whichever side the offset fell on, because that is what makes overlaps *add* under the
     * non-zero rule instead of cancelling - a stroke that loops over itself must not punch a hole
     * in itself. The quad is convex here by construction, so its signed area says its winding
     * without ambiguity.
     */
    private fun appendQuad(
        outlineX: FloatArray,
        outlineY: FloatArray,
        at: Int,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        x4: Float, y4: Float,
    ): Int {
        if (doubleSignedAreaOf(x1, y1, x2, y2, x3, y3, x4, y4) >= 0f) {
            outlineX[at] = x1; outlineY[at] = y1
            outlineX[at + 1] = x2; outlineY[at + 1] = y2
            outlineX[at + 2] = x3; outlineY[at + 2] = y3
            outlineX[at + 3] = x4; outlineY[at + 3] = y4
        } else {
            outlineX[at] = x4; outlineY[at] = y4
            outlineX[at + 1] = x3; outlineY[at + 1] = y3
            outlineX[at + 2] = x2; outlineY[at + 2] = y2
            outlineX[at + 3] = x1; outlineY[at + 3] = y1
        }
        return 4
    }

    /**
     * Writes a regular polygon that *contains* the disc of the given radius.
     *
     * Circumscribed rather than inscribed, which is the opposite of what a dot wants and is
     * deliberate: a join exists to cover the notch at a corner, and a polygon drawn inside the
     * circle would leave a sliver of exactly that notch uncovered at its apex - a fainter version
     * of the fault being fixed. Erring outwards instead makes a corner a fraction of a point
     * rounder than the true silhouette, which no one can see.
     */
    private fun appendDisc(
        outlineX: FloatArray,
        outlineY: FloatArray,
        at: Int,
        centreX: Float,
        centreY: Float,
        radius: Float,
        sides: Int,
    ): Int {
        val reach = radius / cos((PI / sides).toFloat())
        for (side in 0 until sides) {
            // Increasing angle, so a disc winds the same way as a quad normalised above.
            val angle = (2.0 * PI * side / sides).toFloat()
            outlineX[at + side] = centreX + cos(angle) * reach
            outlineY[at + side] = centreY + sin(angle) * reach
        }
        return sides
    }

    /**
     * How many sides a join's polygon needs at a given radius.
     *
     * The error that matters is the bulge, `radius * (1 / cos(pi / sides) - 1)`, and it scales with
     * the radius - so a ballpoint's joins can be coarse and a brush's cannot. These three steps
     * hold it between a twelfth and a sixth of a point across every pen in the set, which is
     * sub-pixel at any zoom the editor offers.
     */
    private fun discSidesFor(radius: Float): Int = when {
        radius <= 1f -> 8
        radius <= 4f -> 12
        else -> 20
    }

    /** Below this radius, in points, a join is smaller than the rounding of a pixel. */
    private const val MIN_JOIN_RADIUS: Float = 1e-3f

    private fun doubleSignedAreaOf(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        x4: Float, y4: Float,
    ): Float = (x1 * y2 - x2 * y1) + (x2 * y3 - x3 * y2) +
        (x3 * y4 - x4 * y3) + (x4 * y1 - x1 * y4)

    /**
     * A polygon approximating a dot, for a single-sample stroke.
     *
     * Inscribed in the circle, unlike a join: a dot has nothing to cover, so the honest thing is
     * for every point of it to sit on the radius the pressure asked for.
     */
    fun circle(cx: Float, cy: Float, radius: Float, segments: Int = 16): StrokeOutline {
        val safeRadius = radius.coerceAtLeast(MIN_DOT_RADIUS)
        val x = FloatArray(segments)
        val y = FloatArray(segments)
        for (index in 0 until segments) {
            // Increasing angle, so a dot winds the same way as a stroke's quads.
            val angle = (2.0 * PI * index / segments).toFloat()
            x[index] = cx + cos(angle) * safeRadius
            y[index] = cy + sin(angle) * safeRadius
        }
        return StrokeOutline(x, y)
    }

    /** A tap must still leave a visible mark, however light the touch. */
    const val MIN_DOT_RADIUS: Float = 0.25f
}
