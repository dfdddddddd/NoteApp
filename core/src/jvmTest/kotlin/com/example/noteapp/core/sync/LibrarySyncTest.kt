package com.example.noteapp.core.sync

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.ACTOR_C
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.library.LibraryLookStore
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest

class LibrarySyncTest {
    private val cloud = FakeCloud()
    private val clock = FakeClock()

    private fun CoroutineScope.device(actor: ActorId, seed: Int = actor.value.hashCode()) = Device(actor, cloud, this, clock, seed)

    private suspend fun all(vararg devices: Device, times: Int = 2) = repeat(times) {
        devices.forEach { assertEquals(emptyList(), it.sync().troubles) }
    }

    /** Everything about the library a person can see. */
    private fun Device.shown(): Map<String, String> =
        repository.everyFolder().associate { "folder ${it.id.value}" to "${it.name} in ${it.parentId?.value} ${it.color?.toHex()} ${it.isTrashed} ${look.look.value.iconOf(it.id)}" } +
            repository.everyNote().associate { "note ${it.id.value}" to "${it.title} in ${it.folderId?.value} ${it.coverColor?.toHex()} ${it.favourite} ${it.onWatch} ${it.isTrashed}" }

    /** Its folder goes with it; the other notes wait for a whole run, and are then not forgotten. */
    @Test
    fun oneNoteCanGoByItself() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Maths")
        val wanted = a.newNote("Integrals", folder.id)
        val other = a.newNote("Shopping")
        a.draw(wanted)
        a.draw(other)
        val report = a.engine.run(NetworkAllowance.EVERYTHING, only = wanted)
        assertEquals(setOf(wanted), report.sent)
        assertEquals(emptyList(), report.troubles)
        assertNull(a.memory.content.lastRunMillis, "not everything is in step")
        b.sync()
        assertEquals(folder.id, b.repository.note(wanted)?.folderId)
        assertNull(b.repository.note(other))

        a.sync()
        b.sync()
        assertEquals(a.shown(), b.shown())

        // The other way: only the one asked for is fetched, and the news of the other is kept.
        a.draw(wanted)
        a.draw(other)
        a.sync()
        assertEquals(setOf(wanted), b.engine.run(NetworkAllowance.EVERYTHING, only = wanted).fetched)
        assertEquals(setOf(other), b.sync().fetched)
        assertEquals(2, b.look(other) { manifest().strokeCount })
    }

    @Test
    fun foldersArriveWithEverythingAboutThem() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val school = a.repository.createFolder("School", color = ArgbColor(0xFF336699.toInt()))
        val maths = a.repository.createFolder("Maths", school.id)
        a.look.setFolderIcon(maths.id, "calculator")
        val note = a.newNote("Integrals", maths.id)
        a.repository.setFavourite(note, true)
        a.repository.setCoverColor(note, ArgbColor(0xFF112233.toInt()))
        all(a, b)
        assertEquals(a.shown(), b.shown())
        assertEquals(maths.id, b.repository.note(note)?.folderId)
        assertEquals("calculator", b.look.look.value.iconOf(maths.id))

        b.repository.renameFolder(maths.id, "Mathematics")
        b.repository.moveNote(note, null)
        b.repository.setFavourite(note, false)
        b.look.setFolderIcon(maths.id, null)
        all(b, a)
        assertEquals(b.shown(), a.shown())
        assertEquals("Mathematics", a.repository.folder(maths.id)?.name)
        assertNull(a.repository.note(note)?.folderId)
    }

    /** Chosen on the tablet, for the watch that only the phone can reach. */
    @Test
    fun whatIsChosenForTheWatchIsChosenOnEveryDevice() = runTest {
        val (tablet, phone) = device(ACTOR_A) to device(ACTOR_B)
        val note = tablet.newNote("Shopping")
        val other = tablet.newNote("Diary")
        all(tablet, phone)
        tablet.repository.setOnWatch(note, true)
        all(tablet, phone)
        assertTrue(phone.repository.note(note)!!.onWatch)
        assertFalse(phone.repository.note(other)!!.onWatch)
        phone.repository.setOnWatch(note, false)
        all(phone, tablet)
        assertFalse(tablet.repository.note(note)!!.onWatch)
    }

    @Test
    fun aPictureOfOnesOwnComesWithTheFolder() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Cats")
        val icon = a.look.addIcon(byteArrayOf(1, 2, 3), a.random)
        a.look.setFolderIcon(folder.id, icon)
        all(a, b)
        val id = LibraryLookStore.ownIconId(b.look.look.value.iconOf(folder.id))!!
        assertEquals(listOf<Byte>(1, 2, 3), b.files.read(b.look.iconFile(id)!!) { readByteArray() }.toList())
        assertTrue(icon in b.look.look.value.ownIcons)
    }

    @Test
    fun theTrashIsTheSameEverywhere() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Old")
        val inside = a.newNote("Inside", folder.id)
        val beside = a.newNote("Beside")
        all(a, b)
        a.repository.trashFolder(folder.id)
        b.repository.trashNote(beside)
        all(a, b)
        assertEquals(a.shown(), b.shown())
        assertTrue(b.repository.note(inside)!!.isTrashed && a.repository.note(beside)!!.isTrashed)
        a.repository.restoreNote(inside)
        all(a, b)
        assertEquals(a.shown(), b.shown())
        assertFalse(b.repository.note(inside)!!.isTrashed)
        assertEquals(folder.id, b.repository.note(inside)!!.folderId)
        assertEquals(a.repository.note(beside)!!.trashedAtMillis, b.repository.note(beside)!!.trashedAtMillis, "it goes on the same day")
    }

    @Test
    fun removedForGoodHereIsRemovedForGoodThere() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val gone = a.newNote("Gone")
        val stays = a.newNote("Stays")
        all(a, b)
        b.repository.trashNote(gone)
        b.deleteForever(gone)
        all(b, a, b)
        for (device in listOf(a, b)) {
            assertNull(device.repository.note(gone))
            assertFalse(device.store.exists(gone))
            assertTrue(device.store.exists(stays))
        }
        assertEquals(listOf(gone), a.removed)
        assertTrue(cloud.files.keys.none { noteOfPath(it) == gone }, "nothing of it is left in the storage")
        val c = device(ACTOR_C)
        all(c)
        assertEquals(setOf(stays), c.store.listNoteIds().toSet())
    }

    @Test
    fun aFolderRemovedForGoodGoesAndItsRestoredNoteStays() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Going")
        val note = a.newNote("Kept", folder.id)
        all(a, b)
        a.repository.trashFolder(folder.id)
        a.repository.purgeFolder(folder.id) { false }
        a.repository.restoreNote(note)
        all(a, b)
        assertEquals(a.shown(), b.shown())
        assertNull(b.repository.folder(folder.id))
        assertNull(b.repository.note(note)!!.folderId)
        assertTrue(b.store.exists(note))
    }

    @Test
    fun whatWasWrittenAfterTheOtherRemovedItComesBack() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val note = a.newNote("Fought over")
        a.draw(note)
        all(a, b)
        a.repository.trashNote(note)
        a.deleteForever(note)
        b.draw(note)
        all(a, b, times = 3)
        assertTrue(b.store.exists(note) && a.store.exists(note), "a drawing nobody else had seen is not thrown away")
        assertEquals(a.contentHash(note), b.contentHash(note))
        assertNotNull(a.repository.note(note))
    }

    @Test
    fun aNoteThatIsOpenIsNotTakenAwayUnderThePen() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val note = a.newNote("Open")
        all(a, b)
        val open = b.sessions.acquire(note)
        a.repository.trashNote(note); a.deleteForever(note)
        all(a, b)
        assertTrue(b.store.exists(note))
        open.drawStroke(b.random)
        b.sessions.release(note)
        all(b, a, times = 3)
        assertTrue(b.store.exists(note) && a.store.exists(note), "it was written in after all")
        assertEquals(a.contentHash(note), b.contentHash(note))
    }

    /** Until it is closed it may still be written in, and then it stays. */
    @Test
    fun whatIsInTheCloudOfAnOpenNoteStaysToo() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val note = a.newNote("Open")
        all(a, b)
        b.sessions.acquire(note)
        // The one that deleted it lost its connection before it could clear up.
        a.storage.step = { what, _ -> if (what.startsWith("delete")) throw SyncProblem.Offline() }
        a.repository.trashNote(note); a.deleteForever(note)
        a.sync()
        all(b)
        assertTrue(cloud.files.keys.any { noteOfPath(it) == note })
        b.sessions.release(note)
        all(b)
        assertFalse(b.store.exists(note))
        assertTrue(cloud.files.keys.none { noteOfPath(it) == note })
    }

    @Test
    fun aMissingNoteIsNotADeletedOne() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val note = a.newNote("Unreadable for a moment")
        all(a, b)
        // Neither through the app: the folder vanished, and the row.
        a.files.deleteRecursively(a.store.noteDirectory(note))
        a.repository.dropNote(note)
        all(a, b)
        assertTrue(b.store.exists(note))
        assertTrue(a.store.exists(note), "and it comes back")
    }

    @Test
    fun aLostDatabaseIsFilledFromTheOthersAndNotBelieved() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Kept")
        val note = a.newNote("In it", folder.id)
        a.repository.setFavourite(note, true)
        all(a, b)
        val before = b.shown()
        a.loseDatabase()
        assertNull(a.repository.note(note)!!.folderId)
        all(a, b)
        assertEquals(before, b.shown())
        assertEquals(before, a.shown())
    }

    @Test
    fun aLostLookFileDoesNotTakeTheIconsFromEveryone() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val folder = a.repository.createFolder("Icon")
        a.look.setFolderIcon(folder.id, "star")
        all(a, b)
        a.files.delete(a.store.root / LibraryLookStore.FILE_NAME)
        a.restart()
        all(a, b)
        assertEquals("star", a.look.look.value.iconOf(folder.id))
        assertEquals("star", b.look.look.value.iconOf(folder.id))
    }

    @Test
    fun twoFoldersMovedIntoEachOtherAreBothStillThere() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val one = a.repository.createFolder("One")
        val two = a.repository.createFolder("Two")
        val note = a.newNote("Inside", one.id)
        all(a, b)
        a.repository.moveFolder(one.id, two.id, 0)
        b.repository.moveFolder(two.id, one.id, 0)
        all(a, b)
        assertEquals(a.shown(), b.shown())
        for (device in listOf(a, b)) {
            val top = device.repository.folders(null)
            assertEquals(1, top.size, "one of them is at the top")
            assertEquals(1, device.repository.folders(top.single().id).size)
            assertEquals(one.id, device.repository.note(note)!!.folderId)
        }
        val c = device(ACTOR_C)
        all(c)
        assertEquals(a.shown(), c.shown())
    }

    @Test
    fun twoLibrariesThatNeverMetAreJoined() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val mine = a.newNote("Tablet's", a.repository.createFolder("School").id)
        val other = b.newNote("Phone's", b.repository.createFolder("School").id)
        all(a, b)
        assertEquals(a.shown(), b.shown())
        assertEquals(setOf(mine, other), a.store.listNoteIds().toSet())
        assertEquals(2, a.repository.allFolders().size)
    }

    @Test
    fun anyOrderOfAnythingEndsTheSame() {
        repeat(40) { seed -> randomHistory(seed) }
    }

    private fun randomHistory(seed: Int) = runTest {
        cloud.files.keys.toList().forEach(cloud::remove)
        val random = Random(seed)
        val devices = listOf(ACTOR_A, ACTOR_B, ACTOR_C).mapIndexed { i, actor -> device(actor, seed * 10 + i) }
        val drawn = mutableSetOf<NoteId>()
        val deleted = mutableSetOf<NoteId>()
        repeat(100) {
            val device = devices.random(random)
            val library = device.repository
            fun folder(): FolderId? = library.allFolders().randomOrNull(random)?.id
            val note = library.allNotes().randomOrNull(random)?.id
            clock.advance(1_000)
            when (random.nextInt(17)) {
                0 -> library.createFolder("F${random.nextInt(99)}", folder())
                1 -> folder()?.let { library.renameFolder(it, "R${random.nextInt(99)}") }
                2 -> folder()?.let { from -> runCatching { library.moveFolder(from, folder(), random.nextInt(4)) } }
                3 -> folder()?.let { library.trashFolder(it) }
                4 -> library.trashedFolders().randomOrNull(random)?.let { library.restoreFolder(it.id) }
                5 -> library.trashedFolders().randomOrNull(random)?.let { library.purgeFolder(it.id) { id -> device.store.deleteNoteDirectory(id); deleted += id; true } }
                6 -> drawn += device.newNote("N${random.nextInt(99)}", folder())
                7 -> note?.let { library.moveNote(it, folder()) }
                8 -> note?.let { library.setFavourite(it, random.nextBoolean()) }
                9 -> note?.let { library.trashNote(it) }
                10 -> library.trashedNotes().randomOrNull(random)?.let { if (random.nextBoolean()) library.restoreNote(it.id) else { device.deleteForever(it.id); deleted += it.id } }
                11 -> when (random.nextInt(6)) { 0 -> device.loseMemory(); 1 -> device.loseDatabase(); else -> device.restart() }
                12 -> note?.let { device.draw(it) }
                13 -> note?.let { library.setOnWatch(it, random.nextBoolean()) }
                else -> device.sync()
            }
        }
        all(*devices.toTypedArray(), times = 4)
        assertEquals(devices[0].shown(), devices[1].shown(), "seed $seed")
        assertEquals(devices[0].shown(), devices[2].shown(), "seed $seed")
        for (device in devices) {
            val here = device.store.listNoteIds().toSet()
            assertEquals(here, device.repository.everyNote().map { it.id }.toSet(), "seed $seed: files and rows")
            assertTrue(here.containsAll(drawn - deleted), "seed $seed: lost ${drawn - deleted - here}")
            for (folder in device.repository.allFolders()) assertTrue(reachesTop(device, folder.id), "seed $seed: ${folder.name} is in a ring")
        }
        for (id in devices[0].store.listNoteIds()) assertEquals(1, devices.map { it.contentHash(id) }.distinct().size, "seed $seed")
        devices.forEach { it.driver.close() }
    }

    private fun reachesTop(device: Device, id: FolderId): Boolean {
        var at: FolderId? = id
        repeat(100) { at = device.repository.folder(at ?: return true)?.parentId }
        return false
    }
}
