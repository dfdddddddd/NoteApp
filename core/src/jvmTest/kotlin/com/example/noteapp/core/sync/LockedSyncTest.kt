package com.example.noteapp.core.sync

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.ACTOR_C
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteNotHereException
import com.example.noteapp.core.lock.LockState
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.stats.TimeSession
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.encodeUtf8
import okio.Path.Companion.toPath

/** Locked notes between devices: who knows what, and what is left lying in the cloud. */
class LockedSyncTest {
    private val cloud = FakeCloud()
    private val clock = FakeClock()
    private val picture = Random(2).nextBytes(90_000)

    private fun CoroutineScope.tablet() = Device(ACTOR_A, cloud, this, clock)
    private fun CoroutineScope.phone() = Device(ACTOR_B, cloud, this, clock)

    private suspend fun Device.addPicture(id: NoteId, bytes: ByteArray = picture): String {
        var name = ""
        edit(id) { name = writeAsset(bytes, "jpg"); document.addImage(state.pages().first(), name, RectPt(0f, 0f, 50f, 50f)) }
        return name
    }

    private fun filesOf(id: NoteId) = cloud.files.filterKeys { noteOfPath(it) == id }

    /** What anyone who gets into the cloud account can open. */
    private fun readable(id: NoteId): List<String> = filesOf(id).filter { (path, bytes) ->
        if (SegmentName.parse(path) != null) "changes.json".encodeUtf8().let { bytes.indexOf(it) >= 0 }
        else bytes.size < 8 || bytes.substring(0, 8).utf8() != "NOTESEAL"
    }.keys.toList()

    private suspend fun assertSame(id: NoteId, vararg devices: Device) {
        val hashes = devices.map { it.contentHash(id) }
        assertEquals(1, hashes.toSet().size, "$hashes")
    }

    @Test
    fun whatWasInTheCloudBeforeTheLockIsReplacedAndRemoved() = runTest {
        val a = tablet()
        val id = a.newNote("Diary")
        repeat(3) { a.draw(id); a.sync() }
        val name = a.addPicture(id)
        a.store.appendSession(id, TimeSession(1, 2, 1, ACTOR_A.value))
        a.sync()
        assertTrue(readable(id).size >= 5)
        a.lock(id)
        assertEquals(setOf(id), a.sync().sent)
        assertEquals(emptyList(), readable(id))
        assertEquals(2, filesOf(id).size)
        assertFalse(filesOf(id).keys.any { name.substringBefore('.') in it }, "a file's name says what is in it")
        // Nothing more to do, and later changes are sealed like the rest.
        assertEquals(SyncReport(emptySet(), emptySet(), 0, emptyList()), a.sync())
        a.draw(id)
        a.sync()
        assertEquals(emptyList(), readable(id))
    }

    @Test
    fun aLockedNoteIsOffTheWatchEverywhereAndDoesNotComeBackWithTheLockGone() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.repository.setOnWatch(id, true)
        a.sync(); b.sync()
        assertTrue(b.repository.note(id)!!.onWatch)
        a.lock(id)
        a.sync(); b.sync()
        assertFalse(a.repository.note(id)!!.onWatch)
        assertFalse(b.repository.note(id)!!.onWatch)
        a.removeLock(id)
        a.sync(); b.sync()
        assertFalse(a.repository.note(id)!!.onWatch, "nobody has asked for it since")
        assertFalse(b.repository.note(id)!!.onWatch)
    }

    @Test
    fun aDeviceThatNeverHadItShowsItsTitleAndFetchesItOnceThePasswordIsGiven() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.draw(id)
        val name = a.addPicture(id)
        a.lock(id)
        a.sync()

        val report = b.sync()
        assertEquals(emptyList(), report.troubles)
        assertEquals(setOf(id), report.locked)
        assertEquals("Diary", b.repository.note(id)?.title)
        assertTrue(b.locks.isLocked(id) && !b.store.hasContents(id))
        assertFailsWith<NoteLockedException> { b.look(id) { state } }

        assertTrue(b.locks.unlock("pass"))
        assertFailsWith<NoteNotHereException> { b.look(id) { state } }
        assertEquals(setOf(id), b.sync().fetched)
        assertSame(id, a, b)
        b.look(id) { assertContentEquals(picture, readAsset(name)) }
        assertEquals(LockState.SEALED, b.locks.recordOf(id)?.state)
        assertEquals("NOTESEAL", b.files.read(b.store.noteDirectory(id) / "document.json") { readUtf8(8) })
    }

    @Test
    fun aDeviceThatHasItHidesItAtOnceAndKeepsWhatItHadNotSent() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.sync(); b.sync()
        b.draw(id)
        b.store.writeSearchText(id, 1, "a secret word")
        a.lock(id)
        a.sync()
        val before = b.contentHash(id)
        assertEquals(setOf(id), b.sync().locked)
        assertTrue(b.locks.isLocked(id))
        assertFailsWith<NoteLockedException> { b.look(id) { state } }
        assertFalse(b.files.exists(b.store.noteDirectory(id) / "index" / "search.txt"))
        assertEquals(emptyList(), readable(id))

        assertTrue(b.locks.unlock("pass"))
        assertEquals(before, b.contentHash(id))
        assertEquals(setOf(id), b.sync().sent)
        assertEquals(LockState.SEALED, b.locks.recordOf(id)?.state)
        a.sync()
        assertSame(id, a, b)
        assertEquals(emptyList(), readable(id))
    }

    @Test
    fun whatAnotherDeviceSentUnsealedMeanwhileIsReplacedToo() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.sync(); b.sync()
        b.draw(id)
        val name = b.addPicture(id)
        a.lock(id)
        b.sync()
        a.sync()
        assertEquals(emptyList(), readable(id))
        assertSame(id, a, b)
        a.look(id) { assertContentEquals(picture, readAsset(name)) }
        b.sync(); b.locks.unlock("pass"); b.sync()
        assertSame(id, a, b)
        assertEquals(emptyList(), readable(id))
    }

    @Test
    fun aLockTakenOffIsTakenOffEverywhere() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.draw(id)
        val name = a.addPicture(id)
        a.lock(id)
        a.sync(); b.sync(); b.locks.unlock("pass"); b.sync()
        a.removeLock(id)
        a.sync()
        assertEquals(filesOf(id).keys.toList(), readable(id))
        b.sync()
        assertFalse(b.locks.isLocked(id))
        assertSame(id, a, b)
        assertContentEquals(picture, b.files.read(b.store.noteDirectory(id) / "assets" / name) { readByteArray() })
        // Nothing left that would lock it again, or say it was unlocked once more.
        repeat(2) { a.sync(); b.sync() }
        assertEquals(listOf(null, null), listOf(a, b).map { it.locks.recordOf(id) })
        // And a phone that comes to it now needs no password.
        val c = Device(ACTOR_C, cloud, this, clock)
        c.sync()
        assertSame(id, a, c)
    }

    @Test
    fun aDeviceThatOnlyHadTheTitleGetsTheNoteWhenTheLockIsTakenOff() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.lock(id)
        a.sync(); b.sync()
        a.removeLock(id)
        a.draw(id)
        a.sync()
        b.sync()
        assertFalse(b.locks.isLocked(id))
        assertSame(id, a, b)
    }

    @Test
    fun aPictureThatWasStillWaitingForWifiIsNotLostWithTheLock() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        val name = a.addPicture(id)
        a.lock(id)
        a.sync()
        b.sync(); b.locks.unlock("pass")
        val small = NetworkAllowance(largestFile = 1000)
        assertEquals(1, b.sync(small).waitingFiles)
        b.removeLock(id)
        b.sync(small)
        // Only the tablet and the cloud have it, and the cloud has it sealed.
        b.sync()
        b.look(id) { assertContentEquals(picture, readAsset(name)) }
        a.sync(); b.sync(); a.sync()
        assertEquals(filesOf(id).keys.toList(), readable(id))
        assertSame(id, a, b)
    }

    @Test
    fun aNoteThatHasOnlyLostItsLockFileIsLockedAgain() = runTest {
        val a = tablet()
        val id = a.newNote("Diary")
        a.sync()
        a.lock(id)
        a.sync()
        // As when an old copy of the folder is put back. Nobody said that it should not be locked.
        a.removeLock(id)
        a.files.delete(a.store.noteDirectory(id) / "lock.json")
        a.restart()
        a.locks.unlock("pass")
        a.sync()
        assertTrue(a.locks.isLocked(id))
        assertEquals(emptyList(), readable(id))
    }

    @Test
    fun aChangedPasswordReachesTheOtherDevices() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.lock(id)
        a.sync(); b.sync()
        a.locks.changePassword("new", clock.nowMillis())
        a.sync(); b.sync()
        assertFalse(b.locks.unlock("pass"))
        assertTrue(b.locks.unlock("new", id))
        b.sync()
        assertSame(id, a, b)
    }

    @Test
    fun twoDevicesThatEachChoseAPasswordBeforeTheyMetKeepBoth() = runTest {
        val a = tablet()
        val b = phone()
        val mine = a.newNote("Mine")
        val theirs = b.newNote("Theirs")
        a.lock(mine, "one")
        b.lock(theirs, "two")
        repeat(2) { a.sync(); b.sync() }
        assertEquals(2, a.locks.knownVaults().size)
        assertFalse(a.locks.canOpen(theirs))
        assertEquals(setOf(theirs), a.sync().locked)
        assertTrue(a.locks.unlock("two", theirs))
        a.sync()
        assertSame(theirs, a, b)
        // Changing it with both open makes one password of the two.
        a.locks.changePassword("three", clock.nowMillis())
        a.sync(); b.sync()
        b.locks.forget()
        assertTrue(b.locks.unlock("three", mine) && b.locks.canOpen(theirs))
    }

    @Test
    fun aTitleChangedLaterIsShownWithoutThePasswordAndNobodyRepeatsIt() = runTest {
        val a = tablet()
        val b = phone()
        val c = Device(ACTOR_C, cloud, this, clock)
        val id = a.newNote("Diary")
        a.lock(id)
        a.sync(); b.sync(); c.sync()
        c.locks.unlock("pass")
        c.sync()
        a.edit(id) { document.setTitle("Diary 2026") }
        a.sync(); b.sync(); c.sync()
        assertEquals("Diary 2026", b.repository.note(id)?.title)
        assertEquals("Diary 2026", c.look(id) { state.noteTitle })
        // The devices agree, so none of them has anything to say.
        repeat(2) { listOf(a, b, c).forEach { it.sync() } }
        val written = listOf(a, b, c).sumOf { it.storage.writes.size }
        repeat(3) { listOf(a, b, c).forEach { it.sync() } }
        assertEquals(written, listOf(a, b, c).sumOf { it.storage.writes.size })
    }

    @Test
    fun deletedElsewhereATitleAloneGoesToo() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.lock(id)
        a.sync(); b.sync()
        a.deleteForever(id)
        a.sync(); b.sync()
        assertFalse(b.store.exists(id))
        assertEquals(null, b.repository.note(id))
        assertEquals(emptyMap(), filesOf(id))
        b.sync(); a.sync()
        assertFalse(a.store.exists(id))
    }

    @Test
    fun aNoteOpenHereWhileItIsLockedElsewhereLosesNothing() = runTest {
        val a = tablet()
        val b = phone()
        val id = a.newNote("Diary")
        a.sync(); b.sync()
        a.lock(id)
        a.sync()
        val open = b.sessions.acquire(id)
        b.sync()
        open.drawStroke(b.random)
        open.snapshot()
        open.drawStroke(b.random)
        val hash = open.state.contentHash()
        b.sessions.release(id)
        assertFailsWith<NoteLockedException> { b.sessions.acquire(id) }
        b.locks.unlock("pass")
        assertEquals(hash, b.contentHash(id))
        b.sync(); a.sync()
        assertSame(id, a, b)
    }

    @Test
    fun beingCutOffAnywhereWhileReplacingLosesNothing() = runTest {
        var steps = 0
        while (true) {
            cloud.files.keys.toList().forEach(cloud::remove)
            val a = tablet()
            val id = a.newNote("Diary")
            a.draw(id)
            a.addPicture(id)
            a.sync()
            a.lock(id)
            var left = steps
            a.storage.step = { _, _ -> if (left-- == 0) throw SyncProblem.Offline() }
            val finished = a.sync().troubles.isEmpty()
            a.storage.step = { _, _ -> }
            a.restart()
            // Whoever looks at that moment, with the password, finds all of it.
            val b = phone()
            b.sync(); b.locks.unlock("pass"); b.sync()
            a.locks.unlock("pass")
            a.sync(); b.sync(); b.locks.unlock("pass"); b.sync(); a.sync()
            assertSame(id, a, b)
            assertEquals(emptyList(), readable(id), "after $steps steps")
            if (finished) break
            steps++
        }
        assertTrue(steps > 8, "$steps")
    }

    @Test
    fun aSealedSegmentIsForANewerAppNotADamagedFile() = runTest {
        val a = tablet()
        val id = a.newNote("Diary")
        a.lock(id)
        a.sync()
        val (_, bytes) = filesOf(id).entries.single()
        val file = "/x.seg".toPath()
        a.files.write(file) { write(bytes) }
        com.example.noteapp.core.format.zip.ZipReader.open(a.files, file, JavaDeflate).use { zip ->
            assertTrue("\"formatVersion\":2" in zip.readUtf8("segment.json"))
            assertEquals(listOf("segment.json", "sealed/0"), zip.entries.map { it.name })
        }
        // Changed on the way, it is a damaged file and nothing of it is taken.
        assertNotEquals(0, bytes.size)
        a.files.write(file) { write(bytes.toByteArray().also { it[bytes.size / 2] = (it[bytes.size / 2] + 1).toByte() }) }
        assertFailsWith<MalformedSegmentException> {
            SegmentFile.open(a.files, file, JavaDeflate) { lock -> a.locks.sealFor(id, lock.vault, lock.salt) }
        }
        assertFalse(a.files.exists("/x.seg.body".toPath()))
    }
}
