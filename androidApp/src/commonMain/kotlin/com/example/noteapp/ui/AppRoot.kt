package com.example.noteapp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.di.inject
import com.example.noteapp.di.injectOrNull
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.export.ShareRequest
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.SpeedTest
import com.example.noteapp.platform.rememberFileAccess
import com.example.noteapp.platform.rememberIsLeaving
import com.example.noteapp.platform.rememberSharing
import com.example.noteapp.ui.assistant.LocalAssistant
import com.example.noteapp.ui.lock.LocalNoteLock
import com.example.noteapp.together.BorrowingService
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.LendingService
import com.example.noteapp.together.MeetingPlace
import com.example.noteapp.together.TogetherService
import com.example.noteapp.ui.together.BrowseScreen
import com.example.noteapp.ui.together.InvitedByDevice
import com.example.noteapp.ui.together.LocalBorrowing
import com.example.noteapp.ui.together.LocalDevices
import com.example.noteapp.ui.together.LocalLending
import com.example.noteapp.ui.together.LocalMeetingPlace
import com.example.noteapp.ui.together.LocalTogether
import com.example.noteapp.ui.lock.LockDialogs
import com.example.noteapp.ui.lock.LockViewModel
import com.example.noteapp.ui.math.MATH_SAMPLES_FILE
import com.example.noteapp.ui.math.MathSamplesScreen
import com.example.noteapp.ui.math.MathSamplesViewModel
import com.example.noteapp.ui.help.GuideScreen
import com.example.noteapp.ui.help.LocalOpenGuide
import com.example.noteapp.ui.help.TourScreen
import com.example.noteapp.ui.history.HistoryOf
import com.example.noteapp.ui.history.LocalOpenHistory
import com.example.noteapp.ui.library.LibraryViewModel
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.pdf.pdfTextSource
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.ui.settings.SettingsScreen
import com.example.noteapp.ui.settings.SettingsSection
import com.example.noteapp.ui.settings.SettingsViewModel
import com.example.noteapp.ui.workspace.noteEditors
import com.example.noteapp.ui.workspace.WorkspaceScreen
import com.example.noteapp.ui.workspace.WorkspaceViewModel
import kotlinx.coroutines.launch

/**
 * Top-level navigation: the workspace, with settings over it.
 *
 * Still hand-rolled, and now for a concrete reason rather than a provisional one. The destination
 * is a *tree* of panes each holding a strip of tabs, restored from a file on launch - see
 * `core/workspace`. No navigation library models that; the ones that come close model a stack of
 * screens, which is the thing this deliberately is not. See `docs/DEPENDENCIES.md`.
 *
 * What is left here is what genuinely sits above the workspace: the settings screen, which is
 * modal over everything, and an import arriving from outside the app.
 */
@Composable
fun AppRoot(
    pendingImport: FileRef? = null,
    onImportHandled: () -> Unit = {},
    /** An invitation to write together that was opened outside the app. */
    pendingInvite: String? = null,
    onInviteHandled: () -> Unit = {},
) {
    val lock: LockViewModel = viewModel(
        factory = remember { viewModelFactory { initializer { LockViewModel(inject(), injectOrNull()) } } },
    )
    CompositionLocalProvider(
        LocalNoteLock provides lock,
        LocalAssistant provides remember { inject<AssistantService>() },
        LocalTogether provides remember { inject<TogetherService>() },
        LocalDevices provides remember { inject<DeviceService>() },
        LocalLending provides remember { inject<LendingService>() },
        LocalBorrowing provides remember { inject<BorrowingService>() },
        LocalMeetingPlace provides remember { injectOrNull<MeetingPlace>() },
    ) {
        AppScreens(pendingImport, onImportHandled, isAskedForSomething = pendingImport != null || pendingInvite != null)
        if (pendingInvite != null) {
            key(pendingInvite) { LocalTogether.current?.let { com.example.noteapp.ui.together.JoinDialog(it, pendingInvite, onInviteHandled) } }
        }
        InvitedByDevice()
        LockDialogs(lock)
    }
}

@Composable
private fun AppScreens(pendingImport: FileRef?, onImportHandled: () -> Unit, isAskedForSomething: Boolean) {
    val libraryViewModel: LibraryViewModel = viewModel(
        factory = remember {
            viewModelFactory {
                initializer { LibraryViewModel(inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject(), inject()) }
            }
        },
    )

    val workspaceViewModel: WorkspaceViewModel = viewModel(
        factory = remember {
            viewModelFactory { initializer { WorkspaceViewModel(inject(), inject()) } }
        },
    )

    // One editor per tab, disposed with its tab. Not `viewModel(key = ...)`: that would tie every
    // editor ever opened to this activity's store, with no way to clear one - see [TabEditors].
    val editors = remember { noteEditors { noteEditor(inject(), inject()) } }
    DisposableEffect(editors) {
        onDispose {
            // Releases every note still held: each editor's teardown is what writes its snapshot.
            editors.disposeAll()
        }
    }

    LaunchedEffect(workspaceViewModel) { workspaceViewModel.restore() }
    LaunchedEffect(workspaceViewModel) {
        inject<TogetherService>().arrivals.collect { workspaceViewModel.openNote(it) }
    }
    com.example.noteapp.sync.SyncWhileShown()

    // The session is written when the app goes to the background, which is where a pan or a zoom
    // that nothing else flushed finally lands. ON_STOP rather than ON_PAUSE: a pause happens for
    // a dialog, and a write per dialog would be wasted.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, workspaceViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                workspaceViewModel.flush()
                // The app may be ended while it is out of sight, with notes open in it.
                inject<com.example.noteapp.di.AppTeardownScope>().scope.launch { inject<NoteHistory>().keepOpenNotes() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsAt by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var showGuide by rememberSaveable { mutableStateOf(false) }
    var showTour by rememberSaveable { mutableStateOf(false) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    var showMathSamples by rememberSaveable { mutableStateOf(false) }
    var showPerformance by remember { mutableStateOf(false) }
    var historyOf by rememberSaveable { mutableStateOf<String?>(null) }

    // Locked notes lock again when the app is left. Their editors close themselves.
    val locking: NoteLocking = remember { inject() }
    LaunchedEffect(locking) {
        locking.start()
        locking.closing.collect { if (historyOf?.let { locking.isLocked(NoteId(it)) } == true) historyOf = null }
    }
    LaunchedEffect(historyOf) {
        // Restored with the app, which has to be told the password first.
        if (historyOf?.let { !locking.canOpen(NoteId(it)) } == true) historyOf = null
    }
    val isLeaving = rememberIsLeaving()
    androidx.lifecycle.compose.LifecycleStartEffect(locking) {
        locking.appReturned()
        // Only made anew, for another language: nobody has left.
        onStopOrDispose { if (isLeaving()) locking.appLeft() }
    }

    val files = rememberFileAccess()
    val share = rememberSharing()
    LaunchedEffect(pendingImport) {
        val uri = pendingImport ?: return@LaunchedEffect
        libraryViewModel.importPackage(uri, files)
        onImportHandled()
    }

    val settings = remember { inject<SettingsStore>() }
    // A file or an invitation the app was opened with is what the person wants: the tour waits for the next time.
    var hasComeForSomething by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isAskedForSomething) { if (isAskedForSomething) hasComeForSomething = true }
    val isFirstTime = !settings.settings.collectAsState().value.tourSeen && !isAskedForSomething && !hasComeForSomething
    if (showTour || isFirstTime) {
        TourScreen(onDone = { showTour = false; settings.update { it.copy(tourSeen = true) } })
        return
    }

    if (showStats) {
        val statsViewModel: com.example.noteapp.ui.stats.StatsViewModel = viewModel(
            factory = remember {
                viewModelFactory {
                    initializer { com.example.noteapp.ui.stats.StatsViewModel(inject(), inject()) }
                }
            },
        )
        BackHandler(enabled = true) { showStats = false }
        com.example.noteapp.ui.stats.StatsScreen(viewModel = statsViewModel, onBack = { showStats = false })
        return
    }

    if (showMathSamples) {
        val samples: MathSamplesViewModel = viewModel(
            factory = remember { viewModelFactory { initializer { MathSamplesViewModel(inject()) } } },
        )
        BackHandler(enabled = true) { showMathSamples = false }
        MathSamplesScreen(samples, onBack = { showMathSamples = false }, onShare = { bytes ->
            val exporter: NoteExporter = inject()
            val staged = exporter.stageBytes(MATH_SAMPLES_FILE, bytes)
            share(ShareRequest(exporter.asFile(staged), "application/json"))
        })
        return
    }

    if (showPerformance) {
        BackHandler(enabled = true) { showPerformance = false }
        SpeedTest(onBack = { showPerformance = false })
        return
    }

    // Over the settings too: that is where one gets to it from.
    val borrowing = LocalBorrowing.current
    val lookingAt = borrowing?.lookingAt?.collectAsState()?.value
    if (borrowing != null && lookingAt != null) {
        BrowseScreen(borrowing, lookingAt) { note -> noteEditor(note.sessions, note.store, isLent = true) }
        return
    }

    if (showSettings) {
        val settingsViewModel: SettingsViewModel = viewModel(
            factory = remember {
                viewModelFactory { initializer { SettingsViewModel(inject()) } }
            },
        )
        BackHandler(enabled = true) { showSettings = false; settingsAt = null }
        SettingsScreen(viewModel = settingsViewModel, onBack = { showSettings = false; settingsAt = null }, startAt = settingsAt, onOpenStats = { showStats = true }, onOpenMathSamples = { showMathSamples = true }, onOpenPerformance = { showPerformance = true })
        return
    }

    // Under the settings: closing what an article opened leads back to it.
    if (showGuide) {
        GuideScreen(onBack = { showGuide = false }, onTour = { showTour = true }, onOpenSettings = { settingsAt = it; showSettings = true })
        return
    }

    historyOf?.let { note ->
        BackHandler(enabled = true) { historyOf = null }
        com.example.noteapp.ui.system.SecureScreen(locking.isLocked(NoteId(note)))
        HistoryOf(NoteId(note), onBack = { historyOf = null }, onOpenNote = { historyOf = null; workspaceViewModel.openNote(it) })
        return
    }

    CompositionLocalProvider(LocalOpenHistory provides { historyOf = it.value }, LocalOpenGuide provides { showGuide = true }) {
        WorkspaceScreen(
            workspace = workspaceViewModel,
            libraryViewModel = libraryViewModel,
            editors = editors,
            onOpenSettings = { showSettings = true },
        )
    }
}

/** The editor for a note in [store], which is the library's own except for a note of another device. */
internal fun noteEditor(sessions: NoteSessions, store: NoteStore, isLent: Boolean = false) = NoteEditorViewModel(
    sessions = sessions,
    noteStore = store,
    isLent = isLent,
    repository = inject(),
    settings = inject(),
    templateStore = inject(),
    pictureClipboard = inject(),
    exporter = inject(),
    clipboard = inject(),
    textClipboard = inject(),
    exportRunner = inject(),
    noteCopies = inject(),
    timeTracker = inject(),
    librarySearch = inject(),
    handwriting = inject(),
    audioFactory = inject(),
    clock = inject(),
    teardownScope = inject<com.example.noteapp.di.AppTeardownScope>().scope,
    lastPages = if (isLent) null else inject<com.example.noteapp.core.library.LibraryLookStore>()::setLastPage,
    pdfText = ::pdfTextSource,
    sync = if (isLent) null else inject(),
    history = if (isLent) null else inject(),
    locking = if (isLent) null else inject(),
    maths = inject(),
    assistantService = if (isLent) null else inject(),
    deflate = inject<com.example.noteapp.core.di.CoreConfig>().deflate,
    writing = inject(),
)
