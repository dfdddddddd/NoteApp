package com.example.noteapp.ui.note

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.quarterTurns
import com.example.noteapp.core.canvas.CanvasNavigation
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.KeyBindings
import com.example.noteapp.core.tools.KeyCommand
import com.example.noteapp.core.tools.KeyContext
import com.example.noteapp.core.tools.KeyName
import com.example.noteapp.core.tools.KeyStroke
import com.example.noteapp.core.workspace.ViewAnchor
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.inAppLanguage
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.readAll
import com.example.noteapp.platform.rememberCamera
import com.example.noteapp.platform.rememberFileAccess
import com.example.noteapp.platform.rememberFilePicker
import com.example.noteapp.platform.rememberFileSaver
import com.example.noteapp.platform.rememberFolderPicker
import com.example.noteapp.platform.rememberMicrophone
import com.example.noteapp.platform.rememberPictureBoard
import com.example.noteapp.platform.rememberSharing
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.history.LocalOpenHistory
import com.example.noteapp.ui.library.TextPromptDialog
import com.example.noteapp.ui.lock.LocalNoteLock
import com.example.noteapp.ui.lock.LockedPage
import com.example.noteapp.ui.lock.NotHerePage
import com.example.noteapp.ui.math.MATHS_MARKS_BAR_HEIGHT
import com.example.noteapp.ui.math.MathsMarksBar
import com.example.noteapp.ui.math.MathsMarksOnPage
import com.example.noteapp.ui.math.MathsSheet
import com.example.noteapp.ui.math.areNearTop
import com.example.noteapp.ui.note.audio.AudioActions
import com.example.noteapp.ui.note.audio.AudioBar
import com.example.noteapp.ui.note.audio.RecordingButtons
import com.example.noteapp.ui.note.canvas.CanvasViewportState
import com.example.noteapp.ui.note.canvas.JumpToContentButton
import com.example.noteapp.ui.note.canvas.MinimapOverlay
import com.example.noteapp.ui.note.canvas.NOTE_CANVAS_TAG
import com.example.noteapp.ui.note.canvas.NoteCanvas
import com.example.noteapp.ui.note.canvas.PageThumbnail
import com.example.noteapp.ui.note.canvas.PageThumbnailSidebar
import com.example.noteapp.ui.note.canvas.ZoomControls
import com.example.noteapp.ui.note.canvas.visibleRectIn
import com.example.noteapp.ui.note.find.FindBar
import com.example.noteapp.ui.note.find.FindFocus
import com.example.noteapp.ui.note.find.FindMarks
import com.example.noteapp.ui.note.find.NoteFinder
import com.example.noteapp.ui.note.find.findBarHeight
import com.example.noteapp.ui.note.pdf.message
import com.example.noteapp.ui.note.office.message
import com.example.noteapp.ui.note.text.NoteTextBinding
import com.example.noteapp.ui.note.text.TextInputAnchor
import com.example.noteapp.ui.note.text.TextObjectActions
import com.example.noteapp.ui.note.text.TextObjectHandles
import com.example.noteapp.ui.note.text.typedText
import com.example.noteapp.ui.note.tools.CanvasModeSheet
import com.example.noteapp.ui.note.tools.ColorPickerSheet
import com.example.noteapp.ui.note.tools.EditorToolbar
import com.example.noteapp.ui.note.tools.ExportProgressDialog
import com.example.noteapp.ui.note.tools.ExportSheet
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.NoteMenu
import com.example.noteapp.ui.note.tools.PageSettingsSheet
import com.example.noteapp.ui.note.tools.PasteInkButton
import com.example.noteapp.ui.note.tools.SELECTION_MENU_TAG
import com.example.noteapp.ui.note.tools.SelectionBar
import com.example.noteapp.ui.note.tools.SelectionMenuHost
import com.example.noteapp.ui.note.tools.TableInsertSheet
import com.example.noteapp.ui.note.tools.TableOptionsSheet
import com.example.noteapp.ui.note.tools.ToolbarDock
import com.example.noteapp.ui.note.tools.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The title bar's Insert button. */
const val INSERT_BUTTON_TAG: String = "editor-insert"

/**
 * The note editor: one zoomable canvas, with the drawing tools below it.
 *
 * ## Why this is a canvas and no longer a list of pages
 *
 * Milestone 2 drew the pages as items in a `LazyColumn`. That shape could not carry zoom - a list
 * item has no transform - and an infinite canvas has no list to be a row of, so all three canvas
 * modes and every navigation gesture in the spec were blocked behind it. Pages are now placed into
 * one coordinate space by [com.example.noteapp.core.canvas.CanvasLayout] and drawn through a
 * single viewport.
 *
 * It also removes a whole class of bug rather than fixing one: the page list used to compete with
 * the pen for the gesture, so a vertical stroke was read as a scroll and the half-drawn line
 * disappeared. There is no scroll container here to compete with - panning is the canvas's own
 * gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    onBack: () -> Unit,
    /**
     * Whether this editor's pane has the keyboard.
     *
     * With two panes open there are two of these screens composed at once, and only one may hold
     * Compose focus or an input connection - two editors each requesting focus would take it from
     * each other on every recomposition.
     */
    hasFocus: Boolean = true,
    /**
     * Runs a command that belongs to the workspace rather than to this note.
     *
     * Returns whether it was handled. Closing a tab or splitting a pane is not an edit to a
     * document, and routing it in here is how Ctrl-W would come to delete something.
     */
    onWorkspaceCommand: (KeyCommand) -> Boolean = { false },
    /** Where this tab was last looked at, to be restored once the canvas has a size. */
    restoreView: ViewAnchor? = null,
    /** Reports where the note is being looked at, so the session can remember it. */
    onViewChanged: (Viewport, widthPx: Float, heightPx: Float) -> Unit = { _, _, _ -> },
    /**
     * Whether this screen draws the pen toolbar at its own bottom.
     *
     * False inside a pane: with two panes open there would be two toolbars, each half a window
     * wide. The window draws one instead, for whichever pane has the keyboard - see
     * [com.example.noteapp.ui.note.tools.EditorToolbar].
     */
    showToolbar: Boolean = true,
    /** Whether that toolbar can be put at any edge or over the page, as on a phone. */
    movableToolbar: Boolean = false,
    /** The button for the other open notes, where there is no tab strip above to show them. */
    openNotes: (@Composable () -> Unit)? = null,
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val files = rememberFileAccess()
    val controller = viewModel.inkController
    val selection = viewModel.selection
    val textController = viewModel.textController

    // Built once per controller: a new binding each composition would hand the input handler a
    // different object every frame, which is the stale-capture bug milestone 3 fixed for the
    // canvas layout.
    val textBinding = remember(textController) {
        textController?.let { controller ->
            NoteTextBinding(
                controller = controller,
                layoutOf = { viewModel.state.value.layout },
                onChanged = viewModel::onTextGesture,
            )
        }
    }

    var renaming by remember { mutableStateOf(false) }
    val openHistory = LocalOpenHistory.current
    val lock = LocalNoteLock.current.takeUnless { viewModel.isLent }
    val together = com.example.noteapp.ui.together.LocalTogether.current.takeUnless { viewModel.isLent }
    var showRule by remember { mutableStateOf(false) }
    var showTogether by remember { mutableStateOf(false) }
    val assistant = com.example.noteapp.ui.assistant.LocalAssistant.current
    val assistantPlan = assistant?.plan?.collectAsState()
    val canAsk = remember(assistantPlan?.value) { assistant?.ready() != null }
    if (together != null) com.example.noteapp.ui.together.SharedWhileShown(together, state.noteId)
    val lockChanges = lock?.changes?.collectAsState()
    val locked = remember(lockChanges?.value, state.noteId) { state.noteId?.let { lock?.isLocked(it) } == true }
    com.example.noteapp.ui.system.SecureScreen(locked && state.barrier == null)
    var menuOpen by remember { mutableStateOf(false) }
    var showCanvasSheet by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    // The choices made on the export sheet, kept while the system folder picker is up.
    var exportToFolder by remember { mutableStateOf<com.example.noteapp.export.ExportOptions?>(null) }
    // The *id* of the page whose setup sheet is open, not a copy of the page.
    //
    // It held the PageInfo itself, which is a value: changing the size or the background from
    // inside the sheet left the sheet showing what the page looked like when it was opened, so
    // every control read back as though nothing had happened until it was closed and reopened.
    var pageSheetForId by remember { mutableStateOf<ObjectId?>(null) }
    var recolouringSelection by remember { mutableStateOf(false) }
    var showTableSheet by remember { mutableStateOf(false) }
    var showGraphSheet by remember { mutableStateOf(false) }
    var graphToEdit by remember { mutableStateOf<ObjectId?>(null) }
    var showTemplates by remember { mutableStateOf(false) }
    var insertOpen by remember { mutableStateOf(false) }
    // The id, not the spec: the same lesson as the page setup sheet, which showed the page as it
    // had been when it opened because it held a copy of it.
    var pictureToCrop by remember { mutableStateOf<ObjectId?>(null) }
    var pictureToDescribe by remember { mutableStateOf<ObjectId?>(null) }
    var tableOptionsFor by remember { mutableStateOf<ObjectId?>(null) }

    val viewportState = remember { CanvasViewportState() }
    // A different note is a different canvas; keeping the old transform would open the new note
    // somewhere arbitrary.
    LaunchedEffect(state.noteId) { viewportState.reset() }
    // The note changes shape as it is written in - an infinite note lengthens, a page is added -
    // and the view has to stay legal without being re-fitted under the pen.
    LaunchedEffect(state.layout) { viewportState.reconcile(state.layout) }

    // A restored tab comes back to the view it was closed at, once there is a size to put it in.
    //
    // Through `snapshotFlow` rather than by reading `viewportState.isReady` in a key: that reads
    // the viewport, so this composition would be invalidated by every pointer sample of a pan -
    // the recomposition-per-frame regression milestone 3 fixed for the page counter.
    LaunchedEffect(state.noteId, restoreView) {
        val anchor = restoreView ?: return@LaunchedEffect
        snapshotFlow { viewportState.isReady }.first { it }
        viewportState.apply(state.layout) { current ->
            Viewport(scale = anchor.scale, limits = current.limits).centredOn(
                anchor.centreX,
                anchor.centreY,
                viewportState.widthPx,
                viewportState.heightPx,
            )
        }
    }

    // And reports where it is being looked at, so the session can remember it. Debounced: a pan
    // produces one of these a frame, and what is worth storing is where the pan ended.
    LaunchedEffect(state.noteId) {
        snapshotFlow { viewportState.viewport }
            .filterNotNull()
            .debounce(VIEW_RECORD_DEBOUNCE_MILLIS)
            .collect { onViewChanged(it, viewportState.widthPx, viewportState.heightPx) }
    }

    // Fullscreen is the window's business and the window belongs to the activity, so it is
    // applied once there (ui/system/FullscreenEffect) rather than by whichever editor happens to
    // be focused. With two panes open, that question had no good answer.

    // A hardware keyboard - a Book Cover, a Bluetooth keyboard, DeX - needs something focused
    // before it sees a key at all, and there are two candidates: the composition, which handles
    // canvas shortcuts, and the invisible view that owns the keyboard's connection while a frame
    // is being edited. Only one of them can hold focus, so the handover is explicit here and the
    // *same* key handler is wired to both - see TextInputHostView for what went wrong when each
    // owned half the keyboard.
    val focusRequester = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(hasFocus) { if (hasFocus) runCatching { focusRequester.requestFocus() } }
    LaunchedEffect(state.editingText, hasFocus) {
        if (!hasFocus) {
            // Another pane has the keyboard. Letting go here rather than asking for it is what
            // keeps two editors from taking focus from each other on every recomposition.
            return@LaunchedEffect
        }
        if (state.editingText) {
            // Let go, so the host view can take it. Declared before the host's own effect, so it
            // runs first.
            focusManager.clearFocus(force = true)
        } else {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val exportLauncher = rememberFileSaver(NoteExporter.MIME_TYPE) { destination ->
        if (destination != null) viewModel.exportTo(destination, files)
    }

    val exportFolderLauncher = rememberFolderPicker { folder ->
        val options = exportToFolder
        exportToFolder = null
        if (folder != null && options != null) viewModel.exportAs(options, folder, files)
    }

    val share = rememberSharing()
    LaunchedEffect(viewModel) {
        viewModel.shareRequests.collect { request -> share(request) }
    }

    // Audio beside the writing. The microphone permission is asked for when recording is first
    // pressed, and only then.
    val audio = viewModel.audio
    val audioState by (audio?.state ?: remember { kotlinx.coroutines.flow.MutableStateFlow(com.example.noteapp.audio.AudioUiState()) })
        .collectAsState()
    val startRecording = rememberMicrophone { audio?.startRecording() }
    // The clock and the playhead move on a timer; nothing else here is time-driven.
    LaunchedEffect(audio, audioState.recording, audioState.playing) {
        while (audio != null && (audioState.recording || audioState.playing)) {
            audio.tick()
            kotlinx.coroutines.delay(AUDIO_TICK_MILLIS)
        }
    }
    LaunchedEffect(audioState.message) {
        audioState.message?.let {
            snackbarHostState.showSnackbar(it)
            audio?.dismissMessage()
        }
    }
    // Replay hides writing that comes later in the recording than the playhead.
    SideEffect { controller?.hiddenStrokes = audioState.hiddenStrokes }
    val liftedTapes = controller?.session?.tapes?.changes?.collectAsState()?.value.orEmpty()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }
    LaunchedEffect(state.deletedPen) {
        if (state.deletedPen == null) return@LaunchedEffect
        val answer = snackbarHostState.showSnackbar(appText(Res.string.pen_deleted), appText(Res.string.action_undo), duration = androidx.compose.material3.SnackbarDuration.Long)
        if (answer == androidx.compose.material3.SnackbarResult.ActionPerformed) viewModel.restoreDeletedPen() else viewModel.forgetDeletedPen()
    }
    LaunchedEffect(state.recoveredTransactions) {
        if (state.recoveredTransactions > 0) {
            snackbarHostState.showSnackbar(
                appCount(Res.plurals.recovered_changes, state.recoveredTransactions),
            )
            viewModel.dismissMessage()
        }
    }

    // The page the viewport is looking at: the page counter, the sidebar highlight and the page
    // menu all act on it, so it is derived once here.
    //
    // Derived rather than remembered against the viewport. `remember(viewportState.viewport)`
    // read the viewport during composition, so every pointer sample of a pan or a pinch - sixty
    // to two hundred and forty a second - invalidated this whole screen: the title bar, the
    // toolbar's lazy row, the sidebar, the overlays. Panning a note was recomposing the editor,
    // which is the most expensive thing in the app, on the app's most latency-sensitive path.
    // `derivedStateOf` reads the viewport inside the derivation instead, so the readers below
    // only wake when the *answer* changes - which is when the view moves to another page.
    val currentPage by remember(state.layout, state.pages) {
        derivedStateOf {
            val viewport = viewportState.viewport
            if (viewport == null || !viewportState.isReady) {
                state.pages.firstOrNull()
            } else {
                val placed = state.layout.pageNearestTo(
                    viewport.visiblePageRect(viewportState.widthPx, viewportState.heightPx),
                )
                state.pages.firstOrNull { it.id == placed?.id } ?: state.pages.firstOrNull()
            }
        }
    }

    // Pushed back so that something outside this screen can act on the current page: the toolbar
    // is one bar for the window now, and "clear this page" is asked from there.
    LaunchedEffect(currentPage?.id) { viewModel.setCurrentPage(currentPage?.id) }

    // So is what a pen without a colour of its own has to write in to be seen on that page.
    val isDarkPaper = com.example.noteapp.ui.theme.LocalIsDarkTheme.current
    val unchosenInk = currentPage?.background?.resolveColors(darkTheme = isDarkPaper, invertPaperPreference = state.invertPaperInDarkTheme)?.unchosenInk
    LaunchedEffect(unchosenInk) { unchosenInk?.let(viewModel::setUnchosenInk) }

    // A recording goes on the page being looked at, in the middle of what can be seen of it: from
    // there it is moved, resized and locked like a picture.
    val placeRecording: (com.example.noteapp.core.common.ObjectId) -> Unit = place@{ track ->
        val viewport = viewportState.viewport ?: return@place
        val page = currentPage?.let { state.layout.page(it.id) } ?: return@place
        val seen = viewport.visiblePageRect(viewportState.widthPx, viewportState.heightPx)
        viewModel.placeRecording(
            track,
            page.id,
            com.example.noteapp.core.doc.RectPt(
                page.toPageX(seen.left), page.toPageY(seen.top), page.toPageX(seen.right), page.toPageY(seen.bottom),
            ),
        )
    }
    val stopRecording: () -> Unit = { audio?.stopRecording()?.let(placeRecording) }

    // The system picker, so no storage permission is involved. The bytes are read on a background
    // thread - a photograph is megabytes - and only the placement happens on the main one.
    val scope = rememberCoroutineScope()
    var imageMessage by remember { mutableStateOf<String?>(null) }
    val pickImage = rememberFilePicker(anySource = true) { uri ->
        val page = currentPage?.id
        if (uri != null && page != null) {
            scope.launch {
                val bytes = withContext(ioDispatcher) { files.readAll(uri) }
                if (bytes == null || !viewModel.insertImage(page, bytes)) {
                    imageMessage = appText(Res.string.picture_unusable)
                }
            }
        }
    }
    // Copying and pasting pictures, here and with other apps. A copy goes to this app's clipboard
    // (bytes, size, turn) and onto the system's, so a browser
    // or a gallery can paste it. A paste prefers what the system's clipboard holds when it is not our
    // own copy - another app copied something since - and otherwise pastes ours with its size.
    val board = rememberPictureBoard()
    var canPastePicture by remember { mutableStateOf(false) }
    fun refreshCanPaste() {
        canPastePicture = viewModel.hasCopiedPicture || board.hasPicture
    }
    val offerToOtherApps: (com.example.noteapp.core.doc.PictureClipboard.Entry) -> Unit = { entry ->
        scope.launch {
            val file = withContext(Dispatchers.Default) { runCatching { com.example.noteapp.ui.note.image.PictureCutter.forOtherApps(entry) }.getOrNull() }
            // One that cannot be cut is not offered whole: the system's clipboard is left alone, and is older than this copy.
            val token = if (file != null) board.offer(file.first, file.second) else board.token
            token?.let(viewModel::rememberSystemClipboardToken)
        }
    }
    val pastePicture: () -> Unit = paste@{
        val page = currentPage?.id ?: return@paste
        val isForeign = board.hasPicture && board.token.let { it != null && it != viewModel.systemClipboardToken }
        if (isForeign) {
            scope.launch {
                val bytes = board.picture()
                if (bytes == null || !viewModel.insertImage(page, bytes)) {
                    imageMessage = appText(Res.string.paste_not_picture)
                }
            }
        } else if (!viewModel.pasteCopiedPicture(page)) {
            imageMessage = appText(Res.string.paste_no_picture)
        }
    }

    // Scanning: a photograph, from the camera app or the gallery, goes through the crop-and-filter
    // flow, and the finished page is placed as a picture.
    var scanPhoto by remember { mutableStateOf<ByteArray?>(null) }
    // Several pages one after the other. Kept through the camera app, which often ends this one; each page is in the note before the next is taken.
    var scanSource by rememberSaveable { mutableStateOf("") }
    var lastScan by rememberSaveable { mutableStateOf<String?>(null) }
    var scansAdded by rememberSaveable { mutableStateOf(0) }
    fun endScanning() {
        scanPhoto = null
        if (scansAdded > 0) imageMessage = appCount(Res.plurals.scan_pages_added, scansAdded)
        lastScan = null
        scansAdded = 0
    }
    val camera = rememberCamera { photo -> if (photo != null) scanPhoto = photo else endScanning() }
    val pickScanPhoto = rememberFilePicker(anySource = true) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(ioDispatcher) { files.readAll(uri) }
                if (bytes != null) {
                    scanPhoto = bytes
                } else {
                    endScanning()
                    imageMessage = appText(Res.string.error_file_unreadable)
                }
            }
        } else {
            endScanning()
        }
    }
    val startCameraScan = {
        scanSource = "camera"
        if (camera?.open() != true) imageMessage = appText(Res.string.scan_no_camera)
    }
    val startPhotoScan = {
        scanSource = "photo"
        pickScanPhoto(listOf("image/*"))
    }
    // What is on screen, in the page's points: an infinite canvas puts what is brought in there.
    fun onScreen() = state.layout.pages.firstOrNull()?.let { page ->
        viewportState.viewport?.let { view -> page.visibleRectIn(view, viewportState.widthPx, viewportState.heightPx) }
    }
    /** Puts one page of several in the note, after the one before. */
    fun addScan(scanned: ByteArray): Boolean {
        val added = viewModel.insertScan(scanned, currentPage?.id, lastScan?.let(::ObjectId), onScreen()) ?: return false
        lastScan = added.value
        scansAdded++
        return true
    }
    // A PDF is read off the main thread (it can be tens of megabytes) and imported as pages. The
    // outcome - including why a file was refused - is said in words, not left as nothing happening.
    val pickPdf = rememberFilePicker(anySource = true) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(ioDispatcher) { files.readAll(uri) }
                imageMessage = if (bytes == null) {
                    appText(Res.string.error_file_unreadable)
                } else {
                    viewModel.importPdf(bytes, onScreen()).message()
                }
            }
        }
    }
    val pickSheet = rememberFilePicker { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(ioDispatcher) { files.readAll(uri) }
                imageMessage = if (bytes == null) appText(Res.string.error_file_unreadable) else viewModel.importSheets(bytes, onScreen()).message()
            }
        }
    }
    // Slides that were read, until it is chosen how they come in.
    var slidesToPlace by remember { mutableStateOf<ByteArray?>(null) }
    val importSlides = { bytes: ByteArray, asPictures: Boolean ->
        scope.launch { imageMessage = viewModel.importSlides(bytes, asPictures, onScreen()).message(ofSlides = true) }
    }
    val pickSlides = rememberFilePicker { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(ioDispatcher) { files.readAll(uri) }
                when {
                    bytes == null -> imageMessage = appText(Res.string.error_file_unreadable)
                    state.canvasMode == CanvasMode.PAGED -> slidesToPlace = bytes
                    // On an endless page there are only things to place.
                    else -> importSlides(bytes, true)
                }
            }
        }
    }
    slidesToPlace?.let { bytes ->
        com.example.noteapp.ui.note.office.SlidesDialog(onDismiss = { slidesToPlace = null }) { asPictures ->
            slidesToPlace = null
            importSlides(bytes, asPictures)
        }
    }
    scanPhoto?.let { bytes ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = ::endScanning,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            com.example.noteapp.ui.system.KeepFullscreen()
            com.example.noteapp.ui.note.scan.ScanFlow(
                photo = bytes,
                onInsert = { scanned, _ ->
                    if (scansAdded > 0) {
                        val added = addScan(scanned)
                        endScanning()
                        if (!added) imageMessage = appText(Res.string.scan_not_added)
                    } else {
                        scanPhoto = null
                        val page = currentPage?.id
                        if (page == null || !viewModel.insertImage(page, scanned)) {
                            imageMessage = appText(Res.string.scan_not_added)
                        }
                    }
                },
                onCancel = ::endScanning,
                onInsertAndNext = { scanned, _ ->
                    if (addScan(scanned)) {
                        scanPhoto = null
                        if (scanSource == "camera") startCameraScan() else startPhotoScan()
                    } else {
                        endScanning()
                        imageMessage = appText(Res.string.scan_not_added)
                    }
                },
            )
        }
    }
    imageMessage?.let { message ->
        LaunchedEffect(message) {
            snackbarHostState.showSnackbar(message)
            imageMessage = null
        }
    }


    // The row of pages: open or not as it was left, except on a phone, where it is in the way of
    // the page and so is only ever open because it was asked for.
    val previews = viewModel.appSettings.collectAsState().value.previews
    val hasPages = state.canvasMode == CanvasMode.PAGED && state.pages.size > 1
    var pagesOnPhone by rememberSaveable { mutableStateOf(false) }
    val pagesShown = if (openNotes == null) previews.sidebarShown else pagesOnPhone

    val find by viewModel.finder.state.collectAsState()
    var findFocused by remember { mutableStateOf(FindFocus.NONE) }
    var replacement by rememberSaveable { mutableStateOf("") }
    var findAsked by remember { mutableStateOf(0) }
    val openFind = { findAsked += 1; viewModel.find() }
    val openReplace = { openFind(); viewModel.finder.setReplacing(true) }
    val closeFind = {
        viewModel.finder.close()
        findFocused = FindFocus.NONE
        if (hasFocus) runCatching { focusRequester.requestFocus() }
        Unit
    }
    val findInset = with(androidx.compose.ui.platform.LocalDensity.current) { findBarHeight(find.replacing).toPx() }
    LaunchedEffect(state.documentRevision, state.textCaretRevision, state.layout) { viewModel.finder.refresh() }
    LaunchedEffect(find.moves) {
        val place = find.currentPlace ?: return@LaunchedEffect
        val page = state.layout.page(place.page) ?: return@LaunchedEffect
        viewportState.apply(state.layout) {
            CanvasNavigation.reveal(it, page.toCanvasRect(place.bounds), state.layout, viewportState.widthPx, viewportState.heightPx, findInset)
        }
    }

    val onKeyEvent: (KeyEvent) -> Boolean = { event ->
        // What is typed into the search is the search's: the canvas would take Delete for its own.
        if (findFocused != FindFocus.NONE) handleFindKey(event, viewModel.finder, { viewModel.replaceFound(replacement) }.takeIf { findFocused == FindFocus.REPLACEMENT }, closeFind) else handleEditorKey(
            event = event,
            viewModel = viewModel,
            workspace = onWorkspaceCommand,
            context = when {
                state.textFormat.inTable -> KeyContext.TABLE_CELL
                state.editingText -> KeyContext.TEXT
                else -> KeyContext.CANVAS
            },
            zoom = { transform ->
                viewportState.apply(state.layout) { current ->
                    transform(current)
                }
            },
            layout = state.layout,
            viewportState = viewportState,
            find = openFind,
            replace = openReplace,
        )
    }

    BackHandler(enabled = find.open) { closeFind() }

    Scaffold(
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent(onKeyEvent),
        topBar = {
            EditorTitleBar(
                title = state.title,
                where = if (state.canvasMode == CanvasMode.PAGED) {
                    stringResource(Res.string.page_number, (currentPage?.index ?: 0) + 1, state.pages.size)
                } else {
                    state.canvasMode.label()
                },
                pagesShown = pagesShown.takeIf { hasPages },
                onTogglePages = { if (openNotes == null) viewModel.setPagesShown(!pagesShown) else pagesOnPhone = !pagesOnPhone },
                onBack = onBack,
                canUndo = state.canUndo,
                onUndo = viewModel::undo,
                openNotes = openNotes,
                menus = {
                    com.example.noteapp.ui.together.VisitorsButton()
                    if (together != null) com.example.noteapp.ui.together.TogetherButton(together, state.noteId) { showTogether = true }
                    // A phone has it in the menu: its bar has no room for one more.
                    if (openNotes == null) {
                        IconAction(Res.drawable.ic_search, stringResource(Res.string.find_in_note), openFind, active = find.open)
                    }
                    // Insert: everything that can be put into a note. Adding a page lives with
                    // the other page commands in the overflow menu.
                    Box {
                        IconAction(
                            Res.drawable.ic_add, stringResource(Res.string.action_insert), { refreshCanPaste(); insertOpen = true },
                            Modifier.testTag(INSERT_BUTTON_TAG), active = insertOpen,
                        )
                        com.example.noteapp.ui.note.tools.InsertMenu(
                            expanded = insertOpen,
                            canPaste = canPastePicture,
                            canPasteInk = viewModel.copiedInk.collectAsState().value != null,
                            paged = state.canvasMode == CanvasMode.PAGED,
                            hasCamera = camera != null,
                            onDismiss = { insertOpen = false },
                            onInsert = { action ->
                                val margin = com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS
                                when (action) {
                                    com.example.noteapp.ui.note.tools.InsertAction.PASTE -> pastePicture()
                                    com.example.noteapp.ui.note.tools.InsertAction.PASTE_INK -> pasteIntoView(viewModel, state.layout, viewportState)
                                    com.example.noteapp.ui.note.tools.InsertAction.IMAGE -> pickImage(listOf("image/*"))
                                    com.example.noteapp.ui.note.tools.InsertAction.SCAN_CAMERA -> startCameraScan()
                                    com.example.noteapp.ui.note.tools.InsertAction.SCAN_PHOTO -> startPhotoScan()
                                    com.example.noteapp.ui.note.tools.InsertAction.PDF -> pickPdf(listOf("application/pdf"))
                                    com.example.noteapp.ui.note.tools.InsertAction.SHEET -> pickSheet(com.example.noteapp.ui.note.office.OfficeTypes.SHEETS)
                                    com.example.noteapp.ui.note.tools.InsertAction.SLIDES -> pickSlides(com.example.noteapp.ui.note.office.OfficeTypes.SLIDES)
                                    // Asks for the shape first: inserting a 3x3 and leaving the
                                    // user to add rows one at a time was several taps for the
                                    // common case of knowing what you want.
                                    com.example.noteapp.ui.note.tools.InsertAction.TABLE -> showTableSheet = true
                                    com.example.noteapp.ui.note.tools.InsertAction.GRAPH -> showGraphSheet = true
                                    com.example.noteapp.ui.note.tools.InsertAction.TEXT_BOX ->
                                        currentPage?.let { viewModel.addTextBoxAt(it.id, margin, margin) }
                                    com.example.noteapp.ui.note.tools.InsertAction.STICKY_NOTE ->
                                        currentPage?.let { viewModel.addStickyNoteAt(it.id, margin, margin) }
                                    com.example.noteapp.ui.note.tools.InsertAction.PAGE_FROM_TEMPLATE -> showTemplates = true
                                }
                            },
                        )
                    }
                    Box {
                        val onWatch by viewModel.onWatch.collectAsState()
                        // It may have been chosen in the library, or on another device.
                        LaunchedEffect(menuOpen) { if (menuOpen) viewModel.readOnWatch() }
                        IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.note_menu), { menuOpen = true }, active = menuOpen)
                        NoteMenu(
                            expanded = menuOpen,
                            paged = state.canvasMode == CanvasMode.PAGED,
                            pageNumber = (currentPage?.index ?: 0) + 1,
                            pageCount = state.pages.size,
                            recording = audioState.recording,
                            isCover = currentPage != null && currentPage?.id == state.coverPageId,
                            canSync = viewModel.canSync,
                            locked = lock?.let { locked },
                            canShare = together != null,
                            canAsk = canAsk,
                            hasDevices = together?.book?.content?.collectAsState()?.value?.devices?.isNotEmpty() == true,
                            isLent = viewModel.isLent,
                            onWatch = onWatch,
                            onDismiss = { menuOpen = false },
                            onAction = { action ->
                                val page = currentPage?.id
                                when (action) {
                                    NoteAction.FIND -> openFind()
                                    NoteAction.RENAME -> renaming = true
                                    NoteAction.RECORD -> if (audioState.recording) stopRecording() else startRecording()
                                    NoteAction.READ_HANDWRITING -> viewModel.readHandwritingNow()
                                    NoteAction.SYNC -> viewModel.syncThisNote()
                                    NoteAction.TOGETHER -> showTogether = true
                                    NoteAction.OTHER_DEVICES -> showRule = true
                                    NoteAction.ASSISTANT -> currentPage?.let { state.layout.page(it.id) }?.let { at ->
                                        // Shrunk to a picture, a page without an end could not be read.
                                        val isWhole = state.canvasMode == CanvasMode.PAGED
                                        val seen = viewportState.viewport?.takeUnless { isWhole }?.let { at.visibleRectIn(it, viewportState.widthPx, viewportState.heightPx) }
                                        viewModel.askAbout(at.id, seen)
                                    }
                                    NoteAction.WATCH -> viewModel.toggleOnWatch()
                                    NoteAction.HISTORY -> state.noteId?.let(openHistory)
                                    NoteAction.LOCK -> state.noteId?.let { lock?.lock(it) }
                                    NoteAction.REMOVE_LOCK -> state.noteId?.let { lock?.removeLock(it) }
                                    NoteAction.EXPORT_AS -> showExportSheet = true
                                    NoteAction.SAVE_COPY -> exportLauncher(viewModel.exportFileName())
                                    NoteAction.SHARE -> viewModel.prepareShare()
                                    NoteAction.ADD_PAGE -> viewModel.addPage(after = page)
                                    NoteAction.DUPLICATE_PAGE -> page?.let(viewModel::duplicatePage)
                                    NoteAction.COVER_PAGE -> page?.let(viewModel::toggleCoverPage)
                                    NoteAction.PAGE_SETUP -> pageSheetForId = page
                                    NoteAction.CANVAS -> showCanvasSheet = true
                                    NoteAction.CLEAR_PAGE -> page?.let { viewModel.clearPage(it) }
                                    NoteAction.DELETE_PAGE -> page?.let(viewModel::deletePage)
                                }
                            },
                        )
                    }
                },
            )
        },
        // The bar for typed text stays above the keyboard, wherever the pens are.
        bottomBar = { if (showToolbar && (!movableToolbar || state.editingText)) EditorToolbar(viewModel, showUndo = openNotes == null) },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data -> Snackbar(snackbarData = data) }
        },
    ) { insets ->
        state.barrier?.let { barrier ->
            val page = Modifier.fillMaxSize().padding(insets)
            when (barrier) {
                NoteEditorViewModel.Barrier.PASSWORD -> LockedPage(state.title, { state.noteId?.let { lock?.withOpen(it) {} } }, page)
                NoteEditorViewModel.Barrier.FETCHING -> NotHerePage(state.title, fetching = true, viewModel::fetch, page)
                NoteEditorViewModel.Barrier.NOT_HERE -> NotHerePage(state.title, fetching = false, viewModel::fetch, page)
            }
            return@Scaffold
        }
        if (state.loading || controller == null || selection == null) {
            Box(Modifier.fillMaxSize().padding(insets), Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        WithMovableToolbar(viewModel, state, showToolbar && movableToolbar, showUndo = openNotes == null, Modifier.fillMaxSize().padding(insets)) { Row(Modifier.fillMaxSize()) {
            // The sidebar is for paged notes with something to navigate. An infinite note has one
            // page, so a list of one thumbnail would be chrome with no purpose.
            val isDarkTheme = com.example.noteapp.ui.theme.LocalIsDarkTheme.current
            if (hasPages && pagesShown) {
                PageThumbnailSidebar(
                    pages = state.pages.map {
                        PageThumbnail(it.id, it.index, it.size, it.background)
                    },
                    currentIndex = currentPage?.index ?: 0,
                    invertPaperInDarkTheme = state.invertPaperInDarkTheme,
                    thumbnailOf = { thumbnail, widthPx ->
                        val placed = state.layout.pages.firstOrNull { it.id == thumbnail.id }
                        placed?.let {
                            viewModel.thumbnails?.thumbnail(
                                it,
                                widthPx,
                                it.background.resolveColors(
                                    darkTheme = isDarkTheme,
                                    invertPaperPreference = state.invertPaperInDarkTheme,
                                ),
                            )
                        }
                    },
                    isRead = viewModel::isInkRead,
                    read = viewModel::readInk,
                    revision = viewModel.documentRevision,
                    size = previews.sidebarSize,
                    twoColumns = previews.sidebarTwoColumns && openNotes == null,
                    numbers = previews.pageNumbers,
                    onSelect = { index ->
                        viewportState.apply(state.layout) {
                            CanvasNavigation.fitPage(
                                state.layout,
                                index,
                                viewportState.widthPx,
                                viewportState.heightPx,
                            )
                        }
                    },
                )
            }

            // Frames are most of what the pen feels as lag, so the shortest ones are asked for.
            com.example.noteapp.ui.system.HighRefreshRateEffect()
            Box(Modifier.fillMaxSize().then(com.example.noteapp.ui.together.followPen(together, state.noteId, state.layout) { viewportState.viewport })) {
                NoteCanvas(
                    layout = state.layout,
                    controller = controller,
                    selection = selection,
                    viewportState = viewportState,
                    ruler = state.ruler,
                    onRulerChange = viewModel::updateRuler,
                    settings = state.settings,
                    lowLatency = state.lowLatencyInk,
                    // The spec's canvas gestures: two fingers undo, three redo.
                    onMultiFingerTap = { fingers ->
                        if (fingers == 2) viewModel.undo() else viewModel.redo()
                    },
                    onStylusCommand = viewModel::applyStylusAction,
                    onGestureActive = { active ->
                        if (!active) viewModel.rememberRuler()
                        // Touching the canvas puts the keyboard's attention back on it. Without
                        // this, tapping a toolbar button moved focus away and the shortcuts
                        // stopped working until the screen was reopened.
                        if (active && !state.editingText && hasFocus) {
                            runCatching { focusRequester.requestFocus() }
                        }
                    },
                    // Scrolling on past the last page is how you ask for another one. The
                    // add-page button stays: a gesture nobody discovers is not a feature.
                    onPullPastEnd = viewModel::addPageAtEnd,
                    onLowLatencyUnavailable = viewModel::reportLowLatencyUnavailable,
                    text = textBinding,
                    textRevision = state.textCaretRevision,
                    // The hidden set rides along with the revision so a replay repaints the canvas.
                    documentRevision = (state.documentRevision * 31 + audioState.hiddenStrokes.hashCode()) * 31 + liftedTapes.hashCode(),
                    modifier = Modifier.fillMaxSize().testTag(NOTE_CANVAS_TAG),
                )
                if (together != null) com.example.noteapp.ui.together.OtherPens(together, state.noteId, state.layout) { viewportState.viewport }
                com.example.noteapp.ui.note.canvas.PageReader(
                    page = state.layout.pages.getOrNull(currentPage?.index ?: 0),
                    pageCount = state.layout.pages.size,
                    revision = state.documentRevision to state.textCaretRevision,
                    wordsOn = viewModel.finder::wordsOn,
                    onGoTo = { index ->
                        viewportState.apply(state.layout) { CanvasNavigation.fitPage(state.layout, index, viewportState.widthPx, viewportState.heightPx) }
                    },
                )

                // While tapping writing to listen, a tap hears it; drawing is paused (a layer over
                // the canvas takes the touches), which the audio bar says.
                if (audioState.tapToJump && audio != null) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    Box(
                        Modifier.fillMaxSize().pointerInput(audio, state.layout) {
                            detectTapGestures { tap ->
                                val viewport = viewportState.viewport ?: return@detectTapGestures
                                val canvasX = viewport.toPageX(tap.x)
                                val canvasY = viewport.toPageY(tap.y)
                                val page = state.layout.pageForInput(canvasX, canvasY) ?: return@detectTapGestures
                                // A fingertip's reach, in page points at the current zoom.
                                val reach = with(density) { 24.dp.toPx() } / viewport.scale
                                audio.tapped(page.id, page.toPageX(canvasX), page.toPageY(canvasY), reach)
                            }
                        }.testTag("audio-tap-layer"),
                    )
                }

                val audioActions = AudioActions(
                    onStop = stopRecording,
                    onPlayPause = { if (audioState.playing) audio?.pause() else audio?.play() },
                    onSeek = { audio?.seekTo(it) },
                    onReplay = { audio?.setReplay(it) },
                    onTapToJump = { audio?.setTapToJump(it) },
                    onDelete = { audio?.deleteSelected() },
                    onCollapse = { audio?.setCollapsed(it) },
                    onAddToNote = { audioState.selected?.let(placeRecording) },
                    onRemoveFromNote = { audioState.selected?.let(viewModel::takeRecordingOffPage) },
                    onNext = { audio?.selectNextLoose() },
                    onColor = { audio?.setColor(it) },
                )
                AudioBar(
                    state = audioState,
                    actions = audioActions,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp, start = 16.dp, end = 16.dp),
                )
                if (textController != null) {
                    val playable = remember(textController, state.documentRevision, state.textCaretRevision, state.layout) {
                        state.layout.pages.flatMap { textController.playableRecordingsOn(it.id) }
                    }
                    RecordingButtons(
                        recordings = playable,
                        state = audioState,
                        layout = state.layout,
                        viewportOf = { viewportState.viewport },
                        onPlayPause = { audio?.playPause(it) },
                    )
                }

                if (textController != null) {
                    val reachable = remember(textController, state.documentRevision, state.textCaretRevision, state.layout) {
                        state.layout.pages.flatMap { textController.reachableGraphsOn(it.id) }
                    }
                    com.example.noteapp.ui.note.graph.GraphSliders(reachable, state.layout, { viewportState.viewport }, viewModel::beginObjectDrag, viewModel::setGraphValue)
                }

                // Handles for the box or table being edited: one to move it, one to resize it,
                // and a chip per column and row border on a table.
                //
                // Recomputed when the text or the document changes, which is when geometry can
                // change; the viewport is deliberately *not* a key, because the handles follow a
                // pan in the layout phase rather than by recomposing. See TextObjectHandles.
                if (textController != null) {
                    val edited = remember(
                        textController,
                        state.textCaretRevision,
                        state.documentRevision,
                        state.layout,
                    ) {
                        textController.editedObject(state.layout)
                    }
                    TextObjectHandles(
                        edited = edited,
                        viewportOf = { viewportState.viewport },
                        actions = remember(viewModel) {
                            TextObjectActions(
                                beginDrag = viewModel::beginObjectDrag,
                                setTransform = { id, transform, key ->
                                    viewModel.setTextObjectTransform(id, transform, key)
                                },
                                setColumnWidth = { id, column, points, key ->
                                    viewModel.setTableColumnWidth(id, column, points, key)
                                },
                                setRowMinHeight = { id, row, points, key ->
                                    viewModel.setTableRowMinHeight(id, row, points, key)
                                },
                                setLocked = viewModel::setObjectLocked,
                                openTableOptions = { tableOptionsFor = it },
                                // The menu over the selection: Edit, Lock, Export, Delete.
                                edit = { id -> if (viewModel.graphOf(id) != null) graphToEdit = id else viewModel.toggleEditSelectedObject() },
                                delete = viewModel::deleteObject,
                                exportPng = viewModel::exportTableAsPng,
                                exportSpreadsheet = viewModel::exportTableAsSpreadsheet,
                                setStickyColor = viewModel::setStickyColor,
                                copy = { id ->
                                    val picture = viewModel.copyPicture(id)
                                    if (picture != null) {
                                        offerToOtherApps(picture)
                                    } else if (viewModel.hasCopiedRecording) {
                                        // No other app can take a recording, so the system's clipboard is
                                        // left alone - and what is on it now is older than this copy.
                                        board.token?.let(viewModel::rememberSystemClipboardToken)
                                    }
                                },
                                bringForward = viewModel::bringForward,
                                sendBackward = viewModel::sendBackward,
                                resetSize = viewModel::resetPictureSize,
                                turnPicture = viewModel::turnPicture,
                                cropPicture = { pictureToCrop = it },
                                describePicture = { pictureToDescribe = it },
                                setAnchoredToText = viewModel::setPictureAnchoredToText,
                                takeOffPage = viewModel::takeRecordingOffPage,
                            )
                        },
                    )
                }

                // What is typed stays above the keyboard. When it moves and when the keyboard takes room, not when the
                // page is moved: whoever scrolls away to read something gets to read it.
                val lastHeight = remember { intArrayOf(0) }
                LaunchedEffect(state.textCaretRevision, state.editingText, viewportState.sizePx.height) {
                    val height = viewportState.sizePx.height
                    val gaveRoom = height > lastHeight[0] && lastHeight[0] > 0
                    lastHeight[0] = height
                    if (!state.editingText || gaveRoom) return@LaunchedEffect
                    val (page, caret) = textController?.caretOnPage() ?: return@LaunchedEffect
                    val on = state.layout.page(page)?.toCanvasRect(caret) ?: return@LaunchedEffect
                    viewportState.apply(state.layout) { CanvasNavigation.keepInView(it, on, state.layout, viewportState.widthPx, viewportState.heightPx) }
                }

                // The soft keyboard needs a view to talk to and the canvas is not one. A view of
                // no size, in the tree, is what it talks to instead. See TextInputHostView.
                textController?.let { controller ->
                    TextInputAnchor(
                        editorProvider = { controller.editor },
                        editing = state.editingText,
                        selectionRevision = state.textCaretRevision,
                        keyboardRequest = state.keyboardRequest,
                        onDone = viewModel::exitText,
                        // While a frame is being edited this view holds focus, so hardware keys
                        // arrive here rather than in the composition. Same handler either way.
                        onKey = onKeyEvent,
                        onKeyboardUnavailable = viewModel::reportKeyboardUnavailable,
                    )
                }

                if (find.open) {
                    FindMarks(find, state.layout, { viewportState.viewport })
                    FindBar(
                        state = find,
                        onQuery = viewModel.finder::setQuery,
                        onPrevious = viewModel.finder::previous,
                        onNext = viewModel.finder::next,
                        onClose = closeFind,
                        onReadHandwriting = viewModel::readHandwritingNow,
                        onFocus = { findFocused = it },
                        onReplacing = viewModel.finder::setReplacing,
                        onExact = viewModel.finder::setExact,
                        replacement = replacement,
                        onReplacement = { replacement = it },
                        onReplace = { viewModel.replaceFound(replacement) },
                        onReplaceAll = { viewModel.replaceAllFound(replacement) },
                        asked = findAsked,
                        modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                    )
                }
                // Under the search, when both are there.
                val barTop = if (find.open) findBarHeight(find.replacing) else 8.dp
                val maths by (viewModel.selectedMaths?.state ?: NO_MATHS).collectAsState()
                val mistakes = maths?.takeIf { it.isOnPage }?.mistakes.orEmpty()
                val marks = remember(mistakes, state.documentRevision) { viewModel.mathsMarks(mistakes) }
                if (maths?.isOnPage == true) {
                    LaunchedEffect(Unit) { viewModel.clearSelection() }
                    BackHandler { viewModel.selectedMaths?.close() }
                    // The last of them has been put right.
                    if (marks.isEmpty()) LaunchedEffect(Unit) { viewModel.selectedMaths?.close() }
                    else {
                        MathsMarksOnPage(marks.flatten(), viewModel.mathsPage, state.settings.mathsMarks, state.layout, { viewportState.viewport })
                        // Not over what it is about. Decided once, so that it does not jump about as the page is moved.
                        val barPx = with(LocalDensity.current) { (barTop + MATHS_MARKS_BAR_HEIGHT).toPx() }
                        val isBelow = rememberSaveable { areNearTop(marks.flatten(), viewModel.mathsPage, state.layout, viewportState.viewport, barPx) }
                        MathsMarksBar(
                            marks, state.settings.mathsMarks,
                            onLook = { change -> viewModel.updateSettings { it.copy(mathsMarks = change(it.mathsMarks)) } },
                            onWhy = { viewModel.selectedMaths?.backToSheet() }, onClose = { viewModel.selectedMaths?.close() },
                            modifier = if (isBelow) Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, bottom = 72.dp, end = 8.dp)
                            else Modifier.align(Alignment.TopCenter).padding(start = 8.dp, top = barTop, end = 8.dp),
                        )
                    }
                }
                val copiedInk by viewModel.copiedInk.collectAsState()
                val pasteInk = { pasteIntoView(viewModel, state.layout, viewportState) }
                val copied = copiedInk?.size ?: 0
                if (!state.hasSelection && state.isSelecting && copied > 0 && marks.isEmpty()) {
                    PasteInkButton(copied, pasteInk, Modifier.align(Alignment.TopCenter).padding(start = 8.dp, top = barTop, end = 8.dp))
                }
                if (state.hasSelection && !state.selectionBusy) {
                    SelectionMenuHost(state.selectionAt, state.layout, { viewportState.viewport }, barTop) {
                        SelectionBar(
                            count = state.selectionCount,
                            objects = state.selectedObjects,
                            onType = if (com.example.noteapp.platform.Features.handwriting) viewModel::readWritingToType else null,
                            onGroup = if (state.canGroup) viewModel::groupSelection else null,
                            onUngroup = if (state.canUngroup) viewModel::ungroupSelection else null,
                            onCopy = viewModel::copySelection,
                            onCut = viewModel::cutSelection,
                            onPaste = pasteInk.takeIf { copied > 0 },
                            onDuplicate = viewModel::duplicateSelection,
                            onDelete = viewModel::deleteSelection,
                            onStraighten = viewModel::straightenSelection,
                            onRecolour = { recolouringSelection = true },
                            onReadMaths = viewModel.selectedMaths?.let { viewModel::readSelectedMaths },
                            onAssistant = if (canAsk && !locked) viewModel::askAboutSelection else null,
                            onBringToFront = viewModel::bringSelectionToFront,
                            onSendToBack = viewModel::sendSelectionToBack,
                            onDismiss = viewModel::clearSelection,
                            modifier = Modifier.padding(horizontal = 8.dp).testTag(SELECTION_MENU_TAG),
                        )
                    }
                }

                state.textConflicts.firstOrNull()?.takeIf { !state.hasSelection && marks.isEmpty() }?.let { conflict ->
                    TextConflictNotice(
                        conflict, { viewModel.settle(conflict, it) },
                        Modifier.align(Alignment.TopCenter).padding(start = 8.dp, top = barTop, end = 8.dp),
                    )
                }

                ZoomControls(
                    layout = state.layout,
                    viewportState = viewportState,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                )

                MinimapOverlay(
                    layout = state.layout,
                    viewportState = viewportState,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp),
                )

                JumpToContentButton(
                    layout = state.layout,
                    viewportState = viewportState,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        } }
    }

    state.clearPageQuestion?.let { question ->
        ClearPageDialog(
            lockedCount = question.lockedCount,
            onKeepLocked = { viewModel.clearPage(question.page, includeLocked = false) },
            onClearAll = { viewModel.clearPage(question.page, includeLocked = true) },
            onDismiss = viewModel::dismissClearPageQuestion,
        )
    }

    if (renaming) {
        TextPromptDialog(
            title = stringResource(Res.string.action_rename),
            label = stringResource(Res.string.new_note_name),
            initial = state.title,
            onDismiss = { renaming = false },
            confirm = stringResource(Res.string.action_rename),
            onConfirm = { title ->
                viewModel.setTitle(title)
                renaming = false
            },
        )
    }

    // The colour picker for *recolouring a selection*, which is a different action from choosing
    // the pen's colour and stays with the selection bar that offers it. The pen's own colour sheet
    // moved out with the toolbar.
    if (recolouringSelection) {
        ColorPickerSheet(
            color = state.activeBrush.color,
            recentColors = state.palette.recentColors,
            onColorChange = viewModel::recolourSelection,
            onDismiss = { recolouringSelection = false },
        )
    }

    viewModel.selectedMaths?.let { maths -> MathsSheet(maths) }
    viewModel.assistant?.let { com.example.noteapp.ui.assistant.AssistantSheet(it, viewModel::putAnswer) }

    if (showRule && together != null) {
        state.noteId?.let { com.example.noteapp.ui.together.RuleDialog(together, it) { showRule = false } }
    }
    if (showTogether && together != null) {
        state.noteId?.let { com.example.noteapp.ui.together.TogetherSheet(together, it) { showTogether = false } }
    }

    if (showCanvasSheet) {
        CanvasModeSheet(
            mode = state.canvasMode,
            scrollAxis = state.scrollAxis,
            navigation = state.pageNavigation,
            scrollWidthPoints = state.scrollWidthPoints,
            pageCount = state.pages.size,
            onModeChange = { viewModel.setCanvasMode(it) },
            onScrollAxisChange = viewModel::setScrollAxis,
            onNavigationChange = viewModel::setPageNavigation,
            onScrollWidthChange = viewModel::setScrollWidth,
            onDismiss = { showCanvasSheet = false },
        )
    }

    // Resolved from the live page list on every composition, so what the sheet shows is what the
    // page now is. A page deleted underneath the sheet simply has no sheet left to show.
    val pageSheetFor = pageSheetForId?.let { id -> state.pages.firstOrNull { it.id == id } }
    tableOptionsFor?.let { tableId ->
        // Resolved from the document on every composition, keyed by its revision, so the switches
        // and swatches show what the table now is.
        val spec = remember(tableId, state.documentRevision) { viewModel.tableSpecOf(tableId) }
        val locked = remember(tableId, state.documentRevision) { viewModel.isLocked(tableId) }
        // A table deleted underneath the sheet simply has no sheet left to show; clearing the id
        // from here would be a state write during composition.
        if (spec != null) {
            TableOptionsSheet(
                spec = spec,
                locked = locked,
                onChange = { updated -> viewModel.setTableStyle(tableId) { updated } },
                onLockedChange = { viewModel.setObjectLocked(tableId, it) },
                onExportPng = { viewModel.exportTableAsPng(tableId) },
                onExportSpreadsheet = { viewModel.exportTableAsSpreadsheet(tableId) },
                onDismiss = { tableOptionsFor = null },
            )
        }
    }

    if (showTemplates) {
        val templates by viewModel.templates.collectAsState()
        com.example.noteapp.ui.note.tools.TemplatePickerSheet(
            templates = templates.map { it.inAppLanguage() },
            onAddPage = { template ->
                showTemplates = false
                viewModel.addPageFromTemplate(template)
            },
            onApplyHere = { template ->
                showTemplates = false
                currentPage?.let { viewModel.applyTemplate(it.id, template) }
            },
            onSaveCurrent = { name -> currentPage?.let { viewModel.saveTemplateFromPage(it.id, name) } },
            onDelete = viewModel::deleteTemplate,
            onDismiss = { showTemplates = false },
        )
    }

    if (showTableSheet) {
        TableInsertSheet(
            onInsert = { rows, columns ->
                showTableSheet = false
                currentPage?.let { page ->
                    // At the top-left of the page's body rather than where the view happens to
                    // be: a table placed off screen reads as nothing having happened.
                    val margin = com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS
                    viewModel.insertTableAt(page.id, margin, margin, rows, columns)
                }
            },
            onDismiss = { showTableSheet = false },
        )
    }

    if (showGraphSheet) {
        val margin = com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS
        com.example.noteapp.ui.note.graph.GraphSheet(
            initial = null,
            onSave = { spec ->
                showGraphSheet = false
                currentPage?.let { viewModel.addGraphAt(it.id, margin, margin, spec) }
            },
            onPicture = { spec ->
                showGraphSheet = false
                val page = currentPage?.id
                if (page != null && !viewModel.addGraphPicture(page, margin, margin, spec)) imageMessage = appText(Res.string.picture_unusable)
            },
            onDismiss = { showGraphSheet = false },
        )
    }
    graphToEdit?.let { id ->
        // Gone meanwhile, on another device or by an undo: there is nothing left to edit.
        val graph = remember(id) { viewModel.graphOf(id) }
        if (graph == null) LaunchedEffect(id) { graphToEdit = null }
        else com.example.noteapp.ui.note.graph.GraphSheet(
            initial = graph,
            onSave = { spec -> graphToEdit = null; viewModel.changeGraph(id, spec) },
            onPicture = null,
            onDismiss = { graphToEdit = null },
        )
    }

    state.readWriting?.let { read ->
        com.example.noteapp.ui.note.text.TypeWritingDialog(read.text, left = read.left, onDone = viewModel::typeWriting, onDismiss = viewModel::leaveWriting)
    }
    pictureToCrop?.let { id ->
        val picture = remember(id) { viewModel.pictureOf(id) }
        if (picture == null) LaunchedEffect(id) { pictureToCrop = null }
        else com.example.noteapp.ui.note.image.CropPictureDialog(
            crop = picture.crop,
            quarters = picture.transform.quarterTurns,
            read = { viewModel.wholePicture(id) },
            onDone = { part -> pictureToCrop = null; viewModel.cropPicture(id, part) },
            onDismiss = { pictureToCrop = null },
        )
    }
    pictureToDescribe?.let { id ->
        val picture = remember(id) { viewModel.pictureOf(id) }
        if (picture == null) LaunchedEffect(id) { pictureToDescribe = null }
        else com.example.noteapp.ui.note.image.DescribePictureDialog(
            initial = picture.altText,
            onDone = { words -> pictureToDescribe = null; viewModel.describePicture(id, words) },
            onDismiss = { pictureToDescribe = null },
        )
    }

    if (showExportSheet) {
        val paged = state.canvasMode == CanvasMode.PAGED
        ExportSheet(
            paged = paged,
            pageCount = state.pages.size,
            currentPage = currentPage?.index ?: 0,
            onShare = { options ->
                showExportSheet = false
                viewModel.exportAs(options, folder = null, resolver = files)
            },
            onSaveToFolder = { options ->
                showExportSheet = false
                exportToFolder = options
                exportFolderLauncher()
            },
            onDismiss = { showExportSheet = false },
        )
    }
    state.exportProgress?.let { progress -> ExportProgressDialog(progress) }

    pageSheetFor?.let { page ->
        PageSettingsSheet(
            pageSize = page.size,
            background = page.background,
            onPageSizeChange = { viewModel.setPageSize(page.id, it) },
            onBackgroundChange = { viewModel.setPageBackground(page.id, it) },
            onApplyToAllPages = {
                viewModel.setNoteBackground(page.background)
                pageSheetForId = null
            },
            onDismiss = { pageSheetForId = null },
            canWiden = state.canvasMode == CanvasMode.PAGED,
            onSideSpaceToAllPages = { viewModel.setSideSpaceOfEveryPage(page.size) }.takeIf { state.pages.size > 1 },
        )
    }
}

/** Asked only when the page has something locked on it; see [NoteEditorViewModel.clearPage]. */
@Composable
internal fun ClearPageDialog(
    lockedCount: Int,
    onKeepLocked: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    com.example.noteapp.ui.components.AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.page_clear)) },
        text = {
            Text(
                pluralStringResource(Res.plurals.clear_locked_question, lockedCount, lockedCount),
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onKeepLocked) { Text(stringResource(Res.string.clear_keep_locked)) }
        },
        dismissButton = {
            Row {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
                androidx.compose.material3.TextButton(onClick = onClearAll) {
                    Text(stringResource(Res.string.clear_everything), color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
}

/**
 * Keyboard shortcuts for the editor.
 *
 * Nothing is decided here. Which key means what lives in
 * [com.example.noteapp.core.tools.KeyBindings], where every combination is a test and where two
 * properties are asserted over the whole table: no two shortcuts collide, and nothing that would
 * type a character is also a command. This function translates Compose's event into that table's
 * vocabulary, asks it, and dispatches.
 *
 * Order matters in one place. While a frame is being edited, text gets first refusal on every
 * command; what it does not claim falls through to the canvas, which is why Ctrl-= zooms whether
 * or not the caret is in a paragraph.
 *
 * Unhandled keys are passed on rather than swallowed, so typing somewhere else still works.
 */
/** The keys of the search. [replace] is what Enter does in the field for what to put in place of the words. */
private fun handleFindKey(event: KeyEvent, finder: NoteFinder, replace: (() -> Unit)?, close: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when (event.key) {
        Key.Escape -> close()
        Key.Enter, Key.NumPadEnter -> if (replace != null) replace() else if (event.isShiftPressed) finder.previous() else finder.next()
        else -> return false
    }
    return true
}

private fun handleEditorKey(
    event: KeyEvent,
    viewModel: NoteEditorViewModel,
    workspace: (KeyCommand) -> Boolean,
    zoom: ((com.example.noteapp.core.ink.Viewport) -> com.example.noteapp.core.ink.Viewport?) -> Unit,
    layout: com.example.noteapp.core.canvas.CanvasLayout,
    viewportState: CanvasViewportState,
    context: KeyContext,
    find: () -> Unit,
    replace: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val stroke = event.toKeyStroke()

    // Typing comes first and is not a command. The shared table guarantees that nothing which
    // would type a character is also bound, so this cannot swallow a shortcut.
    if (KeyBindings.isTyping(stroke, context)) {
        // The character the key produces, with the keyboard's own layout and shift state
        // applied - which is why it comes from the platform event rather than from the key name.
        event.typedText()?.let { typed ->
            viewModel.typeText(typed)
            return true
        }
    }

    val action = KeyBindings.resolve(stroke, context) ?: return false

    // Tabs and panes are not this note's business. Asked before the text layer, so that Ctrl-W
    // closes the tab rather than being interpreted inside a paragraph.
    if (action.command.isWorkspaceCommand) return workspace(action.command)

    // Text gets first refusal on everything while a frame is being edited. What it does not claim
    // - the zoom chords, undo - falls through to the canvas, which is why the same Ctrl-= works
    // whether or not the caret is in a paragraph.
    if (context != KeyContext.CANVAS &&
        viewModel.runTextCommand(action.command, action.extendSelection)
    ) {
        return true
    }

    return when (action.command) {
        KeyCommand.FIND -> {
            find()
            true
        }
        KeyCommand.REPLACE -> {
            replace()
            true
        }
        KeyCommand.UNDO -> {
            viewModel.undo()
            true
        }
        KeyCommand.REDO -> {
            viewModel.redo()
            true
        }
        KeyCommand.ZOOM_IN -> {
            zoom {
                CanvasNavigation.zoomStep(
                    it,
                    layout,
                    viewportState.widthPx,
                    viewportState.heightPx,
                )
            }
            true
        }
        KeyCommand.ZOOM_OUT -> {
            zoom {
                CanvasNavigation.zoomStep(
                    it,
                    layout,
                    viewportState.widthPx,
                    viewportState.heightPx,
                    1f / CanvasNavigation.ZOOM_STEP,
                )
            }
            true
        }
        KeyCommand.ZOOM_RESET -> {
            zoom {
                CanvasNavigation.resetZoom(
                    it,
                    layout,
                    viewportState.widthPx,
                    viewportState.heightPx,
                )
            }
            true
        }
        KeyCommand.ZOOM_TO_FIT -> {
            zoom {
                CanvasNavigation.fitAll(layout, viewportState.widthPx, viewportState.heightPx)
            }
            true
        }
        KeyCommand.ZOOM_TO_WIDTH -> {
            zoom {
                CanvasNavigation.fitWidth(layout, viewportState.widthPx, viewportState.heightPx)
            }
            true
        }
        KeyCommand.COPY -> {
            viewModel.copySelection()
            true
        }
        KeyCommand.CUT -> {
            viewModel.cutSelection()
            true
        }
        KeyCommand.PASTE, KeyCommand.PASTE_PLAIN -> {
            pasteIntoView(viewModel, layout, viewportState)
            true
        }
        KeyCommand.DELETE_FORWARD, KeyCommand.DELETE_BACKWARD -> {
            viewModel.deleteSelection()
            true
        }
        KeyCommand.SELECT_PEN -> {
            viewModel.selectPen()
            true
        }
        KeyCommand.SELECT_ERASER -> {
            viewModel.selectEraser()
            true
        }
        KeyCommand.SELECT_LASSO -> {
            viewModel.selectLasso()
            true
        }
        KeyCommand.SELECT_TEXT -> {
            viewModel.selectTextTool()
            true
        }
        KeyCommand.TOGGLE_RULER -> {
            viewModel.toggleRuler()
            true
        }
        KeyCommand.NEW_PAGE -> {
            viewModel.addPage()
            true
        }
        KeyCommand.ESCAPE -> {
            if (viewModel.state.value.editingText) viewModel.exitText() else viewModel.clearSelection()
            true
        }
        else -> false
    }
}

/**
 * Compose's key event as the shared table's [KeyStroke].
 *
 * The whole translation, and it has no logic in it - which is the point of naming keys rather than
 * numbering them. A desktop target writes one of these and inherits every shortcut.
 */
private fun KeyEvent.toKeyStroke(): KeyStroke = KeyStroke(
    key = key.toKeyName(),
    ctrl = isCtrlPressed,
    shift = isShiftPressed,
    alt = isAltPressed,
)

private fun Key.toKeyName(): KeyName = when (this) {
    Key.A -> KeyName.A
    Key.B -> KeyName.B
    Key.C -> KeyName.C
    Key.D -> KeyName.D
    Key.E -> KeyName.E
    Key.F -> KeyName.F
    Key.G -> KeyName.G
    Key.H -> KeyName.H
    Key.I -> KeyName.I
    Key.J -> KeyName.J
    Key.K -> KeyName.K
    Key.L -> KeyName.L
    Key.M -> KeyName.M
    Key.N -> KeyName.N
    Key.O -> KeyName.O
    Key.P -> KeyName.P
    Key.Q -> KeyName.Q
    Key.R -> KeyName.R
    Key.S -> KeyName.S
    Key.T -> KeyName.T
    Key.U -> KeyName.U
    Key.V -> KeyName.V
    Key.W -> KeyName.W
    Key.X -> KeyName.X
    Key.Y -> KeyName.Y
    Key.Z -> KeyName.Z
    Key.Zero -> KeyName.DIGIT_0
    Key.One -> KeyName.DIGIT_1
    Key.Two -> KeyName.DIGIT_2
    Key.Three -> KeyName.DIGIT_3
    Key.Four -> KeyName.DIGIT_4
    Key.Five -> KeyName.DIGIT_5
    Key.Six -> KeyName.DIGIT_6
    Key.Seven -> KeyName.DIGIT_7
    Key.Eight -> KeyName.DIGIT_8
    Key.Nine -> KeyName.DIGIT_9
    Key.DirectionLeft -> KeyName.LEFT
    Key.DirectionRight -> KeyName.RIGHT
    Key.DirectionUp -> KeyName.UP
    Key.DirectionDown -> KeyName.DOWN
    Key.MoveHome -> KeyName.HOME
    Key.MoveEnd -> KeyName.END
    Key.PageUp -> KeyName.PAGE_UP
    Key.PageDown -> KeyName.PAGE_DOWN
    Key.Enter, Key.NumPadEnter -> KeyName.ENTER
    Key.Tab -> KeyName.TAB
    Key.Backspace -> KeyName.BACKSPACE
    Key.Delete -> KeyName.DELETE
    Key.Escape -> KeyName.ESCAPE
    Key.Spacebar -> KeyName.SPACE
    Key.Equals -> KeyName.EQUALS
    Key.Minus -> KeyName.MINUS
    Key.Plus -> KeyName.PLUS
    Key.Slash -> KeyName.SLASH
    Key.Backslash -> KeyName.BACKSLASH
    Key.Comma -> KeyName.COMMA
    Key.Period -> KeyName.PERIOD
    Key.Apostrophe -> KeyName.APOSTROPHE
    Key.Semicolon -> KeyName.SEMICOLON
    Key.LeftBracket -> KeyName.BRACKET_LEFT
    Key.RightBracket -> KeyName.BRACKET_RIGHT
    Key.F1 -> KeyName.F1
    Key.F2 -> KeyName.F2
    Key.F3 -> KeyName.F3
    Key.F4 -> KeyName.F4
    Key.F5 -> KeyName.F5
    Key.F6 -> KeyName.F6
    Key.F7 -> KeyName.F7
    Key.F8 -> KeyName.F8
    Key.F9 -> KeyName.F9
    Key.F10 -> KeyName.F10
    Key.F11 -> KeyName.F11
    Key.F12 -> KeyName.F12
    else -> KeyName.UNKNOWN
}

/** Pastes copied drawings into the middle of what can be seen, on the page nearest to it. */
private fun pasteIntoView(
    viewModel: NoteEditorViewModel,
    layout: com.example.noteapp.core.canvas.CanvasLayout,
    viewportState: CanvasViewportState,
) {
    val viewport = viewportState.viewport ?: return
    val page = layout.pageNearestTo(viewport.visiblePageRect(viewportState.widthPx, viewportState.heightPx)) ?: return
    val seen = page.visibleRectIn(viewport, viewportState.widthPx, viewportState.heightPx)
    // A page beside others is seen in part: the middle of that part, not of the screen.
    val paper = layout.inkClip(page)?.movedBy(-page.originX, -page.originY)
    viewModel.pasteInk(page.id, paper?.intersection(seen) ?: seen)
}

/**
 * How long a pan or a zoom has to settle before it is worth remembering, in milliseconds.
 *
 * Short enough that letting go and closing the app keeps the view; long enough that a gesture
 * produces one record rather than sixty.
 */
private const val VIEW_RECORD_DEBOUNCE_MILLIS: Long = 400

private const val AUDIO_TICK_MILLIS = 100L

private val NO_MATHS = kotlinx.coroutines.flow.MutableStateFlow<com.example.noteapp.ui.math.MathsState?>(null)

/** [content] with the pens at the edge they were put at, or over it. */
@Composable
private fun WithMovableToolbar(
    viewModel: NoteEditorViewModel, state: NoteEditorViewModel.UiState, isMovable: Boolean, showUndo: Boolean, modifier: Modifier, content: @Composable () -> Unit,
) {
    if (!isMovable) return Box(modifier) { content() }
    val toolbar = state.settings.toolbar
    ToolbarDock(
        toolbar, { moved -> viewModel.updateSettings { it.copy(toolbar = moved) } },
        bar = if (state.editingText) null else { handle, shape -> EditorToolbar(viewModel, showUndo = showUndo, handle = handle, isUpright = toolbar.isUpright, shape = shape) },
        modifier = modifier, content = content,
    )
}
