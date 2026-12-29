package com.example.noteapp.ui.workspace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.noteapp.core.workspace.TabId
import com.example.noteapp.platform.mapByUse
import com.example.noteapp.ui.note.NoteEditorViewModel
import kotlin.reflect.KClass

/**
 * One editor per tab, created on demand and disposed when the tab goes.
 *
 * ## Why not `viewModel(key = tabId)`
 *
 * Compose's helper would hand out an editor per key happily enough, but it ties every one of them
 * to the activity's own store - so an editor would live until the activity died, holding its note
 * open and its ink geometry in memory long after the tab was closed. There is no public way to
 * clear one key from that store.
 *
 * A [ViewModelStore] per tab gives the same thing with a disposal point: `clear()` runs
 * `onCleared`, which is what releases the note through `NoteSessions` and writes its snapshot.
 * That matters more here than it looks - the editor's teardown is the only thing that compacts a
 * note's journal, so a tab that closed without it would leave the next open slower.
 *
 * ## Why background tabs keep their editor for a while
 *
 * Only the active tab of each pane is on screen, so only those need an editor. But disposing one
 * the moment a tab loses the foreground would mean re-reading the note from disk on every flick
 * between two tabs, and re-opening a large note is the slowest thing the app does. So the most
 * recently used [maxLive] editors are kept and the rest are disposed: switching back and forth is
 * instant, and memory stays bounded by a number rather than by how long the session has been
 * running.
 *
 * Not thread-safe; it belongs to the composition, on the main thread.
 */
class TabEditors<T : ViewModel>(
    private val type: KClass<T>,
    private val maxLive: Int = DEFAULT_MAX_LIVE,
    private val newEditor: () -> T,
) {
    private class Holder<T>(val store: ViewModelStore, val editor: T)

    /** Access-ordered, so the first entry is the least recently used one. */
    private val holders = mapByUse<TabId, Holder<T>>()

    val liveCount: Int get() = holders.size

    /** The editors there are, of tabs on screen or behind others. */
    val live: List<T> get() = holders.values.map { it.editor }

    fun editorFor(tabId: TabId): T {
        holders[tabId]?.let { return it.editor }
        val store = ViewModelStore()
        // A hand-written factory rather than `viewModelFactory { initializer { } }`: that helper
        // needs a reified type, and the type here is a parameter - which is what lets this class
        // be tested against a trivial view model instead of against the editor.
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: KClass<VM>, extras: CreationExtras): VM = newEditor() as VM
        }
        val editor = ViewModelProvider.create(store, factory)[type]
        holders[tabId] = Holder(store, editor)
        // Deliberately no trimming here. Creating an editor happens during composition, one pane
        // at a time, and at that moment this class does not yet know which tabs the new frame will
        // show - so trimming now could dispose the editor a pane two lines further down is about
        // to draw with. [retain] runs straight after the frame, knows both sets, and is where the
        // bound is restored; the overshoot in between is at most one editor per pane.
        return editor
    }

    /**
     * Disposes the editors of tabs that no longer exist, and trims back to [maxLive].
     *
     * [visible] is never trimmed, whatever the limit says: a pane that is on screen must have its
     * editor, and four panes with a limit of two would otherwise evict the thing being drawn.
     */
    fun retain(open: Set<TabId>, visible: Set<TabId>) {
        for (tabId in holders.keys.toList()) {
            if (tabId !in open) dispose(tabId)
        }
        trim(keep = visible)
    }

    /** Whether a tab currently has an editor. */
    fun holds(tabId: TabId): Boolean = tabId in holders

    fun dispose(tabId: TabId) {
        holders.remove(tabId)?.store?.clear()
    }

    fun disposeAll() {
        for (holder in holders.values) holder.store.clear()
        holders.clear()
    }

    private fun trim(keep: Set<TabId>) {
        if (holders.size <= maxLive) return
        for (tabId in holders.keys.toList()) {
            if (holders.size <= maxLive) break
            if (tabId in keep) continue
            dispose(tabId)
        }
    }

    companion object {
        /**
         * Editors kept alive at once.
         *
         * Each one holds a note open and a page's worth of stroke geometry, so this is a memory
         * bound rather than a convenience. Four covers two panes plus the tab each was switched
         * away from, which is the case worth being fast.
         */
        const val DEFAULT_MAX_LIVE: Int = 4
    }
}

/** [TabEditors] for the app's own editor, which is the only thing that uses it in production. */
fun noteEditors(
    maxLive: Int = TabEditors.DEFAULT_MAX_LIVE,
    create: () -> NoteEditorViewModel,
): TabEditors<NoteEditorViewModel> =
    TabEditors(NoteEditorViewModel::class, maxLive, create)
