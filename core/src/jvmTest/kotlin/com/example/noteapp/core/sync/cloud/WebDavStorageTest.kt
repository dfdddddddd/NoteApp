package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

class WebDavStorageTest {
    private val files = newFakeFileSystem().apply { createDirectories("/f".toPath()) }
    private val nas = FakeWebDav().apply { folders += "/dav/home/NoteApp" }
    private val root = "/dav/home/NoteApp"
    private val path = "n/note000000000001/${ACTOR_A.value}.1-1.seg"
    private val other = "a/note000000000001/${"ab".repeat(32)}.png"
    private fun at(path: String) = "$root/${path.replace('/', '~')}"

    private fun storage(
        device: String = "one", password: String = "secret", folder: String = "home/NoteApp", why: () -> SyncProblem? = { null },
    ) = WebDavStorage(nas.client, WebDavPlace.of("https://nas.example.com/dav", folder), WebDavUser("me", password), files, device, { nas.nowMillis }, why)

    private suspend fun WebDavStorage.put(path: String, bytes: ByteArray) {
        files.write("/f/up".toPath()) { write(bytes) }
        write(path, "/f/up".toPath())
    }

    private suspend fun WebDavStorage.fetch(path: String): ByteArray {
        read(path, "/f/down".toPath())
        return files.read("/f/down".toPath()) { readByteArray() }
    }

    private suspend fun faultOf(block: suspend () -> Unit) = assertFailsWith<SyncProblem.ServerNotReady> { block() }.fault

    @Test
    fun whatIsPutIsThereForAnother() = runTest {
        val bytes = Random(1).nextBytes(200_000)
        storage().put(path, bytes)
        val there = storage("two")
        val changes = there.changes(null)
        assertTrue(changes.isEverything)
        assertEquals(mapOf(path to 200_000L), changes.files)
        assertContentEquals(bytes, there.fetch(path))
        assertFailsWith<SyncProblem.Gone> { there.fetch(other) }
        there.delete(path); there.delete(path)
        assertEquals(emptyMap(), storage().changes(null).files)
        assertTrue(nas.files.isEmpty())
    }

    /** A folder can hold a backup instead: see `BackupPaths`. */
    @Test
    fun theFilesOfABackupAreKnownToo() = runTest {
        val copy = "b/note000000000001/1700000000000.3v0123456789ab.open.inknote"
        storage().put(copy, ByteArray(7))
        nas.put("$root/b~notes.txt", ByteArray(3))
        assertEquals(mapOf(copy to 7L), storage("two").changes(null).files)
    }

    /** The person's own files may be in that folder, and what other programs leave everywhere. */
    @Test
    fun whatIsNotOursIsLeftAlone() = runTest {
        for (name in listOf("tax.pdf", ".DS_Store", "n~note.seg", "arriving~two~5-1")) nas.put("$root/$name", ByteArray(3))
        nas.folders += "$root/#recycle"
        val storage = storage()
        assertEquals(emptyMap(), storage.changes(null).files)
        storage.put(path, ByteArray(1)); storage.delete(path)
        assertEquals(4, nas.files.size)
    }

    // ------------------------------------------------------------------ never half a file

    @Test
    fun aFileOnlyGetsItsNameOnceItIsWhole() = runTest {
        nas.after = { request -> if (request.verb == "PUT") assertFalse(at(path) in nas.files) }
        storage().put(path, ByteArray(500))
        nas.after = {}
        nas.keepsAtMost = 100
        assertFailsWith<SyncProblem.Refused> { storage().put(other, ByteArray(500)) }
        assertEquals(setOf(at(path)), nas.files.keys, "and what arrived in part is cleared away")
    }

    @Test
    fun aBreakAtAnyPointLeavesNothingHalf() = runTest {
        for (verb in listOf("PUT", "PROPFIND", "MOVE")) for (done in listOf(false, true)) {
            nas.files.clear()
            nas.fault = { if (!done && it.verb == verb) broken() else null }
            nas.after = { if (done && it.verb == verb) broken() }
            assertFailsWith<SyncProblem.Offline>("$verb $done") { storage().put(path, ByteArray(500)) }
            nas.fault = { null }; nas.after = {}
            nas.files[at(path)]?.let { assertEquals(500, it.size) }
            // The next look clears up after it, and only after itself.
            nas.put("$root/arriving~two~1-1", ByteArray(1))
            val changes = storage().changes(null)
            assertEquals(verb == "MOVE" && done, path in changes.files)
            assertEquals(changes.files.size + 1, nas.files.size, "$verb $done")
        }
    }

    @Test
    fun aRenameThatWasDoneThoughItSaysOtherwiseCounts() = runTest {
        // The first answer was lost, and the connection asked again by itself.
        nas.fault = { if (it.verb == "MOVE") { val from = nas.files.keys.single(); nas.put(at(path), nas.files.remove(from)!!); respond("", HttpStatusCode.NotFound) } else null }
        storage().put(path, ByteArray(9))
        assertEquals(9, nas.files.getValue(at(path)).size)
        nas.fault = { if (it.verb == "MOVE") { nas.files.clear(); respond("", HttpStatusCode.NotFound) } else null }
        assertFailsWith<SyncProblem.Refused> { storage().put(other, ByteArray(9)) }
    }

    @Test
    fun aDownloadThatIsCutShortIsNotTaken() = runTest {
        val storage = storage()
        storage.put(other, ByteArray(500))
        nas.fault = { if (it.verb == "GET") respond(ByteArray(200)) else null }
        assertFailsWith<SyncProblem.Refused> { storage.fetch(other) }
    }

    /** A missing file means that somebody removed it. So half a list must not be taken for one. */
    @Test
    fun aListThatIsCutShortIsNotBelieved() = runTest {
        val storage = storage()
        storage.put(path, ByteArray(5)); storage.put(other, ByteArray(5))
        nas.fault = { if (it.headers["Depth"] == "1") respond("<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>$root/</D:href>", HttpStatusCode.MultiStatus) else null }
        assertFailsWith<SyncProblem.TryLater> { storage.changes(null) }
    }

    // ------------------------------------------------------------------ the server

    @Test
    fun behindAnotherServerItIsToldAnAddressItKnows() = runTest {
        for ((start, tries) in listOf("/" to 3, "http://" to 4)) {
            nas.files.clear(); nas.requests.clear()
            nas.isItsOwn = { it.startsWith(start) }
            val storage = storage()
            storage.put(path, ByteArray(5)); storage.put(other, ByteArray(6))
            assertEquals(setOf(path, other), storage.changes(null).files.keys)
            assertEquals(tries, nas.count("MOVE"), "the second time it knows")
        }
    }

    @Test
    fun problemsAreToldApart() = runTest {
        val storage = storage()
        assertFailsWith<SyncProblem.SignInNeeded> { storage(password = "wrong").changes(null) }
        nas.fault = { broken() }
        assertFailsWith<SyncProblem.Offline> { storage.changes(null) }
        assertEquals(ServerFault.CERTIFICATE, faultOf { storage { SyncProblem.ServerNotReady(ServerFault.CERTIFICATE) }.changes(null) })
        suspend fun answers(status: Int, vararg headers: Pair<String, String>) {
            nas.fault = { respond("", HttpStatusCode.fromValue(status), headersOf(*headers.map { it.first to listOf(it.second) }.toTypedArray())) }
        }
        answers(503, "Retry-After" to "17")
        assertEquals(17, assertFailsWith<SyncProblem.TryLater> { storage.changes(null) }.seconds)
        answers(502)
        assertFailsWith<SyncProblem.TryLater> { storage.changes(null) }
        answers(507)
        assertFailsWith<SyncProblem.StorageFull> { storage.put(path, ByteArray(1)) }
        answers(405)
        assertEquals(ServerFault.NOT_WEBDAV, faultOf { storage.changes(null) })
        answers(401, "WWW-Authenticate" to "Digest realm=\"x\"")
        assertEquals(ServerFault.SIGN_IN_KIND, faultOf { storage.changes(null) })
        answers(301, "Location" to "https://elsewhere.example/")
        nas.requests.clear()
        assertEquals("https://elsewhere.example/", assertFailsWith<SyncProblem.ServerNotReady> { storage.changes(null) }.detail)
        assertEquals(1, nas.requests.size, "it is not followed: the password would go along")
    }

    /** A disk that is not there today is no reason to begin a new folder in its place. */
    @Test
    fun aFolderThatIsGoneIsNotMadeAgain() = runTest {
        nas.folders -= root
        assertEquals(ServerFault.NO_FOLDER, faultOf { storage().changes(null) })
        assertEquals(ServerFault.NO_FOLDER, faultOf { storage().put(path, ByteArray(1)) })
        assertFalse(root in nas.folders)
    }

    // ------------------------------------------------------------------ signing in

    @Test
    fun signingInMakesTheFolderAndTriesItOut() = runTest {
        storage(folder = "home/Notes/NoteApp").prepare("/f".toPath())
        assertTrue("/dav/home/Notes/NoteApp" in nas.folders)
        assertTrue(nas.files.isEmpty())
        storage(folder = "home/Notes/NoteApp").prepare("/f".toPath())
        assertEquals(emptyList(), files.list("/f".toPath()))
    }

    @Test
    fun aServerThatWouldLoseNotesIsNotAccepted() = runTest {
        suspend fun fault() = faultOf { storage().prepare("/f".toPath()) }
        nas.canMove = false
        assertEquals(ServerFault.NOT_RELIABLE, fault())
        nas.canMove = true; nas.keepsAtMost = 10
        assertEquals(ServerFault.NOT_RELIABLE, fault())
        nas.keepsAtMost = Int.MAX_VALUE
        nas.fault = { if (it.verb == "PUT") respond("", HttpStatusCode.Forbidden) else null }
        assertEquals(ServerFault.NOT_ALLOWED, fault())
        nas.fault = { if (it.verb == "PROPFIND") respond("<html>", HttpStatusCode.OK) else null }
        assertEquals(ServerFault.NOT_WEBDAV, fault())
        nas.fault = { null }
        assertEquals(ServerFault.NOT_WEBDAV, faultOf {
            WebDavStorage(nas.client, WebDavPlace.of("https://nas.example.com/wrong", "NoteApp"), WebDavUser("me", "secret"), files, "one", { 0 }).prepare("/f".toPath())
        })
        assertTrue(nas.files.isEmpty())
    }

    // ------------------------------------------------------------------ asking for less

    @Test
    fun theWholeListIsSparedWhileTheFolderIsAsItWas() = runTest {
        val (mine, theirs) = storage() to storage("two")
        suspend fun lists(): Int { nas.nowMillis += 60_000; val before = nas.count("PROPFIND", "1"); mine.changes("listed"); return nas.count("PROPFIND", "1") - before }
        mine.put(path, ByteArray(5))
        assertEquals(1, lists())
        assertEquals(1, lists(), "not before its date has been seen to tell")
        theirs.put(other, ByteArray(5))
        assertEquals(1, lists())
        assertEquals(0, lists())
        theirs.delete(other)
        nas.nowMillis += 60_000
        assertEquals(emptyMap(), mine.changes("listed").files - path)
        assertEquals(0, lists())
        nas.nowMillis += 16 * 60_000
        assertEquals(1, lists(), "not believed for ever")
    }

    @Test
    fun aFolderWhoseDateTellsNothingIsAlwaysListed() = runTest {
        nas.datesFolders = false
        val (mine, theirs) = storage() to storage("two")
        for (n in 1..5) {
            nas.nowMillis += 60_000
            val name = "n/note000000000001/${ACTOR_A.value}.$n-$n.seg"
            theirs.put(name, ByteArray(5))
            assertTrue(name in mine.changes("listed").files)
        }
    }

    /** The date counts in seconds: what happens in the same one does not show. */
    @Test
    fun aChangeInTheSameSecondIsNotMissed() = runTest {
        val (mine, theirs) = storage() to storage("two")
        mine.changes(null); nas.nowMillis += 60_000
        mine.put(path, ByteArray(5)); nas.nowMillis += 60_000; mine.changes("listed"); nas.nowMillis += 60_000
        theirs.put(other, ByteArray(5))
        mine.changes("listed")
        val late = "n/note000000000001/${ACTOR_A.value}.7-7.seg"
        theirs.put(late, ByteArray(5))
        nas.nowMillis += 60_000
        assertTrue(late in mine.changes("listed").files)
    }
}
