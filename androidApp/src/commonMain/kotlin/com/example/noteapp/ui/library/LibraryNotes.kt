package com.example.noteapp.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxDefaults
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.core.library.LibraryGrouping
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.library.NoteGroup
import com.example.noteapp.core.library.NoteGroupKey
import com.example.noteapp.core.library.NoteGrouping
import com.example.noteapp.core.library.NoteSort
import com.example.noteapp.core.settings.PreviewSettings
import com.example.noteapp.core.settings.PreviewShape
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.core.stats.StatsBuilder
import com.example.noteapp.language.DateStyle
import com.example.noteapp.language.appText
import com.example.noteapp.language.dateText
import com.example.noteapp.language.shownTitle
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.platform.startOfDay
import com.example.noteapp.platform.yearOf
import com.example.noteapp.previews.NotePreview
import com.example.noteapp.previews.PreviewSpec
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.NoteMark
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.CardShape
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.theme.LocalAppMetrics
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

fun noteTag(id: com.example.noteapp.core.common.NoteId): String = "library-note-${id.value}"
fun noteMenuTag(id: com.example.noteapp.core.common.NoteId): String = "library-note-menu-${id.value}"
fun noteLockTag(id: com.example.noteapp.core.common.NoteId): String = "library-note-lock-${id.value}"
fun noteWatchTag(id: com.example.noteapp.core.common.NoteId): String = "library-note-watch-${id.value}"
fun groupTag(key: NoteGroupKey): String = "library-group-$key"

/** What can be done to a note from the library, gathered so that a row and a card offer the same. */
class NoteActions(
    val open: (NoteEntry) -> Unit,
    /** Null where there is no room for a second pane, or in the trash. */
    val openInSplit: ((NoteEntry) -> Unit)?,
    val toggleFavourite: (NoteEntry) -> Unit,
    val toggleOnWatch: (NoteEntry) -> Unit,
    val rename: (NoteEntry) -> Unit,
    val moveToFolder: (NoteEntry) -> Unit,
    val history: (NoteEntry) -> Unit,
    /** Null while sync is off. */
    val sync: ((NoteEntry) -> Unit)?,
    /** Puts a lock on, or takes it off. Null where notes cannot be locked. */
    val lock: ((NoteEntry) -> Unit)? = null,
    val isLocked: (NoteEntry) -> Boolean = { false },
    val export: (NoteEntry) -> Unit,
    val trash: (NoteEntry) -> Unit,
    val restore: (NoteEntry) -> Unit,
    val deleteForever: (NoteEntry) -> Unit,
    /** A long press: chooses the note, and lets it be carried off. */
    val pickUp: (NoteEntry) -> Unit,
    val dropped: (NoteDrop?) -> Unit,
)

/** Everything a row needs to know that is not the note: worked out once for the whole list. */
class NoteListLook(
    val previews: PreviewSettings,
    val foldersById: Map<com.example.noteapp.core.common.FolderId, FolderEntry>,
    val startOfToday: Long,
    val sort: NoteSort,
    /** Off inside a folder, where it would say the same on every row. */
    val showFolder: Boolean,
    val inTrash: Boolean,
    val specFor: (NoteEntry) -> PreviewSpec,
    /** What sync has to say about a note, when it is not that all is well. */
    val markOf: (NoteEntry) -> NoteMark? = { null },
    val isLocked: (NoteEntry) -> Boolean = { false },
)

/** Where there is no picture to put the padlock on. */
@Composable
internal fun LockMark(note: NoteEntry, look: NoteListLook) {
    if (look.isLocked(note)) AppIcon(Res.drawable.ic_lock, stringResource(Res.string.lock_mark), Modifier.size(16.dp))
}

@Composable
private fun SyncMark(mark: NoteMark?) = when (mark) {
    null -> Unit
    NoteMark.WAITING -> AppIcon(Res.drawable.ic_cloud_upload, stringResource(Res.string.sync_note_waiting), Modifier.size(16.dp))
    NoteMark.TROUBLE -> AppIcon(Res.drawable.ic_sync_problem, stringResource(Res.string.sync_note_trouble), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
}

/** The headings and their notes for what the library is showing. */
fun libraryGroups(state: LibraryViewModel.UiState, grouping: NoteGrouping, startOfToday: Long): List<NoteGroup> = when (state.scope) {
    LibraryScope.TRASH -> LibraryGrouping.group(state.notes, NoteGrouping.NONE, state.sort, startOfToday, favouritesFirst = false)
    // Always newest first by when it was opened, whatever the rest of the library is sorted by.
    LibraryScope.RECENT -> LibraryGrouping.group(
        state.notes, if (grouping == NoteGrouping.FOLDER) NoteGrouping.DATE else grouping, NoteSort.OPENED, startOfToday, favouritesFirst = false,
    )
    LibraryScope.FAVOURITES -> LibraryGrouping.group(state.notes, grouping, state.sort, startOfToday, favouritesFirst = false)
    LibraryScope.ALL -> LibraryGrouping.group(state.notes, grouping, state.sort, startOfToday)
    // One folder's notes grouped by folder is one group.
    LibraryScope.FOLDER -> LibraryGrouping.group(
        state.notes, if (grouping == NoteGrouping.FOLDER) NoteGrouping.NONE else grouping, state.sort, startOfToday,
    )
}

fun startOfToday(now: Long = nowMillis()): Long = startOfDay(now)

private fun headingOf(key: NoteGroupKey, look: NoteListLook): String? = when (key) {
    NoteGroupKey.Favourites -> appText(Res.string.library_favourites)
    NoteGroupKey.Today -> appText(Res.string.group_today)
    NoteGroupKey.ThisWeek -> appText(Res.string.group_this_week)
    NoteGroupKey.ThisMonth -> appText(Res.string.group_this_month)
    NoteGroupKey.Earlier -> appText(Res.string.group_earlier)
    is NoteGroupKey.InFolder -> look.foldersById[key.id]?.name ?: appText(Res.string.folder)
    NoteGroupKey.NoFolder -> appText(Res.string.group_no_folder)
    NoteGroupKey.Rest -> null
}

// ---------------------------------------------------------------------------- the list

@Composable
fun NoteList(
    state: LibraryViewModel.UiState,
    groups: List<NoteGroup>,
    look: NoteListLook,
    foldersFirst: Boolean,
    actions: NoteActions,
    folderRow: @Composable (FolderEntry) -> Unit,
    drag: LibraryDrag,
    onToggleGroup: (NoteGroupKey) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val folders = state.folders + state.trashedFolders
    LazyColumn(modifier.fillMaxSize(), contentPadding = contentPadding) {
        fun folderItems() {
            if (folders.isEmpty()) return
            item(key = "folders-gap") { Spacer(Modifier.size(8.dp)) }
            itemsIndexed(folders, key = { _, it -> "folder-" + it.id.value }) { index, folder ->
                Box(Modifier.fillMaxWidth().clip(cardPart(index, folders.size)).background(appColors.card)) { folderRow(folder) }
            }
        }
        if (foldersFirst) folderItems()
        for (group in groups) {
            val closed = group.key in state.collapsed
            // Something has to separate an unnamed group from what is above it.
            item(key = "group-" + group.key) {
                val heading = headingOf(group.key, look) ?: if (folders.isNotEmpty()) stringResource(Res.string.library_title) else null
                if (heading != null) {
                    ListHeading(heading, group.notes.size, closed, Modifier.testTag(groupTag(group.key))) { onToggleGroup(group.key) }
                } else {
                    Spacer(Modifier.size(8.dp))
                }
            }
            if (!closed) {
                itemsIndexed(group.notes, key = { _, it -> "note-" + it.id.value }) { index, note ->
                    NoteRow(
                        note = note,
                        look = look,
                        selected = if (state.selecting) note.id in state.selected else null,
                        selectedCount = state.selected.size,
                        actions = actions,
                        drag = drag,
                        shape = cardPart(index, group.notes.size),
                    )
                }
            }
        }
        if (!foldersFirst) folderItems()
    }
}

/** The part of a card a row is: rounded at the top of the first and the bottom of the last. */
private fun cardPart(index: Int, size: Int): Shape {
    val top = if (index == 0) 22.dp else 0.dp
    val bottom = if (index == size - 1) 22.dp else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
private fun ListHeading(text: String, count: Int, closed: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClickLabel = if (closed) stringResource(Res.string.action_show) else stringResource(Res.string.action_hide), role = Role.Button, onClick = onToggle)
            .semantics { heading() }
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (closed) "$text ($count)" else text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AppIcon(if (closed) Res.drawable.ic_keyboard_arrow_right else Res.drawable.ic_keyboard_arrow_down, null, Modifier.size(16.dp))
    }
}

@Composable
private fun LazyItemScope.NoteRow(
    note: NoteEntry,
    look: NoteListLook,
    /** Null when not choosing notes; otherwise whether this one is chosen. */
    selected: Boolean?,
    selectedCount: Int,
    actions: NoteActions,
    drag: LibraryDrag,
    shape: Shape,
) {
    val scope = rememberCoroutineScope()
    // Not remembered beyond the row itself: one that comes back, as when a deletion is undone, must not come back
    // already swiped away.
    val threshold = SwipeToDismissBoxDefaults.positionalThreshold
    val swipe = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, threshold) }
    // The box calls again whenever it is given another callback while the row is still away. One made anew for a note
    // whose star has just changed would change it back, and so on without end.
    val latest by rememberUpdatedState(note)
    val act by rememberUpdatedState(actions)
    val onSwiped = remember(swipe) {
        { direction: SwipeToDismissBoxValue ->
            when (direction) {
                // Back in place first, as the star may send it to another group.
                SwipeToDismissBoxValue.StartToEnd -> {
                    scope.launch { try { swipe.reset() } finally { act.toggleFavourite(latest) } }
                    Unit
                }
                SwipeToDismissBoxValue.EndToStart -> act.trash(latest)
                SwipeToDismissBoxValue.Settled -> Unit
            }
        }
    }
    val canSwipe = selected == null && !look.inTrash
    SwipeToDismissBox(
        state = swipe,
        modifier = Modifier.animateItem().clip(shape),
        enableDismissFromStartToEnd = canSwipe,
        enableDismissFromEndToStart = canSwipe,
        backgroundContent = { SwipeBackground(swipe.dismissDirection, note.favourite) },
        onDismiss = onSwiped,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (selected == true) appColors.selected else appColors.card)
                .noteGestures(note, selected, selectedCount, look.inTrash, actions, drag)
                .heightIn(min = rowHeight(look.previews.size))
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected != null) CheckMark(selected)
            if (look.previews.size != PreviewSize.OFF) {
                NotePreview(note, look.specFor(note), Modifier.size(previewSize(look.previews)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NoteTitle(note, maxLines = 1)
                NoteDetail(note, look)
            }
            LockMark(note, look)
            SyncMark(look.markOf(note))
            if (note.favourite) AppIcon(Res.drawable.ic_star_fill, stringResource(Res.string.action_favourite), Modifier.size(18.dp), tint = favouriteTint())
            if (selected == null) NoteMenuButton(note, look.inTrash, actions)
        }
    }
}

@Composable
private fun SwipeBackground(direction: SwipeToDismissBoxValue, favourite: Boolean) {
    val delete = direction == SwipeToDismissBoxValue.EndToStart
    Row(
        Modifier
            .fillMaxSize()
            .background(
                when (direction) {
                    SwipeToDismissBoxValue.Settled -> Color.Transparent
                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                    SwipeToDismissBoxValue.StartToEnd -> appColors.selected
                },
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (delete) Arrangement.End else Arrangement.Start,
    ) {
        when (direction) {
            SwipeToDismissBoxValue.EndToStart -> AppIcon(Res.drawable.ic_delete, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            SwipeToDismissBoxValue.StartToEnd -> AppIcon(if (favourite) Res.drawable.ic_star else Res.drawable.ic_star_fill, null, tint = appColors.onSelected)
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
}

// ---------------------------------------------------------------------------- the grid

@Composable
fun NoteGrid(
    state: LibraryViewModel.UiState,
    groups: List<NoteGroup>,
    look: NoteListLook,
    foldersFirst: Boolean,
    actions: NoteActions,
    folderRow: @Composable (FolderEntry) -> Unit,
    drag: LibraryDrag,
    onToggleGroup: (NoteGroupKey) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val metrics = LocalAppMetrics.current
    val folders = state.folders + state.trashedFolders
    LazyVerticalGrid(
        columns = GridCells.Adaptive(metrics.gridMinCardWidth),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(metrics.cardSpacing),
        verticalArrangement = Arrangement.spacedBy(metrics.cardSpacing),
        modifier = modifier.fillMaxSize(),
    ) {
        fun folderItems() = gridItems(folders, key = { "folder-" + it.id.value }) { folder ->
            Box(Modifier.fillMaxWidth().clip(CardShape).background(appColors.card)) { folderRow(folder) }
        }
        if (foldersFirst) folderItems()
        for (group in groups) {
            val closed = group.key in state.collapsed
            item(key = "group-" + group.key, span = { GridItemSpan(maxLineSpan) }) {
                headingOf(group.key, look)?.let {
                    Box { ListHeading(it, group.notes.size, closed, Modifier.testTag(groupTag(group.key))) { onToggleGroup(group.key) } }
                }
            }
            if (!closed) {
                gridItems(group.notes, key = { "note-" + it.id.value }) { note ->
                    NoteCard(note, look, if (state.selecting) note.id in state.selected else null, state.selected.size, actions, drag)
                }
            }
        }
        if (!foldersFirst) folderItems()
    }
}

@Composable
private fun NoteCard(
    note: NoteEntry,
    look: NoteListLook,
    selected: Boolean?,
    selectedCount: Int,
    actions: NoteActions,
    drag: LibraryDrag,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(if (selected == true) appColors.selected else appColors.card)
            .noteGestures(note, selected, selectedCount, look.inTrash, actions, drag)
            .padding(10.dp),
    ) {
        if (look.previews.size != PreviewSize.OFF) {
            Box {
                NotePreview(
                    note, look.specFor(note),
                    Modifier.fillMaxWidth().aspectRatio(if (look.previews.shape == PreviewShape.SQUARE) 1f else 0.8f),
                )
                if (selected != null) Box(Modifier.padding(8.dp)) { CheckMark(selected) }
            }
        }
        Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null && look.previews.size == PreviewSize.OFF) {
                CheckMark(selected)
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NoteTitle(note, maxLines = 1, Modifier.weight(1f, fill = false))
                    LockMark(note, look)
                    SyncMark(look.markOf(note))
                    if (note.favourite) AppIcon(Res.drawable.ic_star_fill, stringResource(Res.string.action_favourite), Modifier.size(16.dp), tint = favouriteTint())
                }
                NoteDetail(note, look, brief = true)
            }
            if (selected == null) NoteMenuButton(note, look.inTrash, actions)
        }
    }
}

// ---------------------------------------------------------------------------- shared parts

/**
 * A tap opens or chooses; a long press chooses, and carries on into dragging if it moves.
 *
 * One gesture rather than a long-click and a drag side by side: they start identically, and as two
 * detectors the click would fire when the drag let go.
 */
@Composable
internal fun Modifier.noteGestures(
    note: NoteEntry,
    selected: Boolean?,
    selectedCount: Int,
    inTrash: Boolean,
    actions: NoteActions,
    drag: LibraryDrag,
): Modifier {
    val haptics = LocalHapticFeedback.current
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val inHand by rememberUpdatedState(selectedCount.coerceAtLeast(1))
    val now by rememberUpdatedState(actions)
    val held by rememberUpdatedState(note)
    return testTag(noteTag(note.id))
        .onGloballyPositioned { place = it }
        .semantics {
            if (selected != null) this.selected = selected
            if (!inTrash) onLongClick(appText(Res.string.action_select)) { now.pickUp(held); true }
        }
        .clickable(role = if (selected != null) Role.Checkbox else Role.Button) { now.open(held) }
        .then(
            if (inTrash) Modifier else Modifier.pointerInput(note.id) {
                var travelled = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        travelled = Offset.Zero
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        now.pickUp(held)
                    },
                    onDrag = { change, amount ->
                        travelled += amount
                        // A finger that only trembled while holding is choosing, not carrying.
                        if (drag.isDragging || travelled.getDistance() > viewConfiguration.touchSlop) {
                            place?.takeIf { it.isAttached }?.let { drag.move(inHand, it.localToWindow(change.position)) }
                        }
                    },
                    onDragEnd = { if (drag.isDragging) now.dropped(drag.drop()) },
                    onDragCancel = { drag.cancel() },
                )
            },
        )
}

@Composable
internal fun NoteTitle(note: NoteEntry, maxLines: Int, modifier: Modifier = Modifier) = Text(
    note.shownTitle(),
    style = MaterialTheme.typography.bodyLarge,
    fontWeight = FontWeight.Medium,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
)

/** "14:20 · 6 pages · Physics": when, how long, and where it is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteDetail(note: NoteEntry, look: NoteListLook, brief: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val date = LibraryGrouping.dateOf(note, look.sort)?.takeIf { it > 0 } ?: note.modifiedAtMillis
    val extent = when (note.canvasMode) {
        CanvasMode.PAGED -> pluralStringResource(Res.plurals.note_page_count, note.pageCount, note.pageCount)
        CanvasMode.INFINITE_SCROLL -> stringResource(Res.string.canvas_infinite_scroll)
        CanvasMode.INFINITE_CANVAS -> stringResource(Res.string.canvas_infinite_canvas)
    }
    // Time spent is worth its width only where the list is ordered by it.
    val spent = if (look.sort == NoteSort.TOTAL_TIME) " · " + StatsBuilder.describe(note.totalOpenMillis) else ""
    val folder = if (look.showFolder) note.folderId?.let { look.foldersById[it] } else null
    // A card in the grid has room for two things, and the folder is the more telling of the rest.
    val length = if (brief && (folder != null || spent.isNotEmpty())) "" else " · $extent"
    // On one line while there is room, and the folder below when the text is large.
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
        Text(
            shortDate(date, look.startOfToday) + length + spent + if (folder != null) " · " else "",
            style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (folder != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(horizontal = 4.dp).size(8.dp).background(folderTint(folder), CircleShape))
                Text(folder.name, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The time for today, the day for the last week, the date before that - each as short as it can be. */
fun shortDate(at: Long, startOfToday: Long): String = dateText(
    at,
    when {
        at >= startOfToday -> DateStyle.TIME
        at >= startOfToday - 6 * DAY_MILLIS -> DateStyle.SHORT_WEEKDAY
        yearOf(at) == yearOf(startOfToday) -> DateStyle.SHORT_DAY
        else -> DateStyle.SHORT_DAY_AND_YEAR
    },
)

private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

@Composable
internal fun CheckMark(chosen: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(24.dp)
            .background(if (chosen) primary else appColors.card, CircleShape)
            .border(2.dp, if (chosen) primary else MaterialTheme.colorScheme.outline, CircleShape),
        Alignment.Center,
    ) {
        if (chosen) AppIcon(Res.drawable.ic_check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
internal fun NoteMenuButton(note: NoteEntry, inTrash: Boolean, actions: NoteActions, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.note_menu), { open = true }, Modifier.testTag(noteMenuTag(note.id)))
        AppMenu(open, { open = false }) {
            fun act(action: (NoteEntry) -> Unit): () -> Unit = { open = false; action(note) }
            if (inTrash) {
                MenuRow(stringResource(Res.string.action_restore), act(actions.restore), icon = Res.drawable.ic_restore_from_trash)
                MenuDivider()
                MenuRow(stringResource(Res.string.action_delete_forever), act(actions.deleteForever), icon = Res.drawable.ic_delete_forever, danger = true)
            } else {
                MenuRow(
                    if (note.favourite) stringResource(Res.string.favourite_remove) else stringResource(Res.string.favourite_add),
                    act(actions.toggleFavourite),
                    icon = if (note.favourite) Res.drawable.ic_star_fill else Res.drawable.ic_star,
                )
                MenuRow(stringResource(Res.string.action_rename), act(actions.rename), icon = Res.drawable.ic_edit)
                MenuRow(stringResource(Res.string.action_move_to_folder), act(actions.moveToFolder), icon = Res.drawable.ic_drive_file_move)
                actions.openInSplit?.let { MenuRow(stringResource(Res.string.action_open_in_split), act(it), icon = Res.drawable.ic_pane_split) }
                actions.lock?.let {
                    val locked = actions.isLocked(note)
                    MenuRow(
                        stringResource(if (locked) Res.string.lock_remove else Res.string.lock_note), act(it), Modifier.testTag(noteLockTag(note.id)),
                        icon = if (locked) Res.drawable.ic_lock_open else Res.drawable.ic_lock,
                    )
                }
                if (!actions.isLocked(note)) MenuRow(
                    stringResource(Res.string.watch_show), act(actions.toggleOnWatch), Modifier.testTag(noteWatchTag(note.id)),
                    icon = Res.drawable.ic_watch, trailing = if (note.onWatch) Res.drawable.ic_check else null,
                )
                actions.sync?.let { MenuRow(stringResource(Res.string.sync_this_note), act(it), icon = Res.drawable.ic_sync) }
                MenuRow(stringResource(Res.string.history_title), act(actions.history), icon = Res.drawable.ic_history)
                MenuRow(stringResource(Res.string.action_export), act(actions.export), icon = Res.drawable.ic_download)
                MenuDivider()
                MenuRow(stringResource(Res.string.action_move_to_trash), act(actions.trash), icon = Res.drawable.ic_delete, danger = true)
            }
        }
    }
}

@Composable
internal fun favouriteTint(): Color = if (LocalIsDarkTheme.current) Color(0xFFF2C94C) else Color(0xFF8A5A00)

private fun rowHeight(size: PreviewSize): Dp = when (size) {
    PreviewSize.OFF -> 56.dp
    PreviewSize.SMALL -> 66.dp
    PreviewSize.LARGE -> 110.dp
}

internal fun previewSize(previews: PreviewSettings): DpSize {
    val height = if (previews.size == PreviewSize.LARGE) 94.dp else 52.dp
    return DpSize(if (previews.shape == PreviewShape.SQUARE) height else height * 0.75f, height)
}
