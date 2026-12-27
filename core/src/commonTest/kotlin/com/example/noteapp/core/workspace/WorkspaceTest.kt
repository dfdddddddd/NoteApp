package com.example.noteapp.core.workspace

import com.example.noteapp.core.common.NoteId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The tab and split-pane model.
 *
 * Every one of these is a question a user can ask with one gesture, and the answers are decided
 * here rather than in a composable, which is the point of the model being pure: a tab strip is
 * exactly the kind of UI that otherwise accumulates an index here and a boolean there until
 * nothing about it can be tested.
 */
class WorkspaceTest {

    private val random = Random(7)
    private val policy = WorkspacePolicy()

    private fun note(n: Int) = NoteId("note00000000000$n")

    private fun workspace(): Workspace = Workspace.empty(WorkspaceIds.pane(random))

    private fun Workspace.open(n: Int, inPane: PaneId? = null): Workspace =
        openNote(note(n), "Note $n", inPane, random, policy)

    /** Two panes with a different note in each, which is what most of these want to start from. */
    private fun twoPanes(): Workspace = workspace().open(1)
        .splitWithNote(note(2), "Note 2", SplitAxis.ROW, random = random, policy = policy)

    /** Two panes showing the *same* note, which is now something you ask for deliberately. */
    private fun twoViewsOfOneNote(): Workspace = workspace().open(1)
        .splitWithNote(note(1), "Note 1", SplitAxis.ROW, random = random, policy = policy)

    // ------------------------------------------------------------------ opening

    @Test
    fun aFreshWorkspaceIsOneEmptyPane() {
        val fresh = workspace()
        assertTrue(fresh.isEmpty)
        assertEquals(1, fresh.leafCount)
        assertEquals(0, fresh.tabCount)
        assertNull(fresh.activeTab)
        // The focused pane is always a real leaf, so no caller has to handle its absence.
        assertEquals(fresh.root.id, fresh.focusedLeaf.id)
    }

    @Test
    fun openingANoteAddsATabAndMakesItActive() {
        val one = workspace().open(1)
        assertEquals(1, one.tabCount)
        assertEquals(note(1), one.activeNoteId)
        assertEquals("Note 1", one.activeTab?.title)
    }

    /** Tapping the same note again goes back to it; it does not open a second copy. */
    @Test
    fun openingANoteAlreadyOpenInThePaneActivatesItsTab() {
        val two = workspace().open(1).open(2)
        val again = two.open(1)

        assertEquals(2, again.tabCount, "a second tab was opened for a note already open")
        assertEquals(note(1), again.activeNoteId)
    }

    /** A browser opens a new tab *after* the current one, so a run of opens keeps its order. */
    @Test
    fun aNewTabLandsAfterTheActiveOne() {
        val opened = workspace().open(1).open(2).open(3)
        assertEquals(
            listOf(note(1), note(2), note(3)),
            opened.focusedLeaf.tabs.map { it.noteId },
        )

        // Go back to the first and open another: it belongs next to the tab it came from.
        val fromFirst = opened
            .activateTab(opened.focusedLeaf.tabs[0].id, policy)
            .open(4)
        assertEquals(
            listOf(note(1), note(4), note(2), note(3)),
            fromFirst.focusedLeaf.tabs.map { it.noteId },
        )
    }

    @Test
    fun aPaneTakesNoMoreTabsThanThePolicyAllows() {
        val small = WorkspacePolicy(maxTabsPerPane = 3)
        var filled = workspace()
        for (n in 1..3) {
            filled = filled.openNote(note(n), "Note $n", random = random, policy = small)
        }
        assertFalse(filled.canOpenIn(filled.focusedLeaf.id, small))

        val refused = filled.openNote(note(9), "Note 9", random = random, policy = small)
        assertEquals(filled, refused, "an open past the cap should change nothing at all")
    }

    // ------------------------------------------------------------------ closing

    /**
     * Closing moves you forward along the strip, which is what a browser does and the right answer
     * for a strip you are working through.
     */
    @Test
    fun closingATabActivatesTheOneToItsRight() {
        val three = workspace().open(1).open(2).open(3)
        val middle = three.focusedLeaf.tabs[1].id
        val closed = three.activateTab(middle, policy).closeTab(middle, policy)

        assertEquals(listOf(note(1), note(3)), closed.focusedLeaf.tabs.map { it.noteId })
        assertEquals(note(3), closed.activeNoteId)
    }

    @Test
    fun closingTheLastTabInTheStripFallsBackToTheLeft() {
        val three = workspace().open(1).open(2).open(3)
        val last = three.focusedLeaf.tabs[2].id
        val closed = three.closeTab(last, policy)
        assertEquals(note(2), closed.activeNoteId)
    }

    @Test
    fun closingATabThatIsNotActiveLeavesTheActiveOneAlone() {
        val three = workspace().open(1).open(2).open(3)
        val first = three.focusedLeaf.tabs[0].id
        val closed = three.closeTab(first, policy)
        assertEquals(note(3), closed.activeNoteId)
    }

    @Test
    fun closingTheOnlyTabLeavesAnEmptyPaneRatherThanNothing() {
        val one = workspace().open(1)
        val closed = one.closeTab(one.focusedLeaf.tabs.single().id, policy)

        assertTrue(closed.isEmpty)
        assertEquals(1, closed.leafCount)
        assertNotNull(closed.leaf(closed.focusedPaneId))
    }

    // ------------------------------------------------------------------ splitting

    /**
     * Splitting *moves* the tab. It copied it at first; a device asked for this.
     *
     * Copying is right if splitting is for reading two parts of one note, and wrong if it is
     * mostly for two different notes - which it is, and a copy leaves you closing a duplicate
     * every time.
     */
    @Test
    fun splittingMovesTheTabIntoTheNewPane() {
        val two = workspace().open(1).open(2)
        val split = two.splitFocused(SplitAxis.ROW, random, policy)

        assertEquals(2, split.leafCount)
        assertEquals(2, split.tabCount, "the tab moved, it was not copied")
        assertEquals(listOf(note(1), note(2)), split.visibleTabs.map { it.noteId })
        assertEquals(note(2), split.activeNoteId, "the new pane takes the keyboard")
        assertTrue(split.focusedLeaf.id != two.focusedLeaf.id)
    }

    /**
     * And splitting a pane's only tab leaves that pane on the library.
     *
     * Not a special case: it is what "move it" means when there is nothing else in the strip, and
     * the pane you were in becomes somewhere to put the next note. Collapsing the split instead
     * would make the gesture do nothing at all.
     */
    @Test
    fun splittingTheOnlyTabLeavesTheLibraryBehindRatherThanCollapsing() {
        val one = workspace().open(1)
        val split = one.splitFocused(SplitAxis.ROW, random, policy)

        assertEquals(2, split.leafCount)
        assertEquals(1, split.tabCount)
        assertEquals(note(1), split.activeNoteId)
        val left = split.leaves.first()
        assertTrue(left.isEmpty, "the pane it came from shows the library")
        assertTrue(left.showsLibrary)
    }

    /** Two views of one note are still reachable - by opening it again, deliberately. */
    @Test
    fun twoPanesCanStillShowOneNoteAsTwoTabs() {
        val both = twoViewsOfOneNote()

        assertEquals(2, both.leafCount)
        assertEquals(2, both.tabCount)
        assertEquals(setOf(note(1)), both.openNoteIds)
        val ids = both.leaves.map { it.activeTab?.id }
        assertEquals(2, ids.filterNotNull().distinct().size, "two tabs, so two places in the note")
    }

    @Test
    fun aSplitTabTakesItsViewWithIt() {
        val anchor = ViewAnchor(centreX = 120f, centreY = 900f, scale = 1.5f)
        val one = workspace().open(1)
        val placed = one.withView(one.focusedLeaf.tabs.single().id, anchor)
        val split = placed.splitFocused(SplitAxis.ROW, random, policy)

        assertEquals(anchor, split.activeTab?.view, "the same tab, so the same place in the note")
    }

    @Test
    fun splittingStopsAtThePolicysPaneCount() {
        val limit = WorkspacePolicy(maxLeaves = 2)
        val two = workspace().open(1).splitFocused(SplitAxis.ROW, random, limit)
        assertFalse(two.canSplit(limit))
        assertEquals(two, two.splitFocused(SplitAxis.COLUMN, random, limit))
    }

    @Test
    fun anEmptyPaneHasNothingToSplit() {
        val empty = workspace()
        assertFalse(empty.canSplit(policy))
        assertEquals(empty, empty.splitFocused(SplitAxis.ROW, random, policy))
    }

    /**
     * The one closing rule, at depth: a pane that loses its last tab stops existing and its
     * sibling takes the space, however deeply nested the split was.
     */
    @Test
    fun emptyingAPaneCollapsesTheSplitAndTheSiblingTakesTheSpace() {
        val three = twoPanes()
            .open(3)
            .splitFocused(SplitAxis.COLUMN, random, policy)
        assertEquals(3, three.leafCount)

        val closed = three.closeTab(three.activeTab!!.id, policy)

        assertEquals(2, closed.leafCount)
        assertTrue(closed.root is Pane.Split)
        assertNotNull(closed.leaf(closed.focusedPaneId), "the focus must land on a surviving pane")
    }

    /**
     * A pane left on the library by a split is not an *emptied* pane, and stays.
     *
     * Three panes: one on the library, one with each of two notes. Closing the last tab of the
     * second takes that pane away and leaves the other two - which is the whole reason pruning
     * names the pane the edit emptied instead of sweeping up every empty one.
     */
    @Test
    fun closingATabElsewhereLeavesADeliberatelyEmptyPaneAlone() {
        val three = workspace().open(1)
            .splitFocused(SplitAxis.ROW, random, policy)
            .open(2)
            .splitFocused(SplitAxis.COLUMN, random, policy)
        assertEquals(3, three.leafCount)
        assertTrue(three.leaves.first().isEmpty, "the pane the first split moved a tab out of")

        val noteOne = three.leaves.first { it.holds(note(1)) != null }
        val closed = three.closeTab(noteOne.holds(note(1))!!.id, policy)

        assertEquals(2, closed.leafCount)
        assertTrue(closed.leaves.any { it.isEmpty }, "the library pane is still there")
        assertEquals(setOf(note(2)), closed.openNoteIds)
    }

    @Test
    fun closingAPaneTakesEveryTabInItWithIt() {
        val split = twoPanes().open(3)
        assertEquals(listOf(note(2), note(3)), split.focusedLeaf.tabs.map { it.noteId })

        val closed = split.closePane(split.focusedLeaf.id, policy)

        assertEquals(1, closed.leafCount)
        assertEquals(listOf(note(1)), closed.focusedLeaf.tabs.map { it.noteId })
        // Both of them are on the closed list, newest first, so they can be brought back.
        assertEquals(listOf(note(3), note(2)), closed.closed.map { it.tab.noteId })
    }

    @Test
    fun aDividerIsClampedSoAPaneCannotBeHiddenByDraggingIt() {
        val split = workspace().open(1).splitFocused(SplitAxis.ROW, random, policy)
        val rootId = split.root.id

        assertEquals(
            policy.minFraction,
            (split.setFraction(rootId, 0f, policy).root as Pane.Split).fraction,
        )
        assertEquals(
            1f - policy.minFraction,
            (split.setFraction(rootId, 1f, policy).root as Pane.Split).fraction,
        )
        assertEquals(0.3f, (split.setFraction(rootId, 0.3f, policy).root as Pane.Split).fraction)
    }

    // ------------------------------------------------------------------ dragging to split

    /**
     * A tab dragged to the edge of a pane becomes a pane of its own.
     *
     * The gesture a device asked for: grab a tab in a full-screen pane and drop it against an
     * edge. It moves rather than copies, and [placeFirst] is which side it lands on, so dropping
     * on the left edge puts it on the left.
     */
    @Test
    fun aTabDroppedOnAnEdgeBecomesANewPaneOnThatSide() {
        val two = workspace().open(1).open(2)
        val pane = two.focusedLeaf.id
        val tab = two.focusedLeaf.holds(note(1))!!.id

        val right =
            two.moveTabToNewPane(tab, pane, SplitAxis.ROW, placeFirst = false, random, policy)

        assertEquals(2, right.leafCount)
        assertEquals(2, right.tabCount, "moved, not copied")
        assertEquals(listOf(note(2), note(1)), right.visibleTabs.map { it.noteId })
        assertEquals(note(1), right.activeNoteId, "the dropped tab takes the keyboard")

        val left = two.moveTabToNewPane(tab, pane, SplitAxis.ROW, placeFirst = true, random, policy)
        assertEquals(listOf(note(1), note(2)), left.visibleTabs.map { it.noteId })
    }

    @Test
    fun aTabDroppedOnAnEdgeCanSplitDownwardsToo() {
        val two = workspace().open(1).open(2)
        val pane = two.focusedLeaf.id
        val tab = two.focusedLeaf.holds(note(2))!!.id

        val below =
            two.moveTabToNewPane(tab, pane, SplitAxis.COLUMN, random = random, policy = policy)

        assertEquals(SplitAxis.COLUMN, (below.root as Pane.Split).axis)
        assertEquals(listOf(note(1), note(2)), below.visibleTabs.map { it.noteId })
    }

    /** A tab dragged from one pane to the edge of another leaves its own pane, and may empty it. */
    @Test
    fun aTabDraggedFromAnotherPaneCanSplitTheOneItLandsOn() {
        val split = twoPanes()
        val source = split.leaves.first { it.holds(note(1)) != null }
        val target = split.leaves.first { it.holds(note(2)) != null }
        val tab = source.holds(note(1))!!.id

        val dropped = split.moveTabToNewPane(
            tab,
            target.id,
            SplitAxis.COLUMN,
            random = random,
            policy = policy,
        )

        // The source pane held nothing else, so it went; what is left is the target split in two.
        assertEquals(2, dropped.leafCount)
        assertEquals(setOf(note(1), note(2)), dropped.openNoteIds)
        assertEquals(SplitAxis.COLUMN, (dropped.root as Pane.Split).axis)
        assertEquals(note(1), dropped.activeNoteId)
    }

    @Test
    fun droppingATabOnTheEdgeOfItsOwnSinglePaneLeavesTheLibraryBehind() {
        val one = workspace().open(1)
        val pane = one.focusedLeaf.id
        val tab = one.focusedLeaf.tabs.single().id

        val dropped =
            one.moveTabToNewPane(tab, pane, SplitAxis.ROW, random = random, policy = policy)

        assertEquals(2, dropped.leafCount)
        assertEquals(1, dropped.tabCount)
        assertTrue(dropped.leaves.first().isEmpty)
    }

    @Test
    fun droppingOnAnEdgeIsRefusedPastThePaneLimit() {
        val limit = WorkspacePolicy(maxLeaves = 2)
        val two = workspace().open(1).open(2).splitFocused(SplitAxis.ROW, random, limit)
        val tab = two.focusedLeaf.tabs.single().id

        assertEquals(
            two,
            two.moveTabToNewPane(
                tab,
                two.focusedLeaf.id,
                SplitAxis.COLUMN,
                random = random,
                policy = limit,
            ),
        )
    }

    @Test
    fun droppingATabThatIsNotThereDoesNothing() {
        val one = workspace().open(1)
        assertEquals(
            one,
            one.moveTabToNewPane(
                TabId("gone"),
                one.focusedLeaf.id,
                SplitAxis.ROW,
                random = random,
                policy = policy,
            ),
        )
        assertEquals(
            one,
            one.moveTabToNewPane(
                one.focusedLeaf.tabs.single().id,
                PaneId("nowhere"),
                SplitAxis.ROW,
                random = random,
                policy = policy,
            ),
        )
    }

    // ------------------------------------------------------------------ flipping a split

    /**
     * A tap on the divider swaps the two panes - and their sizes with them.
     *
     * Mirroring the fraction as well as exchanging the children is what makes it read as one
     * change: each pane keeps the size it had and simply changes side. Swapping the children alone
     * would move the content *and* resize both panes at once.
     */
    @Test
    fun flippingASplitExchangesThePanesAndMirrorsTheirSizes() {
        val split = twoPanes().setFraction(workspace().open(1).root.id, 0.5f, policy)
        val sized = split.setFraction(split.root.id, 0.3f, policy)
        assertEquals(listOf(note(1), note(2)), sized.visibleTabs.map { it.noteId })

        val flipped = sized.swapSplit(sized.root.id, policy)

        assertEquals(listOf(note(2), note(1)), flipped.visibleTabs.map { it.noteId })
        assertEquals(0.7f, (flipped.root as Pane.Split).fraction, absoluteTolerance = 1e-5f)
        assertEquals(2, flipped.leafCount)
    }

    @Test
    fun flippingTwiceIsWhereYouStarted() {
        val sized = twoPanes().setFraction(twoPanes().root.id, 0.35f, policy)
        val there = sized.swapSplit(sized.root.id, policy).swapSplit(sized.root.id, policy)

        assertEquals(sized.visibleTabs.map { it.noteId }, there.visibleTabs.map { it.noteId })
        assertEquals(
            (sized.root as Pane.Split).fraction,
            (there.root as Pane.Split).fraction,
            absoluteTolerance = 1e-5f,
        )
    }

    @Test
    fun flippingKeepsTheKeyboardWhereItWas() {
        val split = twoPanes()
        val focused = split.focusedPaneId

        assertEquals(focused, split.swapSplit(split.root.id, policy).focusedPaneId)
    }

    @Test
    fun thereIsNothingToFlipInALeafOrInAPaneThatIsNotThere() {
        val split = twoPanes()
        assertEquals(split, split.swapSplit(split.focusedLeaf.id, policy))
        assertEquals(split, split.swapSplit(PaneId("nowhere"), policy))
    }

    @Test
    fun aNestedSplitFlipsOnItsOwn() {
        val three = twoPanes().open(3).splitFocused(SplitAxis.COLUMN, random, policy)
        val outer = three.root as Pane.Split
        val inner = outer.second as Pane.Split

        val flipped = three.swapSplit(inner.id, policy)

        val flippedOuter = flipped.root as Pane.Split
        assertEquals(outer.first.id, flippedOuter.first.id, "the outer split is untouched")
        val flippedInner = flippedOuter.second as Pane.Split
        assertEquals(inner.second.id, flippedInner.first.id)
        assertEquals(inner.first.id, flippedInner.second.id)
    }

    // ------------------------------------------------------------------ moving tabs

    @Test
    fun aTabCanBeDraggedToAnotherPane() {
        val split = twoPanes()
        val target = split.focusedLeaf.id
        val source = split.leaves.first { it.id != target }
        val extra = split.openNote(note(3), "Note 3", source.id, random, policy)
        val dragged = extra.moveTab(extra.leaf(source.id)!!.holds(note(3))!!.id, target, 0, policy)

        assertEquals(listOf(note(3), note(2)), dragged.leaf(target)!!.tabs.map { it.noteId })
        assertEquals(listOf(note(1)), dragged.leaf(source.id)!!.tabs.map { it.noteId })
        assertEquals(note(3), dragged.activeNoteId, "the dragged tab arrives active")
    }

    @Test
    fun aTabCanBeReorderedInItsOwnStrip() {
        val three = workspace().open(1).open(2).open(3)
        val first = three.focusedLeaf.tabs[0].id
        val moved = three.reorderTab(first, 2, policy)

        assertEquals(listOf(note(2), note(3), note(1)), moved.focusedLeaf.tabs.map { it.noteId })
        assertEquals(note(3), moved.activeNoteId, "reordering must not change the active tab")
    }

    /**
     * Dragging a note onto a strip that already shows it is refused.
     *
     * The alternative is a strip with two identical labels, or silently discarding the dragged
     * tab - which takes its scroll position with it for no visible reason.
     */
    @Test
    fun aTabCannotBeDraggedOntoAPaneThatAlreadyShowsThatNote() {
        val both = twoViewsOfOneNote()
        val target = both.focusedLeaf.id
        val source = both.leaves.first { it.id != target }
        val tab = both.leaf(source.id)!!.tabs.single().id

        assertEquals(both, both.moveTab(tab, target, 0, policy))
    }

    @Test
    fun movingTheLastTabOutOfAPaneCollapsesIt() {
        // Two panes holding different notes, which is what "open in split" from the library makes.
        val split = workspace().open(1)
            .splitWithNote(note(2), "Note 2", SplitAxis.ROW, random = random, policy = policy)
        val target = split.focusedLeaf.id
        val source = split.leaves.first { it.id != target }
        val moved = split.moveTab(split.leaf(source.id)!!.tabs.single().id, target, 1, policy)

        assertEquals(1, moved.leafCount)
        assertEquals(listOf(note(2), note(1)), moved.focusedLeaf.tabs.map { it.noteId })
    }

    // ------------------------------------------------------------------ the library in a pane

    /**
     * The back arrow: the library, with the tabs left alone.
     *
     * Reported from a device: the back arrow should go to the main screen and not close the tab.
     * Closing it threw away the note you had just been in, and the place
     * you were reading in it, every time you went to look at the library.
     */
    @Test
    fun showingTheLibraryKeepsEveryTabOpen() {
        val two = workspace().open(1).open(2)

        val library = two.showLibrary(policy = policy)

        assertTrue(library.showsLibrary)
        assertNull(library.activeTab, "nothing is on screen but the library")
        assertEquals(2, library.tabCount, "the tabs are still there")
        assertEquals(setOf(note(1), note(2)), library.openNoteIds)
        assertTrue(library.visibleTabs.isEmpty(), "and none of them needs an editor")
    }

    @Test
    fun aTabCanBeGoneBackToFromTheLibrary() {
        val two = workspace().open(1).open(2)
        val library = two.showLibrary(policy = policy)
        val first = library.focusedLeaf.tabs.first().id

        val back = library.activateTab(first, policy)

        assertEquals(note(1), back.activeNoteId)
        assertFalse(back.showsLibrary)
    }

    /** "when i open some other tab to add it to the tab bar": at the end, not over anything. */
    @Test
    fun aNoteOpenedFromTheLibraryJoinsTheEndOfTheStrip() {
        val library = workspace().open(1).open(2).showLibrary(policy = policy)

        val opened = library.open(3)

        assertEquals(
            listOf(note(1), note(2), note(3)),
            opened.focusedLeaf.tabs.map { it.noteId },
        )
        assertEquals(note(3), opened.activeNoteId)
    }

    @Test
    fun openingANoteThatIsAlreadyOpenFromTheLibraryGoesBackToItsTab() {
        val library = workspace().open(1).open(2).showLibrary(policy = policy)

        val opened = library.open(1)

        assertEquals(2, opened.tabCount, "a second tab for a note already open")
        assertEquals(note(1), opened.activeNoteId)
    }

    @Test
    fun closingATabYouAreNotLookingAtLeavesTheLibraryShowing() {
        val library = workspace().open(1).open(2).showLibrary(policy = policy)
        val first = library.focusedLeaf.tabs.first().id

        val closed = library.closeTab(first, policy)

        assertTrue(closed.showsLibrary)
        assertEquals(setOf(note(2)), closed.openNoteIds)
    }

    @Test
    fun aPaneShowingTheLibraryCanBeSplitFromAnotherPane() {
        val split = workspace().open(1)
            .splitWithNote(note(2), "Note 2", SplitAxis.ROW, random = random, policy = policy)
        val library = split.showLibrary(split.leaves.first().id, policy)

        assertEquals(2, library.leafCount, "a pane showing the library is still a pane")
        assertEquals(1, library.visibleTabs.size)
    }

    @Test
    fun showingTheLibraryInAPaneThatDoesNotExistChangesNothing() {
        val one = workspace().open(1)
        assertEquals(one, one.showLibrary(PaneId("nowhere"), policy))
    }

    // ------------------------------------------------------------------ keyboard

    @Test
    fun theKeyboardWalksTheStripAndWrapsRound() {
        val three = workspace().open(1).open(2).open(3)
        assertEquals(note(1), three.nextTab(policy).activeNoteId)
        assertEquals(note(2), three.previousTab(policy).activeNoteId)
        val wrapped = three.nextTab(policy).nextTab(policy).previousTab(policy)
        assertEquals(note(1), wrapped.activeNoteId)
    }

    @Test
    fun aNumberGoesStraightToATabAndTheLastOneIsReachable() {
        val three = workspace().open(1).open(2).open(3)
        assertEquals(note(1), three.activateTabAt(0, policy).activeNoteId)
        assertEquals(note(2), three.activateTabAt(1, policy).activeNoteId)
        assertEquals(note(3), three.activateTabAt(Int.MAX_VALUE, policy).activeNoteId)
        // Ctrl-7 in a pane of three tabs does nothing, rather than something arbitrary.
        assertEquals(three, three.activateTabAt(6, policy))
    }

    @Test
    fun theKeyboardWalksThePanesAndWrapsRound() {
        val split = workspace().open(1).splitFocused(SplitAxis.ROW, random, policy)
        val first = split.leaves[0].id
        val second = split.leaves[1].id

        val moved = split.focusPane(first, policy).focusNextPane(policy)
        assertEquals(second, moved.focusedLeaf.id)
        assertEquals(first, moved.focusNextPane(policy).focusedLeaf.id)
    }

    @Test
    fun theKeyboardWalksThePanesBackwardsToo() {
        val three = workspace().open(1)
            .splitFocused(SplitAxis.ROW, random, policy)
            .splitFocused(SplitAxis.COLUMN, random, policy)
        assertEquals(3, three.leafCount)

        val order = three.leaves.map { it.id }
        val back = three.focusPane(order[0], policy).focusPreviousPane(policy)
        assertEquals(order[2], back.focusedLeaf.id, "walking back from the first wraps to the last")
        assertEquals(order[1], back.focusPreviousPane(policy).focusedLeaf.id)
    }

    @Test
    fun walkingPanesDoesNothingWithOnlyOne() {
        val one = workspace().open(1)
        assertEquals(one, one.focusNextPane(policy))
    }

    // ------------------------------------------------------------------ reopening

    @Test
    fun aClosedTabComesBackWhereItWas() {
        val three = workspace().open(1).open(2).open(3)
        val middle = three.focusedLeaf.tabs[1].id
        val closed = three.closeTab(middle, policy)
        val reopened = closed.reopenClosedTab(policy)

        assertEquals(listOf(note(1), note(2), note(3)), reopened.focusedLeaf.tabs.map { it.noteId })
        assertEquals(note(2), reopened.activeNoteId)
        assertTrue(reopened.closed.isEmpty(), "the entry should be consumed")
    }

    @Test
    fun reopeningWalksBackThroughTheClosedTabs() {
        val three = workspace().open(1).open(2).open(3)
        val once = three.closeTab(three.focusedLeaf.tabs[2].id, policy)
        val twice = once.closeTab(once.focusedLeaf.tabs[1].id, policy)

        val back = twice.reopenClosedTab(policy)
        assertEquals(note(2), back.activeNoteId)
        val further = back.reopenClosedTab(policy)
        assertEquals(note(3), further.activeNoteId)
        assertEquals(workspace().open(1).open(2).open(3).tabCount, further.tabCount)
    }

    @Test
    fun theClosedListIsBoundedSoASessionFileCannotGrowForever() {
        val small = WorkspacePolicy(maxClosedTabs = 2, maxTabsPerPane = 10)
        var open = workspace()
        for (n in 1..5) open = open.openNote(note(n), "Note $n", random = random, policy = small)
        var closed = open
        for (tab in open.focusedLeaf.tabs) closed = closed.closeTab(tab.id, small)

        assertEquals(2, closed.closed.size)
    }

    @Test
    fun reopeningWhenThePaneIsGoneUsesTheFocusedOne() {
        val split = workspace().open(1)
            .splitWithNote(note(2), "Note 2", SplitAxis.ROW, random = random, policy = policy)
        val lost = split.closePane(split.focusedLeaf.id, policy)
        assertEquals(1, lost.leafCount)

        // At the end of the strip that took it: the index it remembers belonged to a pane that
        // no longer exists, so honouring it would drop the tab at an arbitrary position.
        val reopened = lost.reopenClosedTab(policy)
        assertEquals(1, reopened.leafCount)
        assertEquals(listOf(note(1), note(2)), reopened.focusedLeaf.tabs.map { it.noteId })
        assertEquals(note(2), reopened.activeNoteId)
    }

    /**
     * Reopening a tab whose note is already open in the pane that would take it just focuses it.
     *
     * Reachable by closing a split pane and pressing reopen: the sibling already shows that note,
     * and a second tab for it in one strip is exactly what the model does not allow.
     */
    @Test
    fun reopeningIntoAPaneThatAlreadyShowsTheNoteFocusesIt() {
        val split = workspace().open(1).splitFocused(SplitAxis.ROW, random, policy)
        val lost = split.closePane(split.focusedLeaf.id, policy)

        val reopened = lost.reopenClosedTab(policy)
        assertEquals(1, reopened.tabCount)
        assertEquals(note(1), reopened.activeNoteId)
        assertTrue(reopened.closed.isEmpty())
    }

    @Test
    fun reopeningANoteSomebodyAlreadyReopenedJustFocusesIt() {
        val two = workspace().open(1).open(2)
        val closed = two.closeTab(two.focusedLeaf.tabs[1].id, policy)
        val manually = closed.open(2)
        val reopened = manually.reopenClosedTab(policy)

        assertEquals(2, reopened.tabCount, "a duplicate tab was created")
        assertEquals(note(2), reopened.activeNoteId)
        assertTrue(reopened.closed.isEmpty())
    }

    // ------------------------------------------------------------------ bookkeeping

    @Test
    fun everyOpenNoteIsReportedSoTheSessionLayerCanHoldThemOpen() {
        val split = workspace().open(1).open(2).splitFocused(SplitAxis.ROW, random, policy)
        val more = split.open(3)

        assertEquals(setOf(note(1), note(2), note(3)), more.openNoteIds)
        // Only one tab per pane is on screen, which is what needs an editor and a render cache.
        assertEquals(2, more.visibleTabs.size)
    }

    @Test
    fun aRenameRelabelsEveryTabShowingThatNote() {
        val renamed = twoViewsOfOneNote().retitleNote(note(1), "Shopping")

        assertEquals(listOf("Shopping", "Shopping"), renamed.leaves.map { it.activeTab?.title })
    }

    @Test
    fun aViewIsRememberedPerTabAndNotPerNote() {
        val split = twoViewsOfOneNote()
        val left = split.leaves[0].activeTab!!.id
        val right = split.leaves[1].activeTab!!.id
        val placed = split
            .withView(left, ViewAnchor(0f, 0f, 1f))
            .withView(right, ViewAnchor(0f, 5_000f, 0.5f))

        assertEquals(1f, placed.tab(left)!!.view?.scale)
        assertEquals(0.5f, placed.tab(right)!!.view?.scale)
        assertEquals(5_000f, placed.tab(right)!!.view?.centreY)
    }

    /** A note deleted elsewhere must not leave a tab that opens nothing. */
    @Test
    fun tabsForNotesThatNoLongerExistAreDropped() {
        // The left pane holds both notes; the right one holds only the second.
        val split = workspace().open(1).open(2).splitFocused(SplitAxis.ROW, random, policy)
        val alive = setOf(note(1))
        val kept = split.retainNotes(policy) { it in alive }

        assertEquals(setOf(note(1)), kept.openNoteIds)
        assertEquals(1, kept.leafCount, "the pane left with no tabs should have collapsed")
        assertNotNull(kept.leaf(kept.focusedPaneId))
    }

    @Test
    fun retainingNotesWithNothingAliveLeavesAUsableEmptyWorkspace() {
        val split = workspace().open(1).splitFocused(SplitAxis.ROW, random, policy)
        val kept = split.retainNotes(policy) { false }

        assertTrue(kept.isEmpty)
        assertEquals(1, kept.leafCount)
        assertEquals(kept.root.id, kept.focusedLeaf.id)
    }

    // ------------------------------------------------------------------ repair

    /**
     * A session file is written by a build that may be older or newer, and can be stale in ways
     * nobody is at fault for. Being unable to start is far worse than losing a tab, so a workspace
     * that disagrees with itself is repaired into one that renders.
     */
    @Test
    fun aWorkspaceThatDisagreesWithItselfIsRepairedRatherThanRejected() {
        val tabId = TabId("tab1")
        val ghost = Workspace(
            root = Pane.Split(
                id = PaneId("split"),
                axis = SplitAxis.ROW,
                first = Pane.Leaf(
                    PaneId("left"),
                    tabs = listOf(
                        Tab(tabId, note(1)),
                        // The same tab id twice, and the same note twice in one strip.
                        Tab(tabId, note(2)),
                        Tab(TabId("tab2"), note(1)),
                    ),
                    activeTabId = TabId("gone"),
                ),
                second = Pane.Leaf(PaneId("right")),
                fraction = 4f,
            ),
            focusedPaneId = PaneId("nowhere"),
        ).normalised(policy)

        // The split survives with its empty half - an empty pane is the library, not a fault -
        // and the duplicates are gone from the half that had them.
        assertEquals(2, ghost.leafCount)
        assertEquals(listOf(note(1)), ghost.focusedLeaf.tabs.map { it.noteId })
        // An active id naming nothing shows the library rather than a tab nobody chose.
        assertNull(ghost.focusedLeaf.activeTabId)
        assertTrue(ghost.focusedLeaf.showsLibrary)
        assertEquals(PaneId("left"), ghost.focusedPaneId, "an unknown focus falls to a real pane")
    }

    @Test
    fun aSplitWithTwoEmptyHalvesBecomesOneEmptyPane() {
        val both = Workspace(
            root = Pane.Split(
                id = PaneId("split"),
                axis = SplitAxis.COLUMN,
                first = Pane.Leaf(PaneId("top")),
                second = Pane.Leaf(PaneId("bottom")),
            ),
            focusedPaneId = PaneId("top"),
        ).normalised(policy)

        assertTrue(both.isEmpty)
        assertEquals(1, both.leafCount)
        assertEquals(both.root.id, both.focusedLeaf.id)
    }

    @Test
    fun theSameNoteIsAllowedInTwoPanesButNotInOneStrip() {
        val both = twoViewsOfOneNote()
        assertEquals(2, both.tabCount)
        assertEquals(1, both.openNoteIds.size)

        val sameAgain = both.open(1)
        assertEquals(2, sameAgain.tabCount, "a second tab for the same note in one strip")
    }

    // ------------------------------------------------------------------ policy

    /**
     * A split is offered where both halves of *that pane* would be usable.
     *
     * The question is about the pane, not the window, which is the correction a device prompted:
     * the old form asked whether the window could hold `panes + 1` minimum widths, so the bottom
     * half of a horizontal split - as wide as the whole window - could not be halved sideways on
     * any device. A measured pane has every ancestor split already in it, so nothing here counts
     * panes.
     */
    @Test
    fun aSplitIsOnlyOfferedWhereBothHalvesOfThePaneWouldBeUsable() {
        val phonePortrait = 392f
        val tabletLandscape = 1_280f

        assertTrue(policy.splitFits(phonePortrait), "a phone holds two 196 dp columns")
        assertTrue(policy.splitFits(tabletLandscape))
        // Half this tablet halves again - 320 dp each; a quarter of it does not.
        assertTrue(policy.splitFits(tabletLandscape / 2f))
        assertFalse(policy.splitFits(tabletLandscape / 4f), "two 160 dp slivers is not a split")
        assertFalse(policy.splitFits(policy.minPaneDp * 2f - 1f), "one dp short")
        assertTrue(policy.splitFits(policy.minPaneDp * 2f), "and exactly enough")
    }

    /** A pane with no tab in it has nothing to split, whichever pane is asked about. */
    @Test
    fun theSplitQuestionCanBeAskedOfAnyPaneNotJustTheFocusedOne() {
        val two = twoPanes()
        val (first, second) = two.leaves.map { it.id }
        assertTrue(two.canSplit(first, policy))
        assertTrue(two.canSplit(second, policy))

        val libraryOnTheLeft = two.showLibrary(first, policy)
        assertFalse(libraryOnTheLeft.canSplit(first, policy), "a pane on the library has no tab")
        assertTrue(libraryOnTheLeft.canSplit(second, policy))
        assertFalse(libraryOnTheLeft.canSplit(PaneId("nowhere"), policy))
    }

    @Test
    fun oneOfSeveralClosedTabsIsReopenedAndTheRestStayClosed() {
        val pane = PaneId("p")
        val tabs = (1..3).map { Tab(TabId("t$it"), NoteId("n$it"), "Note $it") }
        val all = Workspace(Pane.Leaf(pane, tabs, tabs[0].id), pane)
        val closed = tabs.fold(all) { w, tab -> w.closeTab(tab.id) }
        val back = closed.reopenClosedTab(which = tabs[1].id)
        assertEquals(listOf(NoteId("n2")), back.focusedLeaf.tabs.map { it.noteId })
        assertEquals(tabs[1].id, back.activeTab?.id)
        assertEquals(setOf("t1", "t3"), back.closed.map { it.tab.id.value }.toSet())
        assertEquals(back, back.reopenClosedTab(which = TabId("gone")))
    }
}
