package com.example.noteapp.ui.note.canvas

import com.example.noteapp.core.canvas.CanvasNavigation
import android.view.MotionEvent
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.FingerAction
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.ui.note.ink.Pointers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The input path, driven by real [MotionEvent]s on the JVM.
 *
 * ## Why these tests exist
 *
 * Every reported defect in milestone 2 except one lived in this layer, and this layer had no
 * tests: there is no device here, and the conclusion drawn at the time was that it could not be
 * tested. That was wrong. A pen that drew nothing, a pen that scrolled the page, a stroke
 * cancelled halfway - none of those were about pixels. They were decisions about pointer events,
 * and Robolectric gives real pointer events on the JVM.
 *
 * Each test below names the failure it would have caught.
 */
@RunWith(RobolectricTestRunner::class)
// A plain Application rather than the app's own: NoteAppApplication starts Koin in onCreate, and
// Robolectric creates it afresh per test, so the second test would fail on an already-started
// graph. These tests build their own ink stack and want no graph at all.
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class CanvasInputHandlerTest {

    private val stylus = MotionEvent.TOOL_TYPE_STYLUS
    private val finger = MotionEvent.TOOL_TYPE_FINGER
    /** `MotionEvent.TOOL_TYPE_PALM` is API 33 and is not in the test runtime's constants. */
    private val palm = 5

    // ----------------------------------------------------------------- drawing at all

    /** The pen draws at all, which it once did not. */
    /**
     * A mark carried off the sheet keeps every sample it was given.
     *
     * Drawing is now held to the paper, because a line crossing the gap onto the next page is
     * what was reported. Trimming the samples would have been the easier way to get there, and
     * the wrong one: the data is the thing this app must not lose, and widening the paper later
     * has to bring the rest of the mark back. So the clip is in the renderer and the stroke is
     * stored whole - which is what this pins down.
     */
    @Test
    fun aStrokeCarriedOffThePaperIsStillStoredInFull() {
        val fixture = CanvasInputFixture()
        val page = fixture.pageIds.first()
        val pageWidth = fixture.pageSize.widthPoints
        val (fromX, fromY) = fixture.screenOf(pageWidth - 40f, 100f)
        val (toX, toY) = fixture.screenOf(pageWidth + 160f, 100f)

        fixture.straightDrag(stylus, fromX, fromY, toX, toY)

        assertEquals(1, fixture.strokeCountOn(page))
        val stroke = fixture.cache.strokesInDrawOrder(page).single()
        assertTrue(
            stroke.bounds.right > pageWidth,
            "the part off the paper should still be stored, ended at ${stroke.bounds.right}",
        )
    }

    @Test
    fun aStylusDragDrawsAStrokeAndCommitsIt() {
        val fixture = CanvasInputFixture()

        val handled = fixture.straightDrag(stylus, 100f, 100f, 300f, 160f)

        assertTrue(handled, "the handler rejected the pen entirely")
        assertEquals(1, fixture.totalStrokes)
        assertEquals(1, fixture.strokeCountOn(fixture.pageIds.first()))
    }

    /**
     * "The pen also moves the page up and down, and when drawing any non-horizontal line the
     * drawn line disappears."
     *
     * The old editor had the pages in a scroll container that claimed the pointer past touch slop.
     * There is no scroll container now, and this is what says so.
     */
    @Test
    fun aVerticalStylusDragDrawsAndDoesNotMoveTheView() {
        val fixture = CanvasInputFixture()
        val before = fixture.viewport

        fixture.straightDrag(stylus, 200f, 100f, 205f, 900f)

        assertEquals(1, fixture.totalStrokes, "a vertical stroke was lost")
        assertEquals(before, fixture.viewport, "the pen panned the canvas")
    }

    @Test
    fun theStrokeGoesWhereThePenWent() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 120f, 140f, 320f, 140f)

        val stroke = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        // The viewport is 1:1 and the first page's origin is the canvas origin, so screen
        // pixels and page points coincide - which makes the expectation readable.
        assertEquals(120f, stroke.points.x.first(), absoluteTolerance = 2f)
        assertEquals(320f, stroke.points.x.last(), absoluteTolerance = 2f)
        assertTrue(abs(stroke.points.y.first() - 140f) < 2f)
    }

    /**
     * A pen stroke on the second page has to be stored in that page's coordinates.
     *
     * The bug this prevents is subtle and would be invisible until the note was reopened: a stroke
     * committed in canvas coordinates would appear a page further down every time it was drawn.
     */
    @Test
    fun aStrokeOnTheSecondPageIsStoredInThatPagesCoordinates() {
        val fixture = CanvasInputFixture(pageCount = 2)
        val second = fixture.layout.pages[1]
        val (screenX, screenY) = fixture.screenOf(60f, second.originY + 50f)

        fixture.straightDrag(stylus, screenX, screenY, screenX + 150f, screenY)

        assertEquals(0, fixture.strokeCountOn(fixture.pageIds[0]))
        assertEquals(1, fixture.strokeCountOn(fixture.pageIds[1]))
        val stroke = fixture.cache.strokesInDrawOrder(fixture.pageIds[1]).single()
        assertEquals(50f, stroke.points.y.first(), absoluteTolerance = 2f)
    }

    /**
     * The stale-layout bug: the handler must see the page list as it is now, not as it was when
     * the handler was built. A page added mid-session moves every page after it.
     */
    @Test
    fun aPageAddedAfterTheHandlerWasBuiltIsStillWritableOn() {
        val fixture = CanvasInputFixture(pageCount = 1)
        fixture.note.document.addPage()
        fixture.rebuildLayout()

        val second = fixture.layout.pages[1]
        val (screenX, screenY) = fixture.screenOf(60f, second.originY + 40f)
        fixture.straightDrag(stylus, screenX, screenY, screenX + 120f, screenY)

        assertEquals(1, fixture.strokeCountOn(fixture.pageIds[1]))
    }

    @Test
    fun aPenFarFromAnyPaperDrawsNothing() {
        val fixture = CanvasInputFixture(pageCount = 1)
        val (screenX, screenY) = fixture.screenOf(60f, fixture.pageSize.heightPoints + 4_000f)

        fixture.straightDrag(stylus, screenX, screenY, screenX + 100f, screenY)

        assertEquals(0, fixture.totalStrokes)
    }

    // ----------------------------------------------------------------- palms and fingers

    /** The single most important rule in the input path: a hand resting on the page never marks. */
    @Test
    fun aFingerLandingWhileTheStylusWritesIsIgnoredAndTheStrokeSurvives() {
        val fixture = CanvasInputFixture()
        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 200f, 200f, stylus)),
        )
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(CanvasInputFixture.Pointer(0, 230f, 230f, stylus)),
        )

        // The hand comes down beside the pen.
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 230f, 230f, stylus),
                CanvasInputFixture.Pointer(1, 500f, 700f, finger),
            ),
            actionIndex = 1,
        )
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(
                CanvasInputFixture.Pointer(0, 260f, 260f, stylus),
                CanvasInputFixture.Pointer(1, 505f, 705f, finger),
            ),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_UP,
            listOf(
                CanvasInputFixture.Pointer(0, 260f, 260f, stylus),
                CanvasInputFixture.Pointer(1, 505f, 705f, finger),
            ),
            actionIndex = 1,
        )
        fixture.send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, 290f, 290f, stylus)),
        )

        assertEquals(1, fixture.totalStrokes, "the resting hand lost the stroke")
    }

    @Test
    fun aPalmIsSwallowedAndDrawsNothing() {
        val fixture = CanvasInputFixture()
        val handled = fixture.straightDrag(palm, 200f, 200f, 400f, 400f)

        assertTrue(handled, "a palm should be swallowed, not passed on")
        assertEquals(0, fixture.totalStrokes)
    }

    /**
     * Late palm rejection: the hand goes down *first* and then the pen starts writing. The stray
     * mark the hand had begun has to be thrown away, not committed beside the writing.
     */
    @Test
    fun aStylusArrivingAfterAFingerHasStartedDrawingDiscardsTheFingerStroke() {
        val fixture = CanvasInputFixture()
        // A device that has never seen a stylus lets a finger draw.
        fixture.controller.fingerAction = FingerAction.AUTO
        fixture.controller.stylusSeen = false

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 300f, 300f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(CanvasInputFixture.Pointer(0, 340f, 340f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 340f, 340f, finger),
                CanvasInputFixture.Pointer(1, 200f, 200f, stylus),
            ),
            actionIndex = 1,
        )

        assertFalse(
            fixture.controller.session.isActive,
            "the finger's stroke should have been abandoned",
        )
        assertEquals(0, fixture.totalStrokes)
    }

    @Test
    fun aFingerDrawsOnADeviceThatHasNeverSeenAStylus() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = false

        fixture.straightDrag(finger, 150f, 150f, 350f, 200f)

        assertEquals(1, fixture.totalStrokes)
    }

    @Test
    fun aFingerPansOnceAStylusHasBeenUsed() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true
        val before = fixture.viewport

        fixture.straightDrag(finger, 400f, 700f, 400f, 500f)

        assertEquals(0, fixture.totalStrokes, "a finger drew after the pen had been used")
        assertTrue(fixture.viewport != before, "the finger should have panned")
    }

    // ------------------------------------------------------------- the cover tape

    private fun taped(withText: Boolean = false) = CanvasInputFixture(withText = withText).apply {
        controller.stylusSeen = true
        committer.commitStroke(
            pageIds[0],
            com.example.noteapp.core.format.StrokePoints(floatArrayOf(150f, 350f), floatArrayOf(200f, 200f)),
            com.example.noteapp.core.tools.TapeSettings().brush.copy(sizePoints = 60f),
        )
        syncText()
    }

    /** At a point of the canvas and not of the screen: the first touch settles the view on the page. */
    private fun CanvasInputFixture.tap(tool: Int, canvasX: Float = 250f, canvasY: Float = 200f, millis: Long = 60) {
        val (x, y) = screenOf(canvasX, canvasY)
        send(MotionEvent.ACTION_DOWN, listOf(CanvasInputFixture.Pointer(0, x, y, tool)), afterMillis = 900)
        send(MotionEvent.ACTION_MOVE, listOf(CanvasInputFixture.Pointer(0, x + 2, y, tool)))
        send(MotionEvent.ACTION_UP, listOf(CanvasInputFixture.Pointer(0, x + 2, y, tool)), afterMillis = millis)
    }

    private val CanvasInputFixture.lifted get() = controller.session.tapes.lifted.isNotEmpty()

    @Test
    fun aTapLiftsATapeAndAnotherCoversItAgain() {
        val fixture = taped()
        fixture.tap(finger)
        assertTrue(fixture.lifted)
        fixture.tap(finger)
        assertFalse(fixture.lifted)
        // The pen lifts it too, and leaves no dot.
        fixture.tap(stylus)
        assertTrue(fixture.lifted)
        assertEquals(1, fixture.totalStrokes)
        // On a lifted one a pen writes.
        fixture.tap(stylus)
        assertTrue(fixture.lifted)
        assertEquals(2, fixture.totalStrokes)
    }

    @Test
    fun theToolsThatDoNotWriteCoverItAgain() {
        for (tool in listOf(Tool.Lasso, Tool.Tape(com.example.noteapp.core.tools.TapeSettings()))) {
            val fixture = taped()
            fixture.controller.tool = tool
            fixture.tap(stylus)
            assertTrue(fixture.lifted, "$tool")
            fixture.tap(stylus)
            assertFalse(fixture.lifted, "$tool")
            assertEquals(1, fixture.totalStrokes, "$tool left something")
            assertFalse(fixture.selection.isDrawingLasso)
        }
    }

    @Test
    fun aTapeBesideATapStaysAndADragOnOneIsADrag() {
        val fixture = taped()
        fixture.tap(finger, canvasY = 400f)
        assertFalse(fixture.lifted)
        val before = fixture.viewport
        val (x, y) = fixture.screenOf(250f, 200f)
        fixture.straightDrag(finger, x, y, x, y - 140f)
        assertFalse(fixture.lifted)
        assertTrue(fixture.viewport != before, "the page did not move")
    }

    @Test
    fun aPinchThatStartsOnATapeLeavesItAlone() {
        val fixture = taped()
        val both = listOf(CanvasInputFixture.Pointer(0, 250f, 200f, finger), CanvasInputFixture.Pointer(1, 400f, 200f, finger))
        fixture.send(MotionEvent.ACTION_DOWN, both.take(1))
        fixture.send(MotionEvent.ACTION_POINTER_DOWN, both, actionIndex = 1)
        fixture.send(MotionEvent.ACTION_POINTER_UP, both, actionIndex = 1)
        fixture.send(MotionEvent.ACTION_UP, both.take(1))
        assertFalse(fixture.lifted)
    }

    @Test
    fun theHandBesideThePenDoesNotKeepATapeDown() {
        val fixture = taped()
        val both = listOf(CanvasInputFixture.Pointer(0, 250f, 200f, stylus), CanvasInputFixture.Pointer(1, 400f, 500f, finger))
        fixture.send(MotionEvent.ACTION_DOWN, both.take(1))
        fixture.send(MotionEvent.ACTION_POINTER_DOWN, both, actionIndex = 1)
        fixture.send(MotionEvent.ACTION_POINTER_UP, both, actionIndex = 0)
        assertTrue(fixture.lifted)
        assertEquals(1, fixture.totalStrokes)
    }

    @Test
    fun theEraserTakesATapeInsteadOfLiftingIt() {
        val fixture = taped()
        fixture.controller.tool = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings())
        fixture.tap(stylus)
        assertFalse(fixture.lifted)
        assertEquals(0, fixture.totalStrokes)
    }

    @Test
    fun aTapeOverATextBoxIsLiftedBeforeTheBoxIsSelected() {
        val fixture = taped(withText = true)
        fixture.textController!!.addBoxAt(fixture.pageIds[0], 200f, 180f, fixture.layout)
        fixture.syncText()
        fixture.textController!!.clearObjectSelection()
        assertNotNull(fixture.textBinding!!.objectAt(fixture.pageIds[0], 250f, 200f), "the box is not under the tape")
        fixture.tap(finger)
        assertTrue(fixture.lifted)
        assertNull(fixture.textController!!.selectedObjectId)
    }

    // ------------------------------------------------------------- pulling past the end

    /**
     * Puts the view at the bottom of the note without spending a gesture on getting there.
     *
     * Through the clamp rather than by dragging, because a drag long enough to reach the end from
     * the top would itself be a pull past it - which is the behaviour under test.
     */
    private fun CanvasInputFixture.scrollToTheBottom() {
        controller.stylusSeen = true
        viewport = com.example.noteapp.core.canvas.CanvasNavigation.clamp(
            viewport.translatedBy(0f, -100_000f),
            layout,
            viewWidth,
            viewHeight,
        )
    }

    @Test
    fun pullingPastTheLastPageAsksForAnotherOne() {
        val fixture = CanvasInputFixture()
        fixture.scrollToTheBottom()
        assertEquals(0, fixture.pullsPastEnd, "arriving at the end is not a request")

        // One more drag, with nowhere left to go: all of it is refused, which is the ask.
        fixture.straightDrag(finger, 400f, 1_200f, 400f, 1_000f)

        assertEquals(1, fixture.pullsPastEnd)
    }

    /** However long the drag, it is one page: the second takes a second drag. */
    @Test
    fun aLongPullAddsOnePageNotSeveral() {
        val fixture = CanvasInputFixture()
        fixture.scrollToTheBottom()

        fixture.straightDrag(finger, 400f, 1_300f, 400f, 100f)

        assertEquals(1, fixture.pullsPastEnd)
    }

    /** Reading down the note, however far, never asks for a page. */
    @Test
    fun scrollingWithinTheNoteNeverAsks() {
        val fixture = CanvasInputFixture(pageCount = 4)
        fixture.controller.stylusSeen = true

        repeat(3) { fixture.straightDrag(finger, 400f, 900f, 400f, 700f) }

        assertEquals(0, fixture.pullsPastEnd)
    }

    /** Pulling the first page *down* is not a request for anything. */
    @Test
    fun pullingPastTheTopAsksForNothing() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true

        repeat(4) { fixture.straightDrag(finger, 400f, 200f, 400f, 1_200f) }

        assertEquals(0, fixture.pullsPastEnd)
    }

    /**
     * Two short tugs are not one long pull.
     *
     * The pull is released with the pointer, so a user who bumps the end of the note repeatedly
     * while reading does not accumulate a page out of several unrelated gestures.
     */
    @Test
    fun aPullIsOverWhenTheFingerLifts() {
        val fixture = CanvasInputFixture()
        fixture.scrollToTheBottom()

        // Each of these is shorter than the threshold on its own.
        repeat(3) { fixture.straightDrag(finger, 400f, 1_100f, 400f, 1_060f) }

        assertEquals(0, fixture.pullsPastEnd)
    }

    /**
     * A finger that has begun to draw and is joined by a second finger is a pinch, not a second
     * line - and the half-drawn stroke must be abandoned rather than left behind as a stray mark.
     */
    @Test
    fun aSecondFingerTurnsAFingerStrokeIntoAGestureAndLeavesNoMark() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = false

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 300f, 300f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(CanvasInputFixture.Pointer(0, 330f, 330f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 330f, 330f, finger),
                CanvasInputFixture.Pointer(1, 600f, 600f, finger),
            ),
            actionIndex = 1,
        )
        fixture.send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, 330f, 330f, finger)),
        )

        assertEquals(0, fixture.totalStrokes)
    }

    // ----------------------------------------------------------------- panning and zooming

    @Test
    fun twoFingersPinchToZoomAboutThePointBetweenThem() {
        val fixture = CanvasInputFixture()
        val startScale = fixture.viewport.scale

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 400f, 600f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 400f, 600f, finger),
                CanvasInputFixture.Pointer(1, 500f, 600f, finger),
            ),
            actionIndex = 1,
        )
        // Fingers move apart: the spread doubles.
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(
                CanvasInputFixture.Pointer(0, 350f, 600f, finger),
                CanvasInputFixture.Pointer(1, 550f, 600f, finger),
            ),
        )

        assertTrue(
            fixture.viewport.scale > startScale * 1.5f,
            "pinching apart should zoom in, scale went $startScale -> ${fixture.viewport.scale}",
        )
    }

    @Test
    fun zoomCannotLeaveTheModesLimits() {
        val fixture = CanvasInputFixture()
        fixture.viewport = Viewport(scale = 1f, limits = ZoomLimits.PAGES)

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 490f, 600f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 490f, 600f, finger),
                CanvasInputFixture.Pointer(1, 510f, 600f, finger),
            ),
            actionIndex = 1,
        )
        repeat(20) { step ->
            val spread = 20f + step * 60f
            fixture.send(
                MotionEvent.ACTION_MOVE,
                listOf(
                    CanvasInputFixture.Pointer(0, 500f - spread / 2f, 600f, finger),
                    CanvasInputFixture.Pointer(1, 500f + spread / 2f, 600f, finger),
                ),
            )
        }

        assertTrue(fixture.viewport.scale <= ZoomLimits.PAGES.max + 0.001f)
    }

    /** The spec's double-tap gesture. A stylus tap is a dot, so only a finger counts. */
    @Test
    fun aFingerDoubleTapAsksForAZoomReset() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true

        repeat(2) {
            fixture.send(
                MotionEvent.ACTION_DOWN,
                listOf(CanvasInputFixture.Pointer(0, 400f, 400f, finger)),
            )
            fixture.send(
                MotionEvent.ACTION_UP,
                listOf(CanvasInputFixture.Pointer(0, 400f, 400f, finger)),
                afterMillis = 40L,
            )
        }

        assertEquals(1, fixture.doubleTaps)
    }

    @Test
    fun twoAndThreeFingerTapsAreUndoAndRedo() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 400f, 400f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 400f, 400f, finger),
                CanvasInputFixture.Pointer(1, 450f, 400f, finger),
            ),
            actionIndex = 1,
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_UP,
            listOf(
                CanvasInputFixture.Pointer(0, 400f, 400f, finger),
                CanvasInputFixture.Pointer(1, 450f, 400f, finger),
            ),
            actionIndex = 1,
            afterMillis = 20L,
        )
        fixture.send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, 400f, 400f, finger)),
            afterMillis = 20L,
        )

        assertEquals(listOf(2), fixture.multiFingerTaps)
    }

    /** A pan travels, so it must never be mistaken for a tap. */
    @Test
    fun aTwoFingerPanIsNotATap() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true

        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 400f, 700f, finger)),
        )
        fixture.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, 400f, 700f, finger),
                CanvasInputFixture.Pointer(1, 500f, 700f, finger),
            ),
            actionIndex = 1,
        )
        repeat(6) { step ->
            fixture.send(
                MotionEvent.ACTION_MOVE,
                listOf(
                    CanvasInputFixture.Pointer(0, 400f, 700f - step * 30f, finger),
                    CanvasInputFixture.Pointer(1, 500f, 700f - step * 30f, finger),
                ),
            )
        }
        fixture.send(
            MotionEvent.ACTION_POINTER_UP,
            listOf(
                CanvasInputFixture.Pointer(0, 400f, 520f, finger),
                CanvasInputFixture.Pointer(1, 500f, 520f, finger),
            ),
            actionIndex = 1,
        )
        fixture.send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, 400f, 520f, finger)),
        )

        assertTrue(fixture.multiFingerTaps.isEmpty())
        assertEquals(0, fixture.doubleTaps)
    }

    // ----------------------------------------------------------------- selection

    @Test
    fun aLassoDragSelectsWhatItEncloses() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 100f, 100f, 260f, 100f)
        assertEquals(1, fixture.totalStrokes)

        fixture.controller.tool = Tool.Lasso
        // A loop round the stroke, drawn as a rough rectangle.
        fixture.drag(
            stylus,
            listOf(
                60f to 60f,
                300f to 60f,
                300f to 180f,
                60f to 180f,
                60f to 62f,
            ),
        )

        assertEquals(1, fixture.selection.count)
    }

    /**
     * A busy moment hands over many pen positions in one event. Read only for its newest one, the
     * loop went straight from corner to corner across the ink, and caught nothing.
     */
    @Test
    fun aLassoGoesThroughEveryPointThePenReported() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 200f, 200f, 300f, 200f)
        fixture.controller.tool = Tool.Lasso

        fun at(x: Float, y: Float) = listOf(CanvasInputFixture.Pointer(0, x, y, stylus))
        fixture.send(MotionEvent.ACTION_DOWN, at(150f, 150f))
        fixture.send(
            MotionEvent.ACTION_MOVE,
            at(150f, 250f),
            bundled = listOf(250f to 150f, 350f to 150f, 350f to 200f, 350f to 250f, 250f to 250f),
        )
        fixture.send(MotionEvent.ACTION_UP, at(150f, 160f))

        assertEquals(1, fixture.selection.count)
    }

    @Test
    fun aLassoThatEnclosesNothingSelectsNothing() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 100f, 100f, 260f, 100f)
        fixture.controller.tool = Tool.Lasso

        fixture.drag(
            stylus,
            listOf(600f to 600f, 700f to 600f, 700f to 700f, 600f to 700f, 600f to 602f),
        )

        assertEquals(0, fixture.selection.count)
    }

    @Test
    fun draggingTheSelectionMovesTheStrokeOnce() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 100f, 100f, 260f, 100f)
        fixture.controller.tool = Tool.Lasso
        fixture.drag(
            stylus,
            listOf(60f to 60f, 300f to 60f, 300f to 180f, 60f to 180f, 60f to 62f),
        )
        assertEquals(1, fixture.selection.count)
        val before = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        val startY = before.points.y.first()

        // Grab the middle of the selection and drag it down.
        val bounds = assertNotNull(fixture.selection.bounds())
        val (grabX, grabY) = fixture.screenOf(
            (bounds.left + bounds.right) / 2f,
            (bounds.top + bounds.bottom) / 2f,
        )
        fixture.straightDrag(stylus, grabX, grabY, grabX, grabY + 200f)

        val after = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        assertEquals(startY + 200f, after.points.y.first(), absoluteTolerance = 4f)
        // One gesture, one undo step.
        fixture.note.document.undo()
        val undone = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        assertEquals(startY, undone.points.y.first(), absoluteTolerance = 1f)
    }

    @Test
    fun aFingerThatDoesNotDrawMovesThePageWithTheLassoAndCanStillMoveWhatIsSelected() {
        val f = CanvasInputFixture()
        f.straightDrag(stylus, 100f, 300f, 260f, 300f)
        f.controller.tool = Tool.Lasso
        f.controller.fingerAction = com.example.noteapp.core.tools.FingerAction.PAN_AND_ZOOM
        val before = f.viewport
        f.drag(finger, listOf(60f to 460f, 300f to 460f, 300f to 260f, 60f to 260f, 60f to 380f))
        assertEquals(0, f.selection.count)
        assertTrue(f.viewport != before, "the page did not move")

        f.viewport = before
        f.loopAround(60f, 260f, 300f, 380f)
        assertEquals(1, f.selection.count)
        f.straightDrag(finger, 180f, 300f, 180f, 400f)
        assertEquals(before, f.viewport)
        assertEquals(400f, f.cache.strokesInDrawOrder(f.pageIds.first()).single().points.y.first(), absoluteTolerance = 6f)

        // Switched on, a finger draws the loop as the pen does.
        f.selection.clear()
        f.controller.fingerAction = com.example.noteapp.core.tools.FingerAction.DRAW
        f.drag(finger, listOf(60f to 340f, 300f to 340f, 300f to 480f, 60f to 480f, 60f to 342f))
        assertEquals(1, f.selection.count)
    }

    // ----------------------------------------------------------------- the ruler

    @Test
    fun aPenAgainstTheRulerDrawsAStraightLine() {
        val fixture = CanvasInputFixture()
        fixture.placeRuler(
            RulerState(
                visible = true,
                centreX = 300f,
                centreY = 300f,
                angleDegrees = 0f,
                lengthPoints = 500f,
            ),
        )

        // Starts on the edge, then wanders well away from it.
        fixture.drag(
            stylus,
            listOf(100f to 304f, 200f to 360f, 300f to 420f, 400f to 500f),
        )

        val stroke = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        for (index in 0 until stroke.points.size) {
            assertEquals(
                300f,
                stroke.points.y[index],
                absoluteTolerance = 0.5f,
                message = "sample $index left the ruler's edge",
            )
        }
    }

    @Test
    fun aFingerOnTheRulersBodyMovesIt() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSeen = true
        fixture.placeRuler(
            RulerState(visible = true, centreX = 300f, centreY = 300f, lengthPoints = 500f),
        )

        // The body lies below the edge.
        fixture.straightDrag(finger, 300f, 330f, 300f, 430f)

        assertEquals(400f, fixture.ruler.centreY, absoluteTolerance = 2f)
        assertEquals(0, fixture.totalStrokes, "moving the ruler should not draw")
    }

    @Test
    fun aPenAwayFromTheRulerIsUnaffectedByIt() {
        val fixture = CanvasInputFixture()
        fixture.placeRuler(
            RulerState(visible = true, centreX = 300f, centreY = 300f, lengthPoints = 500f),
        )

        fixture.straightDrag(stylus, 100f, 600f, 300f, 700f)

        val stroke = fixture.cache.strokesInDrawOrder(fixture.pageIds.first()).single()
        assertTrue(
            abs(stroke.points.y.last() - 700f) < 3f,
            "the stroke was dragged onto the ruler",
        )
    }

    // ----------------------------------------------------------------- housekeeping

    @Test
    fun aCancelledGestureLeavesNothingBehind() {
        val fixture = CanvasInputFixture()
        fixture.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, 200f, 200f, stylus)),
        )
        fixture.send(
            MotionEvent.ACTION_MOVE,
            listOf(CanvasInputFixture.Pointer(0, 300f, 300f, stylus)),
        )
        fixture.send(
            MotionEvent.ACTION_CANCEL,
            listOf(CanvasInputFixture.Pointer(0, 300f, 300f, stylus)),
        )

        assertEquals(0, fixture.totalStrokes)
        assertFalse(fixture.controller.session.isActive)
        assertFalse(fixture.handler.isGestureActive)
    }

    /** The screen uses this to know when to stop a gesture-driven preview. */
    @Test
    fun theGestureFlagGoesUpAtTheStartOfAStrokeAndDownAtTheEnd() {
        val fixture = CanvasInputFixture()
        fixture.straightDrag(stylus, 100f, 100f, 300f, 100f)

        assertEquals(listOf(true, false), fixture.gestureActiveEvents.distinctUntilChanged())
        assertFalse(fixture.handler.isGestureActive)
    }

    @Test
    fun hoveringReportsWhereThePenIs() {
        val fixture = CanvasInputFixture()
        fixture.send(
            MotionEvent.ACTION_HOVER_MOVE,
            listOf(CanvasInputFixture.Pointer(0, 250f, 350f, stylus)),
        )
        val hover = assertNotNull(fixture.hover)
        assertEquals(250f, hover.first, absoluteTolerance = 1f)
        assertEquals(350f, hover.second, absoluteTolerance = 1f)

        fixture.send(
            MotionEvent.ACTION_HOVER_EXIT,
            listOf(CanvasInputFixture.Pointer(0, 250f, 350f, stylus)),
        )
        assertNull(fixture.hover)
    }

    @Test
    fun onePageAtATimeNotesSettleOnAPageWhenAPanEnds() {
        val fixture = CanvasInputFixture(
            pageCount = 3,
            navigation = PageNavigation.ONE_PAGE_AT_A_TIME,
        )
        fixture.controller.stylusSeen = true
        val before = fixture.viewport

        fixture.straightDrag(finger, 700f, 700f, 300f, 700f)

        assertTrue(fixture.viewport != before, "the view should have moved")
        // It landed squarely on a page rather than between two.
        val visible = fixture.viewport.visiblePageRect(fixture.viewWidth, fixture.viewHeight)
        val page = assertNotNull(fixture.layout.pageNearestTo(visible))
        val expected = com.example.noteapp.core.canvas.CanvasNavigation.fitPage(
            fixture.layout,
            page.index,
            fixture.viewWidth,
            fixture.viewHeight,
        )
        assertEquals(expected.offsetXPx, fixture.viewport.offsetXPx, absoluteTolerance = 1f)
    }

    private fun List<Boolean>.distinctUntilChanged(): List<Boolean> =
        filterIndexed { index, value -> index == 0 || this[index - 1] != value }

    // ----------------------------------------------------------------- the lasso, wherever it is used

    private fun CanvasInputFixture.loopAround(left: Float, top: Float, right: Float, bottom: Float) = drag(
        stylus, listOf(left to top, right to top, right to bottom, left to bottom, left to top + 4f),
    )

    /** Page two, brought to the top of the screen. */
    private fun onTheSecondPage() = CanvasInputFixture(pageCount = 2).apply {
        viewport = com.example.noteapp.core.ink.Viewport(scale = 1f, offsetYPx = -layout.pages[1].originY)
    }

    /** The lasso kept canvas positions and strokes keep their page's, so it only ever worked on page one. */
    @Test
    fun aLassoOnTheSecondPageSelectsWhatItEncloses() {
        val f = onTheSecondPage()
        f.straightDrag(stylus, 100f, 100f, 260f, 100f)
        assertEquals(1, f.strokeCountOn(f.pageIds[1]))
        f.controller.tool = Tool.Lasso

        f.loopAround(60f, 60f, 300f, 180f)

        assertEquals(1, f.selection.count)
        assertEquals(f.pageIds[1], f.selection.pageId)

        // And what it selected can be picked up where it is seen.
        f.straightDrag(stylus, 180f, 100f, 180f, 300f)
        assertEquals(300f, f.cache.strokesInDrawOrder(f.pageIds[1]).single().points.y.first(), absoluteTolerance = 6f)
    }

    /** A drawing on the first page, selected, with the edge of the second in view. */
    private fun selectedNearTheEnd(): CanvasInputFixture {
        val f = CanvasInputFixture(pageCount = 3)
        f.viewport = Viewport(scale = 1f, offsetXPx = 0f, offsetYPx = 400f - f.layout.pages[1].rect.top)
        f.straightDrag(stylus, 100f, 200f, 260f, 200f)
        f.straightDrag(stylus, 100f, 230f, 260f, 230f)
        f.controller.tool = Tool.Lasso
        f.loopAround(60f, 160f, 300f, 270f)
        assertEquals(2, f.selection.count)
        return f
    }

    private fun CanvasInputFixture.boxOnScreen(): RectPt {
        val page = assertNotNull(layout.page(assertNotNull(selection.pageId)))
        return viewport.toScreenRect(page.toCanvasRect(assertNotNull(selection.bounds())))
    }

    @Test
    fun aSelectionLetGoOfOnTheNextPageBelongsToIt() {
        val f = selectedNearTheEnd()
        val before = f.boxOnScreen()
        f.straightDrag(stylus, 180f, 215f, 200f, 615f)

        assertEquals(0, f.strokeCountOn(f.pageIds[0]))
        assertEquals(2, f.strokeCountOn(f.pageIds[1]))
        assertEquals(f.pageIds[1], f.selection.pageId)
        assertEquals(2, f.selection.count)
        // Exactly where it was let go of.
        assertEquals(before.left + 20f, f.boxOnScreen().left, absoluteTolerance = 1f)
        assertEquals(before.top + 400f, f.boxOnScreen().top, absoluteTolerance = 1f)

        // It can be picked up again there, and taken back.
        f.straightDrag(stylus, 200f, 615f, 180f, 215f)
        assertEquals(2, f.strokeCountOn(f.pageIds[0]))
        assertEquals(before.top, f.boxOnScreen().top, absoluteTolerance = 1f)

        // One step back for each.
        f.note.document.undo()
        assertEquals(2, f.strokeCountOn(f.pageIds[1]))
        f.note.document.undo()
        assertEquals(2, f.strokeCountOn(f.pageIds[0]))
        assertEquals(0, f.strokeCountOn(f.pageIds[1]))
    }

    @Test
    fun aSelectionLetGoOfAcrossTwoPagesIsWhollyOnTheOneThatHasMoreOfIt() {
        for ((down, page) in listOf(170f to 0, 210f to 1)) {
            val f = selectedNearTheEnd()
            f.straightDrag(stylus, 180f, 215f, 180f, 215f + down)
            assertEquals(f.pageIds[page], f.selection.pageId, "$down")
            assertEquals(2, f.strokeCountOn(f.pageIds[page]))
            val paper = f.viewport.toScreenRect(f.layout.pages[page].rect)
            val box = f.boxOnScreen()
            assertTrue(box.top >= paper.top - 0.1f && box.bottom <= paper.bottom + 0.1f, "$box is not on $paper")
        }
    }

    /** The ruler had the same fault: from page two on the pen went past it. */
    @Test
    fun theRulerGuidesThePenOnTheSecondPageToo() {
        val f = onTheSecondPage()
        val top = f.layout.pages[1].originY
        f.placeRuler(RulerState(visible = true, centreX = 300f, centreY = top + 300f, angleDegrees = 0f, lengthPoints = 500f))
        f.drag(stylus, listOf(100f to 304f, 200f to 360f, 300f to 420f, 400f to 500f))
        val stroke = f.cache.strokesInDrawOrder(f.pageIds[1]).single()
        assertEquals(300f, stroke.points.y[stroke.points.size - 1], absoluteTolerance = 0.5f)
    }

    /** The hand comes to rest while the loop is drawn, and is still there when the pen lifts. */
    @Test
    fun aHandComingToRestDoesNotThrowTheLassoAway() {
        val f = CanvasInputFixture()
        f.straightDrag(stylus, 100f, 100f, 260f, 100f)
        f.controller.tool = Tool.Lasso
        val hand = CanvasInputFixture.Pointer(1, 500f, 700f, finger)
        fun pen(x: Float, y: Float) = CanvasInputFixture.Pointer(0, x, y, stylus)
        val before = f.viewport

        f.send(MotionEvent.ACTION_DOWN, listOf(pen(60f, 60f)))
        f.send(MotionEvent.ACTION_MOVE, listOf(pen(300f, 60f)))
        f.send(MotionEvent.ACTION_POINTER_DOWN, listOf(pen(300f, 60f), hand), actionIndex = 1)
        f.send(MotionEvent.ACTION_MOVE, listOf(pen(300f, 180f), hand))
        f.send(MotionEvent.ACTION_MOVE, listOf(pen(60f, 180f), hand))
        f.send(MotionEvent.ACTION_POINTER_UP, listOf(pen(60f, 64f), hand), actionIndex = 0)
        assertEquals(1, f.selection.count, "the loop was not finished when the pen lifted")
        f.send(MotionEvent.ACTION_UP, listOf(hand))

        assertEquals(1, f.selection.count)
        assertEquals(before, f.viewport, "the hand moved the page")
    }

    @Test
    fun aLoopMayStartWellOutsideThePaper() {
        val f = CanvasInputFixture()
        f.viewport = com.example.noteapp.core.ink.Viewport(scale = 1f, offsetXPx = 200f)
        f.straightDrag(stylus, 210f, 100f, 360f, 100f)
        f.controller.tool = Tool.Lasso
        f.loopAround(40f, 60f, 400f, 180f)
        assertEquals(1, f.selection.count)
    }

    // ----------------------------------------------------------------- the pen's side button

    private val held = MotionEvent.BUTTON_STYLUS_PRIMARY

    private fun CanvasInputFixture.penAt(x: Float, y: Float) =
        screenOf(x, y).let { (sx, sy) -> listOf(CanvasInputFixture.Pointer(0, sx, sy)) }

    @Test
    fun aStrokeIsErasedByCrossingItWithTheButtonHeld() {
        val fixture = CanvasInputFixture()
        val page = fixture.pageIds.first()
        val (fromX, fromY) = fixture.screenOf(100f, 100f)
        val (toX, toY) = fixture.screenOf(300f, 100f)
        fixture.straightDrag(stylus, fromX, fromY, toX, toY)
        assertEquals(1, fixture.strokeCountOn(page))

        fixture.send(MotionEvent.ACTION_HOVER_MOVE, fixture.penAt(200f, 50f))
        fixture.send(MotionEvent.ACTION_BUTTON_PRESS, fixture.penAt(200f, 50f), buttonState = held)
        fixture.send(MotionEvent.ACTION_DOWN, fixture.penAt(200f, 60f), buttonState = held)
        for (y in 65..140 step 5) {
            fixture.send(MotionEvent.ACTION_MOVE, fixture.penAt(200f, y.toFloat()), buttonState = held)
        }
        fixture.send(MotionEvent.ACTION_UP, fixture.penAt(200f, 140f), buttonState = held)
        fixture.send(MotionEvent.ACTION_BUTTON_RELEASE, fixture.penAt(200f, 140f))

        assertEquals(0, fixture.strokeCountOn(page), "the held button did not erase")
        assertEquals(emptyList(), fixture.stylusCommands, "holding the button to erase also counted as a click")
    }

    @Test
    fun aClickOfTheButtonOverThePaperIsACommandAndALongPressIsNot() {
        val fixture = CanvasInputFixture()
        fixture.send(MotionEvent.ACTION_BUTTON_PRESS, fixture.penAt(200f, 50f), afterMillis = 1_000, buttonState = held)
        fixture.send(MotionEvent.ACTION_BUTTON_RELEASE, fixture.penAt(200f, 50f), afterMillis = 100)
        assertEquals(listOf(StylusButtonAction.UNDO), fixture.stylusCommands)

        fixture.send(MotionEvent.ACTION_BUTTON_PRESS, fixture.penAt(200f, 50f), afterMillis = 1_000, buttonState = held)
        fixture.send(MotionEvent.ACTION_BUTTON_RELEASE, fixture.penAt(200f, 50f), afterMillis = 900)
        assertEquals(1, fixture.stylusCommands.size, "letting go after a long press counted as a click")
    }

    @Test
    fun twoQuickClicksOfTheButtonAreADoubleClick() {
        val fixture = CanvasInputFixture()
        repeat(2) {
            fixture.send(MotionEvent.ACTION_BUTTON_PRESS, fixture.penAt(200f, 50f), afterMillis = if (it == 0) 1_000 else 100, buttonState = held)
            fixture.send(MotionEvent.ACTION_BUTTON_RELEASE, fixture.penAt(200f, 50f), afterMillis = 60)
        }
        assertEquals(StylusButtonAction.TOGGLE_PEN_ERASER, fixture.stylusCommands.last())
    }

    private fun CanvasInputFixture.pencil(action: Int) = send(action, penAt(150f, 100f))
    private fun CanvasInputFixture.line(from: Float, to: Float) {
        send(MotionEvent.ACTION_DOWN, penAt(from, 100f))
        send(MotionEvent.ACTION_MOVE, penAt((from + to) / 2, 100f))
        send(MotionEvent.ACTION_MOVE, penAt(to, 100f))
        send(MotionEvent.ACTION_UP, penAt(to, 100f))
    }

    @Test
    fun aTapOnAPencilDoesWhatItIsSetToButNotInTheMiddleOfALine() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSettings = StylusSettings(sideTapAction = StylusButtonAction.LASSO, squeezeAction = StylusButtonAction.UNDO)
        fixture.send(MotionEvent.ACTION_DOWN, fixture.penAt(100f, 100f))
        fixture.send(MotionEvent.ACTION_MOVE, fixture.penAt(150f, 100f))
        fixture.pencil(Pointers.ACTION_PEN_TAPPED)
        assertEquals(emptyList(), fixture.stylusCommands)
        fixture.send(MotionEvent.ACTION_UP, fixture.penAt(150f, 100f))
        fixture.pencil(Pointers.ACTION_PEN_TAPPED)
        assertEquals(listOf(StylusButtonAction.LASSO), fixture.stylusCommands)
        fixture.controller.stylusSettings = StylusSettings(sideTapAction = StylusButtonAction.NONE)
        fixture.pencil(Pointers.ACTION_PEN_TAPPED)
        assertEquals(1, fixture.stylusCommands.size)
    }

    @Test
    fun aSqueezeCountsWhenItIsLetGoAndOnlyOnce() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSettings = StylusSettings(squeezeAction = StylusButtonAction.UNDO)
        fixture.pencil(Pointers.ACTION_PEN_SQUEEZED)
        assertEquals(emptyList(), fixture.stylusCommands)
        fixture.pencil(Pointers.ACTION_PEN_LET_GO)
        fixture.pencil(Pointers.ACTION_PEN_LET_GO)
        assertEquals(listOf(StylusButtonAction.UNDO), fixture.stylusCommands)
        fixture.pencil(Pointers.ACTION_PEN_SQUEEZED)
        fixture.pencil(Pointers.ACTION_PEN_SQUEEZE_LOST)
        fixture.pencil(Pointers.ACTION_PEN_LET_GO)
        assertEquals(1, fixture.stylusCommands.size, "a squeeze that came to nothing did something")
    }

    /** Undo would take back the very line that was drawn. */
    @Test
    fun whatIsWrittenDuringASqueezeStays() {
        val fixture = CanvasInputFixture()
        fixture.controller.stylusSettings = StylusSettings(squeezeAction = StylusButtonAction.UNDO)
        fixture.pencil(Pointers.ACTION_PEN_SQUEEZED)
        fixture.line(100f, 200f)
        fixture.pencil(Pointers.ACTION_PEN_LET_GO)
        assertEquals(emptyList(), fixture.stylusCommands)
        assertEquals(1, fixture.cache.strokeCount(fixture.pageIds[0]))
        fixture.pencil(Pointers.ACTION_PEN_SQUEEZED)
        fixture.pencil(Pointers.ACTION_PEN_LET_GO)
        assertEquals(1, fixture.stylusCommands.size, "the next squeeze is a new one")
    }

    @Test
    fun aSqueezedPencilErasesUntilItIsLetGoOrTheAppIsLeft() {
        for (end in listOf(Pointers.ACTION_PEN_LET_GO, Pointers.ACTION_PEN_SQUEEZE_LOST)) {
            val fixture = CanvasInputFixture()
            fixture.controller.stylusSettings = StylusSettings(squeezeAction = StylusButtonAction.ERASER, holdAction = StylusButtonAction.LASSO)
            fixture.line(100f, 200f)
            fixture.pencil(Pointers.ACTION_PEN_SQUEEZED)
            fixture.line(90f, 210f)
            assertEquals(0, fixture.cache.strokeCount(fixture.pageIds[0]), "it did not erase")
            fixture.pencil(end)
            fixture.line(100f, 200f)
            assertEquals(1, fixture.cache.strokeCount(fixture.pageIds[0]), "it went on erasing")
            assertEquals(emptyList(), fixture.stylusCommands)
        }
    }

    /** The handler is the one both canvases use. */
    @Test
    fun withTheZoomLockedTwoFingersMoveThePageAndNothingElse() {
        val fixture = CanvasInputFixture()
        fixture.viewport = CanvasNavigation.clamp(fixture.viewport.copy(scale = 3f, offsetXPx = -300f, offsetYPx = -400f), fixture.layout, fixture.viewWidth, fixture.viewHeight).copy(zoomLocked = true)
        val before = fixture.viewport
        fixture.send(MotionEvent.ACTION_DOWN, listOf(CanvasInputFixture.Pointer(0, 400f, 600f, finger)))
        fixture.send(MotionEvent.ACTION_POINTER_DOWN, listOf(CanvasInputFixture.Pointer(0, 400f, 600f, finger), CanvasInputFixture.Pointer(1, 500f, 600f, finger)), actionIndex = 1)
        // Apart, and twenty to the right and thirty up.
        fixture.send(MotionEvent.ACTION_MOVE, listOf(CanvasInputFixture.Pointer(0, 320f, 570f, finger), CanvasInputFixture.Pointer(1, 620f, 570f, finger)))
        assertEquals(before.copy(offsetXPx = before.offsetXPx + 20f, offsetYPx = before.offsetYPx - 30f), fixture.viewport)
    }
}
