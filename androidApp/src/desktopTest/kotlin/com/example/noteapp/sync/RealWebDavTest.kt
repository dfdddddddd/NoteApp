package com.example.noteapp.sync

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.di.startApp
import com.example.noteapp.platform.DesktopFolders
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.koin.core.Koin
import org.koin.core.context.stopKoin

/**
 * The app as it is started on two computers, with a real server between them. Runs only when it is told of one:
 *
 *     NOTEAPP_WEBDAV="https://192.168.1.20:5006|home/NoteAppTest|name|password" DISPLAY=:77 ./gradlew :androidApp:desktopTest --tests '*RealWebDavTest*'
 *
 * The folder should be one that is not there yet. Several servers are separated by a space.
 */
class RealWebDavTest {
    private val servers = System.getenv("NOTEAPP_WEBDAV").orEmpty().split(' ').filter { it.isNotBlank() }.map { it.split('|') }
    private val home = Files.createTempDirectory("computers").toFile()

    private fun on(computer: String, block: suspend (Koin) -> Unit) {
        val koin = startApp(DesktopFolders(false, home.resolve(computer), { null })).koin
        runBlocking { block(koin) }
        stopKoin()
    }

    private suspend fun Koin.connect(server: List<String>) {
        val sync = get<SyncService>()
        val account = NasAccount(server[0], server[1], server[2], server[3])
        sync.connectNas(account).join()
        // One it made for itself: agreed to, as a person would.
        (sync.status.value.signInTrouble as? SyncTrouble.Server)?.takeIf { it.fault == ServerFault.CERTIFICATE }?.let { sync.connectNas(account.copy(certificate = it.detail)).join() }
        assertNull(sync.status.value.signInTrouble, server[0])
        assertNull(assertNotNull(sync.now()).trouble, server[0])
    }

    private suspend fun Koin.synced() = get<SyncService>().now().let { assertNull(assertNotNull(it).trouble); assertNull(it.waiting); assertEquals(0, it.waitingFiles) }

    @AfterTest fun stop() { stopKoin(); home.deleteRecursively() }

    @Test
    fun twoComputersShareNotesThroughIt() {
        for ((n, server) in servers.withIndex()) {
            val id = NoteId("real${n}00000000000")
            val picture = home.toOkioPath() / "big.bin"
            FileSystem.SYSTEM.createDirectories(picture.parent!!)
            FileSystem.SYSTEM.write(picture) { write(kotlin.random.Random(n).nextBytes(12_000_000)) }
            fun Koin.note() = get<NoteStore>().open(id, get<SettingsStore>().actorId())
            on("desk$n") { koin ->
                koin.get<NoteStore>().create(id, koin.get<SettingsStore>().actorId(), "Physics").close()
                koin.connect(server)
            }
            on("laptop$n") { koin ->
                koin.connect(server)
                koin.note().use { assertEquals("Physics", it.document.state.noteTitle); it.document.addPage(); it.document.addPage() }
            }
            // Both write before either hears of the other. The laptop starts anew, still connected.
            on("desk$n") { koin -> koin.note().use { it.document.setTitle("Optics"); it.document.addPage() }; koin.synced() }
            on("laptop$n") { koin -> koin.synced(); koin.synced() }
            var pages = 0
            on("desk$n") { koin -> koin.synced(); koin.note().use { assertEquals("Optics", it.document.state.noteTitle); pages = it.document.state.pages().size } }
            on("laptop$n") { koin -> koin.note().use { assertEquals("Optics", it.document.state.noteTitle); assertEquals(pages, it.document.state.pages().size) } }
            assertEquals(4, pages)
            on("laptop$n") { koin ->
                // A big file by itself, there and back, and the wrong password.
                val storage = koin.get<SyncService>().nas!!.storage()
                val name = "a/${id.value}/${"ab".repeat(32)}.png"
                storage.write(name, picture)
                assertEquals(12_000_000L, storage.changes(null).files[name])
                val back = picture.parent!! / "back.bin"
                storage.read(name, back)
                assertEquals(FileSystem.SYSTEM.read(picture) { readByteString() }, FileSystem.SYSTEM.read(back) { readByteString() })
                storage.delete(name)
                assertNull(storage.changes(null).files[name])
                val kept = koin.get<SyncService>().nas!!.last!!
                koin.get<SyncService>().connectNas(kept.copy(password = "wrong")).join()
                assertIs<SyncTrouble.WrongPassword>(koin.get<SyncService>().status.value.signInTrouble)
                koin.synced()
            }
        }
    }
}
