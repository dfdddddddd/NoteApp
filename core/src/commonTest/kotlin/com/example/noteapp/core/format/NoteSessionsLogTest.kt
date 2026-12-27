package com.example.noteapp.core.format

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.stats.TimeSession
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import okio.use

/** The time log that lives in a note's folder and travels in its `.inknote`. */
class NoteSessionsLogTest {
    private val fs = newFakeFileSystem()
    private val clock = com.example.noteapp.core.FakeClock()
    private val store = NoteStore(fs, "/library".toPath(), clock, random = Random(1))
    private val id = NoteId("note00000000000a")

    private fun created() = store.create(id, ActorId("actorAAAAAAA"), "T").also { it.close() }

    @Test
    fun sessionsAreAppendedAndReadBackInOrder() {
        created()
        val a = TimeSession(0, 10_000, 4_000, "x")
        val b = TimeSession(50_000, 90_000, 9_000, "x")
        store.appendSession(id, a)
        store.appendSession(id, b)
        assertEquals(listOf(a, b), store.readSessions(id))
    }

    @Test
    fun aNoteWithNoLogHasNoSessions() {
        created()
        assertEquals(emptyList(), store.readSessions(id))
    }

    @Test
    fun aNoteThatIsGoneIsNotResurrectedByALateSession() {
        store.appendSession(id, TimeSession(0, 10_000, 0))
        assertTrue(!store.exists(id))
    }

    @Test
    fun theLogTravelsInThePackageAndComesBackOnImport() {
        created()
        store.appendSession(id, TimeSession(0, 10_000, 4_000, "x"))
        fs.createDirectories("/out".toPath())
        store.pack(id, "/out/n.inknote".toPath())
        store.deleteNoteDirectory(id)
        store.unpack("/out/n.inknote".toPath())
        assertEquals(listOf(TimeSession(0, 10_000, 4_000, "x")), store.readSessions(id))
    }

    @Test
    fun aTornLastLineDoesNotHideTheEarlierSessions() {
        created()
        store.appendSession(id, TimeSession(0, 10_000, 4_000, "x"))
        val path = "/library/notes/${id.value}/sessions.jsonl".toPath()
        fs.appendingSink(path).use { sink -> okio.Buffer().writeUtf8("{\"startMillis\":5").let { sink.write(it, it.size) } }
        assertEquals(1, store.readSessions(id).size)
    }

    // ---- the search text kept in index/ ------------------------------------------------------

    @Test
    fun searchTextIsStoredWithItsStampAndReadBack() {
        created()
        store.writeSearchText(id, 123, "line one\nline two # with a hash")
        assertEquals(StoredSearchText(123, "line one\nline two # with a hash"), store.readSearchText(id))
    }

    @Test
    fun anEmptyTextIsStillRecordedSoItIsNotRebuiltEveryTime() {
        created()
        store.writeSearchText(id, 7, "")
        assertEquals(StoredSearchText(7, ""), store.readSearchText(id))
    }

    @Test
    fun aNoteWithoutSearchTextOrWithAMangledFileHasNone() {
        created()
        assertEquals(null, store.readSearchText(id))
        val path = "/library/notes/${id.value}/index".toPath()
        fs.createDirectories(path)
        fs.write(path / "search.txt") { writeUtf8("no stamp line") }
        assertEquals(null, store.readSearchText(id))
        fs.write(path / "search.txt") { writeUtf8("#notanumber\nx") }
        assertEquals(null, store.readSearchText(id))
    }

    @Test
    fun searchTextTravelsInThePackage() {
        created()
        store.writeSearchText(id, 5, "hello")
        fs.createDirectories("/out".toPath())
        store.pack(id, "/out/n.inknote".toPath())
        store.deleteNoteDirectory(id)
        store.unpack("/out/n.inknote".toPath())
        assertEquals(StoredSearchText(5, "hello"), store.readSearchText(id))
    }

    @Test
    fun aNoteThatIsGoneGetsNoSearchTextWritten() {
        store.writeSearchText(id, 1, "x")
        assertTrue(!store.exists(id))
    }
}
