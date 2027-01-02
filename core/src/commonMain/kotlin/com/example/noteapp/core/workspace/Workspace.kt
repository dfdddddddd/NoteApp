package com.example.noteapp.core.workspace

import com.example.noteapp.core.common.NoteId
import kotlin.jvm.JvmInline
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Identity of one open tab. Distinct from the note it shows: a note can be open in two tabs. */
@Serializable
@JvmInline
value class TabId(val value: String) {
    override fun toString(): String = value
}

/** Identity of one pane, leaf or split. */
@Serializable
@JvmInline
value class PaneId(val value: String) {
    override fun toString(): String = value
}

/**
 * Where a tab was being looked at, in a form that survives a different window.
 *
 * Not a [com.example.noteapp.core.ink.Viewport]: that carries a pixel offset, which means "the
 * top left of a window of this exact size". Restoring it into a rotated phone or a resized
 * multi-window pane would put the note somewhere else. A canvas-space centre and a zoom restore
 * the same *view* into any size of pane.
 */
@Serializable
data class ViewAnchor(
    val centreX: Float,
    val centreY: Float,
    val scale: Float,
    val zoomLocked: Boolean = false,
)

/**
 * One tab: a note, its cached label, and where it was being looked at.
 *
 * The title is held here as well as in the library index so that a restored session can label its
 * strip before any note has been opened - opening twenty notes to draw twenty tab labels would
 * undo the point of restoring lazily.
 */
@Serializable
data class Tab(
    val id: TabId,
    val noteId: NoteId,
    val title: String = "",
    val view: ViewAnchor? = null,
)

/** Which way a split divides its space. [ROW] puts its children side by side. */
@Serializable
enum class SplitAxis { ROW, COLUMN }

/**
 * A pane: either a strip of tabs, or two panes sharing the space.
 *
 * ## Why a tree
 *
 * A flat "left pane / right pane" models what one screenshot of the feature looks like rather than
 * the feature. A tree costs a recursive walk and gives nesting, three panes, a horizontal split
 * inside a vertical one, and - the part that actually matters - one closing rule that works
 * everywhere: a leaf that loses its last tab is replaced by its sibling, whatever depth it is at.
 *
 * It is also the reason no navigation library was adopted. See `docs/DEPENDENCIES.md`.
 */
@Serializable
sealed interface Pane {

    val id: PaneId

    /**
     * A tab strip and whatever is under it: one of its tabs, or the library.
     *
     * [activeTabId] being null is not "no tabs" - it means *the library*, with the pane's tabs
     * still open above it. That is what the back arrow does: a note app's back button should put
     * you where you came from and leave your tabs alone, rather than throwing one away, and the
     * first version of this closed the tab instead. An empty pane is the same state with nothing
     * in the strip.
     */
    @Serializable
    @SerialName("leaf")
    data class Leaf(
        override val id: PaneId,
        val tabs: List<Tab> = emptyList(),
        val activeTabId: TabId? = null,
    ) : Pane {
        val isEmpty: Boolean get() = tabs.isEmpty()

        /** The tab on screen, or null while the library is. */
        val activeTab: Tab? get() = tabs.firstOrNull { it.id == activeTabId }

        /** Whether this pane is showing the library rather than one of its tabs. */
        val showsLibrary: Boolean get() = activeTab == null

        /** Where the active tab sits, or -1 while the library is showing. */
        val activeIndex: Int get() = tabs.indexOfFirst { it.id == activeTabId }

        fun tab(id: TabId): Tab? = tabs.firstOrNull { it.id == id }

        fun holds(noteId: NoteId): Tab? = tabs.firstOrNull { it.noteId == noteId }
    }

    /**
     * Two panes sharing one rectangle.
     *
     * [fraction] is how much of the axis the first child gets, which is what a dragged divider
     * writes. It is a fraction rather than a pixel width so that rotating the device or resizing a
     * multi-window pane keeps the proportion the user chose.
     */
    @Serializable
    @SerialName("split")
    data class Split(
        override val id: PaneId,
        val axis: SplitAxis,
        val first: Pane,
        val second: Pane,
        val fraction: Float = 0.5f,
    ) : Pane
}

/**
 * Every pane that is open, which of them has the keyboard, and what was closed recently.
 *
 * Immutable, serialisable and free of platform types, so the whole of the tab and split-pane
 * behaviour is decided here and tested on the JVM. The Android layer renders this and sends
 * gestures back as the edits in `WorkspaceEdits.kt`; it owns no structural state of its own,
 * which is what keeps "where am I" out of composable local state and makes session restore a
 * matter of writing one value to a file.
 */
@Serializable
data class Workspace(
    val root: Pane,
    val focusedPaneId: PaneId,
    /**
     * Recently closed tabs, newest first, for reopening.
     *
     * Bounded by [WorkspacePolicy.maxClosedTabs]. Each remembers where it was so that reopening
     * puts it back rather than dropping it wherever the focus happens to be.
     */
    val closed: List<ClosedTab> = emptyList(),
) {

    /** A tab that was closed, and where it sat. */
    @Serializable
    data class ClosedTab(
        val tab: Tab,
        val paneId: PaneId,
        val index: Int,
    )

    val leaves: List<Pane.Leaf> get() = buildList { collectLeaves(root, this) }

    val leafCount: Int get() = leaves.size

    val tabCount: Int get() = leaves.sumOf { it.tabs.size }

    /** True when the workspace holds nothing: one empty leaf, which is the library on its own. */
    val isEmpty: Boolean get() = root is Pane.Leaf && root.isEmpty

    /** True when the focused pane is showing the library, whether or not it has tabs. */
    val showsLibrary: Boolean get() = focusedLeaf.showsLibrary

    /**
     * The pane the keyboard and "open in this pane" belong to.
     *
     * Never null, because a workspace with no focusable leaf is not representable: [normalised]
     * moves the focus to the first leaf if the stored id names a split or something gone.
     */
    val focusedLeaf: Pane.Leaf
        get() = leaf(focusedPaneId) ?: leaves.first()

    val activeTab: Tab? get() = focusedLeaf.activeTab

    val activeNoteId: NoteId? get() = activeTab?.noteId

    fun pane(id: PaneId): Pane? = findPane(root, id)

    fun leaf(id: PaneId): Pane.Leaf? = pane(id) as? Pane.Leaf

    fun tab(id: TabId): Tab? = leaves.firstNotNullOfOrNull { it.tab(id) }

    fun paneOf(tabId: TabId): Pane.Leaf? = leaves.firstOrNull { it.tab(tabId) != null }

    /** Every note with a tab anywhere, which is what has to be held open. */
    val openNoteIds: Set<NoteId>
        get() = leaves.flatMap { leaf -> leaf.tabs.map { it.noteId } }.toSet()

    /**
     * The tabs actually on screen: at most one per leaf, and none for a pane showing the library.
     *
     * The distinction matters for memory. A tab that is open but not active has nothing drawn for
     * it, so only these need an editor and a render cache; the rest need no more than their row in
     * the strip. See `KNOWN_ISSUES.md` on what a background tab does and does not cost.
     */
    val visibleTabs: List<Tab> get() = leaves.mapNotNull { it.activeTab }

    /**
     * The same workspace with every invariant restored.
     *
     * Applied on every edit and on every load. A session file is written by a build that may be
     * older or newer, and it can be stale in ways that are nobody's fault - a note deleted on
     * another device leaves a tab pointing at nothing. Being unable to start is a far worse
     * failure than losing a tab, so this repairs rather than rejects: duplicate tabs are dropped,
     * an active or focused id that names nothing is replaced by something that exists, and a
     * fraction out of range is clamped.
     *
     * ## What it deliberately does *not* do any more
     *
     * It used to collapse any split with an empty leaf in it, which made "a pane that lost its
     * last tab stops existing" an invariant. That was right while an empty pane could only be an
     * accident. It is not right now: a pane showing the library with nothing in its strip is a
     * state a user asks for - splitting a single-tab pane *moves* that tab out, and the pane it
     * came from stays, showing the library, ready for the next note.
     *
     * So collapsing moved to the edits that actually empty a pane ([prunedEmptyPanes], called by
     * closing a tab, closing a pane, moving a tab away and dropping a deleted note). What is left
     * here is the one case that is degenerate however it arose: a split with *both* halves empty,
     * which is two library panes showing the same thing and can only be a stale file.
     */
    fun normalised(policy: WorkspacePolicy = WorkspacePolicy()): Workspace {
        val seenTabs = mutableSetOf<TabId>()
        val repaired = repair(root, seenTabs, policy) ?: Pane.Leaf(root.id)
        val focus = (findPane(repaired, focusedPaneId) as? Pane.Leaf)?.id
            ?: buildList { collectLeaves(repaired, this) }.first().id
        return Workspace(
            root = repaired,
            focusedPaneId = focus,
            closed = closed.take(policy.maxClosedTabs),
        )
    }

    private fun repair(
        pane: Pane,
        seenTabs: MutableSet<TabId>,
        policy: WorkspacePolicy,
    ): Pane? = when (pane) {
        is Pane.Leaf -> {
            val seenNotes = mutableSetOf<NoteId>()
            val tabs = pane.tabs.filter { tab ->
                // A tab id twice over would make "which tab did I just close" ambiguous, and the
                // same note twice in one strip gives two identical labels with no way to tell
                // them apart. Both are legal in two different panes.
                seenTabs.add(tab.id) && seenNotes.add(tab.noteId)
            }
            // An active id naming nothing shows the library rather than an arbitrary tab. The
            // case is reachable without anyone being at fault: the note that tab held was deleted
            // on another device, and picking a different note to show instead would be a guess.
            val active = tabs.firstOrNull { it.id == pane.activeTabId }?.id
            pane.copy(tabs = tabs, activeTabId = active)
        }

        is Pane.Split -> {
            val first = repair(pane.first, seenTabs, policy)
            val second = repair(pane.second, seenTabs, policy)
            when {
                // Both halves gone or both empty: two library panes showing the same thing, which
                // no gesture produces and only a stale file can hold.
                first.isNothing && second.isNothing -> null
                first == null -> second
                second == null -> first
                else -> pane.copy(
                    first = first,
                    second = second,
                    fraction = policy.clampFraction(pane.fraction),
                )
            }
        }
    }

    /**
     * The same workspace with any of [paneIds] that has been left with no tabs removed.
     *
     * The closing rule, at whatever depth it happens: a leaf that has lost its last tab is
     * replaced by its sibling, which takes the whole space.
     *
     * Named panes rather than "every empty pane", and called by the edits that can empty one
     * rather than by [normalised]. Both restrictions are the same point: a pane showing the
     * library with an empty strip is a state a user asks for, so the only empty panes that may be
     * taken away are the ones *this* edit emptied. Pruning every empty pane would mean closing a
     * tab in one pane silently removed an empty pane somewhere else.
     */
    fun prunedIfEmpty(
        paneIds: Set<PaneId>,
        policy: WorkspacePolicy = WorkspacePolicy(),
    ): Workspace {
        if (paneIds.isEmpty()) return normalised(policy)
        val pruned = prune(root, paneIds) ?: Pane.Leaf(root.id)
        return copy(root = pruned).normalised(policy)
    }

    private fun prune(pane: Pane, paneIds: Set<PaneId>): Pane? = when (pane) {
        is Pane.Leaf -> if (pane.id in paneIds && pane.isEmpty) null else pane
        is Pane.Split -> {
            val first = prune(pane.first, paneIds)
            val second = prune(pane.second, paneIds)
            when {
                first == null && second == null -> null
                first == null -> second
                second == null -> first
                else -> pane.copy(first = first, second = second)
            }
        }
    }

    companion object {
        /** A workspace with nothing open: one empty leaf, which the app shows as the library. */
        fun empty(paneId: PaneId): Workspace =
            Workspace(root = Pane.Leaf(paneId), focusedPaneId = paneId)

        /** One tab, which is what opening a note from a cold start produces. */
        fun of(paneId: PaneId, tab: Tab): Workspace = Workspace(
            root = Pane.Leaf(paneId, tabs = listOf(tab), activeTabId = tab.id),
            focusedPaneId = paneId,
        )

        private fun collectLeaves(pane: Pane, into: MutableList<Pane.Leaf>) {
            when (pane) {
                is Pane.Leaf -> into += pane
                is Pane.Split -> {
                    collectLeaves(pane.first, into)
                    collectLeaves(pane.second, into)
                }
            }
        }

        /** True for a pane that holds nothing: absent, or a leaf with an empty strip. */
        private val Pane?.isNothing: Boolean
            get() = this == null || (this is Pane.Leaf && isEmpty)

        private fun findPane(pane: Pane, id: PaneId): Pane? = when {
            pane.id == id -> pane
            pane is Pane.Split -> findPane(pane.first, id) ?: findPane(pane.second, id)
            else -> null
        }
    }
}

/** Walks [root], replacing the pane with [id] by whatever [transform] returns. */
internal fun Pane.mapPane(id: PaneId, transform: (Pane) -> Pane): Pane = when {
    this.id == id -> transform(this)
    this is Pane.Split -> copy(
        first = first.mapPane(id, transform),
        second = second.mapPane(id, transform),
    )
    else -> this
}

/** Walks [root], replacing every leaf by whatever [transform] returns. */
internal fun Pane.mapLeaves(transform: (Pane.Leaf) -> Pane.Leaf): Pane = when (this) {
    is Pane.Leaf -> transform(this)
    is Pane.Split -> copy(first = first.mapLeaves(transform), second = second.mapLeaves(transform))
}
