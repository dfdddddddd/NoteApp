package com.example.noteapp.ui.workspace

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.noteapp.ui.note.tools.ToolbarDock
import com.example.noteapp.core.tools.ToolbarSettings
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.workspace.Pane
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.Tab
import com.example.noteapp.core.workspace.Workspace
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.Features
import com.example.noteapp.previews.LocalNotePreviews
import com.example.noteapp.previews.NotePreview
import com.example.noteapp.previews.PreviewSpec
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.library.LibraryScreen
import com.example.noteapp.ui.library.LibraryViewModel
import com.example.noteapp.ui.library.NewNoteDialog
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.tools.EditorToolbar
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

/**
 * The whole window: a tree of panes, each with its tab strip and its note.
 *
 * ## Where the state lives
 *
 * Nowhere here. The tree is one value in [WorkspaceViewModel], which is one value in a file, so
 * what is on screen after a rotation, a process death or a relaunch is the same value - there is
 * no "which tab was I on" held in composable state to be lost or to disagree with the session
 * file. This composable only renders it and reports gestures.
 *
 * ## One editor per visible tab
 *
 * Each pane's active tab gets its own [NoteEditorViewModel] from [TabEditors], which also disposes
 * them. The same note open in two panes is two editors sharing one document - `NoteSessions` hands
 * out one writer per note and counts holders - so a stroke drawn in one appears in the other.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    workspace: WorkspaceViewModel,
    libraryViewModel: LibraryViewModel,
    editors: TabEditors<NoteEditorViewModel>,
    onOpenSettings: () -> Unit,
) {
    val tree by workspace.workspace.collectAsState()
    val picker by workspace.picker.collectAsState()
    // Where each pane is on screen, so a tab dragged out of its strip can find the pane it was
    // dropped on. Pixels for this frame, which is why they are here and not in the model.
    val paneBounds = remember { PaneBoundsRegistry() }
    // One drag for the window: it has to outlive the strip it started in, because a tab is often
    // dropped on a different pane than the one it came from.
    val drag = remember { TabDragState() }
    val message by workspace.message.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Editors follow the tabs: one for each tab on screen, disposed when its tab goes. Keyed on
    // the tab set rather than on the whole workspace, so dragging a divider does not touch them.
    val openTabs = tree.leaves.flatMap { leaf -> leaf.tabs.map { it.id } }.toSet()
    val visibleTabs = tree.visibleTabs.map { it.id }.toSet()
    LaunchedEffect(openTabs, visibleTabs) { editors.retain(openTabs, visibleTabs) }

    // The library's rows (titles, counts, modified times) are read from the index, which editors
    // only update when a note is released - and a note behind another tab is not. So as a library
    // appears, the notes that are still open are written into the index first, and the list follows
    // the index from there on.
    val libraryVisible = tree.leaves.any { it.showsLibrary }
    LaunchedEffect(libraryVisible) {
        if (libraryVisible) {
            editors.live.forEach { it.fileInLibrary() }
            libraryViewModel.refresh()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            workspace.dismissMessage()
        }
    }

    // A note opened from a library - whichever pane's library it was - lands in the focused pane,
    // and tapping anywhere in a pane focuses it, so "the pane I just tapped in" is the pane that
    // gets the note.
    LaunchedEffect(libraryViewModel) {
        libraryViewModel.openNote.collect { noteId ->
            workspace.openNote(noteId, known = libraryViewModel.state.value.notes.find { it.id == noteId }?.title)
        }
    }
    LaunchedEffect(libraryViewModel, workspace) {
        libraryViewModel.notesRemoved.collect { noteId -> workspace.forgetNote(noteId) }
    }

    // Back goes to the library and leaves the tabs alone; from the library it walks up the folder
    // tree, which is what it did before there were panes. It never closes a tab: the close button
    // on the tab does that, and a back button that threw away where you were reading was the first
    // thing a device complained about.
    BackHandler(enabled = true) {
        if (tree.focusedLeaf.showsLibrary) {
            libraryViewModel.navigateUp()
        } else if (!Features.mouse) {
            // Escape is back on a computer, and is pressed there to be rid of what is open, not of the note.
            workspace.showLibrary(tree.focusedPaneId)
        }
    }

    // The focused pane's editor, which the window's one toolbar acts on. Null while the focused
    // pane is showing the library, where there is no pen to choose.
    val focusedTab = tree.focusedLeaf.activeTab
    val focusedEditor = focusedTab?.let { tab -> editors.editorFor(tab.id) }

    // Where this screen's own top left is in the window, so pane bounds - which are in window
    // coordinates, because a drag crosses panes - can be drawn in this Box's space.
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }

    // A phone has no width for a strip: its tabs are behind the open-notes button instead. Two
    // panes always have theirs, because the strip is where a pane is told apart and closed.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOrigin = it.positionInWindow() },
    ) {
        val strips = maxWidth >= STRIP_FROM || tree.leafCount > 1
        // A note by itself has the pens, below its tabs. Two share them, and they are at an edge of both or over them.
        val isAlone = tree.leafCount == 1
        Column(
            // The status bar is over the strips where there are any, and over the content where not.
            modifier = if (strips) {
                Modifier.fillMaxSize().background(appColors.strip).windowInsetsPadding(WindowInsets.statusBars)
            } else {
                Modifier.fillMaxSize()
            },
        ) {
            val shared = focusedEditor.takeIf { !isAlone }
            val editorState = shared?.state?.collectAsState()?.value
            val toolbar = editorState?.settings?.toolbar ?: ToolbarSettings()
            // One toolbar for the window, whole, however many panes are open - which is what a
            // device asked for after finding two half-width ones side by side. Keyed on the tab
            // so its sheets belong to the note they were opened for.
            val bar: (@Composable (@Composable () -> Unit, Shape) -> Unit)? = if (shared == null || focusedTab == null || editorState?.editingText != false) null else { handle, shape ->
                key(focusedTab.id) { EditorToolbar(shared, handle = handle, isUpright = toolbar.isUpright, shape = shape) }
            }
            ToolbarDock(
                toolbar, { moved -> shared?.updateSettings { it.copy(toolbar = moved) } }, bar,
                Modifier.weight(1f).fillMaxWidth().then(if (bar == null) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)),
            ) { BoxWithConstraints(Modifier.fillMaxSize()) {
                // The split policy needs the window, and the window is only known after
                // measurement - the same rule the canvas follows about its first viewport.
                workspace.windowWidthDp = maxWidth.value
                workspace.windowHeightDp = maxHeight.value

                PaneView(
                    pane = tree.root,
                    tree = tree,
                    workspace = workspace,
                    libraryViewModel = libraryViewModel,
                    editors = editors,
                    onOpenSettings = onOpenSettings,
                    paneBounds = paneBounds,
                    drag = drag,
                    strips = strips,
                    isAlone = isAlone,
                )
            } }

            // The bar for typed text stays above the keyboard, wherever the pens are.
            if (shared != null && focusedTab != null && editorState?.editingText == true) {
                key(focusedTab.id) { EditorToolbar(shared, Modifier.windowInsetsPadding(WindowInsets.navigationBars)) }
            }
        }

        // What a dropped tab would do, while it is being held there. Drawn over everything,
        // because the answer is about a pane other than the one the tab is from as often as not.
        DropZoneHighlight(drag = drag, paneBounds = paneBounds, origin = rootOrigin)

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    picker?.let { paneId ->
        NotePickerSheet(
            paneId = paneId,
            workspace = workspace,
            libraryViewModel = libraryViewModel,
        )
    }
}

/**
 * One node of the tree.
 *
 * Recursive, and deliberately the only place the shape of the layout is decided: a split is a row
 * or a column of its two children with a divider between them, and a leaf is a strip above a
 * note. Three panes or a nested split need no new code here, which is the whole reason the model
 * is a tree.
 */
@Composable
private fun PaneView(
    pane: Pane,
    tree: Workspace,
    workspace: WorkspaceViewModel,
    libraryViewModel: LibraryViewModel,
    editors: TabEditors<NoteEditorViewModel>,
    onOpenSettings: () -> Unit,
    paneBounds: PaneBoundsRegistry,
    drag: TabDragState,
    strips: Boolean,
    isAlone: Boolean,
    modifier: Modifier = Modifier,
) {
    when (pane) {
        is Pane.Leaf -> LeafPane(
            leaf = pane,
            tree = tree,
            workspace = workspace,
            libraryViewModel = libraryViewModel,
            editors = editors,
            onOpenSettings = onOpenSettings,
            paneBounds = paneBounds,
            drag = drag,
            strips = strips,
            isAlone = isAlone,
            modifier = modifier,
        )

        is Pane.Split -> SplitPane(
            split = pane,
            tree = tree,
            workspace = workspace,
            libraryViewModel = libraryViewModel,
            editors = editors,
            onOpenSettings = onOpenSettings,
            paneBounds = paneBounds,
            drag = drag,
            strips = strips,
            isAlone = isAlone,
            modifier = modifier,
        )
    }
}

@Composable
private fun SplitPane(
    split: Pane.Split,
    tree: Workspace,
    workspace: WorkspaceViewModel,
    libraryViewModel: LibraryViewModel,
    editors: TabEditors<NoteEditorViewModel>,
    onOpenSettings: () -> Unit,
    paneBounds: PaneBoundsRegistry,
    drag: TabDragState,
    strips: Boolean,
    isAlone: Boolean,
    modifier: Modifier = Modifier,
) {
    SplitPaneLayout(
        axis = split.axis,
        fraction = split.fraction,
        onFractionChange = { fraction -> workspace.setFraction(split.id, fraction) },
        onSwap = { workspace.flip(split.id) },
        modifier = modifier,
        first = { childModifier ->
            PaneView(
                pane = split.first,
                tree = tree,
                workspace = workspace,
                libraryViewModel = libraryViewModel,
                editors = editors,
                onOpenSettings = onOpenSettings,
                paneBounds = paneBounds,
                drag = drag,
                strips = strips,
                isAlone = isAlone,
                modifier = childModifier,
            )
        },
        second = { childModifier ->
            PaneView(
                pane = split.second,
                tree = tree,
                workspace = workspace,
                libraryViewModel = libraryViewModel,
                editors = editors,
                onOpenSettings = onOpenSettings,
                paneBounds = paneBounds,
                drag = drag,
                strips = strips,
                isAlone = isAlone,
                modifier = childModifier,
            )
        },
    )
}

@Composable
private fun LeafPane(
    leaf: Pane.Leaf,
    tree: Workspace,
    workspace: WorkspaceViewModel,
    libraryViewModel: LibraryViewModel,
    editors: TabEditors<NoteEditorViewModel>,
    onOpenSettings: () -> Unit,
    paneBounds: PaneBoundsRegistry,
    drag: TabDragState,
    strips: Boolean,
    isAlone: Boolean,
    modifier: Modifier = Modifier,
) {
    val focused = tree.focusedPaneId == leaf.id
    val others = tree.leaves
        .mapIndexed { index, other -> PaneTarget(other.id, index + 1) }
        .filter { it.id != leaf.id }

    DisposableEffect(leaf.id) {
        onDispose {
            paneBounds.forget(leaf.id)
            workspace.forgetPaneExtent(leaf.id)
        }
    }

    // Whether this pane can be split is a question about this pane's size, so the pane is where
    // the answer comes from. Bounds in window coordinates for the drag, which crosses panes; the
    // size in dp for the split policy, which is about this rectangle alone.
    val density = LocalDensity.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                paneBounds.record(leaf.id, coordinates.boundsInWindow())
                with(density) {
                    workspace.setPaneExtent(
                        paneId = leaf.id,
                        widthDp = coordinates.size.width.toDp().value,
                        heightDp = coordinates.size.height.toDp().value,
                    )
                }
            }
            // Any touch in a pane moves the keyboard here, which is what makes "open in this
            // pane" mean the pane the user just tapped in. Initial pass, so it happens before the
            // canvas or the strip consumes the gesture.
            .pointerInput(leaf.id, focused) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(
                            androidx.compose.ui.input.pointer.PointerEventPass.Initial,
                        )
                        if (event.changes.any { it.pressed } && !focused) {
                            workspace.focus(leaf.id)
                        }
                    }
                }
            },
    ) {
        val openNotes = remember(tree) { OpenNotes.of(tree) }
        val openNotesButton: @Composable () -> Unit = {
            OpenNotesButton(openNotes, workspace::activate, onReopen = { workspace.reopenClosedTab(it) })
        }
        if (strips) {
            TabStrip(
                leaf = leaf,
                focused = focused,
                otherPanes = others,
                actions = TabStripActions(
                    onActivate = workspace::activate,
                    onClose = workspace::close,
                    onNewTab = { workspace.askForNote(it) },
                    onMoveTo = { tab, pane -> workspace.moveTab(tab, pane, Int.MAX_VALUE) },
                    onReorder = workspace::reorderTab,
                    onSplit = { axis ->
                        workspace.focus(leaf.id)
                        workspace.split(axis)
                    },
                    onClosePane = workspace::closePane,
                    canSplit = { axis -> workspace.splitFits(leaf.id, axis) },
                    onDropOnEdge = workspace::dropTabOnEdge,
                    // Only this level knows where the panes are, so the strip asks it what a drop
                    // position means rather than working it out.
                    dropAt = { position -> paneBounds.dropAt(position) },
                    onShowLibrary = workspace::showLibrary,
                    onCloseOthers = workspace::closeOthers,
                    onReopen = { workspace.reopenClosedTab(it) },
                ),
                drag = drag,
                openNotes = openNotes,
            )
        }

        val tab = leaf.activeTab
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (tab == null) {
                // The library: either because the pane has no tabs, or because the back arrow put
                // it here with its tabs still in the strip above.
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenSettings = onOpenSettings,
                    openNotes = if (strips) null else openNotesButton,
                    // Offered only where a second pane would fit, so the entry is absent on a
                    // phone in portrait rather than there and refused.
                    onOpenInSplit = if (
                        workspace.hasRoomForAnotherPane(leaf.id, SplitAxis.ROW)
                    ) {
                        { entry ->
                            // Focus first, so that "beside this one" means beside the pane the
                            // entry was tapped in rather than beside whichever pane was last used.
                            workspace.focus(leaf.id)
                            workspace.openNoteInSplit(entry.id)
                        }
                    } else {
                        null
                    },
                )
            } else {
                // Keyed on the tab, so each one has its own composition state: its own viewport,
                // its own open sheets, its own focus. Without the key the editor for tab B would
                // inherit whatever tab A had remembered at that slot, which is a class of bug
                // rather than one bug - the blank canvas on a tab switch was its first instance.
                key(tab.id) {
                    TabContent(
                        tab = tab,
                        paneId = leaf.id,
                        focused = focused,
                        workspace = workspace,
                        editors = editors,
                        openNotes = if (strips) null else openNotesButton,
                        isAlone = isAlone,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabContent(
    tab: Tab,
    paneId: PaneId,
    focused: Boolean,
    workspace: WorkspaceViewModel,
    editors: TabEditors<NoteEditorViewModel>,
    /** The button for the other open notes, where there is no strip above to show them. */
    openNotes: (@Composable () -> Unit)?,
    isAlone: Boolean,
) {
    val editor: NoteEditorViewModel = remember(tab.id) { editors.editorFor(tab.id) }
    LaunchedEffect(tab.id, tab.noteId) { editor.open(tab.noteId) }

    val state by editor.state.collectAsState()
    // The library index is the authority on titles, but the note itself is the authority on its
    // own, so a rename inside the editor relabels the tab.
    LaunchedEffect(state.title) {
        if (state.title.isNotBlank() && state.title != tab.title) {
            workspace.retitle(tab.noteId, state.title)
        }
    }

    NoteEditorScreen(
        viewModel = editor,
        showToolbar = isAlone,
        movableToolbar = isAlone,
        openNotes = openNotes,
        onBack = { workspace.showLibrary(paneId) },
        hasFocus = focused,
        onWorkspaceCommand = { command ->
            workspace.focus(paneId)
            workspace.command(command)
        },
        onViewChanged = { viewport, widthPx, heightPx ->
            workspace.recordView(tab.id, viewport, widthPx, heightPx)
        },
        restoreView = tab.view,
    )
}

/**
 * A translucent wash over the half of a pane a dragged tab would take.
 *
 * The only feedback a drag has, and it is the whole of what makes dropping on an edge discoverable:
 * without it the gesture is "drag a tab somewhere and find out". Deliberately the *outcome* - the
 * half of the pane that would become the new one - rather than a thin line at the edge, so what is
 * shown is what will happen.
 */
@Composable
private fun DropZoneHighlight(
    drag: TabDragState,
    paneBounds: PaneBoundsRegistry,
    origin: Offset,
) {
    if (!drag.isDragging) return
    val drop = paneBounds.dropAt(drag.pointerInWindow) ?: return
    if (!drop.zone.isEdge) return
    val bounds = paneBounds.boundsOf(drop.paneId) ?: return
    val highlight = DropZones.rectFor(drop.zone, bounds).translate(-origin.x, -origin.y)
    val colour = MaterialTheme.colorScheme.primary

    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            color = colour,
            topLeft = highlight.topLeft,
            size = highlight.size,
            alpha = 0.25f,
        )
    }
}

/**
 * The note picker: what the new-tab button asks.
 *
 * A browser's new tab is blank; here a tab is a note, so there is nothing to show until one is
 * chosen. Deliberately the library's current list rather than a search of everything: the notes
 * someone is working with are the ones the library is already showing them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotePickerSheet(
    paneId: PaneId,
    workspace: WorkspaceViewModel,
    libraryViewModel: LibraryViewModel,
) {
    val state by libraryViewModel.state.collectAsState()
    val defaults by libraryViewModel.defaults.collectAsState()
    val sheetState = rememberModalBottomSheetState()
    var creating by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = workspace::dismissPicker,
        sheetState = sheetState,
    ) {
        com.example.noteapp.ui.system.KeepFullscreen()
        Column(Modifier.padding(horizontal = 14.dp)) {
            SheetTitle(stringResource(Res.string.title_open_in_new_tab), Modifier.padding(start = 12.dp))
            MenuRow(stringResource(Res.string.action_new_note), { creating = true }, icon = Res.drawable.ic_note_add)
            MenuDivider()
            val look by libraryViewModel.look.collectAsState()
            val dark = LocalIsDarkTheme.current
            CompositionLocalProvider(LocalNotePreviews provides libraryViewModel.previews) {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    // Every note, whatever folder or view the library was left on.
                    items(state.allNotes, key = { it.id.value }) { note ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { workspace.openNote(note.id, paneId) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            NotePreview(note, PreviewSpec.of(note, defaults, look, dark), Modifier.size(30.dp, 40.dp))
                            Text(note.title.ifBlank { stringResource(Res.string.untitled_note) }, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        NewNoteDialog(
            defaults = defaults,
            onDismiss = { creating = false },
            onCreate = { title, mode, size, background, axis ->
                creating = false
                workspace.dismissPicker()
                libraryViewModel.createNote(title, mode, size, background, axis)
            },
        )
    }
}

/** The narrowest window with room for a strip of tabs. */
private val STRIP_FROM = 560.dp
