package com.example.noteapp.watch

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class WatchShelfTest {
    private val folder: File = java.nio.file.Files.createTempDirectory("shelf").toFile()
    private val shelf = WatchShelf(folder)

    @AfterTest fun tearDown() { folder.deleteRecursively() }

    private class FakePost : Post {
        val notes = LinkedHashMap<String, WatchNote>()
        val pictures = LinkedHashMap<WatchPlace.Page, Pair<String, String?>>()
        var read = 0
        var isBroken = false
        override suspend fun items(): List<Post.Item> {
            if (isBroken) throw IOException("no connection to the system")
            return pictures.map { Post.Item.Page(it.key, it.value.first) } + notes.values.map { Post.Item.Note(it) }
        }
        override suspend fun picture(item: Post.Item.Page): InputStream? = pictures.getValue(item.place).second?.byteInputStream()?.also { read++ }
        fun send(note: WatchNote) { notes[note.id] = note }
        fun send(note: String, page: String, mark: String, picture: String?) { pictures[WatchPlace.Page(note, page)] = mark to picture }
    }
    private val post = FakePost()

    private fun page(id: String, mark: String = "1") = WatchPage(id, mark, 100, 140, 2.4f)
    private fun note(id: String, modified: Long = 1, vararg pages: WatchPage) = WatchNote(id, "Title $id", modified, pages.toList())
    private fun takeIn() = runBlocking { shelf.takeIn(post) }
    private fun files() = folder.walk().filter { it.isFile }.map { it.name }.toList()

    @Test
    fun whatWasSentIsKeptAndIsThereAfterARestartWithThePhoneAway() {
        post.send(note("a", 5, page("p1"), page("p2")))
        post.send("a", "p1", "1", "one"); post.send("a", "p2", "1", "two")
        takeIn()
        val again = WatchShelf(folder)
        assertEquals(listOf(note("a", 5, page("p1"), page("p2"))), again.notes())
        assertEquals("two", again.picture("a", "p2")?.readText())
    }

    @Test
    fun theLastChangedIsFirst() {
        post.send(note("a", 5)); post.send(note("b", 9)); post.send(note("c", 7))
        takeIn()
        assertEquals(listOf("b", "c", "a"), shelf.notes().map { it.id })
    }

    @Test
    fun onlyANewPictureIsRead() {
        post.send(note("a", 1, page("p1"), page("p2")))
        post.send("a", "p1", "1", "one"); post.send("a", "p2", "1", "two")
        takeIn(); takeIn()
        assertEquals(2, post.read)
        post.send("a", "p2", "2", "two again")
        takeIn()
        assertEquals(3, post.read)
        assertEquals("two again", shelf.picture("a", "p2")?.readText())
        assertEquals(1, files().count { it.startsWith("p2") }, "the old one is gone")
    }

    /** Until the new picture is here, the old one is better than none. */
    @Test
    fun aPictureThatHasNotArrivedLeavesTheOldOne() {
        post.send(note("a", 1, page("p1")))
        post.send("a", "p1", "1", "old")
        takeIn()
        post.send("a", "p1", "2", null)
        post.send("a", "p2", "1", null)
        takeIn()
        assertEquals("old", shelf.picture("a", "p1")?.readText())
        assertNull(shelf.picture("a", "p2"))
        post.send("a", "p1", "2", "new")
        takeIn()
        assertEquals("new", shelf.picture("a", "p1")?.readText())
    }

    @Test
    fun whatThePhoneTookAwayLeavesNothingOnTheWatch() {
        post.send(note("a", 1, page("p1"))); post.send(note("b", 1, page("p1"), page("p2")))
        post.send("a", "p1", "1", "secret"); post.send("b", "p1", "1", "x"); post.send("b", "p2", "1", "y")
        takeIn()
        post.notes.remove("a"); post.pictures.remove(WatchPlace.Page("a", "p1")); post.pictures.remove(WatchPlace.Page("b", "p2"))
        takeIn()
        assertEquals(listOf("b"), shelf.notes().map { it.id })
        assertNull(shelf.picture("a", "p1"))
        assertNull(shelf.picture("b", "p2"))
        assertEquals(2, files().size, "${files()}")
        assertEquals(listOf("b"), folder.list()!!.toList())
    }

    /** That the system cannot be asked does not mean that there is nothing. */
    @Test
    fun aFailureToReadTakesNothingAway() {
        post.send(note("a", 1, page("p1"))); post.send("a", "p1", "1", "one")
        takeIn()
        post.isBroken = true
        assertFailsWith<IOException> { takeIn() }
        assertEquals(1, shelf.notes().size)
        assertEquals("one", shelf.picture("a", "p1")?.readText())
    }

    @Test
    fun aDamagedFileDoesNotHideTheOthers() {
        post.send(note("a", 1)); post.send(note("b", 1))
        takeIn()
        folder.walk().first { it.isFile && it.parentFile.name == "a" }.writeText("nonsense")
        assertEquals(listOf("b"), shelf.notes().map { it.id })
        takeIn()
        assertEquals(setOf("a", "b"), shelf.notes().map { it.id }.toSet())
    }
}
