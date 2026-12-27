package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.format.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeTransformTest {

    private fun points(vararg coordinates: Pair<Float, Float>) = StrokePoints(
        x = coordinates.map { it.first }.toFloatArray(),
        y = coordinates.map { it.second }.toFloatArray(),
        pressure = FloatArray(coordinates.size) { 0.4f },
        timeOffsetsMillis = IntArray(coordinates.size) { it * 8 },
        startTimeMillis = 99L,
    )

    @Test
    fun translationMovesEverySample() {
        val moved = StrokeTransform.translate(10f, -5f).apply(points(0f to 0f, 100f to 50f))

        assertEquals(10f, moved.x[0])
        assertEquals(-5f, moved.y[0])
        assertEquals(110f, moved.x[1])
        assertEquals(45f, moved.y[1])
    }

    /** Pressure, tilt and timing are not geometry and must survive untouched. */
    @Test
    fun theOtherChannelsAreCarriedThrough() {
        val original = points(0f to 0f, 10f to 10f)
        val moved = StrokeTransform.rotateAbout(0f, 0f, 37f).apply(original)

        assertEquals(original.pressure?.toList(), moved.pressure?.toList())
        assertEquals(original.timeOffsetsMillis?.toList(), moved.timeOffsetsMillis?.toList())
        assertEquals(99L, moved.startTimeMillis)
    }

    @Test
    fun scalingAboutAPointLeavesThatPointAlone() {
        val transform = StrokeTransform.scaleAbout(50f, 50f, 2f)
        assertEquals(50f, transform.mapX(50f, 50f), absoluteTolerance = 0.001f)
        assertEquals(50f, transform.mapY(50f, 50f), absoluteTolerance = 0.001f)
        assertEquals(150f, transform.mapX(100f, 100f), absoluteTolerance = 0.001f)
    }

    @Test
    fun rotatingAboutAPointLeavesThatPointAlone() {
        val transform = StrokeTransform.rotateAbout(100f, 100f, 90f)
        assertEquals(100f, transform.mapX(100f, 100f), absoluteTolerance = 0.001f)
        assertEquals(100f, transform.mapY(100f, 100f), absoluteTolerance = 0.001f)
        // A point 50 to the right turns 50 below, in screen coordinates.
        assertEquals(100f, transform.mapX(150f, 100f), absoluteTolerance = 0.001f)
        assertEquals(150f, transform.mapY(150f, 100f), absoluteTolerance = 0.001f)
    }

    /**
     * Composition order is the whole correctness question for transforms: a drag after a rotate
     * has to behave like a drag after a rotate, not like a drag of the original.
     */
    @Test
    fun compositionAppliesThisThenTheNext() {
        val rotateThenMove = StrokeTransform.rotateAbout(0f, 0f, 90f)
            .then(StrokeTransform.translate(10f, 0f))

        // (100, 0) rotates to (0, 100), then moves to (10, 100).
        assertEquals(10f, rotateThenMove.mapX(100f, 0f), absoluteTolerance = 0.001f)
        assertEquals(100f, rotateThenMove.mapY(100f, 0f), absoluteTolerance = 0.001f)
    }

    @Test
    fun theInverseUndoesTheTransform() {
        val transform = StrokeTransform.rotateAbout(30f, 40f, 33f)
            .then(StrokeTransform.scaleAbout(10f, 10f, 1.7f, 0.6f))
        val inverse = assertNotNull(transform.inverse())
        val round = transform.then(inverse)

        assertEquals(1f, round.a, absoluteTolerance = 0.001f)
        assertEquals(0f, round.b, absoluteTolerance = 0.001f)
        assertEquals(0f, round.c, absoluteTolerance = 0.001f)
        assertEquals(1f, round.d, absoluteTolerance = 0.001f)
        assertEquals(0f, round.tx, absoluteTolerance = 0.01f)
        assertEquals(0f, round.ty, absoluteTolerance = 0.01f)
    }

    @Test
    fun aCollapsedTransformHasNoInverse() {
        assertNull(StrokeTransform.scaleAbout(0f, 0f, 0f, 1f).inverse())
    }

    /**
     * A resized block of handwriting has to look like the same pen. The geometric mean is the only
     * sensible single answer when the two axes scale differently.
     */
    @Test
    fun widthScalesWithTheSquareRootOfTheAreaChange() {
        assertEquals(1f, StrokeTransform.IDENTITY.widthScale, absoluteTolerance = 0.001f)
        assertEquals(
            2f,
            StrokeTransform.scaleAbout(0f, 0f, 2f, 2f).widthScale,
            absoluteTolerance = 0.001f,
        )
        assertEquals(
            2f,
            StrokeTransform.scaleAbout(0f, 0f, 4f, 1f).widthScale,
            absoluteTolerance = 0.001f,
        )
        // Rotation does not change area, so it must not change the line weight either.
        assertEquals(
            1f,
            StrokeTransform.rotateAbout(5f, 5f, 41f).widthScale,
            absoluteTolerance = 0.001f,
        )
    }

    /** A selection squashed flat must still leave a visible hairline to undo. */
    @Test
    fun widthNeverReachesZero() {
        val flattened = StrokeTransform.scaleAbout(0f, 0f, 1f, 0.0000001f)
        assertTrue(flattened.widthScale >= StrokeTransform.MIN_WIDTH_SCALE)
    }

    @Test
    fun rectangleBoundsCoverAllFourRotatedCorners() {
        val square = RectPt(0f, 0f, 10f, 10f)
        val turned = StrokeTransform.rotateAbout(5f, 5f, 45f).apply(square)

        val diagonal = 10f * 1.41421f
        assertEquals(diagonal, turned.width, absoluteTolerance = 0.05f)
        assertEquals(diagonal, turned.height, absoluteTolerance = 0.05f)
    }

    /** What a resize handle produces: the bounds before the drag, and where they were dragged to. */
    @Test
    fun betweenTwoRectanglesMapsOneOntoTheOther() {
        val from = RectPt(10f, 20f, 110f, 70f)
        val to = RectPt(0f, 0f, 200f, 200f)
        val transform = StrokeTransform.between(from, to)

        assertEquals(to.left, transform.mapX(from.left, from.top), absoluteTolerance = 0.001f)
        assertEquals(to.top, transform.mapY(from.left, from.top), absoluteTolerance = 0.001f)
        assertEquals(to.right, transform.mapX(from.right, from.bottom), absoluteTolerance = 0.001f)
        assertEquals(to.bottom, transform.mapY(from.right, from.bottom), absoluteTolerance = 0.001f)
    }

    @Test
    fun theIdentityTransformIsFreeAndChangesNothing() {
        val original = points(1f to 2f, 3f to 4f)
        assertTrue(StrokeTransform.IDENTITY.isIdentity)
        assertTrue(StrokeTransform.IDENTITY.apply(original) === original)
    }
}
