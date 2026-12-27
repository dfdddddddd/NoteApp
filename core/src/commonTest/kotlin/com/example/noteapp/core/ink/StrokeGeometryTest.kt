package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StrokeGeometryTest {

    private val square = StrokePoints(
        x = floatArrayOf(0f, 100f, 100f, 0f, 0f),
        y = floatArrayOf(0f, 0f, 100f, 100f, 0f),
    )

    @Test
    fun segmentDistanceProjectsOntoTheSegment() {
        // Perpendicular drop onto the middle of the segment.
        assertEquals(
            25f,
            StrokeGeometry.segmentDistanceSquared(0f, 0f, 10f, 0f, 5f, 5f),
            absoluteTolerance = 1e-4f,
        )
        // Beyond the end: distance to the endpoint, not to the infinite line.
        assertEquals(
            25f,
            StrokeGeometry.segmentDistanceSquared(0f, 0f, 10f, 0f, 15f, 0f),
            absoluteTolerance = 1e-4f,
        )
        // Degenerate segment behaves as a point.
        assertEquals(
            9f,
            StrokeGeometry.segmentDistanceSquared(1f, 1f, 1f, 1f, 4f, 1f),
            absoluteTolerance = 1e-4f,
        )
    }

    @Test
    fun distanceToCentreLineTakesTheNearestSegment() {
        assertEquals(0f, StrokeGeometry.distanceToCentreLine(square, 50f, 0f), absoluteTolerance = 1e-4f)
        assertEquals(10f, StrokeGeometry.distanceToCentreLine(square, 50f, -10f), absoluteTolerance = 1e-4f)
        // Inside the square: nearest edge is 40 away.
        assertEquals(40f, StrokeGeometry.distanceToCentreLine(square, 50f, 40f), absoluteTolerance = 1e-4f)
    }

    @Test
    fun singlePointStrokesAndEmptyStrokes() {
        val dot = StrokePoints(floatArrayOf(10f), floatArrayOf(10f))
        assertEquals(5f, StrokeGeometry.distanceToCentreLine(dot, 15f, 10f), absoluteTolerance = 1e-4f)
        assertEquals(
            Float.MAX_VALUE,
            StrokeGeometry.distanceToCentreLine(StrokePoints(FloatArray(0), FloatArray(0)), 0f, 0f),
        )
    }

    @Test
    fun circleHitAccountsForStrokeWidth() {
        assertFalse(StrokeGeometry.intersectsCircle(square, 50f, -12f, radius = 10f))
        assertTrue(
            StrokeGeometry.intersectsCircle(square, 50f, -12f, radius = 10f, strokeHalfWidth = 3f),
            "a thicker stroke should be caught from further away",
        )
    }

    @Test
    fun rectIntersectionCatchesCrossingSegments() {
        // A rectangle straddling the top edge, with no stroke sample inside it.
        assertTrue(StrokeGeometry.intersectsRect(square, RectPt(40f, -5f, 60f, 5f)))
        assertFalse(StrokeGeometry.intersectsRect(square, RectPt(40f, 40f, 60f, 60f)))
        assertTrue(StrokeGeometry.intersectsRect(square, RectPt(-10f, -10f, 200f, 200f)))
    }

    @Test
    fun lengthSumsTheSegments() {
        val diagonal = StrokePoints(floatArrayOf(0f, 3f), floatArrayOf(0f, 4f))
        assertEquals(5f, StrokeGeometry.length(diagonal), absoluteTolerance = 1e-4f)
        assertEquals(400f, StrokeGeometry.length(square), absoluteTolerance = 1e-3f)
        assertEquals(0f, StrokeGeometry.length(StrokePoints(floatArrayOf(1f), floatArrayOf(1f))))
    }

    @Test
    fun boundsGrowByHalfTheStrokeWidth() {
        val bounds = StrokeGeometry.bounds(square, strokeHalfWidth = 2f)
        assertEquals(-2f, bounds.left)
        assertEquals(102f, bounds.right)
    }
}

class PressureCurveTest {

    @Test
    fun unreportedPressureMeansFullWidth() {
        val brush = BrushSpec.of(PenKind.FOUNTAIN)
        assertEquals(1f, PressureCurve.widthFactor(null, null, brush), absoluteTolerance = 1e-5f)
    }

    @Test
    fun noResponseMeansFullWidthWhateverThePressure() {
        val brush = BrushSpec.of(PenKind.MARKER).copy(pressureResponse = 0f)
        for (pressure in listOf(0f, 0.3f, 1f)) {
            assertEquals(
                1f,
                PressureCurve.widthFactor(pressure, null, brush),
                absoluteTolerance = 1e-5f,
                message = "pressure $pressure should not matter",
            )
        }
    }

    @Test
    fun widthRisesWithPressureAndNeverReachesZero() {
        val brush = BrushSpec.of(PenKind.FOUNTAIN).copy(pressureResponse = 1f)
        var previous = -1f
        for (pressure in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f)) {
            val factor = PressureCurve.widthFactor(pressure, null, brush)
            assertTrue(factor > previous, "width should be monotonic in pressure")
            assertTrue(factor > 0f, "width must never be zero - a stroke would disappear")
            previous = factor
        }
        assertEquals(
            PressureCurve.MIN_WIDTH_FRACTION,
            PressureCurve.widthFactor(0f, null, brush),
            absoluteTolerance = 1e-5f,
        )
        assertEquals(1f, PressureCurve.widthFactor(1f, null, brush), absoluteTolerance = 1e-5f)
    }

    /** The curve must favour the light end, which is where ordinary handwriting sits. */
    @Test
    fun theCurveGivesMoreWidthEarlyThanALinearRampWould() {
        val brush = BrushSpec.of(PenKind.FOUNTAIN).copy(pressureResponse = 1f)
        val atHalf = PressureCurve.widthFactor(0.5f, null, brush)
        val linearAtHalf =
            PressureCurve.MIN_WIDTH_FRACTION + (1f - PressureCurve.MIN_WIDTH_FRACTION) * 0.5f
        assertTrue(atHalf > linearAtHalf, "expected $atHalf to exceed a linear $linearAtHalf")
    }

    @Test
    fun tiltWidensOnlyTiltResponsivePens() {
        val flat = (PI / 2).toFloat()
        val calligraphy = BrushSpec.of(PenKind.CALLIGRAPHY)
        val ballpoint = BrushSpec.of(PenKind.BALLPOINT)

        assertTrue(
            PressureCurve.widthFactor(null, flat, calligraphy) >
                PressureCurve.widthFactor(null, 0f, calligraphy),
            "a flattened calligraphy nib should lay down a broader mark",
        )
        assertEquals(
            PressureCurve.widthFactor(null, 0f, ballpoint),
            PressureCurve.widthFactor(null, flat, ballpoint),
            absoluteTolerance = 1e-5f,
            message = "a ballpoint should ignore tilt",
        )
    }

    @Test
    fun onlyThePencilFadesWithPressure() {
        assertTrue(
            PressureCurve.alphaFactor(0.1f, BrushSpec.of(PenKind.PENCIL)) <
                PressureCurve.alphaFactor(1f, BrushSpec.of(PenKind.PENCIL)),
        )
        assertEquals(
            1f,
            PressureCurve.alphaFactor(0.1f, BrushSpec.of(PenKind.BALLPOINT)),
            absoluteTolerance = 1e-5f,
        )
    }

    @Test
    fun outOfRangeInputIsClamped() {
        val brush = BrushSpec.of(PenKind.BRUSH)
        assertTrue(PressureCurve.widthFactor(-1f, null, brush) > 0f)
        assertTrue(PressureCurve.widthFactor(5f, null, brush).isFinite())
        assertTrue(abs(PressureCurve.widthFactor(5f, null, brush) - 1f) < 1e-4f)
    }
}
