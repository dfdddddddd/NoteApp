package com.example.noteapp.ui.library

import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.noteapp.assistant.AssistantService
import com.example.noteapp.assistant.SecretKeeper
import com.example.noteapp.core.assistant.Assistant
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.di.CoreConfig
import com.example.noteapp.core.di.coreModule
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.di.AppTeardownScope
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.platform.JvmNoteLock
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveRefused
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.together.KeptSecret
import com.example.noteapp.together.TogetherBook
import com.example.noteapp.together.TogetherService
import com.example.noteapp.di.androidModule
import com.example.noteapp.sync.CloudProvider
import com.example.noteapp.sync.CloudProviders
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A library on disk with everything the app wires up around it, for a test to fill and look at. */
class LibraryFixture(
    clock: Clock = Clock { System.currentTimeMillis() }, clouds: List<CloudProvider> = emptyList(),
    /** One that is there already, as an app finds it that is installed anew. */
    val directory: java.io.File = java.nio.file.Files.createTempDirectory("library").toFile(),
    /** The way to those who write along. There is nobody by default. */
    meetings: LiveConnector = LiveConnector { _, _ -> throw LiveRefused(LiveTrouble.NOT_REACHED) },
    /** Second places for the notes, apart from those they are synced with. */
    backups: List<CloudProvider> = emptyList(),
) {
    /** Stands in for a language model. */
    var asked: (AssistantPlan, String) -> Assistant = { _, _ -> error("nobody is there") }
    private val models = ViewModelStore()
    val koin = koinApplication {
        allowOverride(true)
        androidContext(RuntimeEnvironment.getApplication())
        modules(
            coreModule(CoreConfig(FileSystem.SYSTEM, directory.toOkioPath(), clock, JavaDeflate, ::JvmNoteLock, crypto = JavaCrypto)),
            androidModule,
            module { single { CloudProviders(clouds, backups) } },
            // The system's store of keys is not there in a test, and two libraries of one test share its folders.
            module { single<KeptSecret> { object : KeptSecret { var kept: String? = null; override fun get() = kept; override fun put(text: String?) { kept = text } } } },
            module { single { TogetherBook(FileSystem.SYSTEM, directory.toOkioPath() / "private-together.json", get()) } },
            module { single<SecretKeeper> { SecretKeeper { object : KeptSecret { var kept: String? = null; override fun get() = kept; override fun put(text: String?) { kept = text } } } } },
            module { single { AssistantService(FileSystem.SYSTEM, directory.toOkioPath() / "private-assistant.json", get(), { plan, key -> asked(plan, key) }) } },
            module { single { meetings } },
            module { single<SqlDriver> { AndroidSqliteDriver(LibraryDatabase.Schema, RuntimeEnvironment.getApplication(), null) } },
        )
    }.koin
    private val work = koin.get<AppTeardownScope>().scope
    val repository: LibraryRepository get() = koin.get()
    val settings: SettingsStore get() = koin.get()
    val store: NoteStore get() = koin.get()
    val together: TogetherService get() = koin.get()
    val assistant: AssistantService get() = koin.get()

    /** Made when first asked for, so that notes put there before are there when it loads. */
    val viewModel: LibraryViewModel by lazy {
        ViewModelProvider(
            models,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V = LibraryViewModel(
                    koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
                    koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
                ) as V
            },
        )[LibraryViewModel::class.java]
    }

    fun newEditor() = NoteEditorViewModel(
        koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
        koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
        koin.get<AppTeardownScope>().scope, koin.get<LibraryLookStore>()::setLastPage, sync = koin.get(), history = koin.get(), locking = koin.get(), maths = koin.get(), assistantService = koin.get(), deflate = JavaDeflate,
        writing = koin.get(),
    )

    /** The editor for a note of another device, as the app makes it. */
    fun lentEditor(sessions: com.example.noteapp.core.format.NoteSessions, store: NoteStore) = NoteEditorViewModel(
        sessions, store, koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
        koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(),
        koin.get<AppTeardownScope>().scope, maths = koin.get(), deflate = JavaDeflate, writing = koin.get(), isLent = true,
    )

    /** The editor, open on [note], told of the library's last-viewed pages as the app tells it. */
    fun editor(note: NoteId): NoteEditorViewModel = ViewModelProvider(
        models,
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = newEditor() as V
        },
    )[note.value, NoteEditorViewModel::class.java].also { it.open(note) }

    fun note(n: Int, title: String, folder: FolderId? = null, fill: (NoteStore.OpenNote) -> Unit = {}): NoteId {
        val id = NoteId("note" + n.toString().padStart(12, '0'))
        store.create(id, ActorId("actorAAAAAAA"), title).use { note ->
            fill(note)
            repository.registerNote(note.manifest(), folder)
        }
        return id
    }

    fun folder(name: String, parent: FolderId? = null): FolderId = repository.createFolder(name, parent).id

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    fun close() {
        models.clear()
        idle()
        koin.close()
        // What is still being read for the search ends here, and not in the middle of the next test.
        runBlocking { withTimeoutOrNull(10_000) { work.coroutineContext[Job]?.cancelAndJoin() } }
        directory.deleteRecursively()
    }
}
