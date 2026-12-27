package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** The shapes a held stroke can settle into, from section 5 of the spec. */
enum class SnapShape {
    LINE,
    ARROW,
    CIRCLE,
    ELLIPSE,
    TRIANGLE,
    RECTANGLE,
    POLYGON,
    STAR,
}

/**
 * Ideal geometry for a snapped shape, as ordinary stroke samples.
 *
 * ## Why a snapped shape is still a stroke
 *
 * It would be easier to store "a circle at (x, y) with radius r" and draw it as a circle. That
 * would also mean a second kind of thing on the page: a shape the eraser cannot split, the lasso
 * has to hit-test differently, the exporter has to special-case and a future sync has to merge
 * separately. Emitting samples instead means a snapped shape *is* a stroke - it erases, selects,
 * transforms, exports and converges exactly like handwriting, and the pen's own brush applies to
 * it unchanged.
 *
 * ## Pressure is flattened on purpose
 *
 * A snapped shape carries one constant pressure, the mean of what the pen reported. Keeping the
 * original pressure wobble would leave a "perfect" circle with a visibly lumpy line, which looks
 * like the snap half-failed. Flattening to the mean keeps the weight of the line the user drew
 * while making it even.
 */
object ShapeGeometry {

    /** Segments used to approximate a full turn. 72 is every five degrees: smooth at any zoom. */
    const val CIRCLE_SEGMENTS: Int = 72

    /** Arrow head length as a fraction of the shaft, bounded so short arrows stay legible. */
    const val ARROW_HEAD_FRACTION: Float = 0.22f
    const val ARROW_HEAD_MIN_POINTS: Float = 6f
    const val ARROW_HEAD_ANGLE_DEGREES: Float = 28f

    /** Angles a nearly-straight line settles onto, as the spec requires. */
    const val ANGLE_SNAP_DEGREES: Float = 15f

    /** How close to a multiple of [ANGLE_SNAP_DEGREES] a line has to be to settle onto it. */
    const val ANGLE_SNAP_TOLERANCE_DEGREES: Float = 7f

    fun line(x1: Float, y1: Float, x2: Float, y2: Float): ShapeOutline =
        ShapeOutline(floatArrayOf(x1, x2), floatArrayOf(y1, y2), closed = false)

    /**
     * A line, settled onto the nearest 15 degrees when it is already close to one.
     *
     * Anchored on the start point: the stroke began where the user put the pen down, and moving
     * that would make the snap feel like the drawing jumped rather than straightened.
     */
    fun snappedLine(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        snapTolerance: Float = ANGLE_SNAP_TOLERANCE_DEGREES,
    ): ShapeOutline {
        val dx = x2 - x1
        val dy = y2 - y1
        val length = sqrt(dx * dx + dy * dy)
        if (length <= 0f) return line(x1, y1, x2, y2)

        val degrees = degreesOf(dx, dy)
        val nearest = round(degrees / ANGLE_SNAP_DEGREES) * ANGLE_SNAP_DEGREES
        val delta = angleDifference(degrees, nearest)
        if (delta > snapTolerance) return line(x1, y1, x2, y2)

        val radians = nearest * PI.toFloat() / 180f
        return line(x1, y1, x1 + cos(radians) * length, y1 + sin(radians) * length)
    }

    /**
     * An arrow: the shaft, then a head drawn as two barbs.
     *
     * Traced as one open polyline - tail, tip, barb, back to the tip, other barb - because a
     * stroke is a single polyline and that path draws the whole arrow without lifting. It means
     * the tip is visited three times, which is exactly what a hand-drawn arrow does.
     */
    fun arrow(
        tailX: Float,
        tailY: Float,
        tipX: Float,
        tipY: Float,
        headAngleDegrees: Float = ARROW_HEAD_ANGLE_DEGREES,
    ): ShapeOutline {
        val dx = tipX - tailX
        val dy = tipY - tailY
        val length = sqrt(dx * dx + dy * dy)
        if (length <= 0f) return line(tailX, tailY, tipX, tipY)

        val head = max(ARROW_HEAD_MIN_POINTS, length * ARROW_HEAD_FRACTION).coerceAtMost(length)
        val shaftDegrees = degreesOf(dx, dy)
        // Barbs point back along the shaft, one either side.
        val leftRadians = (shaftDegrees + 180f - headAngleDegrees) * PI.toFloat() / 180f
        val rightRadians = (shaftDegrees + 180f + headAngleDegrees) * PI.toFloat() / 180f

        return ShapeOutline(
            x = floatArrayOf(
                tailX,
                tipX,
                tipX + cos(leftRadians) * head,
                tipX,
                tipX + cos(rightRadians) * head,
            ),
            y = floatArrayOf(
                tailY,
                tipY,
                tipY + sin(leftRadians) * head,
                tipY,
                tipY + sin(rightRadians) * head,
            ),
            closed = false,
        )
    }

    fun circle(centreX: Float, centreY: Float, radius: Float): ShapeOutline =
        ellipse(centreX, centreY, radius, radius, 0f)

    fun ellipse(
        centreX: Float,
        centreY: Float,
        radiusX: Float,
        radiusY: Float,
        rotationDegrees: Float = 0f,
        segments: Int = CIRCLE_SEGMENTS,
    ): ShapeOutline {
        val count = segments.coerceAtLeast(8)
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val rotation = rotationDegrees * PI.toFloat() / 180f
        val cosRotation = cos(rotation)
        val sinRotation = sin(rotation)
        for (index in 0 until count) {
            val angle = 2f * PI.toFloat() * index / count
            val localX = cos(angle) * radiusX
            val localY = sin(angle) * radiusY
            xs[index] = centreX + localX * cosRotation - localY * sinRotation
            ys[index] = centreY + localX * sinRotation + localY * cosRotation
        }
        return ShapeOutline(xs, ys, closed = true)
    }

    /** A rectangle, optionally rotated about its own centre. */
    fun rectangle(
        centreX: Float,
        centreY: Float,
        halfWidth: Float,
        halfHeight: Float,
        rotationDegrees: Float = 0f,
    ): ShapeOutline {
        val rotation = rotationDegrees * PI.toFloat() / 180f
        val cosRotation = cos(rotation)
        val sinRotation = sin(rotation)
        val cornersX = floatArrayOf(-halfWidth, halfWidth, halfWidth, -halfWidth)
        val cornersY = floatArrayOf(-halfHeight, -halfHeight, halfHeight, halfHeight)
        val xs = FloatArray(4)
        val ys = FloatArray(4)
        for (index in 0 until 4) {
            xs[index] = centreX + cornersX[index] * cosRotation - cornersY[index] * sinRotation
            ys[index] = centreY + cornersX[index] * sinRotation + cornersY[index] * cosRotation
        }
        return ShapeOutline(xs, ys, closed = true)
    }

    /** A regular polygon: what "snap to a polygon" means once the shape is not a named one. */
    fun regularPolygon(
        centreX: Float,
        centreY: Float,
        radius: Float,
        sides: Int,
        rotationDegrees: Float = 0f,
    ): ShapeOutline {
        val count = sides.coerceAtLeast(3)
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val rotation = rotationDegrees * PI.toFloat() / 180f
        for (index in 0 until count) {
            val angle = rotation + 2f * PI.toFloat() * index / count
            xs[index] = centreX + cos(angle) * radius
            ys[index] = centreY + sin(angle) * radius
        }
        return ShapeOutline(xs, ys, closed = true)
    }

    /** A star of [points] points, alternating between the two radii. */
    fun star(
        centreX: Float,
        centreY: Float,
        outerRadius: Float,
        innerRadius: Float,
        points: Int = 5,
        rotationDegrees: Float = -90f,
    ): ShapeOutline {
        val tips = points.coerceAtLeast(3)
        val count = tips * 2
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val rotation = rotationDegrees * PI.toFloat() / 180f
        for (index in 0 until count) {
            val radius = if (index % 2 == 0) outerRadius else innerRadius
            val angle = rotation + PI.toFloat() * index / tips
            xs[index] = centreX + cos(angle) * radius
            ys[index] = centreY + sin(angle) * radius
        }
        return ShapeOutline(xs, ys, closed = true)
    }

    /** A shape traced through given vertices, used where the user's own corners are kept. */
    fun through(xs: FloatArray, ys: FloatArray, closed: Boolean): ShapeOutline =
        ShapeOutline(xs.copyOf(), ys.copyOf(), closed)

    /** Compass bearing of a vector in degrees, measured the way screen coordinates run. */
    fun degreesOf(dx: Float, dy: Float): Float {
        val radians = kotlin.math.atan2(dy.toDouble(), dx.toDouble())
        return (radians * 180.0 / PI).toFloat()
    }

    /** Smallest absolute difference between two bearings, in degrees. */
    fun angleDifference(a: Float, b: Float): Float {
        var delta = (a - b) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return if (delta < 0f) -delta else delta
    }
}

/**
 * A shape as vertices, before it becomes stroke samples.
 *
 * Kept separate from [StrokePoints] so the recogniser can reason about corners, and so the
 * conversion to samples - interpolation, pressure, timing - happens in exactly one place.
 */
class ShapeOutline(
    val x: FloatArray,
    val y: FloatArray,
    val closed: Boolean,
) {
    val size: Int get() = x.size

    /**
     * Turns the shape into stroke samples.
     *
     * Vertices are joined by interpolated points no further apart than [maxStepPoints], because a
     * stroke is drawn, erased and split as a polyline: a rectangle stored as four corners would be
     * uncuttable by a partial eraser in the middle of an edge, and its outline would have no
     * intermediate points for the width to vary across.
     *
     * ## Corners are said more than once
     *
     * A pen's smoothing averages each sample with its neighbours, and it is applied when a stroke
     * is drawn, to every stroke alike - so it cut the corners off a snapped shape: all but the one
     * it starts at, where there is nothing before to average with. A square came out with one sharp
     * corner and three blunt ones, and only circles looked right. Repeating a corner's sample until
     * no average reaches past it keeps it where it is under any pen, whatever its smoothing is set
     * to later. Curves need none of that and get finer steps instead, so that averaging over a few
     * of them stays on the curve.
     */
    fun toStrokePoints(
        source: StrokePoints,
        maxStepPoints: Float = DEFAULT_STEP_POINTS,
    ): StrokePoints {
        val vertexCount = if (closed) size + 1 else size
        if (vertexCount < 2) {
            return StrokePoints(
                x = floatArrayOf(x.firstOrNull() ?: 0f),
                y = floatArrayOf(y.firstOrNull() ?: 0f),
                pressure = floatArrayOf(meanPressure(source)),
                startTimeMillis = source.startTimeMillis,
                timeOffsetsMillis = intArrayOf(0),
            )
        }

        val curved = (1 until size - 1).none(::turnsSharplyAt) && size > 2
        val step = if (curved) min(maxStepPoints, CURVE_STEP_POINTS) else maxStepPoints
        val xs = ArrayList<Float>(vertexCount * 4)
        val ys = ArrayList<Float>(vertexCount * 4)
        xs += x[0]
        ys += y[0]
        for (index in 1 until vertexCount) {
            val target = index % size
            if (index > 1 && turnsSharplyAt(index - 1)) repeat(CORNER_REPEATS) {
                xs += xs.last()
                ys += ys.last()
            }
            val fromX = xs.last()
            val fromY = ys.last()
            val toX = x[target]
            val toY = y[target]
            val dx = toX - fromX
            val dy = toY - fromY
            val distance = sqrt(dx * dx + dy * dy)
            val steps = kotlin.math.ceil(distance / step).toInt().coerceAtLeast(1)
            for (step in 1..steps) {
                val t = step.toFloat() / steps
                xs += fromX + dx * t
                ys += fromY + dy * t
            }
        }

        val count = xs.size
        val pressure = meanPressure(source)
        val duration = source.durationMillis()
        return StrokePoints(
            x = FloatArray(count) { xs[it] },
            y = FloatArray(count) { ys[it] },
            pressure = FloatArray(count) { pressure },
            // Spread evenly over however long the stroke actually took, so audio replay in
            // milestone 8 still finds the shape where it was drawn.
            timeOffsetsMillis = IntArray(count) {
                if (count <= 1) 0 else (duration.toLong() * it / (count - 1)).toInt()
            },
            startTimeMillis = source.startTimeMillis,
        )
    }

    private fun turnsSharplyAt(vertex: Int): Boolean {
        val before = (vertex - 1 + size) % size
        val after = (vertex + 1) % size
        val ax = x[vertex] - x[before]
        val ay = y[vertex] - y[before]
        val bx = x[after] - x[vertex]
        val by = y[after] - y[vertex]
        return ax * bx + ay * by < SHARP_TURN_COSINE * sqrt((ax * ax + ay * ay) * (bx * bx + by * by))
    }

    private fun meanPressure(source: StrokePoints): Float {
        val channel = source.pressure ?: return StrokeBuilder.DEFAULT_PRESSURE
        if (channel.isEmpty()) return StrokeBuilder.DEFAULT_PRESSURE
        var total = 0f
        for (value in channel) total += value
        return (total / channel.size).coerceIn(0f, 1f)
    }

    companion object {
        /**
         * About 1.4 mm between generated samples.
         *
         * Fine enough that a partial eraser can cut anywhere along an edge and that the outline
         * builder has points to vary width across, coarse enough that a large circle is a few
         * hundred samples rather than thousands.
         */
        const val DEFAULT_STEP_POINTS: Float = 4f

        /** The same round a curve. */
        private const val CURVE_STEP_POINTS = 1.5f

        /** One more would be enough for the widest smoothing there is to see nothing but the corner. */
        private const val CORNER_REPEATS = StrokeSmoother.MAX_POSITION_RADIUS * 2

        /** Turning by more than 20 degrees is a corner; a circle's vertices turn by five. */
        private const val SHARP_TURN_COSINE = 0.94f
    }
}
