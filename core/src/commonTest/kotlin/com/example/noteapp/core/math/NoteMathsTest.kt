package com.example.noteapp.core.math

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class NoteMathsTest {
    private val first = SignCorrection(listOf("a", "b"), "x")
    private val other = SignCorrection(listOf("c"), "9")
    private val maths = NoteMaths().with(first).with(other)

    @Test
    fun whatIsSaidLastOfAStrokeCounts() {
        val again = SignCorrection(listOf("b"), "1")
        assertEquals(listOf(other, again), maths.with(again).corrections)
    }

    @Test
    fun onlyWhatIsWhollyInASelectionIsAboutIt() {
        assertEquals(listOf(other), maths.about(listOf("a", "c", "d")))
        assertEquals(listOf(first, other), maths.about(listOf("a", "b", "c")))
    }

    @Test
    fun forgettingLeavesWhatWasSaidOfOtherStrokes() {
        assertEquals(listOf(other), maths.without(listOf("a")).corrections)
    }

    @Test
    fun itIsKeptWithTheNoteAndAMangledFileIsNothing() {
        val files = newFakeFileSystem()
        val store = NoteStore(files, "/library".toPath(), FakeClock(), random = Random(1))
        val id = NoteId("note00000000000a")
        store.create(id, ActorId("actorAAAAAAA"), "T").close()
        assertEquals(NoteMaths(), store.readMaths(id))
        store.writeMaths(id, maths)
        assertEquals(maths, store.readMaths(id))
        files.write("/library/notes/${id.value}/index/maths.json".toPath()) { writeUtf8("{ torn") }
        assertEquals(NoteMaths(), store.readMaths(id))
    }
}
