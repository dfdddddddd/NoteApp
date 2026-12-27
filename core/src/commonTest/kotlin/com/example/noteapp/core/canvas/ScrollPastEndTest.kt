package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.ink.Viewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pulling past the last page to add another one.
 *
 * The interesting cases are all about *not* firing: while reading, at the top, on an infinite
 * canvas, on a page small enough that the clamp is centring rather than holding. Each of those is
 * a pan the clamp refuses or ignores for a reason that has nothing to do with wanting a new page,
 * and each would be a page appearing out of nowhere on a device.
 */
class ScrollPastEndTest {

    private val a4 = PageSize.of(PaperFormat.A4)
    private val viewWidth = 1_000f
    private val viewHeight = 1_200f

    private fun layout(pageCount: Int = 2, mode: CanvasMode = CanvasMode.PAGED) = CanvasLayout.of(
        mode = mode,
        pages = (0 until pageCount).map {
            PageDescriptor(ObjectId("page$it"), a4, BackgroundSpec.BLANK)
        },
    )

    /** The viewport as it is when the canvas is scrolled as far down as the clamp allows. */
    private fun atTheBottom(layout: CanvasLayout): Viewport = CanvasNavigation.clamp(
        Viewport(scale = 1f, offsetXPx = 0f, offsetYPx = -1_000_000f),
        layout,
        viewWidth,
        viewHeight,
    )

    private fun refused(
        from: Viewport,
        byPx: Float,
        layout: CanvasLayout,
    ): Float {
        val requested = from.translatedBy(0f, byPx)
        val clamped = CanvasNavigation.clamp(requested, layout, viewWidth, viewHeight)
        return ScrollPastEnd.refusedPastBottomPx(requested, clamped, layout, viewHeight)
    }

    @Test
    fun aPanTheClampAllowsRefusesNothing() {
        val layout = layout()
        // From the top, scrolling down by a little is ordinary reading.
        val top = CanvasNavigation.clamp(Viewport(scale = 1f), layout, viewWidth, viewHeight)
        assertEquals(0f, refused(top, byPx = -200f, layout = layout))
    }

    @Test
    fun pullingPastTheLastPageIsRefusedByExactlyTheOvershoot() {
        val layout = layout()
        val bottom = atTheBottom(layout)

        assertEquals(60f, refused(bottom, byPx = -60f, layout = layout), absoluteTolerance = 0.01f)
    }

    /** Pulling the *first* page down is not a request for anything. */
    @Test
    fun pullingPastTheTopIsNotPullingPastTheEnd() {
        val layout = layout()
        val top = CanvasNavigation.clamp(Viewport(scale = 1f), layout, viewWidth, viewHeight)

        assertEquals(0f, refused(top, byPx = 200f, layout = layout))
    }

    @Test
    fun anInfiniteCanvasHasNoEndToPullPast() {
        val layout = layout(mode = CanvasMode.INFINITE_CANVAS)
        val viewport = Viewport(scale = 1f)

        assertEquals(0f, refused(viewport, byPx = -500f, layout = layout))
    }

    /**
     * A canvas shorter than the view is centred by the clamp, so every pan is refused.
     *
     * Without this exclusion the gesture would fire from a pinch on a zoomed-out note, which is
     * the one way a page could appear without anyone asking for it.
     */
    @Test
    fun aCanvasThatFitsOnScreenDoesNotCountAsAnEnd() {
        val layout = layout(pageCount = 1)
        // Zoomed out far enough that the whole page and its margins fit.
        val zoomedOut = CanvasNavigation.clamp(
            Viewport(scale = 0.2f),
            layout,
            viewWidth,
            viewHeight,
        )

        assertEquals(0f, refused(zoomedOut, byPx = -500f, layout = layout))
    }

    // ------------------------------------------------------------------ the gesture

    @Test
    fun theGestureFiresOnceWhenTheThresholdIsCrossed() {
        val gesture = ScrollPastEnd.Gesture(thresholdPx = 100f)

        assertFalse(gesture.pull(40f))
        assertFalse(gesture.pull(40f))
        assertTrue(gesture.pull(40f), "120 px of pull should have asked for a page")
    }

    /** One drag is one page, however far it goes. A second page takes a second drag. */
    @Test
    fun oneDragAsksForOnePageHoweverFarItIsPulled() {
        val gesture = ScrollPastEnd.Gesture(thresholdPx = 100f)
        assertTrue(gesture.pull(500f))

        repeat(10) { assertFalse(gesture.pull(500f), "one drag should not add a chapter") }

        gesture.release()
        assertTrue(gesture.pull(500f), "but the next drag can ask again")
    }

    @Test
    fun aPanTheClampAllowedForgetsThePull() {
        val gesture = ScrollPastEnd.Gesture(thresholdPx = 100f)
        gesture.pull(90f)
        assertTrue(gesture.isPulling)

        gesture.pull(0f)

        assertFalse(gesture.isPulling, "scrolling back up is not part of a pull")
        assertFalse(gesture.pull(90f), "the count should have started again")
    }

    @Test
    fun releasingThePointerForgetsThePull() {
        val gesture = ScrollPastEnd.Gesture(thresholdPx = 100f)
        gesture.pull(90f)
        gesture.release()

        assertEquals(0f, gesture.progress)
        assertFalse(gesture.pull(90f), "a second drag starts from nothing")
    }

    @Test
    fun progressReportsHowCloseTheUserIs() {
        val gesture = ScrollPastEnd.Gesture(thresholdPx = 100f)
        gesture.pull(25f)
        assertEquals(0.25f, gesture.progress, absoluteTolerance = 0.001f)
        gesture.pull(25f)
        assertEquals(0.5f, gesture.progress, absoluteTolerance = 0.001f)
    }
}
