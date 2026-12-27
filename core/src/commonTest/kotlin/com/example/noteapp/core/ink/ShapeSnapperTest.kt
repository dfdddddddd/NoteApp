package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Shape recognition is nothing but thresholds, and the only honest way to know whether they are
 * right is to feed it shapes drawn the way a hand draws them - wobbly, uneven, closed a little
 * short of where they started - and see what comes back. A device could never cover this: nobody
 * can draw the same imperfect pentagon twice.
 */
class ShapeSnapperTest {

    /**
     * Traces a path through [vertices], densified and with a hand's wobble added.
     *
     * [wobble] is in points, applied perpendicular to nothing in particular - the same way a hand
     * shakes - so it is a fair model of the noise the recogniser has to tolerate.
     */
    private fun trace(
        vertices: List<Pair<Float, Float>>,
        closed: Boolean,
        wobble: Float = 0f,
        step: Float = 3f,
        seed: Int = 20_251_107,
    ): StrokePoints {
        val random = Random(seed)
        val xs = mutableListOf<Float>()
        val ys = mutableListOf<Float>()
        val path = if (closed) vertices + vertices.first() else vertices

        fun emit(x: Float, y: Float) {
            xs += x + (random.nextFloat() * 2f - 1f) * wobble
            ys += y + (random.nextFloat() * 2f - 1f) * wobble
        }

        emit(path.first().first, path.first().second)
        for (index in 1 until path.size) {
            val (fromX, fromY) = path[index - 1]
            val (toX, toY) = path[index]
            val dx = toX - fromX
            val dy = toY - fromY
            val length = sqrt(dx * dx + dy * dy)
            val steps = (length / step).toInt().coerceAtLeast(1)
            for (s in 1..steps) {
                val t = s.toFloat() / steps
                emit(fromX + dx * t, fromY + dy * t)
            }
        }

        return StrokePoints(
            x = xs.toFloatArray(),
            y = ys.toFloatArray(),
            pressure = FloatArray(xs.size) { 0.6f },
            timeOffsetsMillis = IntArray(xs.size) { it * 8 },
            startTimeMillis = 1_000L,
        )
    }

    private fun ellipseVertices(
        centreX: Float,
        centreY: Float,
        radiusX: Float,
        radiusY: Float,
        count: Int = 64,
        rotationDegrees: Float = 0f,
    ): List<Pair<Float, Float>> {
        val rotation = rotationDegrees * PI.toFloat() / 180f
        return (0 until count).map { index ->
            val angle = 2f * PI.toFloat() * index / count
            val localX = cos(angle) * radiusX
            val localY = sin(angle) * radiusY
            (centreX + localX * cos(rotation) - localY * sin(rotation)) to
                (centreY + localX * sin(rotation) + localY * cos(rotation))
        }
    }

    private fun regular(
        centreX: Float,
        centreY: Float,
        radius: Float,
        sides: Int,
        rotationDegrees: Float = -90f,
    ): List<Pair<Float, Float>> {
        val rotation = rotationDegrees * PI.toFloat() / 180f
        return (0 until sides).map { index ->
            val angle = rotation + 2f * PI.toFloat() * index / sides
            (centreX + cos(angle) * radius) to (centreY + sin(angle) * radius)
        }
    }

    // ----------------------------------------------------------------- lines

    @Test
    fun aNearlyStraightStrokeBecomesALine() {
        val stroke = trace(listOf(100f to 100f, 400f to 103f), closed = false, wobble = 1.5f)
        val result = ShapeSnapper.recognise(stroke)

        assertNotNull(result)
        assertEquals(SnapShape.LINE, result.shape)
        assertEquals(2, result.outline.size)
    }

    /** The spec: lines snap to 15 degrees when they are close to one. */
    @Test
    fun aLineCloseToAFifteenDegreeAngleSettlesOntoIt() {
        // 32 degrees: within 7 of 30, so it should settle on 30 exactly.
        val radians = 32f * PI.toFloat() / 180f
        val stroke = trace(
            listOf(0f to 0f, cos(radians) * 300f to sin(radians) * 300f),
            closed = false,
            wobble = 1f,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        val dx = result.outline.x[1] - result.outline.x[0]
        val dy = result.outline.y[1] - result.outline.y[0]
        assertEquals(30f, ShapeGeometry.degreesOf(dx, dy), absoluteTolerance = 0.5f)
    }

    @Test
    fun aLineFarFromADetentKeepsItsOwnAngle() {
        // 37 degrees is 7 from 30 and 8 from 45: outside the tolerance either way.
        val radians = 37f * PI.toFloat() / 180f
        val stroke = trace(
            listOf(0f to 0f, cos(radians) * 300f to sin(radians) * 300f),
            closed = false,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        val dx = result.outline.x[1] - result.outline.x[0]
        val dy = result.outline.y[1] - result.outline.y[0]
        assertEquals(37f, ShapeGeometry.degreesOf(dx, dy), absoluteTolerance = 1f)
    }

    /** A snapped line must start where the pen went down, or the drawing appears to jump. */
    @Test
    fun aSnappedLineKeepsItsStartingPoint() {
        val stroke = trace(listOf(50f to 60f, 350f to 80f), closed = false, wobble = 2f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(stroke.x[0], result.outline.x[0], absoluteTolerance = 0.01f)
        assertEquals(stroke.y[0], result.outline.y[0], absoluteTolerance = 0.01f)
    }

    // ----------------------------------------------------------------- round shapes

    @Test
    fun aWobblyCircleBecomesACircle() {
        val stroke = trace(
            ellipseVertices(300f, 300f, 120f, 120f),
            closed = true,
            wobble = 3f,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.CIRCLE, result.shape)
        // Every generated point sits on one radius from the shape's own centre. Measured from the
        // fitted centre rather than from where the test drew it: a wobbly hand does not centre its
        // circle perfectly, and the snap fits what was drawn.
        val centreX = (0 until result.outline.size).map { result.outline.x[it] }.average().toFloat()
        val centreY = (0 until result.outline.size).map { result.outline.y[it] }.average().toFloat()
        val radii = (0 until result.outline.size).map {
            val dx = result.outline.x[it] - centreX
            val dy = result.outline.y[it] - centreY
            sqrt(dx * dx + dy * dy)
        }
        assertEquals(radii.min(), radii.max(), absoluteTolerance = 0.5f)
        assertEquals(120f, radii.first(), absoluteTolerance = 8f)
    }

    @Test
    fun aFlattenedCircleBecomesAnEllipse() {
        val stroke = trace(ellipseVertices(300f, 200f, 200f, 90f), closed = true, wobble = 3f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.ELLIPSE, result.shape)
    }

    /** A circle closed a little short of its start is still a circle. */
    @Test
    fun aCircleThatDoesNotQuiteMeetIsStillClosed() {
        val open = ellipseVertices(300f, 300f, 110f, 110f).dropLast(6)
        val stroke = trace(open, closed = false, wobble = 2f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.CIRCLE, result.shape)
    }

    // ----------------------------------------------------------------- polygons

    @Test
    fun aRoughRectangleIsSquaredUp() {
        val stroke = trace(
            listOf(100f to 100f, 420f to 96f, 424f to 330f, 104f to 334f),
            closed = true,
            wobble = 2.5f,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.RECTANGLE, result.shape)
        assertEquals(4, result.outline.size)
        // Squared to the axes, because it was drawn within a few degrees of upright.
        val xs = (0 until 4).map { result.outline.x[it] }.sorted()
        val ys = (0 until 4).map { result.outline.y[it] }.sorted()
        assertEquals(xs[0], xs[1], absoluteTolerance = 0.01f)
        assertEquals(ys[0], ys[1], absoluteTolerance = 0.01f)
    }

    /**
     * RDP treats the stroke as an open path, so wherever the pen started becomes a corner. A
     * rectangle begun halfway along an edge would come back as a pentagon without the pruning
     * step - the artefact this guards.
     */
    @Test
    fun aRectangleStartedHalfwayAlongAnEdgeStillHasFourCorners() {
        val corners = listOf(100f to 100f, 400f to 100f, 400f to 300f, 100f to 300f)
        val startedMidEdge = listOf(250f to 100f) + corners.drop(1) + corners.take(1)
        val stroke = trace(startedMidEdge + listOf(250f to 100f), closed = false, wobble = 2f)

        val result = assertNotNull(ShapeSnapper.recognise(stroke))
        assertEquals(SnapShape.RECTANGLE, result.shape)
    }

    @Test
    fun aTiltedRectangleKeepsItsTilt() {
        val angle = 30f * PI.toFloat() / 180f
        val corners = listOf(-150f to -80f, 150f to -80f, 150f to 80f, -150f to 80f).map {
            val (x, y) = it
            (300f + x * cos(angle) - y * sin(angle)) to (300f + x * sin(angle) + y * cos(angle))
        }
        val stroke = trace(corners, closed = true, wobble = 2f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.RECTANGLE, result.shape)
        // Its edges should still run at about 30 degrees to the axes, rather than being squared up.
        val edge = ShapeGeometry.degreesOf(
            result.outline.x[1] - result.outline.x[0],
            result.outline.y[1] - result.outline.y[0],
        )
        val tilt = ((edge % 90f) + 90f) % 90f
        assertEquals(30f, tilt, absoluteTolerance = 4f)
    }

    @Test
    fun aRoughTriangleKeepsItsOwnCorners() {
        val vertices = listOf(200f to 100f, 380f to 330f, 90f to 310f)
        val stroke = trace(vertices, closed = true, wobble = 2.5f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.TRIANGLE, result.shape)
        assertEquals(3, result.outline.size)
        // A triangle has no natural regular form, so the drawn corners are kept rather than
        // forced to equilateral.
        for ((x, y) in vertices) {
            val nearest = (0 until 3).minOf {
                val dx = result.outline.x[it] - x
                val dy = result.outline.y[it] - y
                sqrt(dx * dx + dy * dy)
            }
            assertTrue(nearest < 12f, "corner ($x, $y) moved by $nearest")
        }
    }

    /**
     * The case corner counting alone cannot decide: a circle also simplifies to six or seven
     * corners, and a hexagon's roundness is 0.91 against a circle's 1.0. What separates them is
     * whether the samples lie on the straight lines between those corners.
     */
    @Test
    fun aHexagonIsAPolygonAndNotACircle() {
        val stroke = trace(regular(300f, 300f, 140f, sides = 6), closed = true, wobble = 2f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.POLYGON, result.shape)
        assertEquals(6, result.outline.size)
    }

    @Test
    fun aPentagonBecomesARegularPentagon() {
        val stroke = trace(regular(300f, 300f, 130f, sides = 5), closed = true, wobble = 3f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.POLYGON, result.shape)
        assertEquals(5, result.outline.size)
        // Regular: every corner the same distance from the shape's own centre. Measured from the
        // generated centroid, not from where the test drew it - the snap fits the corners it
        // found, which a wobbly hand does not centre perfectly.
        val centreX = (0 until 5).map { result.outline.x[it] }.average().toFloat()
        val centreY = (0 until 5).map { result.outline.y[it] }.average().toFloat()
        val radii = (0 until 5).map {
            val dx = result.outline.x[it] - centreX
            val dy = result.outline.y[it] - centreY
            sqrt(dx * dx + dy * dy)
        }
        assertEquals(radii.min(), radii.max(), absoluteTolerance = 0.5f)
        assertEquals(130f, radii.first(), absoluteTolerance = 12f)
    }

    @Test
    fun aFivePointStarIsRecognisedAsAStar() {
        val outer = 150f
        val inner = 60f
        val vertices = (0 until 10).map { index ->
            val radius = if (index % 2 == 0) outer else inner
            val angle = -PI.toFloat() / 2f + PI.toFloat() * index / 5f
            (300f + cos(angle) * radius) to (300f + sin(angle) * radius)
        }
        val stroke = trace(vertices, closed = true, wobble = 2f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.STAR, result.shape)
        assertEquals(10, result.outline.size)
    }

    // ----------------------------------------------------------------- arrows

    @Test
    fun aShaftWithABarbedHeadBecomesAnArrow() {
        // Drawn the way a hand draws one: shaft, back along one barb, over the tip, other barb.
        val tip = 400f to 200f
        val vertices = listOf(
            100f to 200f,
            tip,
            350f to 165f,
            tip,
            350f to 235f,
        )
        val stroke = trace(vertices, closed = false, wobble = 1.5f)
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertEquals(SnapShape.ARROW, result.shape)
        // Tail and tip survive; the head is regenerated.
        assertEquals(100f, result.outline.x[0], absoluteTolerance = 3f)
        assertEquals(400f, result.outline.x[1], absoluteTolerance = 3f)
    }

    @Test
    fun aSingleBarbIsStillAnArrow() {
        val stroke = trace(
            listOf(100f to 400f, 400f to 100f, 330f to 135f),
            closed = false,
            wobble = 1.5f,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))
        assertEquals(SnapShape.ARROW, result.shape)
    }

    @Test
    fun aZigzagIsNotAnArrow() {
        val stroke = trace(
            listOf(100f to 200f, 200f to 120f, 300f to 240f, 400f to 120f),
            closed = false,
            wobble = 1f,
        )
        assertNull(ShapeSnapper.recognise(stroke))
    }

    // ----------------------------------------------------------------- what must be left alone

    /**
     * The failure that would make snapping worse than useless: handwriting turned into shapes
     * because the pen paused. Null means "leave it exactly as drawn", which is always safe.
     */
    @Test
    fun handwritingIsLeftAlone() {
        // A cursive-ish open squiggle.
        val vertices = (0 until 40).map { index ->
            val t = index / 6f
            (100f + index * 6f) to (200f + sin(t) * 30f + cos(t * 1.7f) * 12f)
        }
        val stroke = trace(vertices, closed = false, wobble = 1f)
        assertNull(ShapeSnapper.recognise(stroke))
    }

    @Test
    fun aFlickOfThePenIsTooSmallToSnap() {
        val stroke = trace(listOf(100f to 100f, 112f to 104f), closed = false, step = 2f)
        assertNull(ShapeSnapper.recognise(stroke))
    }

    @Test
    fun aStrokeWithTooFewSamplesIsLeftAlone() {
        val stroke = StrokePoints(
            x = floatArrayOf(0f, 100f, 200f),
            y = floatArrayOf(0f, 0f, 0f),
        )
        assertNull(ShapeSnapper.recognise(stroke))
    }

    // ----------------------------------------------------------------- the samples it produces

    /**
     * A snapped shape has to be an ordinary stroke, not a new kind of object - or the eraser, the
     * lasso, the exporter and a future sync would each need a special case for it.
     */
    @Test
    fun aSnappedShapeIsOrdinaryStrokeSamples() {
        val stroke = trace(
            listOf(100f to 100f, 400f to 100f, 400f to 300f, 100f to 300f),
            closed = true,
            wobble = 2f,
        )
        val result = assertNotNull(ShapeSnapper.recognise(stroke))

        assertTrue(result.points.size > 40, "edges must be densified so they can be cut")
        assertEquals(stroke.startTimeMillis, result.points.startTimeMillis)
        assertEquals(stroke.durationMillis(), result.points.durationMillis())
        // Pressure is flattened to the mean, so a snapped shape is an even line.
        val pressure = assertNotNull(result.points.pressure)
        assertEquals(pressure.min(), pressure.max(), absoluteTolerance = 0.001f)
        assertEquals(0.6f, pressure.first(), absoluteTolerance = 0.01f)
        // Closed shapes come back closed.
        assertEquals(result.points.x.first(), result.points.x.last(), absoluteTolerance = 0.01f)
        assertEquals(result.points.y.first(), result.points.y.last(), absoluteTolerance = 0.01f)
    }
}
