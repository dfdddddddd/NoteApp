package com.example.noteapp.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.noteapp.core.workspace.Pane
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.Tab
import com.example.noteapp.core.workspace.TabId
import com.example.noteapp.core.workspace.Workspace
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuHeading
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.theme.appColors
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** Another pane a tab can be sent to, with the number the strip shows for it. */
data class PaneTarget(val id: PaneId, val number: Int)

/** What a tab strip can do, so the strip itself holds no decisions. */
class TabStripActions(
    val onActivate: (TabId) -> Unit,
    val onClose: (TabId) -> Unit,
    val onNewTab: (PaneId) -> Unit,
    val onMoveTo: (tab: TabId, pane: PaneId) -> Unit,
    val onReorder: (tab: TabId, toIndex: Int) -> Unit,
    val onSplit: (SplitAxis) -> Unit,
    val onClosePane: (PaneId) -> Unit,
    val canSplit: (SplitAxis) -> Boolean,
    /**
     * Moves a tab into a pane of its own beside [pane], on the side the drop indicated.
     *
     * What dropping a tab against an edge does: a full-screen pane becomes two.
     */
    val onDropOnEdge: (tab: TabId, pane: PaneId, axis: SplitAxis, placeFirst: Boolean) -> Unit =
        { _, _, _, _ -> },
    /** Which pane a window position is over, and where in it. */
    val dropAt: (Offset) -> PaneDrop? = { null },
    val onShowLibrary: (PaneId) -> Unit = {},
    val onCloseOthers: (TabId) -> Unit = {},
    /** Brings back a closed tab. */
    val onReopen: (TabId) -> Unit = {},
)

/** Every note that is open, in whichever pane, and the ones closed lately: the list behind the arrow. */
data class OpenNotes(
    val tabs: List<Tab> = emptyList(),
    val onScreen: Set<TabId> = emptySet(),
    val closed: List<Tab> = emptyList(),
) {
    companion object {
        fun of(workspace: Workspace): OpenNotes = OpenNotes(
            tabs = workspace.leaves.flatMap { it.tabs },
            onScreen = workspace.visibleTabs.map { it.id }.toSet(),
            closed = workspace.closed.map { it.tab },
        )
    }
}

const val LIBRARY_TAB_TAG: String = "tab-library"
const val OPEN_NOTES_TAG: String = "tabs-open-notes"
fun tabTag(id: TabId): String = "tab-${id.value}"

/**
 * One pane's strip of tabs: the library first, always, and then the notes that are open.
 *
 * ## Why a row of chips rather than Material's `TabRow`
 *
 * `TabRow` divides its width between a known number of tabs, which is right for three fixed
 * sections and wrong for an unbounded list of notes - twelve tabs would be twelve slivers. A
 * scrolling row is what a browser does and what this needs: a tab is as wide as its title needs,
 * up to a limit, and the strip scrolls past that.
 *
 * ## Why the actions are a parameter object
 *
 * Every one of them is a decision belonging to the workspace rather than to the strip. Collecting
 * them keeps the signature honest about that: this renders a pane's state and reports gestures,
 * and knows nothing about what closing a tab does to a split.
 */
@Composable
fun TabStrip(
    leaf: Pane.Leaf,
    focused: Boolean,
    otherPanes: List<PaneTarget>,
    actions: TabStripActions,
    /**
     * The window's drag, shared by every strip.
     *
     * One drag at a time, and it has to outlive the strip it started in: a tab dragged into the
     * next pane is tracked while it is over that pane, and the window draws where it would land.
     */
    drag: TabDragState,
    modifier: Modifier = Modifier,
    openNotes: OpenNotes = OpenNotes(leaf.tabs),
) {
    val list = rememberLazyListState()
    // A tab opened from the library, or picked from the list of open notes, may be off the end.
    LaunchedEffect(leaf.activeTabId) {
        val index = leaf.activeIndex
        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.animateScrollToItem(index)
    }
    // With two panes open there has to be something on screen saying where a keystroke will go.
    val marked = focused && otherPanes.isNotEmpty()
    Surface(color = appColors.strip, contentColor = MaterialTheme.colorScheme.onSurface, modifier = modifier.fillMaxWidth()) { BoxWithConstraints {
        // Half a small tablet has no width to spare: there the library's tab is its picture.
        val roomy = maxWidth >= ROOMY_STRIP
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.height(TAB_STRIP_HEIGHT).padding(start = 8.dp, end = 4.dp),
        ) {
            TabShape(
                active = leaf.showsLibrary,
                marked = marked,
                modifier = Modifier
                    .testTag(LIBRARY_TAB_TAG)
                    .selectable(selected = leaf.showsLibrary, role = Role.Tab, onClick = { actions.onShowLibrary(leaf.id) }),
            ) {
                AppIcon(
                    Res.drawable.ic_home, if (roomy) null else stringResource(Res.string.library), Modifier.padding(start = 14.dp, end = if (roomy) 0.dp else 14.dp),
                    tint = if (leaf.showsLibrary) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (roomy) TabLabel(stringResource(Res.string.library), leaf.showsLibrary, Modifier.padding(start = 8.dp, end = 16.dp))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(
                    state = list,
                    verticalAlignment = Alignment.Bottom,
                    // The row must not scroll while a tab is being dragged along it: the two gestures
                    // are the same gesture, and the drag has already claimed the pointer.
                    userScrollEnabled = !drag.isDragging,
                    modifier = Modifier.weight(1f, fill = false).height(TAB_STRIP_HEIGHT),
                ) {
                    items(leaf.tabs, key = { it.id.value }) { tab ->
                        TabChip(
                            tab = tab,
                            active = tab.id == leaf.activeTab?.id,
                            marked = marked,
                            index = leaf.tabs.indexOfFirst { it.id == tab.id },
                            tabCount = leaf.tabs.size,
                            otherPanes = otherPanes,
                            actions = actions,
                            drag = drag,
                            order = leaf.tabs.map { it.id },
                            leafId = leaf.id,
                        )
                    }
                }
                IconAction(Res.drawable.ic_add, stringResource(Res.string.action_new_tab), { actions.onNewTab(leaf.id) }, Modifier.size(44.dp))
            }
            Row(Modifier.height(TAB_STRIP_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                if (openNotes.tabs.isNotEmpty() || openNotes.closed.isNotEmpty()) OpenNotesMenu(openNotes, actions)
                PaneMenu(leaf = leaf, alone = otherPanes.isEmpty(), actions = actions)
            }
        }
    } }
}

/** A tab's outline: joined to the screen below it when it is the one showing. */
@Composable
private fun TabShape(active: Boolean, marked: Boolean, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    val line = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .height(TAB_STRIP_HEIGHT - 6.dp)
            .clip(shape)
            .background(if (active) appColors.ground else Color.Transparent)
            .drawBehind { if (active && marked) drawRect(line, size = Size(size.width, 3.dp.toPx())) }
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun TabLabel(text: String, active: Boolean, modifier: Modifier) = Text(
    text = text,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.labelLarge,
    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier,
)

@Composable
private fun TabChip(
    tab: Tab,
    active: Boolean,
    marked: Boolean,
    index: Int,
    tabCount: Int,
    otherPanes: List<PaneTarget>,
    actions: TabStripActions,
    drag: TabDragState,
    order: List<TabId>,
    leafId: PaneId,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val beingDragged = drag.dragged == tab.id
    // The chip's own top left in the window, so a pointer position - which arrives in the chip's
    // local space - can be turned into one, and asked which pane it is over.
    var windowOrigin by remember { mutableStateOf(Offset.Zero) }
    var pulled by remember { mutableFloatStateOf(0f) }
    val now by rememberUpdatedState(actions)
    Box(
        Modifier
            .zIndex(if (beingDragged) 1f else 0f)
            .offset { IntOffset(if (beingDragged) drag.offsetPx.roundToInt() else 0, pulled.roundToInt()) }
            .graphicsLayer { alpha = 1f - (abs(pulled) / (PULL_TO_CLOSE.toPx() * 2)).coerceAtMost(0.7f) }
            .onGloballyPositioned { coordinates ->
                windowOrigin = coordinates.localToWindow(Offset.Zero)
                drag.recordCentre(tab.id, windowOrigin.x + coordinates.size.width / 2f)
            },
    ) {
        TabShape(
            active = active,
            marked = marked,
            modifier = Modifier
                .testTag(tabTag(tab.id))
                .widthIn(min = 72.dp, max = 220.dp)
                .semantics { onLongClick(appText(Res.string.action_tab_options)) { menuOpen = true; true } }
                .selectable(selected = active, role = Role.Tab, onClick = { now.onActivate(tab.id) })
                .middlePress { now.onClose(tab.id) }
                // Pulled out of the strip, up or down, a tab is closed; let go sooner it falls back.
                .pointerInput(tab.id) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            val far = abs(pulled) >= PULL_TO_CLOSE.toPx()
                            pulled = 0f
                            if (far) now.onClose(tab.id)
                        },
                        onDragCancel = { pulled = 0f },
                    ) { change, amount ->
                        change.consume()
                        pulled += amount
                    }
                }
                .pointerInput(tab.id, order) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { start -> drag.start(tab.id, windowOrigin + start) },
                        onDrag = { change, amount -> drag.move(amount.x, windowOrigin + change.position) },
                        onDragEnd = {
                            // Four things letting go can mean, in the order they are asked. Having
                            // hardly moved: it was held, not dragged, which asks for its menu.
                            // Against an edge: a pane of its own on that side. On another pane's
                            // strip: move it there. Anywhere else: reorder where it lies - which is
                            // also what a drag that ended over nothing falls back to, so a drop on
                            // a divider or off the window does not lose the tab.
                            val held = drag.travelled <= TabDragMath.MINIMUM_TRAVEL_PX
                            val drop = actions.dropAt(drag.pointerInWindow)
                            val reorderTo = drag.targetIndexIn(order)
                            drag.end()
                            val axis = drop?.zone?.axis
                            when {
                                held -> menuOpen = true
                                drop != null && axis != null -> actions.onDropOnEdge(tab.id, drop.paneId, axis, drop.zone.placeFirst)
                                drop != null && drop.paneId != leafId -> actions.onMoveTo(tab.id, drop.paneId)
                                reorderTo != null -> actions.onReorder(tab.id, reorderTo)
                            }
                        },
                        onDragCancel = { drag.end() },
                    )
                },
        ) {
            TabLabel(
                tab.title.ifBlank { stringResource(Res.string.untitled_note) }, active,
                // However short the name, the middle of the tab is not the cross.
                Modifier.weight(1f, fill = false).padding(start = 14.dp, end = 2.dp).widthIn(min = 44.dp),
            )
            IconAction(Res.drawable.ic_close, stringResource(Res.string.action_close_tab), { actions.onClose(tab.id) }, Modifier.size(40.dp))
        }
        AppMenu(menuOpen, { menuOpen = false }) {
            fun act(action: () -> Unit): () -> Unit = { menuOpen = false; action() }
            if (index > 0) MenuRow(stringResource(Res.string.action_move_tab_left), act { actions.onReorder(tab.id, index - 1) })
            if (index < tabCount - 1) MenuRow(stringResource(Res.string.action_move_tab_right), act { actions.onReorder(tab.id, index + 1) })
            for (target in otherPanes) {
                MenuRow(stringResource(Res.string.action_move_tab_to_pane, target.number), act { actions.onMoveTo(tab.id, target.id) }, icon = Res.drawable.ic_pane_split)
            }
            if (tabCount > 1 || otherPanes.isNotEmpty()) MenuDivider()
            MenuRow(stringResource(Res.string.action_close_tab), act { actions.onClose(tab.id) }, icon = Res.drawable.ic_close)
            if (tabCount > 1) MenuRow(stringResource(Res.string.tabs_close_others), act { actions.onCloseOthers(tab.id) })
        }
    }
}

/** The wheel of a mouse pressed on a tab closes it, as in a browser. */
private fun Modifier.middlePress(action: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Press && event.buttons.isTertiaryPressed) {
                event.changes.forEach { it.consume() }
                action()
            }
        }
    }
}

/** Every open note, whichever pane it is in and however far along the strip, and those closed lately. */
@Composable
private fun OpenNotesMenu(openNotes: OpenNotes, actions: TabStripActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(Res.drawable.ic_keyboard_arrow_down, stringResource(Res.string.tabs_all), { open = true }, Modifier.size(44.dp).testTag(OPEN_NOTES_TAG))
        AppMenu(open, { open = false }) {
            OpenNotesRows(openNotes, actions.onActivate, actions.onReopen) { open = false }
        }
    }
}

/** The same list on a phone, behind a button that says how many there are. Nothing when there are none. */
@Composable
fun OpenNotesButton(openNotes: OpenNotes, onActivate: (TabId) -> Unit, onReopen: (TabId) -> Unit) {
    if (openNotes.tabs.isEmpty() && openNotes.closed.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val count = openNotes.tabs.size
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(OPEN_NOTES_TAG).semantics { contentDescription = appText(Res.string.tabs_all_count, count) }) {
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Box(Modifier.size(22.dp).border(2.dp, color, RoundedCornerShape(6.dp)), Alignment.Center) {
                Text(if (count > 99) "99" else "$count", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color)
            }
        }
        AppMenu(open, { open = false }) { OpenNotesRows(openNotes, onActivate, onReopen) { open = false } }
    }
}

@Composable
private fun OpenNotesRows(openNotes: OpenNotes, onActivate: (TabId) -> Unit, onReopen: (TabId) -> Unit, onDone: () -> Unit) {
    val untitled = stringResource(Res.string.untitled_note)
    if (openNotes.tabs.isNotEmpty()) MenuHeading(stringResource(Res.string.tabs_open))
    for (tab in openNotes.tabs) {
        MenuRow(
            tab.title.ifBlank { untitled }, { onDone(); onActivate(tab.id) },
            icon = Res.drawable.ic_description, trailing = if (tab.id in openNotes.onScreen) Res.drawable.ic_check else null,
        )
    }
    if (openNotes.closed.isNotEmpty()) {
        if (openNotes.tabs.isNotEmpty()) MenuDivider()
        MenuHeading(stringResource(Res.string.tabs_closed))
        for (tab in openNotes.closed.take(MOST_CLOSED_SHOWN)) {
            MenuRow(tab.title.ifBlank { untitled }, { onDone(); onReopen(tab.id) }, icon = Res.drawable.ic_history)
        }
    }
}

@Composable
private fun PaneMenu(leaf: Pane.Leaf, alone: Boolean, actions: TabStripActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(Res.drawable.ic_pane_split, stringResource(Res.string.action_pane_options), { open = true }, Modifier.size(44.dp))
        AppMenu(open, { open = false }) {
            val beside = actions.canSplit(SplitAxis.ROW)
            val below = actions.canSplit(SplitAxis.COLUMN)
            if (beside) MenuRow(stringResource(Res.string.action_split_beside), { open = false; actions.onSplit(SplitAxis.ROW) }, icon = Res.drawable.ic_pane_split)
            if (below) MenuRow(stringResource(Res.string.action_split_below), { open = false; actions.onSplit(SplitAxis.COLUMN) })
            if (!alone) {
                if (beside || below) MenuDivider()
                MenuRow(stringResource(Res.string.action_close_pane), { open = false; actions.onClosePane(leaf.id) }, icon = Res.drawable.ic_close)
            } else if (!beside && !below) {
                MenuHeading(stringResource(Res.string.split_needs_note))
            }
        }
    }
}

val TAB_STRIP_HEIGHT = 44.dp
private val ROOMY_STRIP = 480.dp
private val PULL_TO_CLOSE = 28.dp
private const val MOST_CLOSED_SHOWN = 6
