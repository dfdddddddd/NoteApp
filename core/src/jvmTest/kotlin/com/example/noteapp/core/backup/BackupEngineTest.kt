package com.example.noteapp.core.backup

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.totalStrokeCount
import com.example.noteapp.core.format.AssetNames
import com.example.noteapp.core.format.DocumentSnapshot
import com.example.noteapp.core.sync.Device
import com.example.noteapp.core.sync.FakeCloud
import com.example.noteapp.core.sync.FakeStorage
import com.example.noteapp.core.sync.NetworkAllowance
import com.example.noteapp.core.sync.SyncProblem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath

/** A second place for the notes: that it has them, that it keeps them, and that they come back. */
class BackupEngineTest {
    private val first = FakeCloud()
    private val second = FakeCloud()
    private val clock = FakeClock()
    private val picture = Random(2).nextBytes(90_000)

    private inner class Place(val device: Device, cloud: FakeCloud = second) {
        val storage = FakeStorage(cloud, device.files)
        var memory = newMemory()
        var engine = newEngine()

        private fun newMemory() = BackupMemory(device.files, "/private/backup.json".toPath()).also { it.about("someone") }
        private fun newEngine() = BackupEngine(
            device.store, device.sessions, device.repository, storage, memory, device.files, "/private/backup".toPath(), clock, { device.actor }, device.random,
            partFromBytes = 50_000,
        )

        fun restart() { device.restart(); memory = newMemory(); engine = newEngine() }

        suspend fun run(allowance: NetworkAllowance = NetworkAllowance.EVERYTHING, all: Boolean = true): BackupReport { clock.advance(1_000); return engine.run(allowance, all) }
        suspend fun good(): BackupReport = run().also { assertEquals(emptyList(), it.troubles); assertEquals(clock.nowMillis(), memory.content.lastGoodMillis) }
        suspend fun only(id: NoteId) = engine.notes().single { it.id == id }
    }

    private fun CoroutineScope.tablet() = Device(ACTOR_A, first, this, clock)
    private fun CoroutineScope.phone() = Device(ACTOR_B, first, this, clock)

    private fun copiesOf(id: NoteId) = second.files.keys.mapNotNull { BackupPaths.copy(it) }.filter { it.note == id }
    private fun partsOf(id: NoteId) = second.files.keys.mapNotNull(BackupPaths::part).filter { it.note == id }

    private suspend fun Device.addPicture(id: NoteId): String {
        var name = ""
        edit(id) { name = writeAsset(picture, "jpg"); document.addImage(state.pages().first(), name, RectPt(0f, 0f, 50f, 50f)) }
        return name
    }

    @Test
    fun aNoteComesBackOnAnotherDeviceAsItWas() = runTest {
        val tablet = tablet()
        val outer = tablet.repository.createFolder("School").id
        val inner = tablet.repository.createFolder("Physics", outer).id
        val id = tablet.newNote("Optics", inner)
        tablet.draw(id)
        val name = tablet.addPicture(id)
        tablet.repository.setFavourite(id, true)
        val place = Place(tablet)
        assertEquals(setOf(id), place.good().copied)
        assertEquals(1, partsOf(id).size, "the big file is beside the copy")
        assertTrue(second.files.getValue(copiesOf(id).single().path).size < picture.size)

        val phone = phone()
        val there = Place(phone)
        val kept = there.only(id)
        assertEquals("Optics", kept.entry?.title)
        assertFalse(kept.isHere)
        assertEquals(BroughtBack(id, 0), there.engine.bringBack(kept, kept.copies.first()))
        assertEquals(tablet.contentHash(id), phone.contentHash(id))
        assertContentEquals(picture, phone.look(id) { readAsset(name) })
        val row = assertNotNull(phone.repository.note(id))
        assertTrue(row.favourite)
        val folder = phone.repository.folder(row.folderId!!)!!
        assertEquals("Physics" to "School", folder.name to phone.repository.folder(folder.parentId!!)!!.name)
        // Another one from there finds the folder that was made.
        assertTrue(there.only(id).isHere)
    }

    @Test
    fun whatDidNotChangeIsNotSentAgain() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        val place = Place(tablet)
        place.good()
        place.storage.writes.clear()
        place.good()
        assertEquals(emptyList<String>(), place.storage.writes.toList())
        place.restart()
        place.good()
        assertEquals(emptyList<String>(), place.storage.writes.toList(), "nor after a new start")
        tablet.files.delete("/private/backup.json".toPath())
        place.restart()
        place.good()
        assertEquals(emptyList<String>(), place.storage.writes.toList(), "nor when its memory was lost")
        tablet.draw(id)
        place.good()
        assertEquals(2, copiesOf(id).size)
    }

    @Test
    fun aBigFileIsSentOnceHoweverOftenTheNoteIsCopied() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.addPicture(it) }
        val place = Place(tablet)
        repeat(4) { tablet.draw(id); place.good() }
        assertEquals(1, place.storage.writes.count { BackupPaths.part(it) != null })
        assertTrue(copiesOf(id).size > 1)
    }

    @Test
    fun aDeletedNoteStaysInTheBackupAndCanBeRemovedFromIt() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.addPicture(it) }
        val other = tablet.newNote("Waves")
        val place = Place(tablet)
        place.good()
        val hash = tablet.contentHash(id)
        tablet.deleteForever(id)
        place.good()
        place.restart()
        place.good()
        val kept = place.only(id)
        assertEquals("Optics", kept.entry?.title)
        assertEquals(id, place.engine.bringBack(kept, kept.copies.first()).id)
        assertEquals(hash, tablet.contentHash(id))

        assertFailsWith<IllegalStateException> { place.engine.forget(place.only(id)) }
        tablet.deleteForever(id)
        place.engine.forget(place.only(id))
        assertEquals(emptyList(), second.files.keys.filter { BackupPaths.noteOf(it) == id })
        assertEquals(listOf(other), place.engine.notes().map { it.id })
    }

    /** Sync would otherwise delete it again at once: it was told that the note is gone. */
    @Test
    fun aNoteDeletedEverywhereComesBackEverywhere() = runTest {
        val tablet = tablet(); val phone = phone()
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        val place = Place(tablet)
        place.good()
        tablet.sync(); phone.sync()
        phone.deleteForever(id)
        phone.sync(); tablet.sync()
        assertFalse(tablet.store.exists(id))
        val kept = place.only(id)
        place.engine.bringBack(kept, kept.copies.first())
        repeat(2) { tablet.sync(); phone.sync() }
        assertTrue(tablet.store.exists(id) && phone.store.exists(id))
        assertEquals(tablet.contentHash(id), phone.contentHash(id))
        assertEquals(1, phone.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun aNoteThatIsHereIsNotReplaced() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        val place = Place(tablet)
        place.good()
        tablet.edit(id) { document.setTitle("Optics, emptied") }
        val now = tablet.contentHash(id)
        val kept = place.only(id)
        val back = place.engine.bringBack(kept, kept.copies.first()) { "$it, from the backup" }.id
        assertNotEquals(id, back)
        assertEquals(now, tablet.contentHash(id))
        assertEquals("Optics, from the backup", tablet.look(back) { state.noteTitle })
        assertEquals("Optics, from the backup", tablet.repository.note(back)?.title)
    }

    @Test
    fun aDamagedNoteLeavesItsCopiesAloneAndTheOthersAreCopied() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        val place = Place(tablet)
        place.good()
        val good = place.memory.content.lastGoodMillis
        val before = copiesOf(id)
        tablet.files.write(tablet.store.noteDirectory(id) / DocumentSnapshot.FILE_NAME) { writeUtf8("{ not any more") }
        val other = tablet.newNote("Waves")
        val report = place.run()
        assertEquals(listOf<NoteId?>(id), report.troubles.map { it.note })
        assertEquals(setOf(other), report.copied)
        assertEquals(before, copiesOf(id))
        assertEquals(good, place.memory.content.lastGoodMillis, "not all is well")
    }

    @Test
    fun theCopiesOfANoteWhoseFilesAreGoneStay() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics")
        val place = Place(tablet)
        place.good()
        tablet.files.deleteRecursively(tablet.store.noteDirectory(id))
        place.run()
        assertEquals(1, copiesOf(id).size)
    }

    @Test
    fun aLockedNoteIsLockedThereAndWhatWasReadableGoes() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Diary")
        tablet.addPicture(id)
        tablet.edit(id) { document.setTitle("Diary") }
        val place = Place(tablet)
        place.good()
        assertTrue(copiesOf(id).none { it.isLocked } && partsOf(id).none { it.isSealed })

        tablet.lock(id)
        // At once, and not only when its turn comes.
        place.run(all = false).also { assertEquals(emptyList(), it.troubles) }
        assertTrue(copiesOf(id).isNotEmpty() && copiesOf(id).all { it.isLocked })
        assertEquals(listOf(true), partsOf(id).map { it.isSealed })
        for ((path, bytes) in second.files) if (BackupPaths.part(path) != null) assertEquals("NOTESEAL", bytes.substring(0, 8).utf8())
        val packed = second.files.getValue(copiesOf(id).single().path)
        assertTrue(packed.indexOf("NOTESEAL".encodeUtf8()) >= 0)

        // And so it stays when the password is not given.
        tablet.locks.forget()
        place.restart()
        place.good()
        assertTrue(copiesOf(id).all { it.isLocked })

        val phone = phone()
        val there = Place(phone)
        val kept = there.only(id)
        there.engine.bringBack(kept, kept.copies.first())
        assertTrue(phone.locks.isLocked(id))
        assertFalse(phone.locks.canOpen(id))
        assertTrue(phone.locks.unlock("pass", id))
        assertEquals("Diary", phone.look(id) { state.noteTitle })
        assertContentEquals(picture, phone.look(id) { readAsset(AssetNames.nameFor(picture, "jpg")) })
    }

    @Test
    fun aNoteIsNotCopiedEveryFewMinutesWhileItIsWrittenIn() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics")
        val place = Place(tablet)
        place.good()
        tablet.draw(id)
        val good = place.memory.content.lastGoodMillis
        assertEquals(1, place.run(all = false).putOff)
        assertEquals(1, copiesOf(id).size)
        assertEquals(good, place.memory.content.lastGoodMillis)
        clock.advance(20 * 60_000)
        assertEquals(setOf(id), place.run(all = false).copied)
    }

    @Test
    fun whatIsWrittenInAnOpenNoteIsCopied() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics")
        val place = Place(tablet)
        val note = tablet.sessions.acquire(id)
        place.good()
        note.document.setTitle("Waves")
        place.good()
        assertEquals(2, copiesOf(id).size)
        place.storage.writes.clear()
        place.good()
        assertEquals(emptyList<String>(), place.storage.writes.toList())
        assertEquals("Waves", place.only(id).entry?.title)
        tablet.sessions.release(id)
    }

    /** Each has written in it without the other knowing: together that is more than either has copied. */
    @Test
    fun whatSyncBringsIsCopiedThoughTheTimeOfTheLastEditStaysTheSame() = runTest {
        val tablet = tablet(); val phone = phone()
        val id = tablet.newNote("Optics")
        tablet.sync(); phone.sync()
        phone.draw(id)
        tablet.draw(id)
        val place = Place(tablet)
        place.good()
        phone.sync(); tablet.sync()
        place.good()
        val kept = place.only(id)
        assertEquals(2, kept.copies.size)
        assertEquals(1, kept.copies.map { it.modifiedAtMillis }.toSet().size)
        val back = place.engine.bringBack(kept, kept.copies.first()).id
        assertEquals(2, tablet.look(back) { state.totalStrokeCount() })
        // The phone has the same now, so there is nothing for it to add.
        phone.sync()
        val there = Place(phone)
        there.good()
        assertEquals(emptyList(), there.storage.writes.filter { BackupPaths.copy(it) != null && BackupPaths.noteOf(it) == id })
    }

    @Test
    fun bigFilesWaitForABetterConnection() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.addPicture(it) }
        val place = Place(tablet)
        val small = NetworkAllowance(60_000)
        assertEquals(1, place.run(small).waitingFiles)
        assertEquals(1 to 0, copiesOf(id).size to partsOf(id).size)
        assertNull(place.memory.content.lastGoodMillis)
        val kept = place.only(id)
        assertEquals(1, place.engine.bringBack(kept, kept.copies.first()).missingFiles)
        place.good()
        assertEquals(1, partsOf(id).size)
        // And so does a whole note that is too big.
        val other = tablet.newNote("Waves").also { tablet.draw(it) }
        assertEquals(1, place.run(NetworkAllowance(100)).waitingFiles)
        assertEquals(0, copiesOf(other).size)
        place.good()
        assertEquals(1, copiesOf(other).size)
    }

    @Test
    fun withoutAConnectionNothingIsLostAndItGoesOnLater() = runTest {
        val tablet = tablet()
        val ids = List(4) { tablet.newNote("Note $it") }
        val place = Place(tablet)
        var left = 2
        place.storage.step = { what, done -> if (!done && what.startsWith("write") && left-- <= 0) throw SyncProblem.Offline() }
        assertIs<SyncProblem.Offline>(place.run().stoppedBy)
        assertNull(place.memory.content.lastGoodMillis)
        place.storage.step = { _, _ -> }
        place.good()
        assertEquals(ids.toSet(), place.engine.notes().mapTo(mutableSetOf()) { it.id })
        // Somebody emptied the folder.
        second.files.clear()
        place.memory.update { it.copy(cursor = null) }
        place.good()
        assertEquals(4, place.engine.notes().count { it.entry != null })
    }

    @Test
    fun aCopyThatIsDamagedMakesNoNote() = runTest {
        val tablet = tablet()
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        val place = Place(tablet)
        place.good()
        tablet.deleteForever(id)
        val kept = place.only(id)
        val path = kept.copies.single().path
        second.put(path, ByteArray(kept.copies.single().size.toInt()) { 7 }.toByteString())
        assertFailsWith<DamagedCopyException> { place.engine.bringBack(kept, kept.copies.first()) }
        assertFalse(tablet.store.exists(id))
        assertNull(tablet.repository.note(id))
    }

    /** One device's backup may be the place another one syncs with. */
    @Test
    fun syncAndBackupLeaveEachOthersFilesAlone() = runTest {
        val tablet = tablet(); val phone = phone()
        val place = Place(tablet, first)
        val id = tablet.newNote("Optics").also { tablet.draw(it) }
        place.good()
        tablet.sync()
        phone.sync()
        assertEquals(setOf(id), phone.store.listNoteIds().toSet())
        assertTrue(place.memory.content.files.keys.all { it.startsWith("b/") })
        phone.deleteForever(id)
        phone.sync(); tablet.sync(); phone.sync()
        assertEquals(1, first.files.keys.count { BackupPaths.copy(it) != null }, "deleted from sync, and not from the backup")
    }
}
