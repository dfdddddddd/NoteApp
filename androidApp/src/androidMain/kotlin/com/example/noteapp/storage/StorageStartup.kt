package com.example.noteapp.storage

import android.app.Application
import android.content.Context
import android.content.Intent
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.coreModule
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.platform.JvmNoteLock
import com.example.noteapp.core.platform.SystemClock
import com.example.noteapp.core.storage.LibraryMigration
import com.example.noteapp.core.storage.LibraryPlacement
import com.example.noteapp.core.storage.Place
import com.example.noteapp.core.storage.Placement
import com.example.noteapp.di.androidModule
import com.example.noteapp.core.settings.DeviceIdentity
import java.io.File
import com.example.noteapp.watch.WatchLookout
import org.koin.core.context.GlobalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/**
 * Chooses where the library lives *before* anything that uses it starts.
 *
 * The rest of the app is built around one library folder handed to the dependency container once, so
 * the choice has to be made first - and sometimes it needs the person (a permission) or time (moving
 * notes). While it is pending the container does not exist and the activity shows [State] instead of
 * the app. The common case, a library already where it belongs, goes straight to [State.Ready] in the
 * same call as before, with no screen.
 *
 * Moving runs on its own thread, not the activity's: the activity can be recreated mid-move and the
 * move must not notice.
 */
object StorageStartup {

    sealed interface State {
        /** The library is open and the container is running. */
        data object Ready : State

        /** The person has to choose: allow the visible folder, or carry on without it. */
        data class AwaitingChoice(val reason: Placement.NeedsAccess.Reason, val fallback: Place) : State

        /** Another NoteApp uses the notes. [isOpenHere] when it took them while this one had them open. */
        data class UsedElsewhere(val name: String, val isOpenHere: Boolean) : State

        data class Moving(val done: Int, val total: Int) : State

        /** A move finished with notes left behind. Continue opens the library where it now is. */
        data class MoveReport(val result: LibraryMigration.Result, val place: Place) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Moving(0, 0))
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** Where the open library is. Null until it is. */
    @Volatile
    var current: Place? = null
        private set

    @Volatile
    private var started = false

    /** Called once from [android.app.Application.onCreate], and again when something that changes the answer happens. */
    fun begin(app: Application) {
        if (started) return
        val placement = LibraryPlacement.decide(
            status = LibraryLocation.statuses(app),
            lastUsed = LibraryLocation.lastUsed(app),
            publicDeclined = LibraryLocation.publicDeclined(app),
            publicOffered = LibraryLocation.canOfferPublic(),
        )
        when (placement) {
            is Placement.NeedsAccess -> mutableState.value = State.AwaitingChoice(placement.reason, placement.fallback)
            is Placement.Use -> {
                val other = if (placement.place == Place.PUBLIC) LibraryLocation.usedByOther(app) else null
                if (other == null) useLibrary(app, placement) else mutableState.value = State.UsedElsewhere(LibraryLocation.nameOf(app, other), isOpenHere = false)
            }
        }
    }

    /** False once another app has taken the notes over. From then on nothing here may write to them. */
    fun isStillMine(app: Context): Boolean = current != Place.PUBLIC || LibraryLocation.owner(app)?.app().let { it == null || it == app.packageName }

    /** The person has said that this app is the one to use. */
    fun takeOver(app: Application) {
        val waiting = mutableState.value as? State.UsedElsewhere ?: return
        LibraryLocation.owner(app)?.take(app.packageName)
        // What is in memory is from before the other app changed the notes. Only a new start is sure to forget it.
        if (waiting.isOpenHere) restart(app) else begin(app)
    }

    private fun restart(app: Application) {
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.let { app.startActivity(Intent.makeRestartActivityTask(it)) }
        Runtime.getRuntime().exit(0)
    }

    /** The person came back from the permission screen, or from another app: look again. */
    fun recheck(app: Application) {
        if (started) {
            if (!isStillMine(app)) LibraryLocation.owner(app)?.app()?.let { mutableState.value = State.UsedElsewhere(LibraryLocation.nameOf(app, it), isOpenHere = true) }
            return
        }
        if (mutableState.value is State.AwaitingChoice) begin(app)
    }

    /** "Not now": carry on in [fallback], and for a first offer, do not ask again. */
    fun continueWithoutAccess(app: Application) {
        val waiting = mutableState.value as? State.AwaitingChoice ?: return
        if (waiting.reason == Placement.NeedsAccess.Reason.OFFER) LibraryLocation.setPublicDeclined(app, true)
        useLibrary(app, Placement.Use(waiting.fallback))
    }

    /** Opens the library as it now is after a move that left notes behind. */
    fun finishAfterReport(app: Application) {
        val report = mutableState.value as? State.MoveReport ?: return
        open(app, report.place)
    }

    private fun useLibrary(app: Application, placement: Placement.Use) {
        if (placement.migrateFrom.isEmpty()) {
            open(app, placement.place)
            return
        }
        val target = LibraryLocation.path(app, placement.place)!!
        val sources = placement.migrateFrom.mapNotNull { LibraryLocation.path(app, it) }
        val migration = LibraryMigration(FileSystem.SYSTEM)
        val total = sources.sumOf { migration.count(it) }
        mutableState.value = State.Moving(0, total)
        Thread({
            var before = 0
            val results = sources.map { source ->
                val sourceTotal = migration.count(source)
                val result = migration.migrate(source, target) { done, _ ->
                    mutableState.value = State.Moving(before + done, total)
                }
                before += sourceTotal
                result
            }
            val combined = LibraryMigration.Result(
                moved = results.flatMap { it.moved },
                conflicts = results.flatMap { it.conflicts },
                failed = results.flatMap { it.failed },
                keptFiles = results.flatMap { it.keptFiles },
            )
            if (combined.isClean) {
                open(app, placement.place)
            } else {
                mutableState.value = State.MoveReport(combined, placement.place)
            }
        }, "library-migration").start()
    }

    /** As in a process that has just begun, for a test: this object outlives it. */
    internal fun forgetForTest() {
        started = false
        current = null
        mutableState.value = State.Moving(0, 0)
    }

    @Synchronized
    private fun open(app: Application, place: Place) {
        if (started) return
        val root: Path = LibraryLocation.path(app, place)!!
        FileSystem.SYSTEM.createDirectories(root)
        LibraryLocation.recordUsed(app, place)
        if (place == Place.PUBLIC) runCatching { LibraryLocation.owner(app)?.take(app.packageName) }
        startKoin {
            androidContext(app)
            modules(
                coreModule(
                    CoreConfig(
                        fileSystem = FileSystem.SYSTEM,
                        libraryRoot = root,
                        clock = SystemClock,
                        deflate = JavaDeflate,
                        // The app touches a note from three threads - input on main, edits and
                        // autosave on IO dispatchers - so the single-writer contract is enforced
                        // with a real reentrant lock per note.
                        noteLockFactory = ::JvmNoteLock,
                        privateRoot = File(app.noBackupFilesDir, "sync").absolutePath.toPath(),
                        isLibrarySlow = place == Place.PUBLIC,
                        crypto = JavaCrypto,
                    ),
                ),
                androidModule,
            )
        }
        // Before any note is opened: a library copied from another device brings its name along.
        val koin = GlobalContext.get()
        koin.get<DeviceIdentity>().confirm(koin.get())
        koin.get<WatchLookout>().start()
        current = place
        started = true
        mutableState.value = State.Ready
    }
}
