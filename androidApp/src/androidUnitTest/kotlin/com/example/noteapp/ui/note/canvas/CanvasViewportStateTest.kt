package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.unit.IntSize
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The viewport holder, and the bug class it exists to prevent.
 *
 * Milestone 2's low-latency surface dropped every pointer event because its transform had been
 * computed before the first layout pass, when the view had no width - and the symptom was "I tried
 * using the pen but it doesn't work". The rule that came out of that is: there is no transform
 * until a real size has been measured, and these tests hold it.
 */
class CanvasViewportStateTest {

    private val a4 = PageSize.of(PaperFormat.A4)

    private fun pagedLayout(pageCount: Int = 2) = CanvasLayout.of(
        mode = CanvasMode.PAGED,
        pages = (0 until pageCount).map {
            PageDescriptor(ObjectId("page$it"), a4, BackgroundSpec.BLANK)
        },
    )

    private fun canvasLayout(content: RectPt?) = CanvasLayout.of(
        mode = CanvasMode.INFINITE_CANVAS,
        pages = listOf(PageDescriptor(ObjectId("p"), a4, BackgroundSpec.BLANK)),
        contentBounds = content,
    )

    /** Nothing is assumed about the size: before a layout pass there is no transform at all. */
    @Test
    fun thereIsNoViewportUntilASizeHasBeenMeasured() {
        val state = CanvasViewportState()
        assertNull(state.viewport)
        assertFalse(state.isReady)
    }

    /**
     * The zero-size case that actually happened. A view measured against an unbounded height
     * reported no size, and anything derived from it was nonsense.
     */
    @Test
    fun aZeroSizeIsIgnoredRatherThanTakenSeriously() {
        val state = CanvasViewportState()
        state.onSized(IntSize(0, 0), pagedLayout())
        assertNull(state.viewport)

        state.onSized(IntSize(1_000, 0), pagedLayout())
        assertNull(state.viewport, "a view with no height has no usable transform")
    }

    @Test
    fun theFirstRealSizeSettlesTheView() {
        val state = CanvasViewportState()
        val layout = pagedLayout()
        state.onSized(IntSize(1_000, 1_400), layout)

        val viewport = assertNotNull(state.viewport)
        assertTrue(state.isReady)
        // A paged note opens fitted to the width, so A4 fills a 1000 px view.
        assertTrue(viewport.scale > 1.4f, "expected fit-to-width, got ${viewport.scale}")
    }

    /**
     * A note grows while it is being written in. Re-fitting it on every change would move the
     * paper under the pen, so the view is only held legal, not reset.
     */
    @Test
    fun aGrowingNoteKeepsTheViewWhereItIs() {
        val state = CanvasViewportState()
        val small = canvasLayout(RectPt(0f, 0f, 200f, 200f))
        state.onSized(IntSize(1_000, 1_400), small)
        val opened = assertNotNull(state.viewport)

        state.reconcile(canvasLayout(RectPt(0f, 0f, 200f, 9_000f)))

        assertEquals(opened, state.viewport, "the view moved while the note grew")
    }

    @Test
    fun theZoomRangeFollowsTheCanvasMode() {
        val state = CanvasViewportState()
        state.onSized(IntSize(1_000, 1_400), pagedLayout())
        assertEquals(ZoomLimits.PAGES, assertNotNull(state.viewport).limits)

        // Converted to an infinite canvas, the note gains the wider range.
        state.reconcile(canvasLayout(RectPt(0f, 0f, 500f, 500f)))
        assertEquals(ZoomLimits.CANVAS, assertNotNull(state.viewport).limits)
    }

    /** Converting the other way has to pull an out-of-range zoom back inside the limits. */
    @Test
    fun aZoomOutsideTheNewModesRangeIsBroughtBack() {
        val state = CanvasViewportState()
        val canvas = canvasLayout(RectPt(0f, 0f, 20_000f, 20_000f))
        state.onSized(IntSize(1_000, 1_400), canvas)
        state.apply(canvas) { it.withScale(ZoomLimits.CANVAS.min) }
        assertEquals(ZoomLimits.CANVAS.min, assertNotNull(state.viewport).scale, 0.001f)

        state.reconcile(pagedLayout())

        assertEquals(ZoomLimits.PAGES.min, assertNotNull(state.viewport).scale, 0.001f)
    }

    @Test
    fun aResizeKeepsTheViewLegal() {
        val state = CanvasViewportState()
        val layout = pagedLayout(pageCount = 6)
        state.onSized(IntSize(1_000, 1_400), layout)
        state.apply(layout) { it.translatedBy(0f, -100_000f) }

        // Rotating the tablet: the view gets much shorter.
        state.onSized(IntSize(1_400, 600), layout)

        val viewport = assertNotNull(state.viewport)
        assertTrue(
            viewport.toScreenY(layout.bounds.bottom) >= 600f - layout.gapPoints * viewport.scale - 1f,
            "the note was left scrolled past its end",
        )
    }

    @Test
    fun everyChangeThroughApplyIsClamped() {
        val state = CanvasViewportState()
        val layout = pagedLayout(pageCount = 3)
        state.onSized(IntSize(1_000, 1_400), layout)

        state.apply(layout) { it.translatedBy(0f, 500_000f) }

        val viewport = assertNotNull(state.viewport)
        assertTrue(
            viewport.toScreenY(layout.bounds.top) <= layout.gapPoints * viewport.scale + 1f,
            "panning past the start was allowed",
        )
    }

    @Test
    fun aTransformThatDeclinesToChangeAnythingLeavesTheViewAlone() {
        val state = CanvasViewportState()
        val layout = pagedLayout()
        state.onSized(IntSize(1_000, 1_400), layout)
        val before = assertNotNull(state.viewport)

        state.apply(layout) { null }

        assertEquals(before, state.viewport)
    }

    @Test
    fun openingADifferentNoteStartsAgain() {
        val state = CanvasViewportState()
        state.onSized(IntSize(1_000, 1_400), pagedLayout())
        assertNotNull(state.viewport)

        state.reset()

        assertNull(state.viewport)
        assertFalse(state.isReady)
    }

    @Test
    fun reconcilingBeforeASizeIsKnownDoesNothing() {
        val state = CanvasViewportState()
        state.reconcile(pagedLayout())
        assertNull(state.viewport)
    }

    /**
     * Switching tabs: the surface keeps its size while the note under it changes.
     *
     * Reported from a device - "when i open two tabs and want to switch from one to another the
     * canvas doesnt render and i cant draw in it". `onSizeChanged` fires when the size *changes*,
     * and a pane's canvas does not change size when its tab does, so the only other place a first
     * viewport was computed was never reached: the view had no transform, which draws nothing and
     * drops every pointer event. Before tabs this was unreachable, because a different note meant
     * a new screen and therefore a first layout pass.
     */
    @Test
    fun aNoteOpenedIntoASurfaceThatAlreadyHasASizeStillGetsAView() {
        val state = CanvasViewportState()
        state.onSized(IntSize(1_000, 1_400), pagedLayout())
        state.reset()
        assertFalse(state.isReady, "the switch starts with no transform")

        // What arrives next is the new note's layout, as it does in the editor.
        state.reconcile(pagedLayout())

        assertTrue(state.isReady, "the canvas would draw nothing and take no ink")
        assertNotNull(state.viewport)
    }

    @Test
    fun theSizeSurvivesAResetBecauseItBelongsToTheSurfaceNotTheNote() {
        val state = CanvasViewportState()
        state.onSized(IntSize(1_000, 1_400), pagedLayout())

        state.reset()

        assertEquals(IntSize(1_000, 1_400), state.sizePx)
    }

    /** And a note whose layout arrives before any size is still waiting, not broken. */
    @Test
    fun aResetWithNoSizeYetStaysUnready() {
        val state = CanvasViewportState()
        state.reset()
        state.reconcile(pagedLayout())
        assertNull(state.viewport)

        state.onSized(IntSize(800, 1_200), pagedLayout())
        assertTrue(state.isReady)
    }
}
