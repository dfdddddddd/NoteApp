package com.example.noteapp.core.lock

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.DocumentSnapshot
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.core.format.NoteMirror
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.lock.RecoveryWords.Language
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.stats.TimeStats
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.FileHandle
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Sink
import okio.Source

/** Locking whole notes: what is left to read, what survives, and what others make of it. */
class NoteLockTest {
    private val id = NoteId("note000000000001")
    private val files = newFakeFileSystem()
    private val clock = FakeClock()
    private val random = Random(5)

    /** The app started again: nothing in memory, the same files. */
    private inner class App(
        val disk: FileSystem = files, val root: Path = TEST_LIBRARY_ROOT, scope: TestScope? = null, password: String? = null,
    ) {
        val locks = NoteLocks(disk, root, JavaCrypto, Vaults(JavaCrypto, rounds = 5))
        val store = NoteStore(disk, root, clock, random = random, locks = locks, inkPacks = root / ".private" / "ink", newInk = root / ".private" / "new-ink")
        val sessions = scope?.let { NoteSessions(store, clock, { ACTOR_A }, it) }
        val history get() = NoteHistory(store, sessions!!, clock, { ACTOR_A }, TimeStats.ZoneOffset { 0 }, random)

        init {
            if (password != null) check(locks.unlock(password))
        }

        fun lock(note: NoteId = id, password: String = "pass") {
            if (!locks.hasPassword) locks.choosePassword(password, Language.ENGLISH, 1)
            store.open(note, ACTOR_A).use { it.lockWith(locks.newKey()!!); assertTrue(it.settleLock()) }
        }

        fun directory(note: NoteId = id) = store.noteDirectory(note)
    }

    @Test
    fun theAutosaveOfALockedNoteIsSealedToo() {
        val app = App()
        app.store.create(id, ACTOR_A, "Diary").use { }
        app.lock()
        val note = App(password = "pass").store.open(id, ACTOR_A)
        note.document.setTitle("Secret title")
        note.snapshotAside()
        assertFalse(files.read(note.directory / DocumentSnapshot.FILE_NAME) { readByteString() }.utf8().contains("Secret title"))
        assertFalse(files.exists(note.directory / NoteStore.JOURNAL_FILE))
        note.releaseWithoutSnapshot()
        App(password = "pass").store.open(id, ACTOR_A).use { assertEquals("Secret title", it.state.noteTitle) }
    }

    private fun newInk() = files.listOrNull(TEST_LIBRARY_ROOT / ".private" / "new-ink" / id.value).orEmpty()

    /** In a locked note a stroke goes to the note at once, sealed. */
    @Test
    fun theNewInkOfALockedNoteWaitsNowhereElse() {
        val app = App()
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        app.store.create(id, ACTOR_A, "Diary").use { note ->
            note.writeStrokeData(points(1))
            assertEquals(1, newInk().size)
            note.lockWith(app.locks.newKey()!!)
            assertTrue(newInk().isEmpty())
            val stroke = note.writeStrokeData(points(2))
            assertTrue(newInk().isEmpty())
            assertTrue(files.exists(note.directory / "strokes" / "$stroke.stroke"))
            note.settleLock()
            note.removeLock()
            assertTrue(note.settleLock())
            note.writeStrokeData(points(3))
            assertEquals(1, newInk().size)
        }
    }

    /** Else they would lie there unsealed, beside a note that says it is locked. */
    @Test
    fun aNoteWhoseNewInkCannotBePutInItIsNotLocked() {
        val full = object : ForwardingFileSystem(files) {
            override fun sink(file: Path, mustCreate: Boolean): Sink = if (file.parent?.name == "strokes") throw IOException("full") else super.sink(file, mustCreate)
        }
        val app = App(full)
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        app.store.create(id, ACTOR_A, "Diary").use { note ->
            note.writeStrokeData(points(1))
            assertTrue(runCatching { note.lockWith(app.locks.newKey()!!) }.isFailure)
            assertFalse(app.locks.isLocked(id))
        }
    }

    /** The ink that is kept a second time would show what is in a locked note. */
    @Test
    fun aLockedNoteHasNoPackOfItsInk() {
        val pack = TEST_LIBRARY_ROOT / ".private" / "ink" / "${id.value}.ink"
        val app = App()
        app.store.create(id, ACTOR_A, "Diary").use { note -> note.writeStrokeData(points(1)) }
        assertTrue(files.exists(pack))
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        app.store.open(id, ACTOR_A).use { note ->
            note.lockWith(app.locks.newKey()!!)
            assertFalse(files.exists(pack))
            note.settleLock()
        }
        assertFalse(files.exists(pack))
        App(password = "pass").store.open(id, ACTOR_A).use { note -> note.readStrokeAside(note.writeStrokeData(points(2))) }
        assertFalse(files.exists(pack))
        // Left by an app that did not know: gone when the note is next opened.
        files.write(pack) { writeUtf8("NOTEINK1") }
        App(password = "pass").store.open(id, ACTOR_A).use { note ->
            assertFalse(files.exists(pack))
            note.removeLock()
            assertTrue(note.settleLock())
        }
        App(password = "pass").store.open(id, ACTOR_A).use { note -> note.writeStrokeData(points(3)) }
        assertTrue(files.exists(pack))
    }

    private fun points(from: Int) = StrokePoints(
        x = FloatArray(6) { from + it * 3f }, y = FloatArray(6) { from + it * 2f },
    )

    private val picture = Random(1).nextBytes(150_000)

    private fun NoteStore.OpenNote.draw(from: Int) {
        val stroke = points(from)
        document.addStroke(state.pages().first(), writeStrokeData(stroke), BrushSpec.DEFAULT_BALLPOINT, stroke.bounds())
    }

    private fun App.makeNote(note: NoteId = id) {
        store.create(note, ACTOR_A, "Diary").use { open ->
            open.draw(10)
            open.draw(50)
            val name = open.writeAsset(picture, "jpg")
            open.document.addImage(open.state.pages().first(), name, RectPt(0f, 0f, 100f, 100f))
        }
        store.writeSearchText(note, 1, "a secret word")
        store.writeRecognition(note, NoteRecognition())
        files.createDirectories(directory(note) / "thumbnails")
        files.write(directory(note) / "thumbnails" / "p1.webp") { write(picture) }
    }

    /** What a person would see in the note, to compare. */
    private fun NoteStore.OpenNote.contents(): String = buildString {
        append(state.noteTitle).append(DocumentSnapshot.of(noteId, state).toJson())
        for (page in state.pages()) for (stroke in state.strokesOn(page)) {
            append(readStrokeData(state.strokeDataIdOf(stroke)!!).x.toList())
        }
        for (asset in fileSystemAssets()) append(asset).append(readAsset(asset).contentHashCode())
    }

    private fun NoteStore.OpenNote.fileSystemAssets() = files.list(directory / "assets").map { it.name }.filter { it.endsWith(".jpg") }.sorted()

    private fun unsealedFiles(directory: Path): Set<String> = files.listRecursively(directory).filter { files.metadata(it).isRegularFile }
        .filter { path -> files.read(path) { !request(8) || readUtf8(8) != "NOTESEAL" } }
        .map { it.toString().removePrefix("$directory/").removePrefix("lock.json.tmp") }.filter { it.isNotEmpty() }.toSet()

    @Test
    fun aLockedNoteLeavesNothingToRead() = runTest {
        val app = App(scope = this)
        app.makeNote()
        app.history.keep(id)
        val before = app.store.open(id, ACTOR_A).use { it.contents() }
        app.lock()
        assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(app.directory()))
        assertFalse(files.exists(app.directory() / "thumbnails"))
        assertFalse(files.exists(app.directory() / "index" / "search.txt"))
        assertEquals(LockState.SEALED, app.locks.recordOf(id)!!.state)
        assertEquals(before, App(password = "pass").store.open(id, ACTOR_A).use { it.contents() })
        assertEquals("Diary", App().store.readManifest(id).title)
    }

    @Test
    fun itCannotBeOpenedOrAskedAboutWithoutThePassword() = runTest {
        App(scope = this).apply { makeNote(); history.keep(id); lock() }
        val app = App(scope = this)
        assertTrue(app.locks.isLocked(id))
        assertFailsWith<NoteLockedException> { app.store.open(id, ACTOR_A) }
        assertFailsWith<NoteLockedException> { app.sessions!!.acquire(id) }
        assertEquals(emptySet(), app.sessions!!.openNoteIds())
        assertNull(app.store.readSearchText(id))
        assertNull(app.store.readRecognition(id))
        assertEquals(emptyList(), app.history.versions(id))
    }

    @Test
    fun theTextForSearchIsNotWrittenEvenWhileItIsUnlocked() {
        val app = App()
        app.makeNote()
        app.lock()
        app.store.writeSearchText(id, 5, "a secret word")
        assertFalse(files.exists(app.directory() / "index" / "search.txt"))
        app.store.writeRecognition(id, NoteRecognition())
        assertNotNull(app.store.readRecognition(id))
        assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(app.directory()))
    }

    @Test
    fun workGoesOnInALockedNoteAsInAnyOther() {
        val app = App()
        app.makeNote()
        app.lock()
        val written = app.store.open(id, ACTOR_A).run {
            draw(90)
            document.setTitle("Diary 2")
            // The app is killed here: only the journal has these.
            releaseWithoutSnapshot()
            contents()
        }
        assertTrue("journal.oplog" !in unsealedFiles(app.directory()))
        App(password = "pass").store.open(id, ACTOR_A).use {
            assertEquals(2, it.recoveredTransactions)
            assertEquals(written, it.contents())
        }
    }

    @Test
    fun lockingANoteThatIsBeingWrittenIn() {
        val app = App()
        app.makeNote()
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        val open = app.store.open(id, ACTOR_A)
        open.draw(20)
        open.lockWith(app.locks.newKey()!!)
        // Between one file and the next, the pen goes on.
        var drawn = 0
        assertTrue(open.settleLock { done, _ -> if (done % 2 == 0) open.draw(100 + drawn++); true })
        open.draw(300)
        val written = open.contents()
        open.releaseWithoutSnapshot()
        assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(app.directory()))
        assertTrue(drawn > 1)
        App(password = "pass").store.open(id, ACTOR_A).use { assertEquals(written, it.contents()) }
    }

    @Test
    fun takingTheLockOffLeavesTheNoteAsItWas() {
        val app = App()
        app.makeNote()
        val before = app.store.open(id, ACTOR_A).use { it.contents() }
        val plain = unsealedFiles(app.directory()) - "thumbnails/p1.webp" - "index/search.txt"
        app.lock()
        app.store.open(id, ACTOR_A).use { it.removeLock(); assertTrue(it.settleLock()) }
        val after = App()
        assertFalse(after.locks.isLocked(id))
        assertEquals(before, after.store.open(id, ACTOR_A).use { it.contents() })
        assertEquals(plain + "lock.json", unsealedFiles(app.directory()))
        assertEquals("", after.locks.nameOfLock(id))
    }

    /** Stops working at the [last]th thing done to the disk, as though the battery had been taken out. */
    private inner class Dying(private val last: Int) : ForwardingFileSystem(files) {
        var done = 0
        private fun <T> step(block: () -> T): T {
            if (++done > last) throw IOException("the lights went out")
            return block()
        }
        override fun sink(file: Path, mustCreate: Boolean): Sink = step { super.sink(file, mustCreate) }
        override fun appendingSink(file: Path, mustExist: Boolean): Sink = step { super.appendingSink(file, mustExist) }
        override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle = step { super.openReadWrite(file, mustCreate, mustExist) }
        override fun atomicMove(source: Path, target: Path) = step { super.atomicMove(source, target) }
        override fun delete(path: Path, mustExist: Boolean) = step { super.delete(path, mustExist) }
    }

    private fun dieEverywhereDuring(first: App.() -> Unit, act: App.() -> Unit): Int {
        var steps = 0
        while (true) {
            files.deleteRecursively(TEST_LIBRARY_ROOT)
            val before = App().run {
                makeNote()
                locks.choosePassword("pass", Language.ENGLISH, 1)
                first()
                store.open(id, ACTOR_A).use { it.draw(70) }
                store.open(id, ACTOR_A).run { draw(80); releaseWithoutSnapshot(); contents() }
            }
            val dying = Dying(steps)
            val finished = runCatching { App(dying, password = "pass").act() }.isSuccess
            // Started again, everything is there - and carrying on finishes what was begun.
            val again = App(password = "pass")
            assertEquals(before, again.store.open(id, ACTOR_A).run { contents().also { releaseWithoutSnapshot() } }, "after $steps steps")
            again.store.open(id, ACTOR_A).use { assertTrue(it.settleLock()) }
            assertEquals(before, App(password = "pass").store.open(id, ACTOR_A).use { it.contents() }, "after $steps steps, finished")
            val state = again.locks.recordOf(id)?.state
            assertTrue(state == null || state == LockState.SEALED || state == LockState.REMOVED)
            if (state == LockState.SEALED) {
                assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(again.directory()), "after $steps steps")
                assertTrue(newInk().isEmpty(), "after $steps steps")
            }
            if (finished) return steps
            steps++
        }
    }

    @Test
    fun beingKilledWhileLockingLosesNothing() {
        val steps = dieEverywhereDuring({}) { lock() }
        assertTrue(steps > 20, "$steps")
    }

    @Test
    fun beingKilledWhileTakingTheLockOffLosesNothing() {
        val steps = dieEverywhereDuring({ lock() }) { store.open(id, ACTOR_A).run { removeLock(); settleLock(); close() } }
        assertTrue(steps > 20, "$steps")
    }

    @Test
    fun aHalfLockedNoteIsAlreadyLocked() {
        val app = App()
        app.makeNote()
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        app.store.open(id, ACTOR_A).use { it.lockWith(app.locks.newKey()!!); assertFalse(it.settleLock { done, _ -> done < 2 }) }
        val again = App()
        assertEquals(LockState.SEALING, again.locks.recordOf(id)!!.state)
        assertFailsWith<NoteLockedException> { again.store.open(id, ACTOR_A) }
        assertFailsWith<IllegalStateException> { again.store.pack(id, "/out.inknote".toPath()) }
    }

    @Test
    fun aNoteOpenWhenTheKeysAreDroppedCanStillBeSaved() {
        val app = App()
        app.makeNote()
        app.lock()
        val open = app.store.open(id, ACTOR_A)
        app.locks.forget()
        assertFalse(app.locks.isUnlocked)
        open.draw(90)
        val written = open.contents()
        open.close()
        assertFalse(app.locks.canOpen(id))
        assertFailsWith<NoteLockedException> { app.store.open(id, ACTOR_A) }
        assertEquals(written, App(password = "pass").store.open(id, ACTOR_A).use { it.contents() })
    }

    @Test
    fun aRealFileIsThereOnlyWhileTheNoteIsOpen() {
        val app = App()
        app.makeNote()
        val name = files.list(app.directory() / "assets").single().name
        app.store.open(id, ACTOR_A).use { assertEquals(app.directory() / "assets" / name, it.assetPath(name)) }
        app.lock()
        val first = app.store.open(id, ACTOR_A)
        val second = app.store.open(id, ACTOR_A)
        val copy = first.assetPath(name)
        assertContentEquals(picture, files.read(copy) { readByteArray() })
        assertTrue(copy.toString().startsWith("$TEST_LIBRARY_ROOT/.private/"))
        first.releaseWithoutSnapshot()
        assertTrue(files.exists(copy))
        second.close()
        assertFalse(files.exists(copy.parent!!))
        // And one left by a crash goes when the app starts.
        app.store.open(id, ACTOR_A).assetPath(name)
        App().locks.clearOpenedCopies()
        assertFalse(files.exists(copy.parent!!.parent!!))
    }

    @Test
    fun aPackageOfALockedNoteOpensElsewhereWithThePassword() = runTest {
        val app = App(scope = this)
        app.makeNote()
        app.history.keep(id)
        app.lock()
        val contents = app.store.open(id, ACTOR_A).use { it.contents() }
        val out = "/out.inknote".toPath()
        app.sessions!!.packNote(id, out)
        assertFalse(files.read(out) { readByteString() }.utf8().contains("strokeData"))
        // Without the password as well, as it is.
        App(scope = this).sessions!!.packNote(id, "/again.inknote".toPath())

        for (file in listOf(out, "/again.inknote".toPath())) {
            files.deleteRecursively("/elsewhere".toPath())
            val elsewhere = App(root = "/elsewhere".toPath())
            assertEquals("Diary", elsewhere.store.readPackageManifest(file).title)
            elsewhere.store.unpack(file)
            assertTrue(elsewhere.locks.isLocked(id))
            assertTrue(elsewhere.locks.hasPassword)
            assertFailsWith<NoteLockedException> { elsewhere.store.open(id, ACTOR_A) }
            assertTrue(elsewhere.locks.unlock("pass", id))
            assertEquals(contents, elsewhere.store.open(id, ACTOR_A).use { it.contents() })
        }
    }

    @Test
    fun anotherIdDoesNotKeepALockedPackageFromOpening() = runTest {
        val app = App(scope = this)
        app.makeNote()
        app.lock()
        app.sessions!!.packNote(id, "/out.inknote".toPath())
        val copy = NoteId("note000000000002")
        app.store.unpack("/out.inknote".toPath(), asNoteId = copy)
        assertTrue(app.locks.isLocked(copy))
        app.store.open(copy, ACTOR_A).use { assertContentEquals(picture, it.readAsset(it.fileSystemAssets().single())) }
    }

    @Test
    fun aFileCannotChangeWhichPasswordOpensTheNotesHere() = runTest {
        val app = App(scope = this)
        app.makeNote()
        app.lock()
        val vault = app.locks.knownVaults().single()
        // Somebody else's file, about the same vault, claiming to be newer.
        val other = App(root = "/other".toPath(), scope = this)
        other.makeNote()
        other.locks.choosePassword("theirs", Language.ENGLISH, 1)
        val theirs = other.locks.newKey()!!
        other.store.open(id, ACTOR_A).use { it.lockWith(theirs.copy(vault = theirs.vault)); it.settleLock() }
        val lockFile = other.directory() / "lock.json"
        val claimed = files.read(lockFile) { readUtf8() }.replace(theirs.vault.id, vault.id).replace("\"revision\":1", "\"revision\":9")
        files.write(lockFile) { writeUtf8(claimed) }
        App(root = "/other".toPath(), scope = this).sessions!!.packNote(id, "/theirs.inknote".toPath())

        app.store.unpack("/theirs.inknote".toPath(), asNoteId = NoteId("note000000000002"))
        assertEquals(listOf(vault), app.locks.knownVaults())
        assertTrue(App().locks.unlock("pass", id))
        assertFalse(App().locks.unlock("theirs"))
    }

    @Test
    fun aChangedPasswordCountsForEveryNoteAndTouchesNoneOfThem() {
        val second = NoteId("note000000000002")
        val app = App()
        app.makeNote()
        app.makeNote(second)
        app.lock()
        app.lock(second)
        val document = files.read(app.directory() / "document.json") { readByteString() }
        val name = app.locks.nameOfLock(id)
        app.locks.changePassword("new", 9)
        assertEquals(document, files.read(app.directory() / "document.json") { readByteString() })
        assertNotEquals(name, app.locks.nameOfLock(id))
        // The notes know it by themselves, should the book be lost.
        files.delete(TEST_LIBRARY_ROOT / NoteLocks.BOOK_FILE)
        val again = App()
        assertFalse(again.locks.unlock("pass"))
        assertTrue(again.locks.unlock("new", id))
        assertTrue(again.locks.canOpen(second))
        again.store.open(second, ACTOR_A).close()
    }

    @Test
    fun theTwelveWordsOpenTheNotesAndANewSetReplacesThem() {
        val app = App()
        app.makeNote()
        val words = app.locks.choosePassword("pass", Language.CZECH, 1)
        app.lock()
        fun entropy(of: List<String>) = (RecoveryWords.read(of.joinToString(" ")) as RecoveryWords.Reading.Good).entropy
        assertTrue(App().locks.unlockWithCode(entropy(words), id))
        val newer = app.locks.changeCode(Language.ENGLISH, 2)
        assertFalse(App().locks.unlockWithCode(entropy(words)))
        assertTrue(App().locks.unlockWithCode(entropy(newer), id))
        assertTrue(App().locks.unlock("pass", id))
    }

    /** As a fingerprint does it: with the keys themselves, which the device kept. */
    @Test
    fun theKeysOpenTheNotesWhateverThePasswordIsByThen() = runTest {
        val app = App()
        app.makeNote()
        app.lock()
        val keys = app.locks.unlockedKeys()
        app.locks.changePassword("another one", 5)
        // They are copies: what is dropped with the rest must not be what was kept.
        app.locks.forget()
        assertTrue(keys.values.single().any { it != 0.toByte() })
        assertTrue(app.locks.unlockedKeys().isEmpty())

        val later = App()
        assertFalse(later.locks.unlockWithKeys(emptyMap(), id))
        assertFalse(later.locks.unlockWithKeys(mapOf("other" to keys.values.single()), id))
        assertFalse(later.locks.isUnlocked)
        assertTrue(later.locks.unlockWithKeys(keys, id))
        assertTrue(later.store.open(id, ACTOR_A).use { it.contents() }.isNotEmpty())
        // Dropping the keys again leaves the caller's alone.
        later.locks.forget()
        val last = App()
        assertTrue(last.locks.unlockWithKeys(keys, id))
        assertTrue(last.store.open(id, ACTOR_A).use { it.contents() }.isNotEmpty())
    }

    @Test
    fun aCodeCountsOnlyOnceItHasBeenWrittenDown() {
        val app = App()
        app.makeNote()
        val first = app.locks.preparePassword("pass", Language.ENGLISH, 1)
        assertFalse(app.locks.hasPassword || app.locks.isUnlocked || App().locks.hasPassword)
        // The app was left meanwhile, to put the code into another one.
        app.locks.forget()
        app.locks.keep(first, 1)
        app.lock()
        assertTrue(App().locks.unlock("pass", id))

        fun opens(words: List<String>) = App().locks.unlockWithCode((RecoveryWords.read(words.joinToString(" ")) as RecoveryWords.Reading.Good).entropy, id)
        val second = app.locks.prepareCode(Language.ENGLISH)
        assertTrue(opens(first.words) && !opens(second.words))
        app.locks.changePassword("new", 2)
        app.locks.forget()
        app.locks.keep(second, 3)
        assertTrue(!opens(first.words) && opens(second.words))
        assertTrue(App().locks.unlock("new", id), "the password changed meanwhile is lost")
    }

    @Test
    fun versionsOfALockedNoteAreLockedAndSoIsACopyMadeOfOne() = runTest {
        val app = App(scope = this)
        app.makeNote()
        val kept = app.history.keep(id)!!
        app.lock()
        assertEquals(listOf(kept), app.history.versions(id))
        val copy = app.history.copy(id, kept.id, "Copy")
        assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(app.directory(copy)))
        assertNotEquals(app.locks.recordOf(id)!!.current!!.salt, app.locks.recordOf(copy)!!.current!!.salt)
        app.sessions!!.withNote(id) { it.draw(500) }
        app.history.restore(id, kept.id)
        assertTrue(app.history.versions(id).size >= 2)
        assertEquals(setOf("manifest.json", "lock.json"), unsealedFiles(app.directory()))
        App(password = "pass").store.open(copy, ACTOR_A).use { assertContentEquals(picture, it.readAsset(it.fileSystemAssets().single())) }
    }

    @Test
    fun theCopyBesideTheNoteIsLockedWithIt() = runTest {
        fun App.mirror() = NoteMirror(files, root, sessions!!::packNote, store::readManifest, locks::nameOfLock)
        fun App.target() = listOf(store.readManifest(id).let { NoteMirror.Target(id, it.title, it.modifiedAtMillis) })
        val app = App(scope = this)
        app.makeNote()
        app.mirror().sync(app.target())
        val copy = TEST_LIBRARY_ROOT / "Diary.inknote"
        val open = files.read(copy) { readByteString() }
        app.lock()
        assertEquals(listOf(id), app.mirror().sync(app.target()).written)
        assertNotEquals(open, files.read(copy) { readByteString() })
        assertEquals(emptyList(), app.mirror().sync(app.target()).written)
        // Another password makes the old copies out of date too, and that needs no key.
        app.locks.changePassword("new", 2)
        assertEquals(listOf(id), App(scope = this).run { mirror().sync(target()) }.written)
    }

    /** Packing does not hold the note for all of it, so it can be locked meanwhile, and half a sealed note is no note. */
    @Test
    fun aNoteLockedWhileItIsPackedIsNotPacked() = runTest {
        var meanwhile: (() -> Unit)? = null
        val disk = object : ForwardingFileSystem(files) {
            override fun source(file: Path): Source {
                if (file.parent?.name == "strokes") meanwhile?.also { meanwhile = null }?.invoke()
                return super.source(file)
            }
        }
        val app = App(disk, scope = this)
        app.makeNote()
        app.locks.choosePassword("pass", Language.ENGLISH, 1)
        val note = app.sessions!!.acquire(id)
        meanwhile = { note.lockWith(app.locks.newKey()!!); assertTrue(note.settleLock()) }
        assertFailsWith<IllegalStateException> { app.sessions.packNote(id, TEST_LIBRARY_ROOT / "half.inknote") }
        assertTrue(app.locks.isLocked(id))
        app.sessions.packNote(id, TEST_LIBRARY_ROOT / "whole.inknote")
        app.sessions.release(id)
    }

    @Test
    fun aCopyAnyoneCanReadDoesNotOutliveTheLock() = runTest {
        val app = App(scope = this)
        app.makeNote()
        fun App.mirror() = NoteMirror(files, root, sessions!!::packNote, store::readManifest, locks::nameOfLock)
        app.mirror().refresh(id)
        val copy = TEST_LIBRARY_ROOT / "Diary.inknote"
        assertTrue(files.exists(copy))
        // Locked on another device, whose password nobody has given here yet.
        val other = App(root = "/other".toPath())
        other.locks.choosePassword("theirs", Language.ENGLISH, 1)
        app.locks.lock(id, other.locks.newKey()!!)
        val target = app.store.readManifest(id).let { NoteMirror.Target(id, it.title, it.modifiedAtMillis) }
        assertEquals(1, app.mirror().sync(listOf(target)).failed.size)
        assertFalse(files.exists(copy))
    }

    @Test
    fun aLockFileThatCannotBeReadLocksRatherThanUnlocks() {
        val app = App()
        app.makeNote()
        app.lock()
        files.write(app.directory() / "lock.json") { writeUtf8("{") }
        val again = App()
        assertTrue(again.locks.isLocked(id))
        assertFalse(again.locks.unlock("pass", id))
        assertFailsWith<NoteLockedException> { again.store.open(id, ACTOR_A) }
    }
}
