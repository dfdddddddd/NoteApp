package com.example.noteapp.core.workspace

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.NoteId
import kotlin.random.Random

/**
 * Ids for tabs and panes.
 *
 * Base62 like every other id in the app, and minted outside the edits so that a test can say
 * exactly which ids an operation produced. Twelve digits is far more than a session needs; these
 * never leave the device, so the length is about being obviously collision-free rather than about
 * ordering, which is what the document's object ids need theirs for.
 */
object WorkspaceIds {
    const val LENGTH: Int = 12

    fun tab(random: Random = Random.Default): TabId = TabId(Base62.random(LENGTH, random))

    fun pane(random: Random = Random.Default): PaneId = PaneId(Base62.random(LENGTH, random))
}

/*
 * Every structural change a user can make to the workspace, as pure functions.
 *
 * ## Why they all return a whole workspace
 *
 * A tab strip is the kind of UI that grows mutable state: an index here, a "last closed" there, a
 * boolean for whether the right pane exists. Each one is reasonable and together they are
 * untestable. These take a workspace and give back a workspace, and every one of them ends by
 * restoring the invariants (Workspace.normalised), so no sequence of edits can produce a tree that
 * will not render - and the whole feature can be driven from a JVM test with no Android in sight.
 *
 * ## Why some of them refuse
 *
 * An edit that cannot be done returns the workspace unchanged rather than throwing or doing
 * something approximate. Splitting past WorkspacePolicy.maxLeaves, opening a twenty-fifth tab, or
 * dragging a note onto a strip that already shows it are all reachable by ordinary gestures, and
 * the app asks first (canOpenIn, canSplit) so that a button can be disabled rather than tapped and
 * ignored.
 */

/** Whether [paneId] has room for another tab. */
fun Workspace.canOpenIn(paneId: PaneId, policy: WorkspacePolicy = WorkspacePolicy()): Boolean {
    val leaf = leaf(paneId) ?: return false
    return leaf.tabs.size < policy.maxTabsPerPane
}

/**
 * Whether [paneId] holds a tab that could be put into a pane of its own.
 *
 * The half of the question that is about the tree. The other half - whether that pane is large
 * enough to become two - is the caller's, because only the layout knows how large a pane is;
 * WorkspacePolicy.splitFits is where it is decided.
 */
fun Workspace.canSplit(
    paneId: PaneId,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Boolean = leafCount < policy.maxLeaves && leaf(paneId)?.activeTab != null

/** The focused pane's answer to [canSplit]. */
fun Workspace.canSplit(policy: WorkspacePolicy = WorkspacePolicy()): Boolean =
    canSplit(focusedPaneId, policy)

/**
 * Opens a note in a pane, or brings its tab forward if it is already there.
 *
 * Reusing the tab is what makes a note's identity feel real: tapping the same note twice in the
 * library should go back to where it was, not open a second copy of it with its own scroll
 * position. The same note in a *different* pane is a separate tab on purpose - that is what makes
 * "page one beside page ten" possible.
 *
 * A new tab lands after the active one, like a browser, so opening three notes from one keeps them
 * in the order they were opened rather than reversing them.
 */
fun Workspace.openNote(
    noteId: NoteId,
    title: String = "",
    inPane: PaneId? = null,
    random: Random = Random.Default,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    val target = inPane?.let { leaf(it) } ?: focusedLeaf
    target.holds(noteId)?.let { existing -> return activateTab(existing.id, policy) }
    if (!canOpenIn(target.id, policy)) return this
    val tab = Tab(id = WorkspaceIds.tab(random), noteId = noteId, title = title)
    // After the active tab, like a browser - or at the end when the pane is showing the library,
    // because then there is no "here" for it to be next to.
    val at = if (target.showsLibrary) {
        target.tabs.size
    } else {
        (target.activeIndex + 1).coerceIn(0, target.tabs.size)
    }
    return copy(
        root = root.mapPane(target.id) { pane ->
            (pane as Pane.Leaf).copy(
                tabs = pane.tabs.toMutableList().apply { add(at, tab) },
                activeTabId = tab.id,
            )
        },
        focusedPaneId = target.id,
    ).normalised(policy)
}

/**
 * Shows the library in a pane, leaving its tabs open.
 *
 * What the back arrow does. Closing the tab instead - which is what this did first - threw away
 * the note you had just been in every time you went to look at the library, and with it the place
 * you were reading. The tabs stay in the strip and one tap goes back to any of them.
 */
fun Workspace.showLibrary(
    paneId: PaneId = focusedPaneId,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    if (leaf(paneId) == null) return this
    return copy(
        root = root.mapPane(paneId) { pane -> (pane as Pane.Leaf).copy(activeTabId = null) },
        focusedPaneId = paneId,
    ).normalised(policy)
}

/** Brings a tab forward and moves the keyboard to its pane. */
fun Workspace.activateTab(tabId: TabId, policy: WorkspacePolicy = WorkspacePolicy()): Workspace {
    val owner = paneOf(tabId) ?: return this
    return copy(
        root = root.mapPane(owner.id) { pane -> (pane as Pane.Leaf).copy(activeTabId = tabId) },
        focusedPaneId = owner.id,
    ).normalised(policy)
}

/**
 * Closes a tab, remembering it so it can be reopened.
 *
 * The tab to its right becomes active, falling back to the left at the end of the strip. That is
 * the browser's rule and it is the right one for a strip you are working along: closing a finished
 * note moves you forward, not back to the beginning.
 *
 * A pane that loses its last tab stops existing and its sibling takes the space, which
 * [Workspace.normalised] does at whatever depth it happens; the focus follows the sibling rather
 * than jumping to the first pane on screen.
 */
fun Workspace.closeTab(tabId: TabId, policy: WorkspacePolicy = WorkspacePolicy()): Workspace {
    val owner = paneOf(tabId) ?: return this
    val index = owner.tabs.indexOfFirst { it.id == tabId }
    val tab = owner.tabs[index]
    val remaining = owner.tabs.filterNot { it.id == tabId }
    val nextActive = when {
        // Closing a tab you are not looking at changes nothing about what is on screen - which
        // includes the case where what is on screen is the library.
        owner.activeTabId != tabId -> owner.activeTabId
        remaining.isEmpty() -> null
        else -> remaining[index.coerceAtMost(remaining.size - 1)].id
    }
    val focus = if (remaining.isEmpty()) {
        siblingOf(owner.id)?.let { sibling ->
            buildList { collect(sibling, this) }.firstOrNull()?.id
        } ?: owner.id
    } else {
        focusedPaneId
    }
    return copy(
        root = root.mapPane(owner.id) { pane ->
            (pane as Pane.Leaf).copy(tabs = remaining, activeTabId = nextActive)
        },
        focusedPaneId = focus,
        closed = (listOf(Workspace.ClosedTab(tab, owner.id, index)) + closed)
            .take(policy.maxClosedTabs),
    ).prunedIfEmpty(setOf(owner.id), policy)
}

/** Closes every tab of a pane, and the pane with them. */
fun Workspace.closePane(paneId: PaneId, policy: WorkspacePolicy = WorkspacePolicy()): Workspace {
    val leaf = leaf(paneId) ?: return this
    val remembered = leaf.tabs.mapIndexed { index, tab -> Workspace.ClosedTab(tab, paneId, index) }
    val focus = siblingOf(paneId)
        ?.let { sibling -> buildList { collect(sibling, this) }.firstOrNull()?.id }
        ?: paneId
    return copy(
        root = root.mapPane(paneId) { Pane.Leaf(paneId) },
        focusedPaneId = focus,
        closed = (remembered.reversed() + closed).take(policy.maxClosedTabs),
    ).prunedIfEmpty(setOf(paneId), policy)
}

/**
 * Moves the focused tab into a new pane beside the one it was in.
 *
 * It *copied* the tab at first, on the grounds that splitting is for looking at two parts of one
 * note. A device disagreed - splitting is mostly for two different notes, and a copy leaves you
 * closing a duplicate every time - so it moves. Two views of one note are still reachable
 * deliberately: open the note again in the other pane.
 *
 * Moving the pane's *only* tab leaves that pane showing the library rather than collapsing the
 * split that was just asked for. That is not a special case bolted on; it is what makes the rule
 * one rule, and it is why an empty pane is a state the model allows (see
 * [Workspace.normalised]). The pane you were in becomes somewhere to put the next note.
 */
fun Workspace.splitFocused(
    axis: SplitAxis,
    random: Random = Random.Default,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    val source = focusedLeaf
    val tab = source.activeTab ?: return this
    return moveTabToNewPane(tab.id, source.id, axis, placeFirst = false, random, policy)
}

/**
 * Splits [besidePaneId] and moves [tabId] into the new half of it.
 *
 * What a tab dragged to the edge of a pane does, and what the split command is in terms of. The
 * tab is *moved*: it leaves the strip it was in, and if that strip was its last the pane it came
 * from stays as a library pane - unless it is the pane being split, in which case the split is
 * exactly "this note on one side, the library on the other".
 *
 * [placeFirst] is which side the dragged tab lands on, so dropping on the left edge of a pane puts
 * it on the left. Refused past [WorkspacePolicy.maxLeaves], or if the tab or the pane is not there.
 */
fun Workspace.moveTabToNewPane(
    tabId: TabId,
    besidePaneId: PaneId,
    axis: SplitAxis,
    placeFirst: Boolean = false,
    random: Random = Random.Default,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    if (leafCount >= policy.maxLeaves) return this
    val target = leaf(besidePaneId) ?: return this
    val source = paneOf(tabId) ?: return this
    val tab = source.tab(tabId) ?: return this

    // Taken out of its old strip first, so that splitting a pane the tab is already in does not
    // leave it in both halves. Done as a tree walk rather than on `target` directly, because the
    // source may be any other pane.
    val withoutTab = root.mapPane(source.id) { pane ->
        val leaf = pane as Pane.Leaf
        val remaining = leaf.tabs.filterNot { it.id == tabId }
        val index = leaf.tabs.indexOfFirst { it.id == tabId }
        val active = if (leaf.activeTabId == tabId) {
            remaining.getOrNull(index.coerceAtMost(remaining.size - 1))?.id
        } else {
            leaf.activeTabId
        }
        leaf.copy(tabs = remaining, activeTabId = active)
    }

    val newLeaf = Pane.Leaf(WorkspaceIds.pane(random), listOf(tab), tab.id)
    val remainder = (findIn(withoutTab, besidePaneId) as? Pane.Leaf) ?: return this
    val split = Pane.Split(
        id = WorkspaceIds.pane(random),
        axis = axis,
        first = if (placeFirst) newLeaf else remainder,
        second = if (placeFirst) remainder else newLeaf,
    )
    // Dragging a tab out of *another* pane can empty that pane, and an emptied pane goes. The
    // pane being split is the exception: it is left on the library on purpose, which is what
    // splitting a single-tab pane means.
    val emptied = if (source.id == besidePaneId) emptySet() else setOf(source.id)
    return copy(
        root = withoutTab.mapPane(besidePaneId) { split },
        focusedPaneId = newLeaf.id,
    ).prunedIfEmpty(emptied, policy)
}

private fun findIn(pane: Pane, id: PaneId): Pane? = when {
    pane.id == id -> pane
    pane is Pane.Split -> findIn(pane.first, id) ?: findIn(pane.second, id)
    else -> null
}

/**
 * Swaps the two halves of a split, and their sizes with them.
 *
 * A tap on the divider. The fraction is mirrored as well as the children exchanged, so each pane
 * keeps the size it had and simply changes side - which is what "flip them round" looks like.
 * Swapping the children alone would move the content *and* resize both panes, which reads as two
 * changes at once.
 */
fun Workspace.swapSplit(
    splitId: PaneId,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    if (pane(splitId) !is Pane.Split) return this
    return copy(
        root = root.mapPane(splitId) { pane ->
            val split = pane as Pane.Split
            split.copy(
                first = split.second,
                second = split.first,
                fraction = policy.clampFraction(1f - split.fraction),
            )
        },
    ).normalised(policy)
}

/** Opens a note in a new pane beside the focused one. The library's "open in split". */
fun Workspace.splitWithNote(
    noteId: NoteId,
    title: String = "",
    axis: SplitAxis,
    view: ViewAnchor? = null,
    random: Random = Random.Default,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    if (leafCount >= policy.maxLeaves) return this
    val source = focusedLeaf
    val newTab = Tab(id = WorkspaceIds.tab(random), noteId = noteId, title = title, view = view)
    val newLeaf = Pane.Leaf(WorkspaceIds.pane(random), listOf(newTab), newTab.id)
    val split = Pane.Split(
        id = WorkspaceIds.pane(random),
        axis = axis,
        first = source,
        second = newLeaf,
    )
    return copy(
        root = root.mapPane(source.id) { split },
        focusedPaneId = newLeaf.id,
    ).normalised(policy)
}

/**
 * Moves a tab to another position, in its own strip or another pane.
 *
 * One function for reordering and for dragging between panes, because they are the same edit and
 * splitting them would be two code paths that have to agree about what happens when the source
 * pane empties. A drag onto a strip that already shows that note is refused rather than merged:
 * the alternative is losing the dragged tab's view position with no visible reason.
 */
fun Workspace.moveTab(
    tabId: TabId,
    toPaneId: PaneId,
    toIndex: Int,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    val source = paneOf(tabId) ?: return this
    val target = leaf(toPaneId) ?: return this
    val tab = source.tab(tabId) ?: return this
    if (source.id != target.id) {
        if (target.holds(tab.noteId) != null) return this
        if (!canOpenIn(target.id, policy)) return this
    }
    val withoutTab = source.tabs.filterNot { it.id == tabId }
    val sourceActive = if (source.activeTabId == tabId) {
        val index = source.tabs.indexOfFirst { it.id == tabId }
        withoutTab.getOrNull(index.coerceAtMost(withoutTab.size - 1))?.id
    } else {
        source.activeTabId
    }

    if (source.id == target.id) {
        val at = toIndex.coerceIn(0, withoutTab.size)
        return copy(
            root = root.mapPane(source.id) { pane ->
                (pane as Pane.Leaf).copy(
                    tabs = withoutTab.toMutableList().apply { add(at, tab) },
                    activeTabId = pane.activeTabId,
                )
            },
        ).normalised(policy)
    }

    val at = toIndex.coerceIn(0, target.tabs.size)
    val moved = root
        .mapPane(source.id) { pane ->
            (pane as Pane.Leaf).copy(tabs = withoutTab, activeTabId = sourceActive)
        }
        .mapPane(target.id) { pane ->
            (pane as Pane.Leaf).copy(
                tabs = pane.tabs.toMutableList().apply { add(at, tab) },
                activeTabId = tab.id,
            )
        }
    // The pane the tab came from may have been its last: that one *is* an emptying, so it
    // collapses, while a pane left empty on purpose does not. See Workspace.normalised.
    return copy(root = moved, focusedPaneId = target.id).prunedIfEmpty(setOf(source.id), policy)
}

/** Reorders a tab within its own strip. */
fun Workspace.reorderTab(
    tabId: TabId,
    toIndex: Int,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    val owner = paneOf(tabId) ?: return this
    return moveTab(tabId, owner.id, toIndex, policy)
}

/** Reopens a closed tab - the latest, or [which] - where it was if that pane still exists. */
fun Workspace.reopenClosedTab(policy: WorkspacePolicy = WorkspacePolicy(), which: TabId? = null): Workspace {
    val entry = closed.firstOrNull { which == null || it.tab.id == which } ?: return this
    val target = leaf(entry.paneId) ?: focusedLeaf
    val rest = closed - entry
    // The note may have been reopened in that pane in the meantime; then there is nothing to do
    // but focus it, and the entry is still consumed so a second press reaches the one before.
    target.holds(entry.tab.noteId)?.let { existing ->
        return copy(closed = rest).activateTab(existing.id, policy)
    }
    if (!canOpenIn(target.id, policy)) return copy(closed = rest)
    // Back where it was if that pane is still there; otherwise at the end of whichever strip is
    // taking it, because a position remembered from a pane that no longer exists means nothing.
    val at = if (target.id == entry.paneId) {
        entry.index.coerceIn(0, target.tabs.size)
    } else {
        target.tabs.size
    }
    return copy(
        root = root.mapPane(target.id) { pane ->
            (pane as Pane.Leaf).copy(
                tabs = pane.tabs.toMutableList().apply { add(at, entry.tab) },
                activeTabId = entry.tab.id,
            )
        },
        focusedPaneId = target.id,
        closed = rest,
    ).normalised(policy)
}

fun Workspace.focusPane(paneId: PaneId, policy: WorkspacePolicy = WorkspacePolicy()): Workspace =
    if (leaf(paneId) == null) this else copy(focusedPaneId = paneId).normalised(policy)

/** Moves the keyboard to the next pane, wrapping. Panes run left to right, then top to bottom. */
fun Workspace.focusNextPane(policy: WorkspacePolicy = WorkspacePolicy()): Workspace =
    stepPane(1, policy)

fun Workspace.focusPreviousPane(policy: WorkspacePolicy = WorkspacePolicy()): Workspace =
    stepPane(-1, policy)

private fun Workspace.stepPane(by: Int, policy: WorkspacePolicy): Workspace {
    val order = leaves
    if (order.size < 2) return this
    val index = order.indexOfFirst { it.id == focusedLeaf.id }
    return focusPane(order[(index + by + order.size) % order.size].id, policy)
}

/** Brings the next tab of the focused pane forward, wrapping. */
fun Workspace.nextTab(policy: WorkspacePolicy = WorkspacePolicy()): Workspace =
    stepTab(1, policy)

fun Workspace.previousTab(policy: WorkspacePolicy = WorkspacePolicy()): Workspace =
    stepTab(-1, policy)

private fun Workspace.stepTab(by: Int, policy: WorkspacePolicy): Workspace {
    val leaf = focusedLeaf
    if (leaf.tabs.size < 2) return this
    val index = (leaf.activeIndex + by + leaf.tabs.size) % leaf.tabs.size
    return activateTab(leaf.tabs[index].id, policy)
}

/**
 * Activates the nth tab of the focused pane, counting from zero.
 *
 * Out of range does nothing, which is what Ctrl-7 should do in a pane holding three tabs. The one
 * exception is the browser convention for the *last* tab, which the caller spells as
 * `activateTabAt(Int.MAX_VALUE)`.
 */
fun Workspace.activateTabAt(index: Int, policy: WorkspacePolicy = WorkspacePolicy()): Workspace {
    val leaf = focusedLeaf
    if (leaf.tabs.isEmpty()) return this
    val resolved = if (index == Int.MAX_VALUE) leaf.tabs.size - 1 else index
    val tab = leaf.tabs.getOrNull(resolved) ?: return this
    return activateTab(tab.id, policy)
}

/** Moves a split's divider. */
fun Workspace.setFraction(
    splitId: PaneId,
    fraction: Float,
    policy: WorkspacePolicy = WorkspacePolicy(),
): Workspace {
    if (pane(splitId) !is Pane.Split) return this
    return copy(
        root = root.mapPane(splitId) { pane ->
            (pane as Pane.Split).copy(fraction = policy.clampFraction(fraction))
        },
    ).normalised(policy)
}

/** Records where a tab is being looked at, so a restored session comes back to the same view. */
fun Workspace.withView(tabId: TabId, view: ViewAnchor): Workspace = copy(
    root = root.mapLeaves { leaf ->
        if (leaf.tab(tabId) == null) {
            leaf
        } else {
            leaf.copy(tabs = leaf.tabs.map { if (it.id == tabId) it.copy(view = view) else it })
        }
    },
)

/** Relabels every tab showing a note, after a rename. */
fun Workspace.retitleNote(noteId: NoteId, title: String): Workspace = copy(
    root = root.mapLeaves { leaf ->
        leaf.copy(tabs = leaf.tabs.map { if (it.noteId == noteId) it.copy(title = title) else it })
    },
)

/**
 * Drops every tab whose note [exists] says nothing about, and the closed-tab entries with them.
 *
 * This is what makes a restored session safe. A note can be deleted on another device, or trashed
 * on this one from the library while a tab still holds it, and a tab pointing at a missing note
 * would be a row that opens nothing - or, worse, an editor opening a note that is not there.
 */
fun Workspace.retainNotes(
    policy: WorkspacePolicy = WorkspacePolicy(),
    exists: (NoteId) -> Boolean,
): Workspace {
    // Only panes that *had* tabs may be pruned for having none: a pane deliberately left on the
    // library keeps its place when a note somewhere else is deleted.
    val hadTabs = leaves.filter { it.tabs.isNotEmpty() }.map { it.id }.toSet()
    return copy(
        root = root.mapLeaves { leaf -> leaf.copy(tabs = leaf.tabs.filter { exists(it.noteId) }) },
        closed = closed.filter { exists(it.tab.noteId) },
    ).prunedIfEmpty(hadTabs, policy)
}

/** The pane that would take the space if [paneId] went away. */
internal fun Workspace.siblingOf(paneId: PaneId): Pane? = siblingIn(root, paneId)

private fun siblingIn(pane: Pane, paneId: PaneId): Pane? = when (pane) {
    is Pane.Leaf -> null
    is Pane.Split -> when {
        pane.first.id == paneId -> pane.second
        pane.second.id == paneId -> pane.first
        else -> siblingIn(pane.first, paneId) ?: siblingIn(pane.second, paneId)
    }
}

internal fun collect(pane: Pane, into: MutableList<Pane.Leaf>) {
    when (pane) {
        is Pane.Leaf -> into += pane
        is Pane.Split -> {
            collect(pane.first, into)
            collect(pane.second, into)
        }
    }
}
