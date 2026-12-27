package com.example.noteapp.core.lock

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.Journal
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.lock.RecoveryWords.Language
import com.example.noteapp.core.platform.JavaCrypto
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileHandle
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.fakefilesystem.FakeFileSystem
import okio.use

class SealingFileSystemTest {
    private val raw = FakeFileSystem().apply { emulateUnix() }
    private val root = "/library".toPath()
    private val note = NoteId("note1")
    private val directory = root / "notes" / "note1"
    private val locks = NoteLocks(raw, root, JavaCrypto, Vaults(JavaCrypto, rounds = 5))
    private val files = locks.fileSystem

    init {
        raw.createDirectories(directory / "assets")
    }

    private fun lock() {
        if (!locks.hasPassword) locks.choosePassword("pass", Language.ENGLISH, 1)
        locks.lock(note, locks.newKey()!!)
    }

    private fun bytes(count: Int) = Random(count).nextBytes(count)
    private fun write(name: String, content: ByteArray) = files.write(directory / name) { write(content) }
    private fun read(name: String) = files.read(directory / name) { readByteArray() }
    private fun stored(name: String) = raw.read(directory / name) { readByteArray() }
    private fun isSealed(name: String) = stored(name).decodeToString(0, 8) == "NOTESEAL"

    @Test
    fun filesOfEverySizeComeBackAsTheyWere() {
        lock()
        val piece = SealedFile.PIECE
        for (size in listOf(0, 1, 100, piece - 1, piece, piece + 1, 2 * piece, 3 * piece + 5)) {
            write("a", bytes(size))
            assertTrue(isSealed("a"), "$size")
            assertContentEquals(bytes(size), read("a"), "$size")
            files.openReadOnly(directory / "a").use { assertEquals(size.toLong(), it.size()) }
        }
    }

    @Test
    fun anyPartOfABigFileCanBeReadByItself() {
        lock()
        val content = bytes(3 * SealedFile.PIECE + 1000)
        write("a", content)
        val random = Random(3)
        files.openReadOnly(directory / "a").use { handle ->
            repeat(200) {
                val from = random.nextInt(content.size)
                val part = ByteArray(random.nextInt(1, minOf(90_000, content.size - from) + 1))
                assertEquals(part.size, SealedFile.readFully(handle, from.toLong(), part))
                assertContentEquals(content.copyOfRange(from, from + part.size), part)
            }
        }
    }

    @Test
    fun aNoteWithoutALockIsLeftAlone() {
        write("a", bytes(50))
        assertContentEquals(bytes(50), stored("a"))
    }

    @Test
    fun whatSaysNothingOfTheContentsStaysReadable() {
        lock()
        for (name in listOf("manifest.json", "manifest.json.tmp", "lock.json", "sync.json", "sessions.jsonl")) {
            val before = if (raw.exists(directory / name)) stored(name) else bytes(20).also { write(name, it) }
            assertContentEquals(before, stored(name), name)
        }
        // Only of the note itself, not something further in that is called the same.
        write("assets/manifest.json", bytes(20))
        assertTrue(isSealed("assets/manifest.json"))
    }

    @Test
    fun nothingCanBeReadOrWrittenWithoutThePassword() {
        lock()
        write("a", bytes(50))
        locks.settled(note, locks.recordOf(note)!!)
        locks.forget()
        assertFailsWith<NoteLockedException> { read("a") }
        assertFailsWith<NoteLockedException> { write("b", bytes(1)) }
        assertFalse(locks.canOpen(note))
        assertFalse(locks.unlock("wrong"))
        assertTrue(locks.unlock("pass"))
        assertContentEquals(bytes(50), read("a"))
    }

    @Test
    fun aFileCutShortOrPutTogetherDifferentlyIsNotTakenForWhole() {
        lock()
        val piece = SealedFile.PIECE + SealedFile.OVERHEAD
        write("a", bytes(3 * SealedFile.PIECE))
        val whole = stored("a")
        val head = SealedFile.HEADER_BYTES
        fun refused(changed: ByteArray) {
            raw.write(directory / "a") { write(changed) }
            val failure = assertFailsWith<Exception> { read("a") }
            assertTrue(failure is IOException || failure is WrongKeyException, "$failure")
        }
        for (end in listOf(head, head + 10, head + piece, head + 2 * piece, head + 2 * piece + 9, whole.size - 1)) refused(whole.copyOf(end))
        val swapped = whole.copyOf().also { whole.copyInto(it, head, head + piece, head + 2 * piece); whole.copyInto(it, head + piece, head, head + piece) }
        refused(swapped)
        refused(whole + whole.copyOfRange(whole.size - piece, whole.size))
        write("b", bytes(3 * SealedFile.PIECE))
        refused(stored("b").copyOf(head) + whole.copyOfRange(head, whole.size))
    }

    @Test
    fun aGrowingFileLosesOnlyWhatWasBeingWritten() {
        lock()
        val journal = directory / "journal.oplog"
        fun add(text: String) = files.appendingSink(journal).buffer().use { it.writeUtf8(text).flush() }
        add("one ")
        add("two ")
        val good = stored("journal.oplog")
        add("three ")
        assertEquals("one two three ", read("journal.oplog").decodeToString())
        assertEquals(14L, files.openReadOnly(journal).use { it.size() })
        val all = stored("journal.oplog")
        for (end in good.size until all.size) {
            raw.write(journal) { write(all.copyOf(end)) }
            assertEquals("one two ", read("journal.oplog").decodeToString())
            // What comes after a torn end can be read again, which is the point of taking it off.
            add("four ")
            assertEquals("one two four ", read("journal.oplog").decodeToString(), "$end")
        }
    }

    @Test
    fun aGrowingFileCanBeCutAnywhere() {
        lock()
        val journal = directory / "journal.oplog"
        for (length in 0L..12L) {
            raw.delete(journal, mustExist = false)
            files.appendingSink(journal).buffer().use { it.writeUtf8("abcd").flush(); it.writeUtf8("efgh").flush(); it.writeUtf8("ijkl").flush() }
            Journal.truncateTo(files, journal, length)
            assertEquals("abcdefghijkl".take(length.toInt()), read("journal.oplog").decodeToString())
            files.appendingSink(journal).buffer().use { it.writeUtf8("!") }
            assertEquals("abcdefghijkl".take(length.toInt()) + "!", read("journal.oplog").decodeToString())
        }
    }

    @Test
    fun aJournalBegunBeforeTheLockIsSealedBeforeItGrows() {
        val journal = directory / "journal.oplog"
        files.appendingSink(journal).buffer().use { it.writeUtf8("before ") }
        lock()
        files.appendingSink(journal).buffer().use { it.writeUtf8("after") }
        assertTrue(isSealed("journal.oplog"))
        assertEquals("before after", read("journal.oplog").decodeToString())
    }

    @Test
    fun aFileMovedIntoALockedNoteIsSealedOnTheWay() {
        write("assets/x.part", bytes(70_000))
        raw.write("/elsewhere".toPath()) { write(bytes(30)) }
        lock()
        files.atomicMove(directory / "assets/x.part", directory / "assets/x")
        files.atomicMove("/elsewhere".toPath(), directory / "assets/y")
        assertTrue(isSealed("assets/x") && isSealed("assets/y"))
        assertContentEquals(bytes(70_000), read("assets/x"))
        assertContentEquals(bytes(30), read("assets/y"))
        assertEquals(setOf("x", "y"), raw.list(directory / "assets").map { it.name }.toSet())
    }

    @Test
    fun aLockTakenOffLeavesPlainFilesBehind() {
        lock()
        write("a", bytes(70_000))
        locks.removeLock(note)
        assertContentEquals(bytes(70_000), read("a"))
        assertTrue((files as SealingFileSystem).settle(directory / "a"))
        assertContentEquals(bytes(70_000), stored("a"))
        assertFalse(files.settle(directory / "a"))
    }

    @Test
    fun aLockWithAnotherKeyReplacesTheFirst() {
        lock()
        write("a", bytes(100))
        val first = stored("a")
        lock()
        assertEquals(2, locks.recordOf(note)!!.keys.size)
        assertContentEquals(bytes(100), read("a"))
        assertTrue((files as SealingFileSystem).settle(directory / "a"))
        assertFalse(first.copyOfRange(10, 18).contentEquals(stored("a").copyOfRange(10, 18)))
        assertContentEquals(bytes(100), read("a"))
    }

    @Test
    fun aNoteLockedElsewhereWhileItIsOpenHereKeepsWhatIsStillWritten() {
        val other = NoteLocks(raw, "/other".toPath(), JavaCrypto, Vaults(JavaCrypto, rounds = 5))
        other.choosePassword("pass", Language.ENGLISH, 1)
        locks.lock(note, other.newKey()!!)
        write("a", bytes(9))
        assertContentEquals(bytes(9), stored("a"))
        assertFalse(locks.canOpen(note))
        locks.learn(other.knownVaults())
        assertTrue(locks.unlock("pass", note))
        assertTrue((files as SealingFileSystem).settle(directory / "a"))
        assertContentEquals(bytes(9), read("a"))
    }

    /** Locked here with one password, and later on another device with another that is not known here yet. */
    @Test
    fun whatWasSealedStaysSealedAndIsGoneOnWithWhenALockArrivesThatCannotBeOpened() {
        lock()
        write("a", bytes(9))
        fun append(text: String) = files.appendingSink(directory / NoteStore.JOURNAL_FILE).buffer().use { it.writeUtf8(text) }
        append("one ")
        val other = NoteLocks(raw, "/other".toPath(), JavaCrypto, Vaults(JavaCrypto, rounds = 5))
        other.choosePassword("another", Language.ENGLISH, 1)
        locks.lock(note, other.newKey()!!)
        append("two")
        assertFalse((files as SealingFileSystem).settle(directory / "a"))
        assertTrue(isSealed("a") && isSealed(NoteStore.JOURNAL_FILE))
        assertEquals("one two", read(NoteStore.JOURNAL_FILE).decodeToString())
        locks.learn(other.knownVaults())
        assertTrue(locks.unlock("another", note))
        assertTrue(files.settle(directory / NoteStore.JOURNAL_FILE) && files.settle(directory / "a"))
        assertEquals("one two", read(NoteStore.JOURNAL_FILE).decodeToString())
        assertContentEquals(bytes(9), read("a"))
    }

    @Test
    fun aFileWrittenAnewWhileItIsBeingSealedIsNotPutBack() {
        var meanwhile = {}
        val watched = object : ForwardingFileSystem(raw) {
            override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle {
                if (file.name.endsWith(SealingFileSystem.PARTIAL)) meanwhile()
                return super.openReadWrite(file, mustCreate, mustExist)
            }
        }
        val locks = NoteLocks(watched, root, JavaCrypto, Vaults(JavaCrypto, rounds = 5))
        val files = locks.fileSystem as SealingFileSystem
        files.write(directory / "a") { write(bytes(100)) }
        locks.choosePassword("pass", Language.ENGLISH, 1)
        locks.lock(note, locks.newKey()!!)
        meanwhile = { files.write(directory / "a") { write(bytes(200)) } }
        assertFalse(files.settle(directory / "a"))
        assertTrue(isSealed("a"))
        assertContentEquals(bytes(200), files.read(directory / "a") { readByteArray() })
    }

    @Test
    fun theSameContentIsNeverStoredTheSame() {
        lock()
        write("a", bytes(100))
        write("b", bytes(100))
        assertFalse(stored("a").contentEquals(stored("b")))
    }
}
