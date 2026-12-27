package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeSmootherTest {

    private fun straightLine(count: Int, jitter: Float = 0f, seed: Int = 1): StrokePoints {
        val random = Random(seed)
        return StrokePoints(
            x = FloatArray(count) { it * 2f + (random.nextFloat() - 0.5f) * jitter },
            y = FloatArray(count) { (random.nextFloat() - 0.5f) * jitter },
            pressure = FloatArray(count) { 0.5f },
        )
    }

    /**
     * The property that matters most: stabilisation must not make the ink trail the pen.
     *
     * A centred window with shrinking edges has no phase shift, so the final point of a stroke is
     * exactly where the pen was. A causal filter - the usual implementation - would fail this.
     */
    @Test
    fun theLastPointIsNeverMoved() {
        val points = straightLine(60, jitter = 4f)
        for (smoothing in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val brush = BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = smoothing)
            val rendered = StrokeSmoother.toRenderStroke(points, brush)
            assertEquals(
                points.x.last(),
                rendered.x.last(),
                absoluteTolerance = 1e-5f,
                message = "smoothing $smoothing moved the stroke tip in x",
            )
            assertEquals(
                points.y.last(),
                rendered.y.last(),
                absoluteTolerance = 1e-5f,
                message = "smoothing $smoothing moved the stroke tip in y",
            )
        }
    }

    @Test
    fun theFirstPointIsNeverMoved() {
        val points = straightLine(60, jitter = 4f)
        val rendered = StrokeSmoother.toRenderStroke(
            points,
            BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = 1f),
        )
        assertEquals(points.x.first(), rendered.x.first(), absoluteTolerance = 1e-5f)
        assertEquals(points.y.first(), rendered.y.first(), absoluteTolerance = 1e-5f)
    }

    @Test
    fun smoothingActuallyReducesJitter() {
        val points = straightLine(200, jitter = 6f, seed = 7)
        fun roughness(xs: FloatArray, ys: FloatArray): Float {
            var total = 0f
            for (i in 1 until xs.size - 1) {
                // Second difference: how much the path deviates from a straight continuation.
                total += abs(xs[i - 1] - 2 * xs[i] + xs[i + 1]) +
                    abs(ys[i - 1] - 2 * ys[i] + ys[i + 1])
            }
            return total
        }

        val raw = roughness(points.x, points.y)
        val smoothed = StrokeSmoother.toRenderStroke(
            points,
            BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = 1f),
        ).let { roughness(it.x, it.y) }

        assertTrue(smoothed < raw * 0.5f, "smoothing barely helped: $raw -> $smoothed")
    }

    @Test
    fun zeroSmoothingLeavesPositionsExactlyAlone() {
        val points = straightLine(40, jitter = 5f)
        val rendered = StrokeSmoother.toRenderStroke(
            points,
            BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = 0f),
        )
        for (index in 0 until points.size) {
            assertEquals(points.x[index], rendered.x[index])
            assertEquals(points.y[index], rendered.y[index])
        }
    }

    @Test
    fun widthFollowsPressure() {
        val points = StrokePoints(
            x = floatArrayOf(0f, 10f, 20f, 30f, 40f),
            y = FloatArray(5),
            pressure = floatArrayOf(0.1f, 0.3f, 0.5f, 0.8f, 1f),
        )
        val brush = BrushSpec.of(PenKind.FOUNTAIN).copy(sizePoints = 4f, smoothing = 0f)
        val rendered = StrokeSmoother.toRenderStroke(points, brush)

        assertTrue(
            rendered.widthPoints.first() < rendered.widthPoints.last(),
            "a harder press should be wider: ${rendered.widthPoints.toList()}",
        )
        assertTrue(rendered.widthPoints.all { it > 0f }, "width must never reach zero")
        assertTrue(
            rendered.widthPoints.all { it <= brush.sizePoints * PressureCurve.MAX_TILT_WIDENING },
            "width ran away: ${rendered.widthPoints.toList()}",
        )
    }

    @Test
    fun aPenWithNoPressureResponseKeepsAConstantWidth() {
        val points = StrokePoints(
            x = floatArrayOf(0f, 10f, 20f),
            y = FloatArray(3),
            pressure = floatArrayOf(0.05f, 0.5f, 1f),
        )
        val brush = BrushSpec.of(PenKind.MARKER).copy(pressureResponse = 0f, sizePoints = 5f)
        val rendered = StrokeSmoother.toRenderStroke(points, brush)
        assertTrue(
            rendered.widthPoints.all { abs(it - 5f) < 1e-4f },
            "expected a uniform 5 pt, got ${rendered.widthPoints.toList()}",
        )
    }

    /** Only the pencil fades with pressure; a ballpoint that faded would look like a bug. */
    @Test
    fun onlyThePencilModulatesOpacity() {
        val points = StrokePoints(
            x = floatArrayOf(0f, 10f, 20f),
            y = FloatArray(3),
            pressure = floatArrayOf(0.1f, 0.5f, 1f),
        )
        assertNotNull(
            StrokeSmoother.toRenderStroke(points, BrushSpec.of(PenKind.PENCIL)).alpha,
            "a pencil should vary its opacity",
        )
        assertNull(
            StrokeSmoother.toRenderStroke(points, BrushSpec.of(PenKind.BALLPOINT)).alpha,
            "a ballpoint should not",
        )
    }

    @Test
    fun strokesWithoutPressureGetAUniformWidth() {
        val points = straightLine(10).let {
            StrokePoints(x = it.x, y = it.y, pressure = null)
        }
        val brush = BrushSpec.of(PenKind.FOUNTAIN).copy(sizePoints = 3f)
        val rendered = StrokeSmoother.toRenderStroke(points, brush)
        assertTrue(rendered.widthPoints.all { abs(it - 3f) < 1e-4f })
    }

    @Test
    fun degenerateStrokesAreHandled() {
        assertTrue(
            StrokeSmoother.toRenderStroke(
                StrokePoints(FloatArray(0), FloatArray(0)),
                BrushSpec.DEFAULT_BALLPOINT,
            ).isEmpty,
        )
        val single = StrokeSmoother.toRenderStroke(
            StrokePoints(floatArrayOf(5f), floatArrayOf(5f)),
            BrushSpec.DEFAULT_BALLPOINT.copy(smoothing = 1f),
        )
        assertEquals(1, single.size)
        assertEquals(5f, single.x[0])
    }
}
