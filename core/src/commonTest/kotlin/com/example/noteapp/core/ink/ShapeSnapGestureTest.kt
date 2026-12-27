package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.tools.PointerIntent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hold-to-snap and the ruler, as gestures rather than as geometry.
 *
 * The recogniser itself is covered by [ShapeSnapperTest]; what is tested here is *when* it fires
 * and what the user sees while it does. Both are easy to get wrong in ways a geometry test cannot
 * see: a snap that only appears after the pen lifts, a snap that fires while the pen is still
 * moving, or a stroke that cannot be continued once it has snapped.
 */
class ShapeSnapGestureTest {

    private class Fixture(holdMillis: Long = 500L) {
        val clock = FakeClock()
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(23))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000003"), ACTOR_A, "Snap")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val session = InkSession(committer, cache, clock).apply {
            shapeSnapHoldMillis = holdMillis
        }
        val page: ObjectId get() = note.state.pages().single()
        val snapped = mutableListOf<SnapShape>()

        init {
            session.onSnapped = { snapped += it }
        }

        private var time = 1_000L

        fun begin(x: Float, y: Float): Boolean = session.begin(
            page,
            PointerIntent.Draw(BrushSpec.DEFAULT_BALLPOINT),
            InkSample(x = x, y = y, pressure = 0.5f, timeMillis = time),
        )

        /** Moves the pen, advancing the clock as a digitiser would. */
        fun move(x: Float, y: Float, afterMillis: Long = 8L) {
            time += afterMillis
            session.extend(InkSample(x = x, y = y, pressure = 0.5f, timeMillis = time))
        }

        /** Holds the pen still for [millis], in the small steps a real digitiser reports. */
        fun hold(x: Float, y: Float, millis: Long) {
            var remaining = millis
            while (remaining > 0) {
                val step = minOf(16L, remaining)
                move(x, y, step)
                remaining -= step
            }
        }

        /**
         * Holds the pen the way a hand does: jittering, and drifting slowly off the mark.
         *
         * The ordinary [hold] reports the identical coordinate every frame, which no digitiser
         * has ever done. This is the gesture a device actually produces, and it is the one the
         * old single-radius rule could not survive.
         */
        fun holdAsAHandDoes(x: Float, y: Float, millis: Long, driftPoints: Float = 4f) {
            var remaining = millis
            var step = 0
            val steps = (millis / 16L).coerceAtLeast(1L).toFloat()
            while (remaining > 0) {
                val slice = minOf(16L, remaining)
                val progress = step / steps
                val jitterX = if (step % 2 == 0) 0.7f else -0.6f
                val jitterY = if (step % 3 == 0) -0.8f else 0.5f
                move(
                    x + driftPoints * progress + jitterX,
                    y + driftPoints * 0.5f * progress + jitterY,
                    slice,
                )
                remaining -= slice
                step += 1
            }
        }

        fun end(x: Float, y: Float): ObjectId? {
            time += 8
            return session.end(InkSample(x = x, y = y, pressure = 0.5f, timeMillis = time))
        }

        fun snapSquare() {
            begin(0f, 0f)
            for (i in 1..20) move(i * 5f, 0f)
            for (i in 1..20) move(100f, i * 5f)
            for (i in 1..20) move(100f - i * 5f, 100f)
            for (i in 1..19) move(0f, 100f - i * 5f)
            hold(0f, 5f, 700L)
        }

        val box get() = session.liveStroke!!.bounds()

        /** Traces a wobbly circle, leaving the pen on its last point. */
        fun traceCircle(centreX: Float, centreY: Float, radius: Float) {
            val steps = 48
            begin(centreX + radius, centreY)
            for (index in 1..steps) {
                val angle = 2f * PI.toFloat() * index / steps
                val wobble = if (index % 2 == 0) 1.5f else -1.5f
                move(
                    centreX + cos(angle) * (radius + wobble),
                    centreY + sin(angle) * (radius + wobble),
                )
            }
        }
    }

    @Test
    fun holdingThePenStillSettlesTheStrokeIntoAShape() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        assertNull(fixture.session.snappedShape, "nothing should snap while the pen is moving")

        fixture.hold(420f, 300f, millis = 600L)

        assertEquals(SnapShape.CIRCLE, fixture.session.snappedShape)
        assertEquals(listOf(SnapShape.CIRCLE), fixture.snapped)
    }

    /**
     * The point of snapping on a hold rather than on a lift: the user sees the circle while the
     * pen is still down, so lifting it keeps what they can already see.
     */
    @Test
    fun theLivePreviewShowsTheShapeBeforeThePenLifts() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        val drawn = assertNotNull(fixture.session.liveStroke)
        fixture.hold(420f, 300f, millis = 600L)
        val shown = assertNotNull(fixture.session.liveStroke)

        assertTrue(shown.size != drawn.size, "the preview should be the shape, not the samples")
        // A snapped circle's samples all sit one radius from its centre.
        val centreX = shown.x.average().toFloat()
        val centreY = shown.y.average().toFloat()
        val radii = (0 until shown.size).map {
            val dx = shown.x[it] - centreX
            val dy = shown.y[it] - centreY
            kotlin.math.sqrt(dx * dx + dy * dy)
        }
        assertTrue(radii.max() - radii.min() < 2f, "preview is not a circle: ${radii.min()}..${radii.max()}")
    }

    @Test
    fun theSnappedShapeIsWhatGetsCommitted() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        fixture.hold(420f, 300f, millis = 600L)
        val strokeId = assertNotNull(fixture.end(420f, 300f))

        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        val centreX = committed.points.x.average().toFloat()
        val centreY = committed.points.y.average().toFloat()
        val radii = (0 until committed.points.size).map {
            val dx = committed.points.x[it] - centreX
            val dy = committed.points.y[it] - centreY
            kotlin.math.sqrt(dx * dx + dy * dy)
        }
        assertTrue(radii.max() - radii.min() < 2f, "a wobbly stroke was committed")
    }

    /**
     * A hand holding a pen is not a tripod: it jitters and it drifts.
     *
     * The device report behind this: the shape appears while the pen is held and then turns back
     * into the drawing. One radius served both "has the pen settled" and "has the pen moved on",
     * and at 1 mm an ordinary hand crossed it within a frame or two of settling - so the snap was
     * dropped as fast as it was found, and the stroke that got committed was the wobbly one.
     */
    @Test
    fun aShapeSurvivesAHandThatJittersAndDrifts() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        fixture.holdAsAHandDoes(420f, 300f, millis = 900L)

        assertEquals(SnapShape.CIRCLE, fixture.session.snappedShape, "the shape was shaken off")
        assertEquals(1, fixture.snapped.size, "and it should have settled exactly once")
    }

    /** And it is still the shape that gets committed when the pen lifts a little off the mark. */
    @Test
    fun liftingThePenAfterAJitteryHoldStillCommitsTheShape() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        fixture.holdAsAHandDoes(420f, 300f, millis = 900L)
        // A stylus almost always slides a little as it leaves the glass.
        val strokeId = assertNotNull(fixture.end(423f, 302f))

        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        val centreX = committed.points.x.average().toFloat()
        val centreY = committed.points.y.average().toFloat()
        val radii = (0 until committed.points.size).map {
            val dx = committed.points.x[it] - centreX
            val dy = committed.points.y[it] - centreY
            kotlin.math.sqrt(dx * dx + dy * dy)
        }
        assertTrue(radii.max() - radii.min() < 2f, "the wobbly stroke was committed: ${radii.min()}..${radii.max()}")
    }

    @Test
    fun aBriefPauseIsNotAHold() {
        val fixture = Fixture(holdMillis = 500L)
        fixture.traceCircle(300f, 300f, 120f)
        fixture.hold(420f, 300f, millis = 200L)
        assertNull(fixture.session.snappedShape)
    }

    /**
     * A user who pauses and then carries on must not be stuck with the shape. Latching the snap
     * would be a worse failure than a snap that does not stick.
     */
    @Test
    fun movingAgainAfterASnapGoesBackToDrawing() {
        val fixture = Fixture()
        fixture.traceCircle(300f, 300f, 120f)
        fixture.hold(420f, 300f, millis = 600L)
        assertEquals(SnapShape.CIRCLE, fixture.session.snappedShape)

        // Far enough to be a deliberate movement rather than a hand wobbling: the escape radius
        // is what tells those two apart.
        fixture.move(600f, 500f)
        assertNull(fixture.session.snappedShape, "the stroke should be a stroke again")

        val strokeId = assertNotNull(fixture.end(620f, 520f))
        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        assertTrue(
            committed.bounds.right > 590f,
            "the samples drawn after the snap were lost: ${committed.bounds}",
        )
    }

    @Test
    fun snappingCanBeTurnedOff() {
        val fixture = Fixture(holdMillis = 0L)
        fixture.traceCircle(300f, 300f, 120f)
        fixture.hold(420f, 300f, millis = 2_000L)
        assertNull(fixture.session.snappedShape)
        assertTrue(fixture.snapped.isEmpty())
    }

    @Test
    fun aHeldStrokeThatIsNotAShapeStaysAStroke() {
        val fixture = Fixture()
        // An open squiggle the recogniser will not claim.
        fixture.begin(100f, 200f)
        for (index in 1..40) {
            val t = index / 6f
            fixture.move(100f + index * 6f, 200f + sin(t) * 30f + cos(t * 1.7f) * 12f)
        }
        fixture.hold(340f, 200f, millis = 900L)

        assertNull(fixture.session.snappedShape)
        assertTrue(fixture.snapped.isEmpty())
    }

    // ----------------------------------------------------------------- the ruler

    @Test
    fun aStrokeStartedAgainstTheRulerIsHeldToIt() {
        val fixture = Fixture()
        fixture.session.ruler = RulerState(
            visible = true,
            centreX = 300f,
            centreY = 200f,
            angleDegrees = 0f,
            lengthPoints = 500f,
        )

        assertTrue(fixture.begin(100f, 204f))
        assertTrue(fixture.session.isOnRuler)
        fixture.move(200f, 260f)
        fixture.move(300f, 300f)
        val strokeId = assertNotNull(fixture.end(400f, 340f))

        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        // Dead straight along the edge, however far the hand wandered.
        for (index in 0 until committed.points.size) {
            assertEquals(
                200f,
                committed.points.y[index],
                absoluteTolerance = 0.01f,
                message = "sample $index left the edge",
            )
        }
        assertTrue(committed.points.x.last() > 390f, "the stroke should run along the edge")
    }

    @Test
    fun aStrokeStartedAwayFromTheRulerIsFree() {
        val fixture = Fixture()
        fixture.session.ruler = RulerState(
            visible = true,
            centreX = 300f,
            centreY = 200f,
            lengthPoints = 500f,
        )

        assertTrue(fixture.begin(100f, 400f))
        assertFalse(fixture.session.isOnRuler)
        fixture.move(200f, 420f)
        val strokeId = assertNotNull(fixture.end(300f, 450f))

        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        assertTrue(
            abs(committed.points.y.last() - 450f) < 1f,
            "the stroke should have gone where the pen went",
        )
    }

    @Test
    fun aStrokeOnTheRulerStopsAtItsEnd() {
        val fixture = Fixture()
        fixture.session.ruler = RulerState(
            visible = true,
            centreX = 300f,
            centreY = 200f,
            angleDegrees = 0f,
            lengthPoints = 200f,
        )

        fixture.begin(250f, 202f)
        fixture.move(350f, 202f)
        val strokeId = assertNotNull(fixture.end(900f, 202f))

        val committed = assertNotNull(fixture.cache.get(fixture.page, strokeId))
        assertEquals(400f, committed.points.x.max(), absoluteTolerance = 0.5f)
    }

    /** A stroke already held to the edge is straight by construction; re-recognising it could
     * only turn it into something else. */
    @Test
    fun aStrokeOnTheRulerIsNotAlsoShapeSnapped() {
        val fixture = Fixture()
        fixture.session.ruler = RulerState(
            visible = true,
            centreX = 300f,
            centreY = 200f,
            lengthPoints = 500f,
        )
        fixture.begin(100f, 202f)
        fixture.move(300f, 202f)
        fixture.hold(400f, 202f, millis = 900L)

        assertNull(fixture.session.snappedShape)
    }

    @Test
    fun anInvisibleRulerChangesNothing() {
        val fixture = Fixture()
        fixture.session.ruler = RulerState(visible = false, centreX = 300f, centreY = 200f)
        fixture.begin(300f, 200f)
        assertFalse(fixture.session.isOnRuler)
    }

    // ------------------------------------------------- resizing and turning before the pen lifts

    @Test
    fun movingAwayFromTheMiddleMakesTheShapeBiggerAndLiftingKeepsIt() {
        val fixture = Fixture()
        fixture.session.shapeAdjust = true
        fixture.snapSquare()
        assertEquals(SnapShape.RECTANGLE, fixture.session.snappedShape)
        assertFalse(fixture.session.isAdjustingShape)
        val before = fixture.box

        // Straight out from the middle, through the corner the pen is on.
        fixture.move(-10f, -5f)
        val started = fixture.box
        assertEquals(before.width, started.width, 1f, "it jumped as it started")
        fixture.move(-60f, -55f)
        val after = fixture.box
        assertTrue(fixture.session.isAdjustingShape)
        assertTrue(after.width > before.width * 1.5f && after.height > before.height * 1.5f, "$before -> $after")
        assertEquals(before.left + before.right, after.left + after.right, 2f, "the middle moved")

        fixture.move(30f, 35f)
        assertTrue(fixture.box.width < before.width * 0.7f, "it does not get smaller again")

        val shown = fixture.box
        val id = assertNotNull(fixture.end(30f, 35f))
        val kept = fixture.cache.get(fixture.page, id)!!.points.bounds()
        assertEquals(shown.width, kept.width, 0.1f)
        assertEquals(1, fixture.snapped.size)
    }

    @Test
    fun movingToTheSideTurnsTheShapeInEvenSteps() {
        val fixture = Fixture()
        fixture.session.shapeAdjust = true
        fixture.snapSquare()
        val before = fixture.box
        // From the top left corner round to the middle of the top: an eighth of a turn, at one distance.
        val radius = 70.7f
        for (i in 0..10) {
            val angle = (-135f + 4.4f * i + 1.6f) * PI.toFloat() / 180f
            fixture.move(50f + cos(angle) * radius, 50f + sin(angle) * radius)
        }
        val after = fixture.box
        // A square stood on its corner is as wide as its diagonal.
        assertEquals(before.width * 1.414f, after.width, before.width * 0.12f)
        assertEquals(before.left + before.right, after.left + after.right, 3f)
    }

    @Test
    fun aLineIsStretchedToThePenAndItsStartStays() {
        val fixture = Fixture()
        fixture.session.shapeAdjust = true
        fixture.begin(100f, 100f)
        for (i in 1..20) fixture.move(100f + i * 5f, 100f + (i % 2) * 0.6f)
        fixture.hold(200f, 100f, 700L)
        assertEquals(SnapShape.LINE, fixture.session.snappedShape)
        fixture.move(180f, 260f)
        val line = fixture.session.liveStroke!!
        assertEquals(100f, line.x[0], 1f)
        assertEquals(100f, line.y[0], 1f)
        assertTrue(abs(line.x[line.size - 1] - 180f) < 8f && abs(line.y[line.size - 1] - 260f) < 8f, "the end is not at the pen")
    }

    @Test
    fun aHandThatDriftsWhileHoldingDoesNotSpoilTheShape() {
        val fixture = Fixture()
        fixture.session.shapeAdjust = true
        fixture.snapSquare()
        val before = fixture.box
        fixture.holdAsAHandDoes(0f, 5f, 400L)
        assertFalse(fixture.session.isAdjustingShape)
        assertEquals(before, fixture.box)
        // Further than the escape radius: the shape is not taken away, as it is without the setting.
        fixture.move(-40f, -40f)
        assertEquals(SnapShape.RECTANGLE, fixture.session.snappedShape)
    }

    @Test
    fun withoutTheSettingMovingOnGoesBackToTheDrawing() {
        val fixture = Fixture()
        fixture.snapSquare()
        fixture.move(-60f, -55f)
        assertNull(fixture.session.snappedShape)
        assertFalse(fixture.session.isAdjustingShape)
    }

    @Test
    fun aShapeCannotBeShrunkToNothing() {
        val fixture = Fixture()
        fixture.session.shapeAdjust = true
        fixture.snapSquare()
        fixture.move(-10f, -5f)
        fixture.move(50f, 50f)
        assertTrue(fixture.box.width > 5f)
    }
}
