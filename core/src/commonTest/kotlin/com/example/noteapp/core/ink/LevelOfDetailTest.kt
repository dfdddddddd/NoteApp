package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LevelOfDetailTest {

    /** A page of handwriting being read or written is always drawn properly. */
    @Test
    fun aStrokeAtReadingSizeIsDrawnInFull() {
        val word = RectPt(0f, 0f, 60f, 20f)
        assertEquals(
            LevelOfDetail.Detail.FULL,
            LevelOfDetail.detailFor(word, drawnWidthPoints = 2f, scale = 1f),
        )
        assertEquals(
            LevelOfDetail.Detail.FULL,
            LevelOfDetail.detailFor(word, drawnWidthPoints = 2f, scale = 4f),
        )
    }

    /**
     * The case this exists for: an infinite canvas zoomed out, where nothing is culled because
     * everything is genuinely visible and each stroke is two pixels across.
     */
    @Test
    fun zoomingOutFarEnoughDegradesAStrokeStepByStep() {
        val word = RectPt(0f, 0f, 60f, 20f)
        val width = 2f

        // 2 pt of width at 25% is half a pixel: the silhouette's width is invisible.
        assertEquals(
            LevelOfDetail.Detail.HAIRLINE,
            LevelOfDetail.detailFor(word, width, scale = 0.25f),
        )
        // At 5% the whole word is three pixels: one dot says as much.
        assertEquals(
            LevelOfDetail.Detail.DOT,
            LevelOfDetail.detailFor(word, width, scale = 0.04f),
        )
        // Below a pixel there is nothing to say.
        assertEquals(
            LevelOfDetail.Detail.SKIP,
            LevelOfDetail.detailFor(word, width, scale = 0.005f),
        )
    }

    /** A thick marker keeps its shape at a zoom where a thin pen has already lost its. */
    @Test
    fun theThresholdIsAboutDrawnWidthNotAboutZoomAlone() {
        val word = RectPt(0f, 0f, 60f, 20f)
        assertEquals(
            LevelOfDetail.Detail.HAIRLINE,
            LevelOfDetail.detailFor(word, drawnWidthPoints = 1.6f, scale = 0.5f),
        )
        assertEquals(
            LevelOfDetail.Detail.FULL,
            LevelOfDetail.detailFor(word, drawnWidthPoints = 18f, scale = 0.5f),
        )
    }

    @Test
    fun theToleranceShrinksAsTheNoteIsZoomedIn() {
        assertEquals(
            LevelOfDetail.SIMPLIFY_TOLERANCE_PX,
            LevelOfDetail.toleranceFor(1f),
            absoluteTolerance = 0.001f,
        )
        assertTrue(LevelOfDetail.toleranceFor(8f) < LevelOfDetail.toleranceFor(1f))
        assertTrue(LevelOfDetail.toleranceFor(0.1f) > LevelOfDetail.toleranceFor(1f))
    }

    @Test
    fun simplifyingDropsDetailNoDisplayCouldShow() {
        // A gently curving line sampled every 2 points, with sub-point jitter.
        val count = 200
        val points = StrokePoints(
            x = FloatArray(count) { it * 2f },
            y = FloatArray(count) { 100f + (if (it % 2 == 0) 0.1f else -0.1f) },
        )
        val simplified = LevelOfDetail.simplifiedCentreLine(points, tolerancePoints = 3f)

        assertTrue(
            simplified.size < count / 10,
            "expected a big reduction, got ${simplified.size} of $count",
        )
        // The ends are never moved, so the stroke still starts and ends where it did.
        assertEquals(points.x[0], simplified.x[0])
        assertEquals(points.x[count - 1], simplified.x[simplified.size - 1])
    }

    /** The common case must allocate nothing: most strokes on screen are drawn in full. */
    @Test
    fun aStrokeWithNothingToDropIsReturnedUnchanged() {
        val zigzag = StrokePoints(
            x = floatArrayOf(0f, 10f, 20f, 30f),
            y = floatArrayOf(0f, 40f, 0f, 40f),
        )
        assertSame(zigzag, LevelOfDetail.simplifiedCentreLine(zigzag, tolerancePoints = 0.5f))

        val twoPoints = StrokePoints(x = floatArrayOf(0f, 10f), y = floatArrayOf(0f, 0f))
        assertSame(twoPoints, LevelOfDetail.simplifiedCentreLine(twoPoints, tolerancePoints = 5f))
    }

    @Test
    fun aDotStandsAtTheMiddleOfTheStroke() {
        val (x, y) = LevelOfDetail.dotCentre(RectPt(10f, 20f, 30f, 60f))
        assertEquals(20f, x)
        assertEquals(40f, y)
    }

    @Test
    fun skippedStrokesAreTheOnlyOnesThatDrawNothing() {
        assertTrue(!LevelOfDetail.Detail.SKIP.drawsGeometry)
        assertTrue(LevelOfDetail.Detail.DOT.drawsGeometry)
        assertTrue(LevelOfDetail.Detail.HAIRLINE.drawsGeometry)
        assertTrue(LevelOfDetail.Detail.FULL.drawsGeometry)
    }

    /** Ink being drawn is never left out or made a dot of, but is held to a pixel as finished ink is. */
    @Test
    fun inkStillBeingDrawnIsAHairlineWhereItIsThinnerThanAPixel() {
        val tap = StrokePoints(x = floatArrayOf(0f, 1f), y = floatArrayOf(0f, 0f))
        val pen = BrushSpec(sizePoints = 2.4f)
        assertEquals(LevelOfDetail.Detail.HAIRLINE, LevelOfDetail.detailInProgress(tap, pen, scale = 0.05f))
        assertEquals(LevelOfDetail.Detail.FULL, LevelOfDetail.detailInProgress(tap, pen, scale = 1f))
        // The gaps of a dashed line would be closed.
        val dashed = pen.copy(line = LinePattern(LineKind.DASHES, 60f, 60f))
        assertEquals(LevelOfDetail.Detail.FULL, LevelOfDetail.detailInProgress(tap, dashed, scale = 0.5f))
    }
}
