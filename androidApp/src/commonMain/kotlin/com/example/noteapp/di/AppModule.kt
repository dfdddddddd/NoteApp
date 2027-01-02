package com.example.noteapp.di

import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.backup.BackupService
import com.example.noteapp.core.autosave.AutosavePolicy
import com.example.noteapp.core.backup.BackupEngine
import com.example.noteapp.core.backup.BackupMemory
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.core.format.NoteMirror
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.math.MathSampleStore
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.LibrarySync
import com.example.noteapp.core.sync.NoteSync
import com.example.noteapp.core.sync.SyncEngine
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.zoneOffsetMillis
import com.example.noteapp.previews.NotePreviewDrawing
import com.example.noteapp.previews.NotePreviews
import com.example.noteapp.recognition.HandwritingReadiness
import com.example.noteapp.recognition.HandwritingService
import com.example.noteapp.recognition.MathsReader
import com.example.noteapp.recognition.PenQuiet
import com.example.noteapp.recognition.RecognitionModelState
import com.example.noteapp.search.LibrarySearch
import com.example.noteapp.stats.NoteTimeTracker
import com.example.noteapp.storage.NoteCopies
import com.example.noteapp.sync.CloudProviders
import com.example.noteapp.sync.DeviceConnection
import com.example.noteapp.sync.SyncService
import com.example.noteapp.together.BorrowingService
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.LendingService
import com.example.noteapp.together.HostPlace
import com.example.noteapp.together.TogetherBook
import com.example.noteapp.together.TogetherService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import okio.FileSystem
import okio.Path
import org.koin.core.module.Module
import org.koin.dsl.module

/** Where the app keeps what is not the library, and what came with it. */
class AppPlaces(
    /** May be emptied by the system at any time. */
    val cache: Path,
    /** Stays, and only on this device. */
    val kept: Path,
    /** Reads a file that came with the app. */
    val asset: (String) -> ByteArray,
)

/**
 * What every platform's app is put together from. Each adds what it does its own way: [AppPlaces], the
 * database driver, `HttpClient`, `CloudProviders`, `DeviceConnection`, `HandwritingRecognizer` with
 * `RecognitionModels`, `OriginalsMerger` and `AudioControllerFactory`.
 */
// Made anew each time: a module holds on to what it made, so two of the app would share it.
val appModule: Module get() = module {
    /**
     * Scope for work that must finish even though whatever started it has gone: releasing a note
     * after its editor is destroyed, for instance. Deliberately *not* tied to a view model, and
     * on the dispatcher for files.
     */
    single { AppTeardownScope(CoroutineScope(SupervisorJob() + ioDispatcher)) }

    /**
     * One writer per note, shared by the library and the editor. See [NoteSessions]: opening the
     * same note twice would put two journal handles on one file.
     */
    single {
        val settings: SettingsStore = get()
        NoteSessions(
            store = get<NoteStore>(),
            clock = get<Clock>(),
            actorProvider = { settings.actorId() },
            scope = get<AppTeardownScope>().scope,
            policyProvider = {
                AutosavePolicy(
                    transactionThreshold = settings.current.snapshotEveryTransactions,
                    maxJournalAgeMillis = settings.current.snapshotEveryMillis,
                )
            },
        )
    }

    /** Equations written by hand for comparing what reads them. Apart from the notes, and only on this device. */
    single { MathSampleStore(get(), get<AppPlaces>().kept / "maths-samples") }

    /** Earlier versions of notes, by the days of this device's own clock. */
    single {
        val settings: SettingsStore = get()
        NoteHistory(
            store = get(), sessions = get(), clock = get<Clock>(), actor = { settings.actorId() },
            zone = { at -> zoneOffsetMillis(at) },
        )
    }

    single {
        // Staged exports live in the cache directory, which the system may reclaim. On Android it is the
        // only place FileProvider is allowed to share from (res/xml/file_paths.xml).
        NoteExporter(
            sessions = get(),
            fileSystem = get<FileSystem>(),
            stagingDirectory = get<AppPlaces>().cache / NoteExporter.STAGING_DIRECTORY_NAME,
        )
    }

    single {
        NoteExportService(
            exporter = get(),
            merger = get(),
            deflate = get<CoreConfig>().deflate,
        )
    }

    single { NoteExportRunner(sessions = get(), clock = get<Clock>(), service = get()) }

    single {
        val drawing = NotePreviewDrawing(runner = get(), service = get())
        NotePreviews((get<AppPlaces>().cache / "previews").asFile(), get<NoteLocks>()::isLocked, drawing::draw)
    }

    single {
        val store: NoteStore = get()
        val sessions: NoteSessions = get()
        NoteMirror(
            fileSystem = get<FileSystem>(),
            root = store.root,
            // packNote snapshots first and joins an open session, so a copy is never torn.
            pack = { id, destination -> sessions.packNote(id, destination) },
            readManifest = { id -> store.readManifest(id) },
            lockOf = store.locks::nameOfLock,
        )
    }

    single {
        NoteCopies(
            mirror = get(),
            settings = get(),
            repository = get(),
            scope = get<AppTeardownScope>().scope,
        )
    }

    single {
        val settings: SettingsStore = get()
        NoteTimeTracker(
            store = get(),
            repository = get(),
            clock = get<Clock>(),
            actor = { settings.actorId().value },
            scope = get<AppTeardownScope>().scope,
        )
    }

    single {
        val places: AppPlaces = get()
        MathsReader({ places.asset(MathsReader.MODEL) })
    }

    single {
        val settings: SettingsStore = get()
        HandwritingService(
            store = get(),
            recognizer = get(),
            automatic = { !settings.current.readHandwritingOnlyWhenAsked },
            language = { settings.current.recognitionLanguage },
            maths = get<MathsReader>()::read,
        )
    }

    single {
        val connection: DeviceConnection = get()
        RecognitionModelState(
            models = get(),
            scope = get<AppTeardownScope>().scope,
            mayDownloadUnasked = { connection.now().let { it.connected && !it.metered } },
        )
    }

    single { HandwritingReadiness(get<SettingsStore>().settings, get()) }

    /** Whether the pen is down, for everything that can wait until it is not. */
    single { PenQuiet() }

    single {
        val private = get<CoreConfig>().privateRoot
        val settings: SettingsStore = get()
        val scratch = get<AppPlaces>().cache / "sync"
        val fileSystem: FileSystem = get()
        val deflate = get<CoreConfig>().deflate
        val connection: DeviceConnection = get()
        val quiet: PenQuiet = get()
        val search: LibrarySearch by inject()
        SyncService(
            providers = get<CloudProviders>().all,
            settings = settings,
            memory = get(),
            engineFor = { storage, onRemoved ->
                val library = LibrarySync(
                    repository = get(), look = get(), purges = get(), store = get(), sessions = get(), storage = storage, memory = get(),
                    fileSystem = fileSystem, file = private / "library-sync.json", scratch = scratch, deflate = deflate, clock = get(),
                    actor = { settings.actorId() }, onRemoved = { search.noteRemoved(it); onRemoved(it) },
                )
                val notes = NoteSync(
                    store = get(), sessions = get(), storage = storage, memory = get(), fileSystem = fileSystem, scratch = scratch,
                    deflate = deflate, actor = { settings.actorId() }, quiet = { quiet.await(PEN_RESTS_MILLIS) },
                )
                SyncEngine(store = get(), storage = storage, memory = get(), notes = notes, library = library, fileSystem = fileSystem, clock = get(), onNote = { id, outcome, _ -> if (outcome?.fetched == true || outcome?.locked == true) search.noteLeft(id) })
            },
            connection = connection::now,
            scope = get<AppTeardownScope>().scope,
        )
    }

    single {
        val config: CoreConfig = get()
        val settings: SettingsStore = get()
        val connection: DeviceConnection = get()
        val quiet: PenQuiet = get()
        val memory = BackupMemory(config.fileSystem, config.privateRoot / "backup-memory.json")
        BackupService(
            providers = get<CloudProviders>().backup,
            settings = settings,
            memory = memory,
            engineFor = { storage ->
                BackupEngine(
                    store = get(), sessions = get(), repository = get(), storage = storage, memory = memory, fileSystem = config.fileSystem,
                    scratch = get<AppPlaces>().cache / "backup", clock = get(), actor = { settings.actorId() }, quiet = { quiet.await(PEN_RESTS_MILLIS) },
                )
            },
            syncPlace = { get<SyncService>().status.value.let { now -> now.user?.let { now.service to it } } },
            connection = connection::now,
            onBroughtBack = { note ->
                get<LibrarySearch>().noteLeft(note)
                get<NoteCopies>().noteLeft(note)
                get<SyncService>().request()
            },
            scope = get<AppTeardownScope>().scope,
        )
    }

    single {
        LibrarySearch(
            quiet = get(),
            sessions = get(),
            repository = get(),
            store = get(),
            handwriting = get(),
            scope = get<AppTeardownScope>().scope,
            readingChanged = get<HandwritingReadiness>().state,
        )
    }

    single {
        NoteLocking(
            locks = get(), sessions = get(), store = get(), previews = get(), search = get(), copies = get(), sync = get(), repository = get(),
            clock = get(), scope = get<AppTeardownScope>().scope,
        )
    }

    single { AssistantService(get<FileSystem>(), get<AppPlaces>().kept / "assistant.json", get(), AssistantService.over(get())) }
    single { TogetherBook(get<FileSystem>(), get<AppPlaces>().kept / "together.json", get()) }

    single<LiveConnector> {
        val book: TogetherBook = get()
        val host: HostPlace? = getOrNull()
        KtorLiveConnector(get(), get<CoreConfig>().crypto) { url -> host?.passwordOf(url) ?: book.passwordOf(url) }
    }

    single {
        val quiet: PenQuiet = get()
        TogetherService(
            book = get(), store = get(), sessions = get(), repository = get(), crypto = get<CoreConfig>().crypto,
            connector = get(), host = getOrNull(),
            fileSystem = get(), scratch = get<AppPlaces>().cache / "together", scope = get<AppTeardownScope>().scope,
            // Not for as long as sync waits: they are writing at the same time, and do not want to stop for it.
            quiet = { withTimeoutOrNull(TOGETHER_WAITS_MILLIS) { quiet.await(BETWEEN_STROKES_MILLIS) } },
        )
    }

    single {
        DeviceService(
            book = get(), crypto = get<CoreConfig>().crypto, connector = get(), scope = get<AppTeardownScope>().scope,
            together = get(), host = getOrNull(), finder = getOrNull(),
        ).also { it.others = listOf(get<LendingService>(), get<BorrowingService>()) }
    }
    single {
        LendingService(
            book = get(), store = get(), sessions = get(), repository = get(), crypto = get<CoreConfig>().crypto, connector = get(), fileSystem = get(),
            scratch = get<AppPlaces>().cache / "together", scope = get<AppTeardownScope>().scope,
            // How it was is kept in its history, whatever somebody else does to it.
            before = { note -> get<com.example.noteapp.core.format.NoteHistory>().keep(note) },
            after = { note ->
                get<com.example.noteapp.core.library.LibraryRepository>().registerNote(get<NoteStore>().readManifest(note))
                get<com.example.noteapp.storage.NoteCopies>().noteLeft(note)
                get<com.example.noteapp.search.LibrarySearch>().noteLeft(note)
                get<com.example.noteapp.sync.SyncService>().request()
            },
        )
    }
    single {
        BorrowingService(
            book = get(), config = get(), connector = get(), root = get<AppPlaces>().kept / "borrowed", scratch = get<AppPlaces>().cache / "together",
            scope = get<AppTeardownScope>().scope,
        )
    }

    single { LibraryDatabase(get()) }
}

/** How long the pen has to have been up before sync takes hold of an open note. */
private const val PEN_RESTS_MILLIS = 1_500L

/** When a lot arrives at once from those writing along: the gap between two strokes, or this long at the most. */
private const val BETWEEN_STROKES_MILLIS = 300L
private const val TOGETHER_WAITS_MILLIS = 3_000L
