package com.example.noteapp.core.di

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.NoCrypto
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.library.PurgeLog
import com.example.noteapp.core.settings.DeviceIdentity
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.SyncMemory
import okio.FileSystem
import okio.Path
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Platform services the shared core needs.
 *
 * The core declares no `expect`/`actual` of its own; it asks for these four things instead. The
 * payoff is that the entire module under test runs against Okio's in-memory filesystem and a fake
 * clock, with no Android or JVM dependency anywhere in `commonMain` - and the iOS and desktop
 * targets of milestones 11-12 need to supply these and nothing more.
 */
data class CoreConfig(
    val fileSystem: FileSystem,
    /** Directory holding `notes/`, the library database and `settings.json`. */
    val libraryRoot: Path,
    val clock: Clock,
    /** DEFLATE codec for `.inknote` packaging; stored-only is a valid fallback. */
    val deflate: Deflate = StoredOnlyDeflate,
    /**
     * One lock per open note. Any platform that can touch a note from more than one thread must
     * supply a real reentrant lock here; the no-op default is for single-threaded tests only.
     * See [NoteLock].
     */
    val noteLockFactory: () -> NoteLock = { NoOpNoteLock },
    /** For what belongs to this install alone and must not be copied along with the library. */
    val privateRoot: Path = libraryRoot / ".private",
    /** The library is in a folder that takes long to write to, so new strokes go to [privateRoot] first. See `NewInk`. */
    val isLibrarySlow: Boolean = false,
    /** For locked notes. Without it none can be locked, and locked ones cannot be opened. */
    val crypto: Crypto = NoCrypto,
)

/**
 * Shared-core Koin bindings.
 *
 * `LibraryDatabase` is *not* bound here: creating it needs a SQLDelight driver, and the driver is
 * platform-specific. Each platform module provides one, which is also how a test can hand in an
 * in-memory database.
 */
fun coreModule(config: CoreConfig): Module = module {
    single { config }
    single { config.fileSystem }
    single { config.clock }
    single { config.deflate }

    single {
        SettingsStore(
            fileSystem = config.fileSystem,
            path = config.libraryRoot / SettingsStore.FILE_NAME,
            lock = config.noteLockFactory(),
        ).also { it.load() }
    }

    /**
     * The open tabs and panes, read back on launch.
     *
     * Bound here rather than in the Android module because none of it is platform-specific - it is
     * a value, a file and an Okio filesystem - which is also what lets the whole of the tab and
     * split-pane behaviour be tested on the JVM.
     */
    single {
        com.example.noteapp.core.workspace.WorkspaceStore(
            fileSystem = config.fileSystem,
            path = config.libraryRoot / com.example.noteapp.core.workspace.WorkspaceStore.FILE_NAME,
            lock = config.noteLockFactory(),
        )
    }

    /** Folder icons and where each note was left, for the library. */
    single {
        com.example.noteapp.core.library.LibraryLookStore(
            fileSystem = config.fileSystem,
            path = config.libraryRoot / com.example.noteapp.core.library.LibraryLookStore.FILE_NAME,
            lock = config.noteLockFactory(),
        ).also { it.load() }
    }

    /** Page templates the person saved, beside the settings. */
    single {
        com.example.noteapp.core.template.TemplateStore(
            fileSystem = config.fileSystem,
            path = config.libraryRoot / com.example.noteapp.core.template.TemplateStore.FILE_NAME,
        ).also { it.load() }
    }

    single {
        val memory: SyncMemory = get()
        NoteStore(
            fileSystem = config.fileSystem,
            root = config.libraryRoot,
            clock = config.clock,
            deflate = config.deflate,
            noteLockFactory = config.noteLockFactory,
            clockFloor = { note -> memory.clockFloor(note) },
            locks = get(),
            inkPacks = config.privateRoot / "ink",
            newInk = config.privateRoot / "new-ink",
            isInkStoredAside = config.isLibrarySlow,
        )
    }

    single {
        NoteLocks(
            raw = config.fileSystem, root = config.libraryRoot, crypto = config.crypto,
            guard = config.noteLockFactory(), workRoot = config.privateRoot / "opened",
        )
    }

    single { SyncMemory(config.fileSystem, config.privateRoot / "sync-memory.json") }
    single { PurgeLog(config.fileSystem, config.privateRoot / "purged.txt") }
    single { DeviceIdentity(config.fileSystem, config.privateRoot / "device") }

    single { LibraryRepository(database = get(), clock = config.clock, purges = get()) }

    /** The folders, favourites and the trash, beside the notes. */
    single {
        com.example.noteapp.core.library.LibraryShelf(
            config.fileSystem, config.libraryRoot / com.example.noteapp.core.library.LibraryShelf.FILE_NAME, get(), config.noteLockFactory(),
            isThere = get<NoteStore>()::exists,
        )
    }

    /**
     * One clipboard for the whole process.
     *
     * The spec requires copying a selection between notes, and that only works if the store
     * outlives the note it was copied from - so it is a singleton rather than something the
     * editor owns. See [com.example.noteapp.core.ink.StrokeClipboard] for why it holds geometry
     * rather than object ids.
     */
    single { com.example.noteapp.core.ink.StrokeClipboard() }
    single { com.example.noteapp.core.doc.PictureClipboard() }

    /**
     * The same, for typed text.
     *
     * Separate from the stroke clipboard rather than one union type, because copying strokes and
     * copying text are different operations with different paste targets, and a single clipboard
     * would make "paste" have to guess which the user meant.
     */
    single { com.example.noteapp.core.text.TextClipboard() }
}

/** Default on-disk name of the library index, for platform modules building a driver. */
const val LIBRARY_DATABASE_FILE_NAME: String = "library.db"
