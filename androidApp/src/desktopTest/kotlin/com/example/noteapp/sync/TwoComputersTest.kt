package com.example.noteapp.sync

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.di.startApp
import com.example.noteapp.platform.DesktopFolders
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okio.ByteString
import okio.FileSystem
import okio.Path
import org.koin.core.Koin
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** The app as it is started on a computer, with a cloud in memory in place of Google's. */
class TwoComputersTest {
    private val files = ConcurrentHashMap<String, ByteString>()

    private inner class Cloud : SyncStorage {
        override suspend fun changes(cursor: String?) = StorageChanges(files.mapValues { it.value.size.toLong() }, emptySet(), "now", isEverything = true)
        override suspend fun read(path: String, into: Path) { FileSystem.SYSTEM.write(into) { write(files.getValue(path)) } }
        override suspend fun write(path: String, from: Path) { files[path] = FileSystem.SYSTEM.read(from) { readByteString() } }
        override suspend fun delete(path: String) { files.remove(path) }
    }

    private inner class Provider : CloudProvider {
        override val service = CloudService.GOOGLE_DRIVE
        override val user = MutableStateFlow<CloudUser?>(CloudUser("me", "me@example.com"))
        override suspend fun signIn(): SignInStep = SignInStep.Done
        override suspend fun finishSignIn(answer: SignInAnswer?) = true
        override suspend fun signOut() { user.value = null }
        override fun storage(): SyncStorage = Cloud()
    }

    private val home = Files.createTempDirectory("computers").toFile()

    private fun on(computer: String, block: suspend (Koin) -> Unit) {
        val koin = startApp(DesktopFolders(false, home.resolve(computer), { null })).koin
        loadKoinModules(module { single { CloudProviders(listOf(Provider())) } })
        runBlocking { block(koin) }
        stopKoin()
    }

    @AfterTest fun stop() = stopKoin()

    @Test
    fun aNoteWrittenOnOneIsOnTheOther() {
        val id = NoteId("shared0000000000")
        on("desk") { koin ->
            assertNull(koin.get<SyncService>().now(), "off until somebody signs in")
            koin.get<NoteStore>().create(id, koin.get<SettingsStore>().actorId(), "Physics").close()
            koin.get<SyncService>().signIn(CloudService.GOOGLE_DRIVE) {}.join()
            val status = assertNotNull(koin.get<SyncService>().now())
            assertNull(status.trouble); assertNull(status.waiting)
        }
        on("laptop") { koin ->
            koin.get<SyncService>().signIn(CloudService.GOOGLE_DRIVE) {}.join()
            assertNull(koin.get<SyncService>().now()?.trouble)
            koin.get<NoteStore>().open(id, koin.get<SettingsStore>().actorId()).use { assertEquals("Physics", it.document.state.noteTitle) }
        }
        on("desk") { koin -> assertEquals(true, koin.get<SyncService>().status.value.isOn, "still on the next time") }
    }

    /** A tab keeps its note open, and the library's row then stays as it was. Sync may not go by that row. */
    @Test
    fun whatIsWrittenInANoteStillOpenInATabIsSentToo() {
        val id = NoteId("shared0000000000")
        on("desk") { koin ->
            val sync = koin.get<SyncService>(); val sessions = koin.get<NoteSessions>()
            koin.get<NoteStore>().create(id, koin.get<SettingsStore>().actorId(), "Physics").close()
            sync.signIn(CloudService.GOOGLE_DRIVE) {}.join()
            sync.now()
            val open = sessions.acquire(id)
            assertNull(sync.now()?.trouble)
            open.document.setTitle("Optics")
            assertNull(sync.now()?.trouble)
            assertEquals(setOf(id), sessions.openNoteIds(), "still open")
            sessions.release(id)
        }
        on("laptop") { koin ->
            koin.get<SyncService>().signIn(CloudService.GOOGLE_DRIVE) {}.join()
            koin.get<SyncService>().now()
            koin.get<NoteStore>().open(id, koin.get<SettingsStore>().actorId()).use { assertEquals("Optics", it.document.state.noteTitle) }
        }
    }
}
