package com.example.noteapp.ui.workspace

import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.workspace.Pane
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.Tab
import com.example.noteapp.core.workspace.TabId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The strip a user actually touches.
 *
 * Composed for real, on the JVM. What this can see is composition and layout - whether the tabs
 * are there, labelled, and whether a tap reports the tab the user aimed at. What it cannot see is
 * the draw phase, so nothing here says anything about how the strip looks; see `InkDrawTest` for
 * the one place in this project that does look at pixels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w800dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // The tabs' round corners are hit-tested by it.
@OptIn(ExperimentalTestApi::class)
class TabStripTest {

    @get:Rule
    val compose = createComposeRule()

    private val activated = mutableListOf<TabId>()
    private val closed = mutableListOf<TabId>()
    private val newTabs = mutableListOf<PaneId>()
    private val splits = mutableListOf<SplitAxis>()
    private val libraries = mutableListOf<PaneId>()
    private val othersClosed = mutableListOf<TabId>()
    private val reopened = mutableListOf<TabId>()

    private val actions = TabStripActions(
        onActivate = { activated += it },
        onClose = { closed += it },
        onNewTab = { newTabs += it },
        onMoveTo = { _, _ -> },
        onReorder = { _, _ -> },
        onSplit = { splits += it },
        onClosePane = { },
        canSplit = { true },
        onShowLibrary = { libraries += it },
        onCloseOthers = { othersClosed += it },
        onReopen = { reopened += it },
    )

    private fun leaf(vararg titles: String): Pane.Leaf {
        val tabs = titles.mapIndexed { index, title ->
            Tab(TabId("tab$index"), NoteId("note00000000000$index"), title)
        }
        return Pane.Leaf(PaneId("pane"), tabs, tabs.firstOrNull()?.id)
    }

    private fun strip(leaf: Pane.Leaf, openNotes: OpenNotes = OpenNotes(leaf.tabs)) {
        compose.setContent {
            TabStrip(
                leaf = leaf,
                focused = true,
                otherPanes = emptyList(),
                actions = actions,
                // The window owns the drag, because a tab is often dropped on another pane than
                // the one it came from. A strip on its own gets a fresh one.
                drag = remember { TabDragState() },
                openNotes = openNotes,
            )
        }
    }

    /**
     * A drag is watched by the composition, not just recorded.
     *
     * All three of the drag's fields are read while drawing - the chip's offset follows the finger,
     * and the window shades the half of a pane the tab would land in. As plain properties they
     * would be perfectly correct and perfectly invisible: the drop would do the right thing while
     * nothing moved on screen, because nothing had subscribed to them. This is the cheapest thing
     * that fails if they stop being snapshot state.
     */
    /** Found on the iPad: the cross took more than half of a tab named "Two". */
    @Test
    fun theMiddleOfATabWithAShortNameIsNotItsCross() {
        strip(leaf("1", "Two"))
        for (tab in listOf("tab0", "tab1")) compose.onNodeWithTag(tabTag(TabId(tab))).performTouchInput { click(center) }
        assertEquals(emptyList(), closed)
        assertEquals(listOf(TabId("tab0"), TabId("tab1")), activated)
    }

    @Test
    fun movingADraggedTabIsSomethingTheCompositionCanSee() {
        val drag = TabDragState()
        var reads = 0
        compose.setContent {
            // Reading the drag inside a composable is what a chip's offset and the window's
            // highlight both do.
            reads += 1
            Text(text = "offset ${drag.offsetPx} of ${drag.dragged}")
        }
        compose.waitForIdle()
        val before = reads

        drag.start(TabId("tab0"), Offset.Zero)
        drag.move(40f, Offset(40f, 0f))
        compose.waitForIdle()

        assertTrue(reads > before, "a drag that moved did not reach the composition")
    }

    @Test
    fun everyTabIsListedByItsTitle() {
        strip(leaf("Lecture notes", "Shopping"))

        compose.onNodeWithText("Lecture notes").assertIsDisplayed()
        compose.onNodeWithText("Shopping").assertIsDisplayed()
    }

    /** A note with no title still needs something on its tab to aim at. */
    @Test
    fun anUntitledNoteStillHasALabel() {
        strip(leaf(""))

        compose.onNodeWithText("Untitled note").assertIsDisplayed()
    }

    @Test
    fun tappingATabReportsThatTab() {
        strip(leaf("Lecture notes", "Shopping"))

        compose.onNodeWithText("Shopping").performClick()

        assertEquals(listOf(TabId("tab1")), activated)
    }

    @Test
    fun theNewTabButtonAsksTheRightPane() {
        strip(leaf("Lecture notes"))

        compose.onNodeWithContentDescription("New tab").performClick()

        assertEquals(listOf(PaneId("pane")), newTabs)
    }

    @Test
    fun aSplitIsOfferedFromThePaneMenu() {
        strip(leaf("Lecture notes"))

        compose.onNodeWithContentDescription("Pane options").performClick()
        compose.onNodeWithText("Split beside").performClick()

        assertEquals(listOf(SplitAxis.ROW), splits)
    }

    /**
     * An empty strip still offers its buttons.
     *
     * Reachable with two panes open and one of them emptied: the pane shows the library, and its
     * strip is how a note gets back into it.
     */
    @Test
    fun anEmptyStripStillHasItsButtons() {
        strip(Pane.Leaf(PaneId("pane")))

        compose.onNodeWithContentDescription("New tab").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pane options").assertIsDisplayed()
    }

    @Test
    fun theLibraryIsTheFirstTabAndIsLitWhileItShows() {
        strip(leaf("Lecture notes").copy(activeTabId = null))

        val library = compose.onNodeWithTag(LIBRARY_TAB_TAG).assertIsSelected()
        val note = compose.onNodeWithTag(tabTag(TabId("tab0"))).assertIsNotSelected()
        assertTrue(library.fetchSemanticsNode().boundsInRoot.right <= note.fetchSemanticsNode().boundsInRoot.left + 1f)
        library.performClick()
        assertEquals(listOf(PaneId("pane")), libraries)
    }

    @Test
    fun aTabPulledOutOfTheStripIsClosedAndOneHardlyMovedIsNot() {
        strip(leaf("Lecture notes", "Shopping"))
        val tab = compose.onNodeWithTag(tabTag(TabId("tab1")))

        tab.performTouchInput { swipe(center, center + Offset(0f, 14.dp.toPx() + viewConfiguration.touchSlop), 120) }
        assertEquals(emptyList(), closed)
        tab.performTouchInput { swipe(center, center + Offset(0f, 60.dp.toPx() + viewConfiguration.touchSlop), 120) }
        assertEquals(listOf(TabId("tab1")), closed)
    }

    @Test
    fun theWheelPressedOnATabClosesIt() {
        strip(leaf("Lecture notes", "Shopping"))

        compose.onNodeWithTag(tabTag(TabId("tab1"))).performMouseInput { click(center, MouseButton.Tertiary) }

        assertEquals(listOf(TabId("tab1")), closed)
        assertEquals(emptyList(), activated)
    }

    @Test
    fun aTabHeldStillAsksForItsMenu() {
        strip(leaf("Lecture notes", "Shopping"))

        compose.onNodeWithTag(tabTag(TabId("tab0"))).performTouchInput { longClick() }
        compose.onNodeWithText("Close the others").performClick()

        assertEquals(listOf(TabId("tab0")), othersClosed)
    }

    @Test
    fun everyOpenNoteAndTheOnesClosedLatelyAreInOneList() {
        val far = Tab(TabId("far"), NoteId("note000000000009"), "In the other pane")
        val gone = Tab(TabId("gone"), NoteId("note000000000008"), "Closed before")
        val here = leaf("Lecture notes")
        strip(here, OpenNotes(here.tabs + far, setOf(far.id), listOf(gone)))

        compose.onNodeWithTag(OPEN_NOTES_TAG).performClick()
        compose.onNodeWithText("In the other pane").performClick()
        assertEquals(listOf(TabId("far")), activated)

        compose.onNodeWithTag(OPEN_NOTES_TAG).performClick()
        compose.onNodeWithText("Closed before").performClick()
        assertEquals(listOf(TabId("gone")), reopened)
    }

    @Test
    fun anUnusedStripHasNoListOfOpenNotes() {
        strip(Pane.Leaf(PaneId("pane")))

        compose.onNodeWithTag(OPEN_NOTES_TAG).assertDoesNotExist()
    }
}
