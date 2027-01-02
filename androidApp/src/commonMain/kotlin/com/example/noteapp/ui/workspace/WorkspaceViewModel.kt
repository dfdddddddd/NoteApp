package com.example.noteapp.ui.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.tools.KeyCommand
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.TabId
import com.example.noteapp.core.workspace.ViewAnchor
import com.example.noteapp.core.workspace.Workspace
import com.example.noteapp.core.workspace.WorkspacePolicy
import com.example.noteapp.core.workspace.WorkspaceStore
import com.example.noteapp.core.workspace.activateTab
import com.example.noteapp.core.workspace.canSplit
import com.example.noteapp.core.workspace.closePane
import com.example.noteapp.core.workspace.closeTab
import com.example.noteapp.core.workspace.focusNextPane
import com.example.noteapp.core.workspace.focusPane
import com.example.noteapp.core.workspace.focusPreviousPane
import com.example.noteapp.core.workspace.moveTab
import com.example.noteapp.core.workspace.moveTabToNewPane
import com.example.noteapp.core.workspace.nextTab
import com.example.noteapp.core.workspace.openNote
import com.example.noteapp.core.workspace.previousTab
import com.example.noteapp.core.workspace.reopenClosedTab
import com.example.noteapp.core.workspace.reorderTab
import com.example.noteapp.core.workspace.retainNotes
import com.example.noteapp.core.workspace.retitleNote
import com.example.noteapp.core.workspace.setFraction
import com.example.noteapp.core.workspace.showLibrary
import com.example.noteapp.core.workspace.splitFocused
import com.example.noteapp.core.workspace.splitWithNote
import com.example.noteapp.core.workspace.swapSplit
import com.example.noteapp.core.workspace.withView
import com.example.noteapp.language.appText
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The open tabs and panes, as the screen's single source of truth.
 *
 * Thin on purpose. Every structural decision is in `core/workspace`, which is pure and tested; this
 * holds the store, labels tabs from the library, decides when the session is worth writing, and
 * turns a key command into the matching edit. Anything that looks like a rule - what happens to the
 * focus when a pane empties, whether a note may be opened twice - is deliberately not here.
 */
class WorkspaceViewModel(
    private val store: WorkspaceStore,
    private val repository: LibraryRepository,
    val policy: WorkspacePolicy = WorkspacePolicy(),
    /**
     * Where the database and the session file are touched.
     *
     * A parameter so a test can hand in its own scheduler and know when the work has finished;
     * without it, restoring a session is a race against a dispatcher the test does not control.
     */
    private val ioContext: CoroutineContext = ioDispatcher,
) : ViewModel() {

    val workspace: StateFlow<Workspace> = store.workspace

    private val _picker = MutableStateFlow<PaneId?>(null)

    /**
     * The pane waiting for a note to be chosen, if any.
     *
     * A browser's new-tab button opens a blank page; here a tab *is* a note, so the button asks
     * which one. Keeping that as one nullable pane id rather than a boolean means the answer lands
     * in the pane that asked, even if the focus moved while the sheet was open.
     */
    val picker: StateFlow<PaneId?> = _picker.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * How wide the window is, in density-independent pixels, for the split policy.
     *
     * Set by the screen once it has been measured. Zero means "not measured yet", which refuses
     * splits rather than guessing - the same rule the canvas follows about its first viewport.
     */
    var windowWidthDp: Float = 0f
    var windowHeightDp: Float = 0f

    /**
     * How large each pane is, as the layout last measured it.
     *
     * Splitting a pane is a question about *that pane*, not about the window: the lower half of a
     * horizontal split is as wide as the window and half as tall, and asking the window whether a
     * third pane fits gets the second of those two numbers wrong. A measured pane has every
     * ancestor split already in it, so this map is the whole of what the policy needs.
     *
     * A plain map rather than snapshot state: it is written during layout and read when a menu is
     * built or a tab is dropped, never during composition of anything that must repaint when it
     * changes. [windowWidthDp] is kept for the one frame before a pane has been measured.
     */
    private val paneExtents = mutableMapOf<PaneId, PaneExtent>()

    /** Reported by the layout for each pane, in dp, every time the pane is measured. */
    fun setPaneExtent(paneId: PaneId, widthDp: Float, heightDp: Float) {
        paneExtents[paneId] = PaneExtent(widthDp, heightDp)
    }

    /** Reported when a pane leaves the tree, so a reused id cannot inherit its size. */
    fun forgetPaneExtent(paneId: PaneId) {
        paneExtents.remove(paneId)
    }

    /** Reads the session back, dropping tabs for notes the library no longer has. */
    fun restore() {
        viewModelScope.launch {
            val restored = withContext(ioContext) {
                store.load { noteId -> repository.note(noteId)?.isTrashed == false }
            }
            // Labels can be stale: a note renamed on another device, or by the library while this
            // session was stored. The index is the authority, so they are refreshed on the way in.
            var relabelled = restored
            for (noteId in restored.openNoteIds) {
                val title = repository.note(noteId)?.title ?: continue
                relabelled = relabelled.retitleNote(noteId, title)
            }
            if (relabelled != restored) store.set(relabelled)
        }
    }

    // ----------------------------------------------------------------- opening

    /** [known] is the note's title from whoever has it at hand, which saves waiting for the database. */
    fun openNote(noteId: NoteId, inPane: PaneId? = null, known: String? = null) {
        val title = known ?: repository.note(noteId)?.title ?: ""
        val target = inPane ?: store.current.focusedPaneId
        val before = store.current
        change { it.openNote(noteId, title, target, policy = policy) }
        if (store.current == before) {
            _message.value = appText(Res.string.tabs_limit, policy.maxTabsPerPane)
        }
        _picker.value = null
        markOpened(noteId)
    }

    /** Opens a note in a new pane beside the focused one. The library's "open in split". */
    fun openNoteInSplit(noteId: NoteId, axis: SplitAxis = SplitAxis.ROW) {
        if (!hasRoomForAnotherPane(store.current.focusedPaneId, axis)) {
            refuseSplit(axis)
            return
        }
        val title = repository.note(noteId)?.title ?: ""
        change { it.splitWithNote(noteId, title, axis, policy = policy) }
        _picker.value = null
        markOpened(noteId)
    }

    private fun markOpened(noteId: NoteId) {
        viewModelScope.launch {
            withContext(ioContext) { runCatching { repository.markOpened(noteId) } }
        }
    }

    // ----------------------------------------------------------------- tabs and panes

    fun activate(tabId: TabId) = change { it.activateTab(tabId, policy) }

    /**
     * Shows the library in a pane without closing its tabs. What the back arrow does.
     *
     * Flushed, because which pane is showing what is part of where the user was.
     */
    fun showLibrary(paneId: PaneId? = null) = change {
        it.showLibrary(paneId ?: it.focusedPaneId, policy)
    }

    fun close(tabId: TabId) = change { it.closeTab(tabId, policy) }

    fun closeActiveTab() {
        val tab = store.current.activeTab ?: return
        close(tab.id)
    }

    fun closePane(paneId: PaneId) = change { it.closePane(paneId, policy) }

    fun closeFocusedPane() = closePane(store.current.focusedPaneId)

    fun focus(paneId: PaneId) = change { it.focusPane(paneId, policy) }

    fun focusNextPane() = change { it.focusNextPane(policy) }

    fun focusPreviousPane() = change { it.focusPreviousPane(policy) }

    fun nextTab() = change { it.nextTab(policy) }

    fun previousTab() = change { it.previousTab(policy) }

    /** Reopens a closed tab: the latest, or the one named. */
    fun reopenClosedTab(tabId: TabId? = null) = change { it.reopenClosedTab(policy, tabId) }

    /** Closes every tab in [tabId]'s pane but that one. They can all be reopened. */
    fun closeOthers(tabId: TabId) = change { workspace ->
        workspace.paneOf(tabId)?.tabs.orEmpty().filter { it.id != tabId }.fold(workspace) { w, tab -> w.closeTab(tab.id, policy) }
    }

    fun moveTab(tabId: TabId, toPaneId: PaneId, toIndex: Int) =
        change { it.moveTab(tabId, toPaneId, toIndex, policy) }

    fun reorderTab(tabId: TabId, toIndex: Int) =
        change { it.reorderTab(tabId, toIndex, policy) }

    /**
     * Moves a tab into a pane of its own beside another, which is what a drop on an edge does.
     *
     * Refused when there is no room for another pane, with the same message the split button
     * gives - a drag that is silently ignored reads as the app having missed the gesture.
     */
    fun dropTabOnEdge(tabId: TabId, paneId: PaneId, axis: SplitAxis, placeFirst: Boolean) {
        if (!hasRoomForAnotherPane(paneId, axis)) {
            refuseSplit(axis)
            return
        }
        change {
            it.moveTabToNewPane(tabId, paneId, axis, placeFirst, policy = policy)
        }
    }

    /** Swaps the two halves of a split, and their sizes with them. A tap on the divider. */
    fun flip(splitId: PaneId) = change { it.swapSplit(splitId, policy) }

    fun split(axis: SplitAxis) {
        val paneId = store.current.focusedPaneId
        if (!splitFits(paneId, axis)) {
            refuseSplit(axis)
            return
        }
        change { it.splitFocused(axis, policy = policy) }
    }

    /**
     * Whether [paneId] is large enough along [axis] to become two panes.
     *
     * Separate from [splitFits] because the two questions differ in one case that is easy to
     * reach: an empty pane has no tab to split, but a note can still be opened *beside* it.
     */
    fun hasRoomForAnotherPane(paneId: PaneId, axis: SplitAxis): Boolean {
        if (store.current.leafCount >= policy.maxLeaves) return false
        return policy.splitFits(extentDp(paneId, axis))
    }

    /** Whether the pane's active tab can be put into a pane of its own. */
    fun splitFits(paneId: PaneId, axis: SplitAxis): Boolean =
        store.current.canSplit(paneId, policy) && hasRoomForAnotherPane(paneId, axis)

    /**
     * How much room [paneId] has along [axis], in dp.
     *
     * The measured size when there is one. Before a pane's first layout pass there is only the
     * window, and an even share of it is exact for a single pane and for a uniform split; the
     * whole window would be the wrong fallback, because it would offer a split that then does not
     * fit. A window of zero - nothing measured at all - refuses every split rather than guessing.
     */
    private fun extentDp(paneId: PaneId, axis: SplitAxis): Float {
        paneExtents[paneId]?.along(axis)?.takeIf { it > 0f }?.let { return it }
        val window = if (axis == SplitAxis.ROW) windowWidthDp else windowHeightDp
        return window / store.current.leafCount.coerceAtLeast(1)
    }

    /**
     * Why a split was refused, in the words of the thing that was too small.
     *
     * "Not enough room" was true and useless: it left the user to guess whether the app meant the
     * window, the pane, the number of panes or the number of tabs. Naming the pane and the
     * direction says what to do about it - close a pane, or split the other way.
     */
    private fun refuseSplit(axis: SplitAxis) {
        _message.value = if (store.current.leafCount >= policy.maxLeaves) {
            appText(Res.string.panes_limit, policy.maxLeaves)
        } else if (axis == SplitAxis.ROW) {
            appText(Res.string.pane_too_narrow)
        } else {
            appText(Res.string.pane_too_short)
        }
    }

    fun setFraction(paneId: PaneId, fraction: Float) =
        change { it.setFraction(paneId, fraction, policy) }

    // ----------------------------------------------------------------- the note picker

    fun askForNote(paneId: PaneId? = null) {
        _picker.value = paneId ?: store.current.focusedPaneId
    }

    fun dismissPicker() {
        _picker.value = null
    }

    fun dismissMessage() {
        _message.value = null
    }

    // ----------------------------------------------------------------- bookkeeping

    /**
     * Records where a tab is being looked at.
     *
     * Not flushed: a pan produces one of these per frame, and the session file is not worth a
     * write per frame. It rides along on the next structural edit or on [flush] when the app goes
     * to the background.
     */
    fun recordView(tabId: TabId, viewport: Viewport, widthPx: Float, heightPx: Float) {
        if (widthPx <= 0f || heightPx <= 0f) return
        val anchor = ViewAnchor(
            centreX = viewport.toPageX(widthPx / 2f),
            centreY = viewport.toPageY(heightPx / 2f),
            scale = viewport.scale,
            zoomLocked = viewport.zoomLocked,
        )
        if (store.current.tab(tabId)?.view == anchor) return
        store.update { it.withView(tabId, anchor) }
    }

    fun retitle(noteId: NoteId, title: String) = store.update { it.retitleNote(noteId, title) }

    /**
     * Closes every tab showing a note that has just left the library.
     *
     * Trashing a note while it is open would otherwise leave a tab for something the user has
     * thrown away - it would still open, because the files are still there until the trash is
     * emptied, which makes it worse rather than better.
     */
    fun forgetNote(noteId: NoteId) {
        if (noteId !in store.current.openNoteIds) return
        change { workspace -> workspace.retainNotes(policy) { it != noteId } }
    }

    /** Shows a change at once and writes it down after. */
    private fun change(transform: (Workspace) -> Workspace) {
        store.update(transform)
        flush()
    }

    /** Writes the session if anything is pending. Called when the app stops. */
    fun flush() {
        if (!store.isDirty) return
        // Not on the thread that draws: the file is beside the notes, in Documents, which can be slow. What fails is tried at the next change.
        viewModelScope.launch { withContext(ioContext) { runCatching { store.flush() } } }
    }

    /**
     * Runs a workspace key command, or reports that it was not one.
     *
     * The editor is handed every resolved command and asks this first for the ones that are not
     * its to run - see [KeyCommand.isWorkspaceCommand]. Routing them here rather than letting the
     * editor interpret them is what keeps Ctrl-W from ever reaching a document.
     */
    fun command(command: KeyCommand): Boolean {
        when (command) {
            KeyCommand.NEW_TAB -> askForNote()
            KeyCommand.CLOSE_TAB -> closeActiveTab()
            KeyCommand.REOPEN_CLOSED_TAB -> reopenClosedTab()
            KeyCommand.NEXT_TAB -> nextTab()
            KeyCommand.PREVIOUS_TAB -> previousTab()
            KeyCommand.SPLIT_BESIDE -> split(SplitAxis.ROW)
            KeyCommand.SPLIT_BELOW -> split(SplitAxis.COLUMN)
            KeyCommand.CLOSE_PANE -> closeFocusedPane()
            KeyCommand.FOCUS_NEXT_PANE -> focusNextPane()
            KeyCommand.FOCUS_PREVIOUS_PANE -> focusPreviousPane()
            else -> return false
        }
        return true
    }
}

/**
 * A pane's measured size, in dp.
 *
 * Its own type rather than a pair of floats so that neither the width/height order nor the unit
 * can be got wrong silently at a call site.
 */
private data class PaneExtent(val widthDp: Float, val heightDp: Float) {
    fun along(axis: SplitAxis): Float = if (axis == SplitAxis.ROW) widthDp else heightDp
}
