package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

/**
 * The on-screen ruler, and the protractor reading off the same edge.
 *
 * ## What a ruler has to do to feel like a ruler
 *
 * Not "constrain the stroke to a line": that would be a mode, and a mode that catches a pen
 * anywhere on the page is a trap. A real ruler only does anything when the pen is *against its
 * edge*, and the rest of the page stays free to write on. So the test is proximity to the edge at
 * the moment the stroke begins, and the stroke is then held to the edge for as long as it lasts -
 * which is exactly how a pencil behaves once it is resting on a steel edge.
 *
 * It also stops at its ends. A pen run off the end of a ruler leaves the edge; here the projection
 * clamps to the ruler's own length so the drawn line stops where the ruler does.
 *
 * All in points, in canvas space, so the ruler stays the same physical size as the page zooms.
 */
@Serializable
data class RulerState(
    val visible: Boolean = false,
    /** Centre of the edge, in canvas points. */
    val centreX: Float = 0f,
    val centreY: Float = 0f,
    /** Direction of the edge. 0 is horizontal, measured the way screen coordinates run. */
    val angleDegrees: Float = 0f,
    val lengthPoints: Float = DEFAULT_LENGTH_POINTS,
    /** Show the angle readout, i.e. use it as a protractor. */
    val protractor: Boolean = false,
    /** How close the pen must come to the edge to be caught by it. */
    val catchRadiusPoints: Float = DEFAULT_CATCH_RADIUS_POINTS,
) {
    private val radians: Float get() = angleDegrees * PI.toFloat() / 180f

    /** Unit vector along the edge. */
    val directionX: Float get() = cos(radians)
    val directionY: Float get() = sin(radians)

    val startPoint: Vec2
        get() = Vec2(
            centreX - directionX * lengthPoints / 2f,
            centreY - directionY * lengthPoints / 2f,
        )

    val endPoint: Vec2
        get() = Vec2(
            centreX + directionX * lengthPoints / 2f,
            centreY + directionY * lengthPoints / 2f,
        )

    /** Angle as a protractor shows it: 0 to 360, measured anticlockwise from east. */
    val bearingDegrees: Float get() = ((-angleDegrees % 360f) + 360f) % 360f

    /** Signed perpendicular distance from the edge. Positive on one side, negative on the other. */
    fun signedDistanceTo(x: Float, y: Float): Float {
        val dx = x - centreX
        val dy = y - centreY
        // Perpendicular component: the cross product with the unit direction.
        return directionX * dy - directionY * dx
    }

    fun distanceTo(x: Float, y: Float): Float = abs(signedDistanceTo(x, y))

    /** Distance along the edge from its centre, negative towards [startPoint]. */
    fun alongFrom(x: Float, y: Float): Float {
        val dx = x - centreX
        val dy = y - centreY
        return directionX * dx + directionY * dy
    }

    /**
     * Whether a pen at this point is close enough to the edge to be caught by it.
     *
     * Checked against the edge's extent as well as its line: standing a ruler across the page and
     * writing beside it, past its end, must not snap.
     */
    fun catches(x: Float, y: Float): Boolean {
        if (!visible) return false
        if (distanceTo(x, y) > catchRadiusPoints) return false
        val along = abs(alongFrom(x, y))
        return along <= lengthPoints / 2f + catchRadiusPoints
    }

    /**
     * Whether a finger at this point has hold of the ruler's body.
     *
     * Distinct from [catches], and the distinction is what makes the ruler usable: a *pen* near
     * the working edge draws along it, while a *finger* anywhere on the slab moves it. If both
     * used the same region, picking the ruler up and drawing along it would be the same gesture.
     *
     * The slab lies on one side of the edge only - the side the ink does not go - so reaching for
     * the ruler can never be mistaken for reaching for the line you are about to draw.
     */
    fun grabs(x: Float, y: Float, depthPoints: Float): Boolean {
        if (!visible) return false
        val across = signedDistanceTo(x, y)
        if (across < -catchRadiusPoints || across > depthPoints) return false
        return abs(alongFrom(x, y)) <= lengthPoints / 2f
    }

    /** Nearest point on the edge, clamped to the ruler's own length. */
    fun project(x: Float, y: Float): Vec2 {
        val along = alongFrom(x, y).coerceIn(-lengthPoints / 2f, lengthPoints / 2f)
        return Vec2(centreX + directionX * along, centreY + directionY * along)
    }

    fun movedBy(dx: Float, dy: Float): RulerState = copy(centreX = centreX + dx, centreY = centreY + dy)

    fun movedTo(x: Float, y: Float): RulerState = copy(centreX = x, centreY = y)

    fun rotatedBy(degrees: Float): RulerState = copy(angleDegrees = normalise(angleDegrees + degrees))

    fun rotatedTo(degrees: Float): RulerState = copy(angleDegrees = normalise(degrees))

    /**
     * Settles the ruler onto the nearest detent when it is already close to one.
     *
     * The same 15-degree family the spec gives line snapping, because the two are the same gesture
     * from the user's point of view: wanting a line at a round angle.
     */
    fun withAngleSnapped(detentDegrees: Float = DETENT_DEGREES, tolerance: Float = DETENT_TOLERANCE_DEGREES): RulerState {
        val nearest = round(angleDegrees / detentDegrees) * detentDegrees
        return if (ShapeGeometry.angleDifference(angleDegrees, nearest) <= tolerance) {
            copy(angleDegrees = normalise(nearest))
        } else {
            this
        }
    }

    /** Whether the ruler is currently sitting on a detent, for the protractor's readout. */
    fun isOnDetent(detentDegrees: Float = DETENT_DEGREES, tolerance: Float = 0.5f): Boolean {
        val nearest = round(angleDegrees / detentDegrees) * detentDegrees
        return ShapeGeometry.angleDifference(angleDegrees, nearest) <= tolerance
    }

    /** Places the ruler across the middle of a view, which is where it appears when switched on. */
    fun placedIn(centreX: Float, centreY: Float, acrossPoints: Float): RulerState = copy(
        visible = true,
        centreX = centreX,
        centreY = centreY,
        lengthPoints = acrossPoints.coerceIn(MIN_LENGTH_POINTS, MAX_LENGTH_POINTS),
    )

    /**
     * This ruler where it can be seen: as it is when the middle of its edge is well inside [view],
     * and else brought to the middle of it. One that was never moved lies on the corner of the first
     * page, and one that was moved can be on a page far away; both looked as if there were none.
     */
    fun broughtInto(view: RectPt): RulerState {
        val marginX = view.width * VIEW_MARGIN
        val marginY = view.height * VIEW_MARGIN
        val isInView = centreX in view.left + marginX..view.right - marginX && centreY in view.top + marginY..view.bottom - marginY
        return if (isInView) this else movedTo((view.left + view.right) / 2f, (view.top + view.bottom) / 2f)
    }

    companion object {
        /** How much of the view at each side does not count as seeing the ruler. */
        private const val VIEW_MARGIN: Float = 0.08f

        /** About 21 cm: a real ruler, so it spans an A4 page's width. */
        const val DEFAULT_LENGTH_POINTS: Float = 595f
        const val MIN_LENGTH_POINTS: Float = 120f
        const val MAX_LENGTH_POINTS: Float = 2_400f

        /** About 4 mm. Close enough to be deliberate, far enough to be easy to hit. */
        const val DEFAULT_CATCH_RADIUS_POINTS: Float = 12f

        /**
         * How wide the ruler's body is, in points. About 26 mm: a real straightedge, and wide
         * enough to be picked up with one finger without aiming.
         */
        const val DEPTH_POINTS: Float = 74f

        const val DETENT_DEGREES: Float = 15f
        const val DETENT_TOLERANCE_DEGREES: Float = 3f

        fun normalise(degrees: Float): Float {
            var value = degrees % 360f
            if (value > 180f) value -= 360f
            if (value < -180f) value += 360f
            return value
        }

        /**
         * The angle a two-finger rotation implies, from where the fingers were to where they are.
         *
         * Returned as a delta so the caller can apply it to whatever the ruler's angle was when
         * the gesture started, which is what keeps a rotation from drifting over a long gesture.
         */
        fun rotationBetween(
            fromX1: Float,
            fromY1: Float,
            fromX2: Float,
            fromY2: Float,
            toX1: Float,
            toY1: Float,
            toX2: Float,
            toY2: Float,
        ): Float {
            val before = ShapeGeometry.degreesOf(fromX2 - fromX1, fromY2 - fromY1)
            val after = ShapeGeometry.degreesOf(toX2 - toX1, toY2 - toY1)
            return normalise(after - before)
        }
    }
}

/**
 * Holds a stroke against the ruler's edge.
 *
 * Separate from [RulerState] because it carries the decision made when the stroke began: a stroke
 * that started away from the edge is never caught, however close to the edge it later wanders, and
 * a stroke that started on the edge stays on it even when the hand drifts off. Re-deciding per
 * sample would make a line snap in and out along its length.
 */
class RulerGuide(private val ruler: RulerState) {

    /** Whether the stroke that began at this point is held to the edge. */
    fun engagedAt(x: Float, y: Float): Boolean = ruler.catches(x, y)

    /** Projects a sample onto the edge, keeping everything else about it. */
    fun hold(sample: InkSample): InkSample {
        val projected = ruler.project(sample.x, sample.y)
        return sample.copy(x = projected.x, y = projected.y)
    }

    /** Length of the line a stroke has drawn along the edge, for the protractor readout. */
    fun lengthOf(points: com.example.noteapp.core.format.StrokePoints): Float {
        if (points.size < 2) return 0f
        val dx = points.x[points.size - 1] - points.x[0]
        val dy = points.y[points.size - 1] - points.y[0]
        return sqrt(dx * dx + dy * dy)
    }
}
