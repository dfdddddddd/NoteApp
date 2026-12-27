package com.example.noteapp.ui.workspace

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.TabId
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The arithmetic behind dragging a tab.
 *
 * The gesture itself cannot be tested here - it needs a pointer and a screen - but the part of it
 * that is wrong by one can be, and that is the part worth having. Four tabs in a row, and which
 * index the one in your hand should take.
 */
class TabDragTest {

    private fun tab(n: Int) = TabId("tab$n")

    /** Four 100 px tabs starting at the left edge, so their middles are 50, 150, 250, 350. */
    private fun strip(): TabDragState = TabDragState().apply {
        for (index in 0 until 4) recordCentre(tab(index), 50f + index * 100f)
    }

    private val order = (0 until 4).map { tab(it) }

    @Test
    fun aTabThatHasNotMovedKeepsItsPlace() {
        val state = strip()
        state.start(tab(1), Offset.Zero)

        assertNull(state.targetIndexIn(order), "a long press that wobbled should write nothing")
    }

    @Test
    fun aSmallWobbleIsNotADrag() {
        val state = strip()
        state.start(tab(1), Offset.Zero)
        state.move(TabDragMath.MINIMUM_TRAVEL_PX - 1f, Offset.Zero)

        assertNull(state.targetIndexIn(order))
    }

    @Test
    fun draggingOnePlaceRightTakesTheNextIndex() {
        val state = strip()
        state.start(tab(1), Offset.Zero)
        // Past the middle of the tab to its right.
        state.move(110f, Offset.Zero)

        assertEquals(2, state.targetIndexIn(order))
    }

    @Test
    fun draggingOnePlaceLeftTakesThePreviousIndex() {
        val state = strip()
        state.start(tab(2), Offset.Zero)
        state.move(-110f, Offset.Zero)

        assertEquals(1, state.targetIndexIn(order))
    }

    @Test
    fun draggingToEitherEndStopsThere() {
        val state = strip()
        state.start(tab(2), Offset.Zero)
        state.move(-5_000f, Offset.Zero)
        assertEquals(0, state.targetIndexIn(order))

        val other = strip()
        other.start(tab(1), Offset.Zero)
        other.move(5_000f, Offset.Zero)
        assertEquals(3, other.targetIndexIn(order), "the last index, not past the end")
    }

    /**
     * Halfway is not far enough.
     *
     * The rule is "which middles has it passed", so a tab dragged by less than half the width of
     * its neighbour stays put - which is what stops a strip shuffling under a slow drag.
     */
    @Test
    fun aTabHasToPassItsNeighboursMiddleToDisplaceIt() {
        val state = strip()
        state.start(tab(1), Offset.Zero)
        state.move(90f, Offset.Zero)
        assertEquals(1, state.targetIndexIn(order), "not yet past the middle at 250")

        state.move(20f, Offset.Zero)
        assertEquals(2, state.targetIndexIn(order))
    }

    /**
     * The dragged tab's own position is frozen while it is in the air.
     *
     * Its offset follows the finger, and an offset is a layout change, so its position is reported
     * again every frame of the drag. Taking those reports would count the drag twice - once in the
     * position and once in the offset - and the tab would run away from the finger at double speed.
     */
    @Test
    fun whereTheDraggedTabStartedIsWhatCounts() {
        val state = strip()
        state.start(tab(1), Offset.Zero)
        state.move(110f, Offset.Zero)

        // The layout reports the chip at its new place, as it does on every frame.
        state.recordCentre(tab(1), 150f + 110f)

        assertEquals(2, state.targetIndexIn(order), "the drag was counted twice")
    }

    @Test
    fun aStripWhoseTabsHaveNotBeenMeasuredYetDoesNothing() {
        val state = TabDragState()
        state.start(tab(0), Offset.Zero)
        state.move(500f, Offset.Zero)

        assertNull(state.targetIndexIn(order), "nothing has reported where it is")
    }

    @Test
    fun endingADragForgetsIt() {
        val state = strip()
        state.start(tab(1), Offset.Zero)
        state.move(200f, Offset.Zero)

        state.end()

        assertNull(state.dragged)
        assertEquals(0f, state.offsetPx)
    }

    // ---------------------------------------------------------------- dropping on an edge

    private val pane = Rect(0f, 0f, 1_000f, 800f)

    @Test
    fun theMiddleOfAPaneIsTheMiddle() {
        assertEquals(DropZone.CENTRE, DropZones.of(Offset(500f, 400f), pane))
        // The bands take three tenths of each side, so 40% of each axis is still the middle.
        assertEquals(DropZone.CENTRE, DropZones.of(Offset(400f, 400f), pane))
        assertEquals(DropZone.CENTRE, DropZones.of(Offset(600f, 400f), pane))
    }

    @Test
    fun eachEdgeHasItsOwnBand() {
        assertEquals(DropZone.LEFT, DropZones.of(Offset(50f, 400f), pane))
        assertEquals(DropZone.RIGHT, DropZones.of(Offset(950f, 400f), pane))
        assertEquals(DropZone.TOP, DropZones.of(Offset(500f, 40f), pane))
        assertEquals(DropZone.BOTTOM, DropZones.of(Offset(500f, 760f), pane))
    }

    /**
     * A corner is in two bands at once and goes to whichever it is further into.
     *
     * Measured as a fraction of each band rather than in pixels: a pane is usually wider than it
     * is tall, so a point near the top left corner is numerically closer to the top edge while
     * being much deeper into the left band, and comparing pixels would always answer "left".
     */
    @Test
    fun aCornerGoesToTheBandItIsDeeperInto() {
        // 5 px into a 300 px left band is 1.7%; 5 px into a 240 px top band is 2.1%.
        assertEquals(DropZone.TOP, DropZones.of(Offset(295f, 235f), pane))
        // Hard against the left edge, barely inside the top band.
        assertEquals(DropZone.LEFT, DropZones.of(Offset(5f, 238f), pane))
    }

    @Test
    fun aPointOutsideThePaneIsNoZoneAtAll() {
        assertNull(DropZones.of(Offset(-10f, 400f), pane))
        assertNull(DropZones.of(Offset(500f, 900f), pane))
    }

    @Test
    fun eachZoneKnowsHowToSplitAndWhichSideToTake() {
        assertEquals(SplitAxis.ROW, DropZone.LEFT.axis)
        assertEquals(SplitAxis.ROW, DropZone.RIGHT.axis)
        assertEquals(SplitAxis.COLUMN, DropZone.TOP.axis)
        assertEquals(SplitAxis.COLUMN, DropZone.BOTTOM.axis)
        assertNull(DropZone.CENTRE.axis)

        assertTrue(DropZone.LEFT.placeFirst)
        assertTrue(DropZone.TOP.placeFirst)
        assertFalse(DropZone.RIGHT.placeFirst)
        assertFalse(DropZone.BOTTOM.placeFirst)
        assertFalse(DropZone.CENTRE.isEdge)
    }

    /** What the user is shown while they hold the tab there. */
    @Test
    fun theHighlightCoversTheHalfTheTabWouldTake() {
        assertEquals(Rect(0f, 0f, 500f, 800f), DropZones.rectFor(DropZone.LEFT, pane))
        assertEquals(Rect(500f, 0f, 1_000f, 800f), DropZones.rectFor(DropZone.RIGHT, pane))
        assertEquals(Rect(0f, 0f, 1_000f, 400f), DropZones.rectFor(DropZone.TOP, pane))
        assertEquals(Rect(0f, 400f, 1_000f, 800f), DropZones.rectFor(DropZone.BOTTOM, pane))
        assertEquals(pane, DropZones.rectFor(DropZone.CENTRE, pane))
    }

    @Test
    fun theRegistryAnswersWithBothThePaneAndTheZone() {
        val registry = PaneBoundsRegistry()
        registry.record(PaneId("left"), Rect(0f, 0f, 500f, 1_000f))
        registry.record(PaneId("right"), Rect(506f, 0f, 1_000f, 1_000f))

        assertEquals(PaneDrop(PaneId("left"), DropZone.CENTRE), registry.dropAt(Offset(250f, 500f)))
        assertEquals(PaneDrop(PaneId("left"), DropZone.LEFT), registry.dropAt(Offset(20f, 500f)))
        assertEquals(PaneDrop(PaneId("right"), DropZone.RIGHT), registry.dropAt(Offset(980f, 500f)))
        assertNull(registry.dropAt(Offset(503f, 500f)), "the divider belongs to neither")
    }

    // ---------------------------------------------------------------- dropping on another pane

    @Test
    fun aDropFindsThePaneUnderIt() {
        val registry = PaneBoundsRegistry()
        registry.record(PaneId("left"), Rect(0f, 0f, 500f, 1_000f))
        registry.record(PaneId("right"), Rect(506f, 0f, 1_000f, 1_000f))

        assertEquals(PaneId("left"), registry.paneAt(Offset(100f, 500f)))
        assertEquals(PaneId("right"), registry.paneAt(Offset(900f, 500f)))
        // The divider between them belongs to neither, so a drop there is not a move.
        assertNull(registry.paneAt(Offset(503f, 500f)))
        assertNull(registry.paneAt(Offset(100f, 2_000f)))
    }

    @Test
    fun aPaneThatHasGoneIsNoLongerADropTarget() {
        val registry = PaneBoundsRegistry()
        registry.record(PaneId("left"), Rect(0f, 0f, 500f, 1_000f))
        registry.forget(PaneId("left"))

        assertNull(registry.paneAt(Offset(100f, 500f)))
    }
}
