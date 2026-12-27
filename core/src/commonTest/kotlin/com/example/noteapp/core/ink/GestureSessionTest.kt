package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.PointerIntent
import kotlin.math.hypot
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Scribbling and double-tapping, as the session sees them.
 *
 * What is *under* the gesture - handwriting, typed text - is decided by whoever sets the callback,
 * so these use a fake one and ask what the session did: whether it called, what it said, and above
 * all what it left in the note. Two things are worth pinning hardest. A scribble that was acted on
 * must not stay behind as a mark. And two dots written close together and quickly - an ellipsis -
 * must still be two dots when double-tap is on.
 */
class GestureSessionTest {

    private class Fixture {
        val clock = FakeClock()
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(41))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000007"), ACTOR_A, "Gestures")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val session = InkSession(committer, cache, clock)
        val page: ObjectId get() = note.state.pages().single()

        val scribbles = mutableListOf<ScribbleGesture>()
        val doubleTaps = mutableListOf<PenDoubleTap>()
        var scribbleHandled = true
        var doubleTapHandled = true

        init {
            session.onScribble = { scribbles += it; scribbleHandled }
            session.onPenDoubleTap = { doubleTaps += it; doubleTapHandled }
        }

        private var time = 1_000L

        val strokeCount: Int get() = cache.strokesInDrawOrder(page).size

        fun pause(millis: Long) {
            time += millis
        }

        private fun sample(x: Float, y: Float) = InkSample(x, y, pressure = 0.5f, timeMillis = time)

        /** Draws a polyline with the pen, a sample every ~1.2 points, ending where it ends. */
        fun draw(vararg vertices: Pair<Float, Float>, brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT) {
            session.begin(page, PointerIntent.Draw(brush), sample(vertices[0].first, vertices[0].second))
            for (index in 0 until vertices.size - 1) {
                val (x0, y0) = vertices[index]
                val (x1, y1) = vertices[index + 1]
                val steps = (hypot(x1 - x0, y1 - y0) / 1.2f).toInt().coerceAtLeast(1)
                for (step in 1..steps) {
                    time += 4
                    val t = step.toFloat() / steps
                    session.extend(sample(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t))
                }
            }
            time += 4
            val last = vertices.last()
            session.end(sample(last.first, last.second))
        }

        /** A pen tap: down, a few milliseconds, up, in the same place. */
        fun tap(x: Float, y: Float) {
            session.begin(page, PointerIntent.Draw(BrushSpec.DEFAULT_BALLPOINT), sample(x, y))
            time += 40
            session.end(sample(x, y))
        }

        /** A small, quick scribble: [width] points across, [legs] sweeps, working down 2 points each. */
        fun smallScribble(left: Float, top: Float, width: Float = 20f, legs: Int = 5) = draw(
            *(0..legs).map { leg ->
                (if (leg % 2 == 0) left else left + width) to top + leg * 2f
            }.toTypedArray(),
        )

        /** A tap with the eraser on: the same touch, but an erase and not a stroke. */
        fun eraseTap(x: Float, y: Float) {
            session.begin(page, PointerIntent.Erase(EraserSettings()), sample(x, y))
            time += 40
            session.end(sample(x, y))
        }

        /** A scribble across 70 points of width, six sweeps, working down. */
        fun scribble(left: Float = 100f, top: Float = 200f) = draw(
            *(0..6).map { leg ->
                (if (leg % 2 == 0) left else left + 70f) to top + leg * 3f
            }.toTypedArray(),
        )
    }

    // ------------------------------------------------------------------ scribble

    @Test
    fun withScribbleOffAScribbleIsJustAStroke() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.OFF

        f.scribble()

        assertEquals(1, f.strokeCount)
        assertTrue(f.scribbles.isEmpty(), "the handler was asked about a gesture that is off")
    }

    /** The point of a scribble that strikes something out: the scrawl does not stay behind. */
    @Test
    fun aScribbleThatWasActedOnIsNotStored() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.REMOVE

        f.scribble()

        assertEquals(1, f.scribbles.size)
        assertEquals(0, f.strokeCount, "the scribble stayed behind as a mark")
    }

    @Test
    fun aScribbleNothingWasUnderIsKeptAsAnOrdinaryStroke() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.REMOVE
        f.scribbleHandled = false

        f.scribble()

        assertEquals(1, f.scribbles.size, "it should have been offered")
        assertEquals(1, f.strokeCount, "an unhandled scribble must not vanish")
    }

    @Test
    fun theHandlerIsToldWhatActionAndWhere() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.SELECT

        f.scribble(left = 100f, top = 200f)

        val gesture = f.scribbles.single()
        assertEquals(GestureAction.SELECT, gesture.action)
        assertEquals(f.page, gesture.pageId)
        assertEquals(100f, gesture.bounds.left, absoluteTolerance = 2f)
        assertEquals(170f, gesture.bounds.right, absoluteTolerance = 2f)
    }

    @Test
    fun theHandwritingUnderTheScribbleIsReported() {
        val f = Fixture()
        // A word written first, then scribbled out - with the scribble gesture still off for it.
        f.draw(110f to 205f, 130f to 210f, 150f to 206f, 165f to 209f)
        val word = f.cache.strokesInDrawOrder(f.page).single().id
        f.session.scribbleAction = GestureAction.REMOVE

        f.scribble(left = 100f, top = 200f)

        assertEquals(listOf(word), f.scribbles.single().coveredStrokeIds)
    }

    /** The case that must not fire: ordinary handwriting is full of small zigzags. */
    @Test
    fun handwritingIsNeverOfferedAsAScribble() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.REMOVE

        f.draw(*(0..10).map { (100f + it * 5f) to (if (it % 2 == 0) 200f else 190f) }.toTypedArray())

        assertTrue(f.scribbles.isEmpty(), "writing was taken for a scribble")
        assertEquals(1, f.strokeCount)
    }

    /** Scribbling with a highlighter is shading, and shading over text is marking it. */
    @Test
    fun aHighlighterScribbleIsNotAGesture() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.REMOVE

        f.draw(
            *(0..6).map { (if (it % 2 == 0) 100f else 170f) to (200f + it * 3f) }.toTypedArray(),
            brush = BrushSpec.DEFAULT_HIGHLIGHTER,
        )

        assertTrue(f.scribbles.isEmpty())
        assertEquals(1, f.strokeCount)
    }

    @Test
    fun aScribbleIsOneStrokeFewerNotAnUndoStep() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.SELECT
        val before = f.note.document.undoManager.undoDepth

        f.scribble()

        assertEquals(before, f.note.document.undoManager.undoDepth, "a consumed scribble wrote something")
    }

    // ------------------------------------------------------------------ two readings

    /**
     * A small quick scribble over a short word is erased - and over nothing it is not even offered.
     *
     * The same stroke, two answers. Over handwriting it needs little proof of its own, because a
     * zigzag lying on existing strokes is the user doing something to them; with nothing under it
     * the strict reading applies, and 14-point sweeps are below its 18-point line.
     */
    @Test
    fun aSmallScribbleOverAShortWordIsErased() {
        val f = Fixture()
        f.draw(100f to 205f, 114f to 207f) // a short word, 14 points across
        val word = f.cache.strokesInDrawOrder(f.page).single().id
        f.session.scribbleAction = GestureAction.REMOVE

        f.smallScribble(left = 99f, top = 200f, width = 14f)

        assertEquals(listOf(word), f.scribbles.single().coveredStrokeIds)
        assertEquals(1, f.strokeCount, "only the word should remain; the scribble is consumed")
    }

    @Test
    fun theSameSmallScribbleOverNothingIsJustAStroke() {
        val f = Fixture()
        f.session.scribbleAction = GestureAction.REMOVE

        f.smallScribble(left = 99f, top = 200f, width = 14f)

        assertTrue(f.scribbles.isEmpty(), "a small scribble with nothing under it was offered")
        assertEquals(1, f.strokeCount)
    }

    /** Three turns is enough over ink: back, forth, back. */
    @Test
    fun aThreeTurnScribbleOverHandwritingIsRecognised() {
        val f = Fixture()
        f.draw(100f to 205f, 150f to 207f)
        f.session.scribbleAction = GestureAction.REMOVE

        // Four sweeps, so three turns, 50 wide.
        f.draw(100f to 200f, 152f to 203f, 98f to 206f, 154f to 209f, 100f to 212f)

        assertEquals(1, f.scribbles.size)
    }

    /** Handwriting written *beside* handwriting is not a scribble, however zigzag it is. */
    @Test
    fun zigzagWritingBesideExistingStrokesIsNotAScribble() {
        val f = Fixture()
        f.draw(100f to 205f, 150f to 207f)
        f.session.scribbleAction = GestureAction.REMOVE

        // "mmmm" written to the right of the word: nowhere near covering it.
        f.draw(*(0..10).map { (200f + it * 5f) to (if (it % 2 == 0) 205f else 195f) }.toTypedArray())

        assertTrue(f.scribbles.isEmpty(), "writing beside a word was taken for a scribble")
        assertEquals(2, f.strokeCount)
    }

    // ------------------------------------------------------------------ pen double-tap

    @Test
    fun twoQuickTapsInOnePlaceAreADoubleTap() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.SELECT

        f.tap(300f, 300f)
        f.pause(120)
        f.tap(301f, 300f)

        val tap = f.doubleTaps.single()
        assertEquals(GestureAction.SELECT, tap.action)
        assertEquals(301f, tap.x, absoluteTolerance = 1f)
        assertEquals(0, f.strokeCount, "neither dot should be left on the page")
    }

    /**
     * Two dots with nothing under them are two dots.
     *
     * The first was committed before anything could know it was the first of two, so it is taken
     * back to ask - and has to be put back when the answer is no.
     */
    @Test
    fun aDoubleTapWithNothingUnderItLeavesBothDots() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE
        f.doubleTapHandled = false

        f.tap(300f, 300f)
        f.pause(120)
        f.tap(301f, 300f)

        assertEquals(1, f.doubleTaps.size, "it should have been offered")
        assertEquals(2, f.strokeCount, "a dot was lost")
    }

    /** An ellipsis is three dots written fast, close together - and must stay three dots. */
    @Test
    fun anEllipsisSurvivesDoubleTapBeingOn() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE
        f.doubleTapHandled = false

        f.tap(300f, 300f)
        f.pause(110)
        f.tap(306f, 300f)
        f.pause(110)
        f.tap(312f, 300f)

        assertEquals(3, f.strokeCount, "the dots of an ellipsis were taken for a gesture")
    }

    @Test
    fun tapsFurtherApartThanTheSlopAreTwoDots() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE

        f.tap(300f, 300f)
        f.pause(100)
        f.tap(340f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(2, f.strokeCount)
    }

    @Test
    fun tapsTooSlowlyApartAreTwoDots() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE

        f.tap(300f, 300f)
        f.pause(900)
        f.tap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(2, f.strokeCount)
    }

    @Test
    fun withDoubleTapOffTwoTapsAreTwoDots() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.OFF

        f.tap(300f, 300f)
        f.pause(100)
        f.tap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(2, f.strokeCount)
    }

    /** A stroke between the taps means they were not adjacent, and the first dot is not touched. */
    @Test
    fun aStrokeBetweenTheTapsBreaksTheDoubleTap() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE

        f.tap(300f, 300f)
        f.pause(60)
        f.draw(100f to 100f, 160f to 130f)
        f.pause(60)
        f.tap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(3, f.strokeCount)
    }

    /** A handled double-tap that does not itself edit must not leave a dot one Redo away. */
    @Test
    fun aHandledDoubleTapLeavesNothingToRedo() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.SELECT

        f.tap(300f, 300f)
        f.pause(100)
        f.tap(301f, 300f)

        assertFalse(f.note.document.undoManager.canRedo, "Redo would bring the dot back")
    }

    @Test
    fun aDotThatIsNotATapIsNeverRememberedAsOne() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.REMOVE

        // A short stroke, not a tap: it moves 20 points.
        f.draw(300f to 300f, 320f to 300f)
        f.pause(80)
        f.tap(321f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(2, f.strokeCount)
    }

    @Test
    fun aPenGestureNeverTouchesTheNoteWhenBothAreOff() {
        val f = Fixture()

        f.scribble()
        f.tap(300f, 300f)
        f.pause(100)
        f.tap(301f, 300f)

        assertEquals(3, f.strokeCount)
        assertNotNull(f.cache.strokesInDrawOrder(f.page).firstOrNull())
    }

    // ------------------------------------------------------------------ the eraser's double-tap

    /**
     * The reported bug: the double-tap switched *to* the eraser and could not switch back.
     *
     * With the eraser on, a touch is an erase and never reaches the pen's tap logic, so nothing was
     * watching for a second tap.
     */
    @Test
    fun twoQuickEraserTapsAreADoubleTapToo() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER

        f.eraseTap(300f, 300f)
        f.pause(120)
        f.eraseTap(301f, 300f)

        assertEquals(GestureAction.TOGGLE_ERASER, f.doubleTaps.single().action)
    }

    /** The first tap erased the stroke under it; a double-tap must not leave it erased. */
    @Test
    fun theStrokeTheFirstEraserTapErasedIsPutBack() {
        val f = Fixture()
        f.draw(290f to 300f, 310f to 300f) // a stroke under the taps
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER

        f.eraseTap(300f, 300f)
        assertEquals(0, f.strokeCount, "the first tap should have erased it")
        f.pause(120)
        f.eraseTap(301f, 300f)

        assertEquals(1, f.strokeCount, "switching tools took a stroke with it")
    }

    /**
     * An eraser tap over empty paper erases nothing, so there is nothing to take back.
     *
     * Undoing *then* would reverse whatever the user did before - here, a stroke drawn a moment ago
     * somewhere else. This is the case that makes retracting unconditionally wrong.
     */
    @Test
    fun aDoubleTapOnEmptyPaperDoesNotUndoAnUnrelatedStroke() {
        val f = Fixture()
        f.draw(100f to 100f, 160f to 130f) // an earlier stroke, far from the taps
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER
        f.pause(500)

        f.eraseTap(400f, 400f)
        f.pause(120)
        f.eraseTap(401f, 400f)

        assertEquals(1, f.doubleTaps.size)
        assertEquals(1, f.strokeCount, "the earlier stroke was undone by the double-tap")
    }

    /** The redo stack is the user's; cleared only when the double-tap took something from it. */
    @Test
    fun aDoubleTapOnEmptyPaperLeavesTheRedoStackAlone() {
        val f = Fixture()
        f.draw(100f to 100f, 160f to 130f)
        f.note.document.undo() // leaves one thing to redo
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER
        f.pause(500)

        f.eraseTap(400f, 400f)
        f.pause(120)
        f.eraseTap(401f, 400f)

        assertTrue(f.note.document.undoManager.canRedo, "the user's redo history was dropped")
    }

    /** With the eraser in the hand, only toggling means anything: other actions stay erases. */
    @Test
    fun eraserTapsAreJustErasesWhenTheActionIsNotToggle() {
        val f = Fixture()
        f.draw(290f to 300f, 310f to 300f)
        f.session.doubleTapAction = GestureAction.REMOVE

        f.eraseTap(300f, 300f)
        f.pause(100)
        f.eraseTap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(0, f.strokeCount, "the stroke should simply be erased")
    }

    @Test
    fun eraserTapsFarApartOrSlowAreNotADoubleTap() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER

        f.eraseTap(300f, 300f)
        f.pause(100)
        f.eraseTap(380f, 300f)
        f.pause(900)
        f.eraseTap(381f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
    }

    @Test
    fun anEraserSweepIsNeverATap() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER
        f.eraseTap(300f, 300f)
        f.pause(60)

        // A real sweep across the page, which must not be mistaken for the second tap.
        val sweep = PointerIntent.Erase(EraserSettings())
        f.session.begin(f.page, sweep, InkSample(301f, 300f, 0.5f, timeMillis = 5_000L))
        f.session.extend(InkSample(340f, 300f, 0.5f, timeMillis = 5_020L))
        f.session.extend(InkSample(380f, 300f, 0.5f, timeMillis = 5_040L))
        f.session.end(InkSample(420f, 300f, 0.5f, timeMillis = 5_060L))

        assertTrue(f.doubleTaps.isEmpty(), "a sweep was taken for a tap")
    }

    // ------------------------------------------------------------------ the distance slider

    /** The distance is a setting: taps 14 points apart are not a double-tap until it is widened. */
    @Test
    fun theDoubleTapDistanceIsConfigurable() {
        val narrow = Fixture()
        narrow.session.doubleTapAction = GestureAction.SELECT
        narrow.tap(300f, 300f)
        narrow.pause(100)
        narrow.tap(314f, 300f)
        assertTrue(narrow.doubleTaps.isEmpty(), "14 points apart at the default distance")

        val wide = Fixture()
        wide.session.doubleTapAction = GestureAction.SELECT
        wide.session.doubleTapSlopPoints = 20f
        wide.tap(300f, 300f)
        wide.pause(100)
        wide.tap(314f, 300f)
        assertEquals(1, wide.doubleTaps.size, "14 points apart should count when widened to 20")
    }

    @Test
    fun aNarrowerDistanceRefusesWhatTheDefaultAccepted() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.SELECT
        f.session.doubleTapSlopPoints = 2f

        f.tap(300f, 300f)
        f.pause(100)
        f.tap(305f, 300f) // 5 points: inside the default 8, outside 2

        assertTrue(f.doubleTaps.isEmpty())
    }

    // ------------------------------------------------------------------ the time slider

    /** Taps 500 ms apart are two dots at the default 350 ms, and a double-tap once it is widened. */
    @Test
    fun theTimeBetweenTapsIsConfigurable() {
        val slow = Fixture()
        slow.session.doubleTapAction = GestureAction.SELECT
        slow.tap(300f, 300f)
        slow.pause(500)
        slow.tap(301f, 300f)
        assertTrue(slow.doubleTaps.isEmpty(), "500 ms apart at the default window")
        assertEquals(2, slow.strokeCount)

        val patient = Fixture()
        patient.session.doubleTapAction = GestureAction.SELECT
        patient.session.doubleTapWindowMillis = 700L
        patient.tap(300f, 300f)
        patient.pause(500)
        patient.tap(301f, 300f)
        assertEquals(1, patient.doubleTaps.size, "500 ms apart should count at a 700 ms window")
    }

    @Test
    fun aShorterWindowRefusesWhatTheDefaultAccepted() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.SELECT
        f.session.doubleTapWindowMillis = 150L

        f.tap(300f, 300f)
        f.pause(250) // inside the default 350, outside 150
        f.tap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
        assertEquals(2, f.strokeCount, "two dots should stay two dots")
    }

    /** The eraser's double-tap shares the decision, so it shares the window. */
    @Test
    fun theEraserPathHonoursTheWindowToo() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER
        f.session.doubleTapWindowMillis = 700L

        f.eraseTap(300f, 300f)
        f.pause(500)
        f.eraseTap(301f, 300f)

        assertEquals(1, f.doubleTaps.size, "500 ms apart should count at a 700 ms window")
    }

    @Test
    fun theEraserPathRefusesWhatTheWindowExcludes() {
        val f = Fixture()
        f.session.doubleTapAction = GestureAction.TOGGLE_ERASER

        f.eraseTap(300f, 300f)
        f.pause(500)
        f.eraseTap(301f, 300f)

        assertTrue(f.doubleTaps.isEmpty())
    }
}

