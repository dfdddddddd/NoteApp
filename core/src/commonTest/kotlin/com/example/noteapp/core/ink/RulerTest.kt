package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RulerTest {

    private val horizontal = RulerState(
        visible = true,
        centreX = 300f,
        centreY = 200f,
        angleDegrees = 0f,
        lengthPoints = 400f,
    )

    @Test
    fun theEdgeRunsThroughItsCentreAtItsAngle() {
        assertEquals(100f, horizontal.startPoint.x, absoluteTolerance = 0.01f)
        assertEquals(500f, horizontal.endPoint.x, absoluteTolerance = 0.01f)
        assertEquals(200f, horizontal.startPoint.y, absoluteTolerance = 0.01f)

        val diagonal = horizontal.rotatedTo(90f)
        assertEquals(300f, diagonal.startPoint.x, absoluteTolerance = 0.01f)
        assertEquals(0f, diagonal.startPoint.y, absoluteTolerance = 0.01f)
    }

    @Test
    fun distanceIsMeasuredPerpendicularToTheEdge() {
        assertEquals(0f, horizontal.distanceTo(300f, 200f), absoluteTolerance = 0.01f)
        assertEquals(30f, horizontal.distanceTo(350f, 230f), absoluteTolerance = 0.01f)
        // Opposite sides have opposite signs, which is what a renderer needs to shade the edge.
        assertTrue(horizontal.signedDistanceTo(300f, 230f) > 0f)
        assertTrue(horizontal.signedDistanceTo(300f, 170f) < 0f)
    }

    /**
     * The rule that makes a ruler a ruler and not a mode: it only does anything when the pen is
     * against its edge. The rest of the page stays free to write on.
     */
    @Test
    fun onlyAPenAgainstTheEdgeIsCaught() {
        assertTrue(horizontal.catches(300f, 205f), "resting on the edge")
        assertFalse(horizontal.catches(300f, 260f), "well below the edge")
    }

    /** A ruler stops at its ends. Writing past the end of it must not snap. */
    @Test
    fun writingPastTheEndOfTheRulerIsNotCaught() {
        assertFalse(horizontal.catches(900f, 200f))
        assertTrue(horizontal.catches(495f, 200f), "just inside the end")
    }

    @Test
    fun anInvisibleRulerCatchesNothing() {
        assertFalse(horizontal.copy(visible = false).catches(300f, 200f))
    }

    @Test
    fun projectionLandsOnTheEdgeAndStopsAtItsEnds() {
        val onEdge = horizontal.project(350f, 400f)
        assertEquals(350f, onEdge.x, absoluteTolerance = 0.01f)
        assertEquals(200f, onEdge.y, absoluteTolerance = 0.01f)

        val pastTheEnd = horizontal.project(900f, 400f)
        assertEquals(500f, pastTheEnd.x, absoluteTolerance = 0.01f)
        assertEquals(200f, pastTheEnd.y, absoluteTolerance = 0.01f)
    }

    @Test
    fun theRulerSettlesOntoFifteenDegreeDetents() {
        assertEquals(
            45f,
            horizontal.rotatedTo(43f).withAngleSnapped().angleDegrees,
            absoluteTolerance = 0.01f,
        )
        // Eight degrees from both 0 and 15: left where it was put.
        assertEquals(
            8f,
            horizontal.rotatedTo(8f).withAngleSnapped().angleDegrees,
            absoluteTolerance = 0.01f,
        )
        assertTrue(horizontal.rotatedTo(30f).isOnDetent())
        assertFalse(horizontal.rotatedTo(37f).isOnDetent())
    }

    @Test
    fun theProtractorReadsAnglesAnticlockwiseFromEast() {
        // Screen y runs downwards, so a ruler tilted "up" by 30 degrees is -30 in screen terms.
        assertEquals(30f, horizontal.rotatedTo(-30f).bearingDegrees, absoluteTolerance = 0.01f)
        assertEquals(0f, horizontal.bearingDegrees, absoluteTolerance = 0.01f)
        assertEquals(315f, horizontal.rotatedTo(45f).bearingDegrees, absoluteTolerance = 0.01f)
    }

    @Test
    fun angleIsAlwaysKeptInRange() {
        assertTrue(abs(horizontal.rotatedBy(400f).angleDegrees) <= 180f)
        assertTrue(abs(horizontal.rotatedBy(-400f).angleDegrees) <= 180f)
    }

    /** Two-finger rotation is reported as a delta, so a long gesture cannot drift. */
    @Test
    fun twoFingerRotationIsTheChangeInTheAngleBetweenTheFingers() {
        val rotation = RulerState.rotationBetween(
            fromX1 = 0f, fromY1 = 0f, fromX2 = 100f, fromY2 = 0f,
            toX1 = 0f, toY1 = 0f, toX2 = 0f, toY2 = 100f,
        )
        assertEquals(90f, rotation, absoluteTolerance = 0.01f)
    }

    @Test
    fun placingTheRulerShowsItAndBoundsItsLength() {
        val placed = RulerState().placedIn(200f, 300f, acrossPoints = 10_000f)
        assertTrue(placed.visible)
        assertEquals(200f, placed.centreX)
        assertEquals(RulerState.MAX_LENGTH_POINTS, placed.lengthPoints)
    }

    @Test
    fun aRulerThatIsNotInViewIsBroughtToTheMiddleOfIt() {
        val view = RectPt(-2f, -2f, 300f, 400f)
        val never = RulerState(visible = true).broughtInto(view)
        assertEquals(149f, never.centreX)
        assertEquals(199f, never.centreY)

        val left = RulerState(visible = true, centreX = 90f, centreY = 120f, angleDegrees = 30f)
        assertEquals(left, left.broughtInto(view))
        val furtherDown = left.broughtInto(view.movedBy(0f, 2_000f))
        assertEquals(2_199f, furtherDown.centreY)
        assertEquals(30f, furtherDown.angleDegrees)
    }

    /**
     * A stroke is caught by the ruler once, when it begins. Re-deciding per sample would make a
     * line snap in and out along its length as the hand drifted.
     */
    @Test
    fun aGuideHoldsEverySampleToTheEdgeOnceEngaged() {
        val guide = RulerGuide(horizontal)
        assertTrue(guide.engagedAt(300f, 204f))

        val wandered = guide.hold(InkSample(x = 380f, y = 260f, pressure = 0.5f))
        assertEquals(380f, wandered.x, absoluteTolerance = 0.01f)
        assertEquals(200f, wandered.y, absoluteTolerance = 0.01f)
        assertEquals(0.5f, wandered.pressure)
    }

    /**
     * Picking the ruler up and drawing along it have to be different gestures, or one would
     * always be the other. The body is on the side the ink does not go.
     */
    @Test
    fun theBodyOfTheRulerIsGrabbableAndTheWorkingEdgeIsNot() {
        val depth = RulerState.DEPTH_POINTS
        // Below the edge is the slab: a finger there has hold of it.
        assertTrue(horizontal.grabs(300f, 200f + depth / 2f, depth))
        // Above the edge is the paper the ink lands on.
        assertFalse(horizontal.grabs(300f, 200f - 40f, depth))
        // Past the end, there is no ruler to hold.
        assertFalse(horizontal.grabs(900f, 200f + depth / 2f, depth))
        // And an invisible ruler cannot be picked up.
        assertFalse(horizontal.copy(visible = false).grabs(300f, 230f, depth))
    }

    @Test
    fun aStrokeStartedAwayFromTheEdgeIsNeverEngaged() {
        assertFalse(RulerGuide(horizontal).engagedAt(300f, 280f))
    }
}
