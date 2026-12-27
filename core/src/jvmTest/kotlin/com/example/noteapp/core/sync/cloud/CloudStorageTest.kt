package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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

/** What every storage has to do, run against each; then what is particular to one. */
class CloudStorageTest {
    private val files = newFakeFileSystem().apply { createDirectories("/f".toPath()) }
    private val drive = FakeDrive()
    private val oneDrive = FakeOneDrive()
    private val path = "n/note000000000001/${ACTOR_A.value}.1-1.seg"
    private val other = "a/note000000000001/${"ab".repeat(32)}.png"

    private fun drive(access: CloudAccess = drive.Access(), index: String = "/f/index.json") =
        DriveStorage(drive.client, access, files, index.toPath(), wholeUpToBytes = 1_000, pieceBytes = 400)

    private fun oneDrive(access: CloudAccess = oneDrive.Access(), index: String = "/f/one.json") =
        OneDriveStorage(oneDrive.client, access, files, index.toPath(), wholeUpToBytes = 1_000, pieceBytes = 400)

    private class Case(val name: String, val server: FakeServer, val open: (CloudAccess?, String) -> SyncStorage) {
        fun storage(access: CloudAccess? = null, index: String = "/f/$name.json") = open(access, index)
    }

    private fun each(block: suspend (Case) -> Unit) = runTest {
        block(Case("drive", drive) { access, index -> drive(access ?: drive.Access(), index) })
        block(Case("onedrive", oneDrive) { access, index -> oneDrive(access ?: oneDrive.Access(), index) })
    }

    private suspend fun SyncStorage.put(path: String, bytes: ByteArray) {
        files.write("/f/up".toPath()) { write(bytes) }
        oneDrive.sizeOfNext = bytes.size.toLong()
        write(path, "/f/up".toPath())
    }

    private suspend fun SyncStorage.fetch(path: String): ByteArray {
        read(path, "/f/down".toPath())
        return files.read("/f/down".toPath()) { readByteArray() }
    }

    @Test
    fun whatIsPutIsThereForAnother() = each { case ->
        val bytes = Random(1).nextBytes(700)
        case.storage().put(path, bytes)
        val there = case.storage(index = "/f/${case.name}-2.json")
        val changes = there.changes(null)
        assertTrue(changes.isEverything)
        assertEquals(mapOf(path to 700L), changes.files)
        assertContentEquals(bytes, there.fetch(path))
        assertFailsWith<SyncProblem.Gone> { there.fetch(other) }
    }

    @Test
    fun afterTheFirstTimeOnlyWhatChangedIsAsked() = each { case ->
        val (a, b) = case.storage(index = "/f/${case.name}-a.json") to case.storage(index = "/f/${case.name}-b.json")
        a.put(path, ByteArray(5))
        var cursor = b.changes(null).cursor
        a.put(other, ByteArray(9))
        a.delete(path)
        var changes = b.changes(cursor)
        assertFalse(changes.isEverything)
        assertEquals(mapOf(other to 9L), changes.files)
        assertEquals(setOf(path), changes.removed)
        cursor = changes.cursor
        changes = b.changes(cursor)
        assertTrue(changes.files.isEmpty() && changes.removed.isEmpty())
        // Its own index gone, it cannot make sense of ids any more, and lists everything.
        val again = case.storage(index = "/f/${case.name}-c.json").changes(cursor)
        assertTrue(again.isEverything)
        assertEquals(setOf(other), again.files.keys)
    }

    @Test
    fun longListingsComeInPages() = each { case ->
        drive.pageSize = 3; oneDrive.pageSize = 3
        val a = case.storage()
        val b = case.storage(index = "/f/${case.name}-b.json")
        val cursor = b.changes(null).cursor
        val names = (1..8).map { "n/note000000000001/${ACTOR_A.value}.$it-$it.seg" }.toSet()
        names.forEach { a.put(it, ByteArray(2)) }
        assertEquals(names, b.changes(cursor).files.keys)
        assertEquals(names, case.storage(index = "/f/${case.name}-c.json").changes(null).files.keys)
    }

    @Test
    fun aBigFileGoesInPiecesAndGoesOnAfterABreak() = each { case ->
        val bytes = Random(2).nextBytes(1_700)
        var piece = 0
        // Once before a piece arrives, and once after: the answer is what got lost.
        case.server.fault = { request ->
            if (request.method == HttpMethod.Put && "session" in request.url.toString() && (request.headers[HttpHeaders.ContentRange]?.contains("*") != true)) {
                piece += 1
                if (piece == 2) broken()
                if (piece == 4) respond("", HttpStatusCode.BadGateway) else null
            } else null
        }
        val a = case.storage()
        a.put(other, bytes)
        assertContentEquals(bytes, case.storage(index = "/f/${case.name}-b.json").also { it.changes(null) }.fetch(other))
        assertTrue(piece in 5..8, "$piece pieces")
    }

    /** What counts is what the service says it has, and one that never has any more is left for later. */
    @Test
    fun aPieceKeptOnlyInPartIsGoneOnWith() = each { case ->
        val bytes = Random(4).nextBytes(1_700)
        case.server.keepsAtMost = 150
        val a = case.storage()
        a.put(other, bytes)
        assertContentEquals(bytes, a.fetch(other))
        case.server.keepsAtMost = 0
        assertFailsWith<SyncProblem.TryLater> { a.put(other, bytes) }
    }

    @Test
    fun aTokenThatWentStaleIsReplacedOnce() = each { case ->
        val access = case.server.Access("old")
        case.storage(access).changes(null)
        assertEquals(1, access.refreshes)
        val hopeless = object : CloudAccess { override suspend fun token(refresh: Boolean) = "never" }
        assertFailsWith<SyncProblem.SignInNeeded> { case.storage(hopeless).changes(null) }
    }

    @Test
    fun problemsAreToldApart() = each { case ->
        val storage = case.storage()
        case.server.fault = { broken() }
        assertFailsWith<SyncProblem.Offline> { storage.changes(null) }
        case.server.fault = { respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "17")) }
        assertEquals(17, assertFailsWith<SyncProblem.TryLater> { storage.changes(null) }.seconds)
        case.server.fault = { respond("", HttpStatusCode.ServiceUnavailable) }
        assertFailsWith<SyncProblem.TryLater> { storage.changes(null) }
        case.server.fault = { respond("""{"error":{"code":"accessDenied","message":"no"}}""", HttpStatusCode.Forbidden) }
        assertFailsWith<SyncProblem.Refused> { storage.changes(null) }
    }

    @Test
    fun deletingWhatIsNotThereIsFine() = each { case ->
        val (a, b) = case.storage(index = "/f/${case.name}-a.json") to case.storage(index = "/f/${case.name}-b.json")
        a.put(path, ByteArray(5))
        b.changes(null)
        a.delete(path); b.delete(path); b.delete(path)
        assertEquals(emptyMap(), case.storage(index = "/f/${case.name}-c.json").changes(null).files)
    }

    @Test
    fun itSaysWhoseItIs() = runTest {
        assertEquals(CloudUser("42", "someone@example.com"), drive().user())
        assertEquals(CloudUser("d42", "OneDrive"), oneDrive().user())
    }

    // ------------------------------------------------------------------ Google Drive

    @Test
    fun driveKeepsEverythingInOneFolderThatCanBeSeen() = runTest {
        val a = drive()
        a.put(path, ByteArray(1)); a.put(other, ByteArray(1))
        val folder = drive.files.values.single { it.folder }
        assertEquals("NoteApp", folder.name)
        assertTrue(drive.files.values.filter { !it.folder }.all { it.parent == folder.id })
        // Another device finds it rather than making its own.
        val b = drive(index = "/f/b.json")
        b.changes(null)
        b.put("l/${ACTOR_A.value}.1-1.seg", ByteArray(1))
        assertEquals(1, drive.files.values.count { it.folder })
    }

    @Test
    fun driveMakesTheFolderAgainWhenItWasThrownAway() = runTest {
        val a = drive()
        a.put(path, ByteArray(1))
        val cursor = a.changes(null).cursor
        val folder = drive.files.values.single { it.folder }.id
        drive.trash(folder)
        assertEquals(setOf(path), a.changes(cursor).removed)
        a.put(path, ByteArray(2))
        assertEquals("NoteApp", drive.files.getValue(drive.files.values.last { it.name == path }.parent!!).name)
        assertFalse(drive.files.getValue(drive.files.values.last { it.name == path }.parent!!).trashed)
        // And when it goes without the app having been told.
        drive.remove(drive.files.values.last { it.folder }.id)
        a.put(other, ByteArray(3))
        assertEquals(1, drive.files.values.count { it.name == other })
    }

    @Test
    fun driveTreatsTwoFilesOfOneNameAsOne() = runTest {
        val a = drive()
        a.put(path, ByteArray(1)); a.put(path, ByteArray(1))
        val b = drive(index = "/f/b.json")
        val cursor = b.changes(null).also { assertEquals(setOf(path), it.files.keys) }.cursor
        drive.remove(drive.files.values.first { it.name == path }.id)
        assertEquals(emptySet(), b.changes(cursor).removed, "one of them is still there")
        assertEquals(1, b.fetch(path).size)
        b.put(path, ByteArray(1))
        b.delete(path)
        assertEquals(0, drive.files.values.count { it.name == path })
    }

    @Test
    fun driveSaysWhenItIsFullAndWhenToWait() = runTest {
        fun no(reason: String) { drive.fault = { respond("""{"error":{"code":403,"message":"m","errors":[{"reason":"$reason"}]}}""", HttpStatusCode.Forbidden) } }
        no("storageQuotaExceeded")
        assertFailsWith<SyncProblem.StorageFull> { drive().changes(null) }
        no("userRateLimitExceeded")
        assertFailsWith<SyncProblem.TryLater> { drive().changes(null) }
    }

    // ------------------------------------------------------------------ OneDrive

    @Test
    fun oneDriveStartsOverWhenItHasForgotten() = runTest {
        val a = oneDrive()
        a.put(path, ByteArray(1))
        val cursor = a.changes(null).cursor
        a.put(other, ByteArray(1))
        oneDrive.forgetsBefore = 50
        val changes = a.changes(cursor)
        assertTrue(changes.isEverything)
        assertEquals(setOf(path, other), changes.files.keys)
    }

    @Test
    fun oneDriveThatCannotSayWhatChangedIsListed() = runTest {
        val a = oneDrive()
        a.put(path, ByteArray(1))
        oneDrive.fault = { if ("/delta" in it.url.toString()) respond("""{"error":{"code":"notSupported"}}""", HttpStatusCode.BadRequest) else null }
        val changes = a.changes(null)
        assertTrue(changes.isEverything && changes.cursor == null)
        assertEquals(setOf(path), changes.files.keys)
    }

    @Test
    fun oneDriveThatRefusesPiecesGetsItWhole() = runTest {
        oneDrive.fault = { if ("createUploadSession" in it.url.toString()) respond("""{"error":{"code":"invalidRequest"}}""", HttpStatusCode.BadRequest) else null }
        val bytes = Random(3).nextBytes(200_000)
        val a = oneDrive()
        a.put(other, bytes)
        assertContentEquals(bytes, a.fetch(other))
        oneDrive.fault = { respond("", HttpStatusCode.InsufficientStorage) }
        assertFailsWith<SyncProblem.StorageFull> { a.put(path, ByteArray(1)) }
    }
}
