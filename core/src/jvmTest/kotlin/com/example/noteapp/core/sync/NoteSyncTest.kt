package com.example.noteapp.core.sync

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.ACTOR_C
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.eraseStrokes
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraph
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.textConflicts
import com.example.noteapp.core.doc.useOtherText
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.totalStrokeCount
import com.example.noteapp.core.format.NoteStore
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.encodeUtf8

/** Whole runs between devices that share nothing but a storage. */
class NoteSyncTest {
    private val cloud = FakeCloud()
    private val clock = FakeClock()

    private fun CoroutineScope.device(actor: com.example.noteapp.core.common.ActorId, seed: Int = actor.value.hashCode()) =
        Device(actor, cloud, this, clock, seed)

    private suspend fun assertSame(id: NoteId, vararg devices: Device, about: String = "") {
        val hashes = devices.map { it.contentHash(id) }
        assertEquals(1, hashes.distinct().size, "the copies differ: ${devices.map { it.look(id) { state.versions() to state.operationsBetween(com.example.noteapp.core.oplog.VersionVector.NOTHING).size } }} $about")
        for (device in devices) device.look(id) {
            for (stroke in state.referencedStrokeDataIds()) assertTrue(strokeDataExists(stroke), "a stroke without its points")
        }
    }

    private fun SyncReport.clean(): SyncReport = also { assertEquals(emptyList(), it.troubles) }

    @Test
    fun aNoteReachesAnotherDevice() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Biology")
        a.draw(id)
        val drawn = a.look(id) { readStrokeData(state.referencedStrokeDataIds().single()).x.toList() }

        assertEquals(setOf(id), a.sync().clean().sent)
        assertEquals(setOf(id), b.sync().clean().fetched)

        assertSame(id, a, b)
        assertEquals(drawn, b.look(id) { readStrokeData(state.referencedStrokeDataIds().single()).x.toList() })
        val there = a.repository.note(id)!!
        val here = b.repository.note(id)!!
        assertEquals(there.title, here.title)
        assertEquals(there.createdAtMillis, here.createdAtMillis)
        assertEquals(there.modifiedAtMillis, here.modifiedAtMillis, "it was edited when it was edited")
        assertEquals(1, here.strokeCount)
    }

    @Test
    fun aRunWithNothingNewSendsAndFetchesNothing() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Still")
        a.draw(id)
        repeat(2) { a.sync().clean(); b.sync().clean() }
        val before = listOf(a, b).map { it.storage.reads to it.storage.writes.size }
        a.restart()
        val reports = listOf(a.sync().clean(), b.sync().clean())
        assertEquals(before, listOf(a, b).map { it.storage.reads to it.storage.writes.size })
        assertTrue(reports.all { it.sent.isEmpty() && it.fetched.isEmpty() })
    }

    @Test
    fun whatBothWroteWhileApartIsKept() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Both")
        a.sync(); b.sync()

        repeat(3) { a.draw(id) }
        repeat(2) { b.draw(id) }
        b.edit(id) { document.addPage() }
        a.sync().clean(); b.sync().clean(); a.sync().clean()

        assertSame(id, a, b)
        assertEquals(5, a.look(id) { state.totalStrokeCount() })
        assertEquals(2, a.look(id) { state.pageCount() })
    }

    @Test
    fun onlyWhatIsNewIsSent() = runTest {
        val a = device(ACTOR_A)
        val id = a.newNote("Growing")
        repeat(40) { a.draw(id) }
        a.sync()
        val whole = cloud.files.filterKeys { it.startsWith("n/") }.values.single().size
        a.draw(id)
        a.sync()
        val second = cloud.files.entries.last { it.key.startsWith("n/") }.value.size
        assertTrue(second * 5 < whole, "one stroke took $second bytes after $whole")
    }

    @Test
    fun anUndoneChangeTravelsAsUndone() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Undo")
        a.edit(id) {
            val stroke = drawStroke(a.random)
            document.eraseStrokes(listOf(stroke))
            document.undo()
        }
        a.sync(); b.sync()
        assertSame(id, a, b)
        assertEquals(1, b.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun undoHereDoesNotTakeBackWhatCameFromElsewhere() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Undo")
        a.sync(); b.sync()
        a.draw(id)
        a.sync()
        val open = b.sessions.acquire(id)
        open.drawStroke(b.random)
        b.sync().clean()
        assertEquals(2, open.state.totalStrokeCount(), "it shows in the note that is open")
        assertTrue(open.document.undo())
        assertEquals(1, open.state.totalStrokeCount())
        b.sessions.release(id)
        b.sync(); a.sync()
        assertSame(id, a, b)
    }

    @Test
    fun aThirdDeviceGetsEverythingFromEither() = runTest {
        val (a, b, c) = listOf(device(ACTOR_A), device(ACTOR_B), device(ACTOR_C))
        val id = a.newNote("Three")
        a.draw(id); a.sync()
        b.sync(); b.draw(id); b.sync()
        c.sync().clean()
        assertEquals(2, c.look(id) { state.totalStrokeCount() })
        c.draw(id); c.sync(); a.sync(); b.sync()
        assertSame(id, a, b, c)
    }

    @Test
    fun manySmallChangesAreFoldedTogether() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Long")
        repeat(60) {
            a.draw(id); a.sync().clean()
            if (it % 7 == 3) { b.sync().clean(); b.draw(id); b.sync().clean() }
        }
        val segments = cloud.files.keys.count { it.startsWith("n/") }
        assertTrue(segments < 35, "$segments files for one note")
        a.sync(); b.sync(); a.sync()
        val c = device(ACTOR_C)
        c.sync().clean()
        assertSame(id, a, b, c)
        assertEquals(69, c.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun aFoldCutShortIsClearedUp() = runTest {
        val a = device(ACTOR_A)
        val id = a.newNote("Fold")
        a.storage.step = { what, _ -> if (what.startsWith("delete")) throw SyncProblem.Offline() }
        repeat(14) { a.draw(id); a.sync() }
        a.storage.step = { _, _ -> }
        a.draw(id); a.sync().clean()
        val names = cloud.files.keys.filter { it.startsWith("n/") }.map { SegmentName.parse(it)!! }
        for (name in names) assertTrue(names.none { it != name && it.first <= name.first && it.last >= name.last }, "$name is in another too")
        val b = device(ACTOR_B)
        b.sync().clean()
        assertSame(id, a, b)
    }

    @Test
    fun aNameIsNeverUsedAgainEvenWhenItIsForgottenThatItWas() = runTest {
        val a = device(ACTOR_A)
        val id = a.newNote("Names")
        a.draw(id); a.sync().clean()
        val before = cloud.files.keys.toSet()
        before.forEach(cloud::remove)
        a.loseMemory()
        a.draw(id); a.sync().clean()
        assertTrue(cloud.files.keys.any { it.startsWith("n/") })
        assertEquals(emptySet(), before intersect cloud.files.keys, "one name for two different files")
    }

    /** A fold says "this is everything up to here". Said by a device with a hole in it, others would skip the hole. */
    @Test
    fun aDeviceThatLacksSomethingFoldsNothingAway() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Holes")
        a.draw(id); a.sync(); b.sync(); b.draw(id); b.sync().clean()
        repeat(SegmentLog.FOLD - 2) { a.sync(); a.draw(id) }
        a.sync().clean()
        val theirs = cloud.files.keys.single { SegmentName.parse(it)?.let { name -> name.note == id && name.actor == ACTOR_B } == true }
        val whole = cloud.files.getValue(theirs)

        // Its files are lost, and one of the segments it gets them back from cannot be read.
        a.store.deleteNoteDirectory(id)
        cloud.put(theirs, "x".repeat(whole.size).encodeUtf8())
        a.sync()
        a.draw(id)
        val before = cloud.files.keys.filter { SegmentName.parse(it)?.note == id }.toSet()
        a.sync()
        assertEquals(emptySet(), before - cloud.files.keys, "folded away")

        cloud.put(theirs, whole)
        a.loseMemory()
        val c = device(ACTOR_C)
        a.sync().clean(); b.sync().clean(); c.sync().clean(); a.sync().clean()
        assertSame(id, a, b, c)
    }

    @Test
    fun aStorageThatWasEmptiedIsFilledAgain() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Emptied")
        a.draw(id); a.sync(); b.sync(); b.draw(id); b.sync(); a.sync()
        cloud.files.keys.toList().forEach(cloud::remove)
        a.sync().clean()
        val c = device(ACTOR_C)
        c.sync().clean()
        assertSame(id, a, b, c)
        assertTrue(a.store.exists(id) && b.store.exists(id), "an empty storage deletes nothing")
    }

    @Test
    fun aSegmentThatWentMissingIsMadeGoodByWhoeverHasIt() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Hole")
        a.draw(id); a.sync()
        b.sync(); b.draw(id); b.sync(); a.sync()
        cloud.files.keys.filter { ACTOR_A.value in it && it.startsWith("n/") }.forEach(cloud::remove)

        val c = device(ACTOR_C)
        c.sync()
        b.sync().clean()
        c.sync().clean(); a.sync().clean()
        assertSame(id, a, b, c)
        assertEquals(2, c.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun aDeviceMissingSomethingDoesNotSayItHasIt() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Gap")
        a.sync()
        a.draw(id); a.sync()
        a.draw(id); a.sync()
        // The middle one is not there: C has the first and the last.
        val middle = cloud.files.keys.filter { it.startsWith("n/") }[1]
        val kept = cloud.files.getValue(middle)
        cloud.remove(middle)
        val c = device(ACTOR_C)
        c.sync(); c.draw(id); c.sync()
        cloud.put(middle, kept)
        b.sync().clean()
        c.sync().clean(); a.sync().clean(); b.sync().clean()
        assertSame(id, a, b, c)
        assertEquals(3, b.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun aDamagedSegmentHoldsUpNothingElseAndIsReplaced() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val damaged = a.newNote("Damaged")
        val fine = a.newNote("Fine")
        a.draw(damaged); a.sync()
        val path = cloud.files.keys.single { it.startsWith("n/${damaged.value}") }
        cloud.put(path, "this is not a segment".encodeUtf8())
        a.clock.advance(1)

        val report = b.sync()
        assertEquals(listOf(damaged), report.troubles.map { it.note })
        assertTrue(b.store.exists(fine))
        assertFalse(b.store.exists(damaged), "half a note is not listed")
        val reads = b.storage.reads
        b.sync()
        assertEquals(reads, b.storage.reads, "it is not fetched over and over")
        // A looks at what it did not write itself any more, and finds that it cannot be read.
        a.loseMemory()
        a.sync(); a.sync().clean()
        b.sync().clean()
        assertSame(damaged, a, b)
    }

    @Test
    fun aSegmentFromALaterAppIsLeftAlone() = runTest {
        val a = device(ACTOR_A)
        val id = a.newNote("Newer")
        a.sync()
        val path = SegmentName(id, ACTOR_B, 1).path
        val file = a.files.run { "/newer.seg".let { okio.Path.Companion.run { it.toPath() } } }
        SegmentFile.write(
            a.files, file, com.example.noteapp.core.platform.JavaDeflate,
            SegmentHeader(formatVersion = 2, before = com.example.noteapp.core.oplog.VersionVector.NOTHING, after = com.example.noteapp.core.oplog.VersionVector.NOTHING),
            emptyList(),
        )
        cloud.put(path, a.files.read(file) { readByteString() })
        val hash = a.contentHash(id)
        assertTrue(a.sync().troubles.single().cause is NewerSegmentException)
        assertEquals(hash, a.contentHash(id))
        assertTrue(path in cloud.files)
    }

    @Test
    fun aNotePutBackFromAnOlderCopyCatchesUpAndNumbersOnward() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Older")
        a.draw(id); a.sync()
        val directory = a.store.noteDirectory(id)
        val copy = okio.Path.Companion.run { "/copy".toPath() }
        a.files.copyTree(directory, copy)
        a.draw(id); a.draw(id); a.sync(); b.sync()

        a.files.deleteRecursively(directory)
        a.files.copyTree(copy, directory)
        a.restart()
        // Written before the next run, so that nothing has told the note what it is missing.
        a.draw(id)
        a.sync().clean(); b.sync().clean(); a.sync().clean()
        assertSame(id, a, b)
        assertEquals(4, b.look(id) { state.totalStrokeCount() })
    }

    @Test
    fun losingTheMemoryCostsOnlyWork() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Memory")
        a.draw(id); a.sync(); b.sync(); b.draw(id); b.sync()
        a.loseMemory()
        a.draw(id)
        a.sync().clean(); b.sync().clean(); a.sync().clean()
        assertSame(id, a, b)
        assertEquals(3, a.look(id) { state.totalStrokeCount() })
        val names = cloud.files.keys.size
        a.sync(); b.sync()
        assertEquals(names, cloud.files.size)
    }

    @Test
    fun picturesFollowTheRuleForBigFiles() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Pictures")
        val small = ByteArray(400) { it.toByte() }
        val big = ByteArray(5_000) { (it * 7).toByte() }
        a.edit(id) {
            for (bytes in listOf(small, big)) document.addImage(state.pages().first(), writeAsset(bytes, "png"), RectPt(0f, 0f, 10f, 10f))
        }
        val metered = NetworkAllowance(1_000)
        assertEquals(1, a.sync(metered).clean().waitingFiles)
        assertEquals(1, b.sync(metered).clean().waitingFiles, "still on the other device")
        assertSame(id, a, b)
        assertTrue(b.look(id) { assetExists("${small.sha()}.png") })
        assertFalse(b.look(id) { assetExists("${big.sha()}.png") })

        assertEquals(0, a.sync().clean().waitingFiles)
        assertEquals(1, b.sync(metered).clean().waitingFiles)
        assertEquals(0, b.sync().clean().waitingFiles)
        assertTrue(b.look(id) { readAsset("${big.sha()}.png") }.contentEquals(big))
    }

    @Test
    fun aPictureThatIsNotWhatItsNameSaysIsNotTaken() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val id = a.newNote("Swapped")
        val bytes = ByteArray(400) { it.toByte() }
        a.edit(id) { document.addImage(state.pages().first(), writeAsset(bytes, "png"), RectPt(0f, 0f, 10f, 10f)) }
        a.sync()
        cloud.put(cloud.files.keys.single { it.startsWith("a/") }, "something else".encodeUtf8())
        b.sync()
        assertFalse(b.look(id) { assetExists("${bytes.sha()}.png") })
        assertTrue(b.files.list(b.store.noteDirectory(id) / NoteStore.ASSETS_DIRECTORY).isEmpty())
    }

    @Test
    fun aNoteIsNotPackedWithWhatThisDeviceHasSynced() = runTest {
        val a = device(ACTOR_A)
        val id = a.newNote("Packed")
        a.draw(id); a.sync()
        assertTrue(a.files.exists(a.store.noteDirectory(id) / NoteStore.SYNC_FILE))
        val pack = okio.Path.Companion.run { "/packed.inknote".toPath() }
        a.sessions.packNote(id, pack)
        com.example.noteapp.core.format.zip.ZipReader.open(a.files, pack, com.example.noteapp.core.platform.JavaDeflate).use { zip ->
            assertTrue(zip.entries.none { NoteStore.SYNC_FILE in it.name })
        }
    }

    private suspend fun textNote(a: Device, vararg others: Device): Pair<NoteId, List<com.example.noteapp.core.common.ObjectId>> {
        val id = a.newNote("Text")
        var paragraphs = emptyList<com.example.noteapp.core.common.ObjectId>()
        a.edit(id) {
            val block = document.addTextBlock(state.pages().first())
            paragraphs = state.paragraphIdsOf(block) + document.addParagraph(block)
        }
        a.sync().clean()
        others.forEach { it.sync().clean() }
        return id to paragraphs
    }

    private suspend fun Device.type(id: NoteId, paragraph: com.example.noteapp.core.common.ObjectId, text: String) =
        edit(id) { document.setParagraph(paragraph, RichParagraph(text)) }

    private suspend fun Device.conflicts(id: NoteId) = look(id) { state.textConflicts() }

    @Test
    fun aParagraphRewrittenOnTwoDevicesKeepsBothTexts() = runTest {
        val (a, b, c) = listOf(device(ACTOR_A), device(ACTOR_B), device(ACTOR_C))
        val (id, paragraphs) = textNote(a, b, c)
        a.type(id, paragraphs[0], "written on the tablet")
        b.type(id, paragraphs[0], "written on")
        b.type(id, paragraphs[0], "written on the phone")
        repeat(2) { listOf(a, b, c).forEach { it.sync().clean() } }
        assertSame(id, a, b, c)
        for (device in listOf(a, b, c)) {
            val conflict = device.conflicts(id).single()
            assertEquals(setOf("written on the tablet", "written on the phone"), setOf(conflict.text, conflict.otherText))
        }
        val before = b.conflicts(id).single()
        b.edit(id) { document.useOtherText(before) }
        repeat(2) { listOf(b, a, c).forEach { it.sync().clean() } }
        for (device in listOf(a, b, c)) {
            assertEquals(emptyList(), device.conflicts(id), "settled on one, settled on all")
            assertEquals(before.otherText, device.look(id) { state.richParagraph(paragraphs[0]).text })
        }
    }

    @Test
    fun typingInTurnsOrInDifferentPlacesIsNoConflict() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val (id, paragraphs) = textNote(a, b)
        a.type(id, paragraphs[0], "first line")
        b.type(id, paragraphs[1], "second line")
        repeat(2) { a.sync().clean(); b.sync().clean() }
        b.type(id, paragraphs[0], "changed after reading it")
        repeat(2) { b.sync().clean(); a.sync().clean() }
        a.type(id, paragraphs[0], "and again")
        a.loseMemory()
        repeat(2) { a.sync().clean(); b.sync().clean() }
        assertSame(id, a, b)
        assertEquals(emptyList(), a.conflicts(id))
        assertEquals(emptyList(), b.conflicts(id))
        assertEquals("and again", b.look(id) { state.richParagraph(paragraphs[0]).text })
    }

    @Test
    fun aTextThatTheOtherContainsIsNotOfferedBack() = runTest {
        val (a, b) = device(ACTOR_A) to device(ACTOR_B)
        val (id, paragraphs) = textNote(a, b)
        a.type(id, paragraphs[0], "milk")
        b.type(id, paragraphs[0], "x")
        b.type(id, paragraphs[0], "milk and bread")
        repeat(2) { a.sync().clean(); b.sync().clean() }
        assertEquals("milk and bread", a.look(id) { state.richParagraph(paragraphs[0]).text })
        assertEquals(emptyList(), a.conflicts(id))
    }

    /**
     * Fails each run at the n-th thing it does, before or after it took effect, and restarts the
     * app there. Whatever n is, everything is on both devices in the end.
     */
    @Test
    fun beingCutShortAnywhereLosesNothing() = runTest {
        var n = 0
        while (true) {
            cloud.files.keys.toList().forEach(cloud::remove)
            val (a, b) = device(ACTOR_A, seed = n) to device(ACTOR_B, seed = n + 1_000)
            val id = a.newNote("Cut")
            repeat(13) { a.draw(id); a.sync() }
            b.sync(); b.draw(id)
            a.edit(id) { document.addImage(state.pages().first(), writeAsset(ByteArray(90) { it.toByte() }, "png"), RectPt(0f, 0f, 9f, 9f)) }

            var steps = 0
            var stopped = false
            for (device in listOf(a, b)) device.storage.step = { what, _ ->
                if (!stopped && steps++ == n) { stopped = true; throw IllegalStateException("killed at $what") }
            }
            for (device in listOf(a, b, a, b)) {
                device.sync()
                if (stopped) device.restart()
            }
            for (device in listOf(a, b)) device.storage.step = { _, _ -> }
            repeat(2) { a.sync().clean(); b.sync().clean() }
            assertSame(id, a, b)
            assertEquals(14, a.look(id) { state.totalStrokeCount() }, "cut at step $n")
            assertTrue(b.look(id) { state.pages().isNotEmpty() && b.files.list(b.store.noteDirectory(id) / "assets").size == 1 })
            if (!stopped) break
            n += 1
        }
        assertTrue(n > 10, "only $n steps were tried")
    }

    @Test
    fun anyOrderOfAnythingEndsTheSame() {
        // One scope each, so that a finished one can be forgotten.
        repeat(40) { seed -> randomHistory(seed) }
    }

    private fun randomHistory(seed: Int) = runTest {
        cloud.files.keys.toList().forEach(cloud::remove)
        val random = Random(seed)
        val devices = listOf(ACTOR_A, ACTOR_B, ACTOR_C).mapIndexed { i, actor -> device(actor, seed * 10 + i) }
        val id = devices[0].newNote("Random $seed")
        devices[0].sync()
        repeat(90) {
            val device = devices.random(random)
            when (random.nextInt(12)) {
                in 0..3 -> if (device.store.exists(id)) device.draw(id)
                9 -> if (device.store.exists(id)) device.edit(id) {
                    val page = state.pages().firstOrNull() ?: return@edit
                    val block = state.children(page).firstOrNull { state.typeOf(it) == "textBlock" } ?: document.addTextBlock(page)
                    state.paragraphIdsOf(block).firstOrNull()?.let { document.setParagraph(it, RichParagraph("Text ${random.nextInt(99)}")) }
                    state.textConflicts().randomOrNull(random)?.let { document.useOtherText(it) }
                }
                4 -> if (device.store.exists(id)) device.edit(id) { document.setTitle("Title ${random.nextInt(99)}") }
                5 -> if (device.store.exists(id)) device.edit(id) {
                    state.pages().firstOrNull()?.let { page -> state.strokesOn(page).randomOrNull(random)?.let { document.eraseStrokes(listOf(it)) } }
                }
                6 -> if (device.store.exists(id)) device.edit(id) { document.undo() }
                7 -> if (random.nextInt(3) == 0) device.loseMemory() else device.restart()
                8 -> if (random.nextInt(3) == 0) cloud.files.keys.randomOrNull(random)?.let(cloud::remove)
                else -> device.sync()
            }
        }
        repeat(3) { devices.forEach { it.sync().clean() } }
        assertSame(id, *devices.toTypedArray(), about = "seed $seed")
        val titles = devices.map { it.repository.note(id)?.title }
        assertEquals(1, titles.distinct().size, "seed $seed: $titles")
        assertNotNull(titles.first())
        devices.forEach { it.driver.close() }
    }
}

private fun okio.FileSystem.copyTree(from: okio.Path, to: okio.Path) {
    for (path in listRecursively(from)) {
        val target = to / path.relativeTo(from)
        if (metadata(path).isDirectory) createDirectories(target) else { createDirectories(target.parent!!); copy(path, target) }
    }
}
