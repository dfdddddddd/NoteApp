package com.example.noteapp.watch

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WatchLinkTest {
    private val note = WatchNote(
        "note000000000001", "Fyzika – síla", 1_700_000_000_000,
        listOf(WatchPage("pageA", "f00-1", 1428, 2020, 2.4f), WatchPage("pageB", "-7a", 800, 9000, 0.75f)),
    )

    @Test
    fun aNoteArrivesAsItWasSent() {
        assertEquals(note, WatchNote.decode(note.id, note.encode()))
        assertEquals(note.copy(isWhole = false), WatchNote.decode(note.id, note.copy(isWhole = false).encode()))
        assertEquals(note.copy(title = "", pages = emptyList()), WatchNote.decode(note.id, note.copy(title = "", pages = emptyList()).encode()))
    }

    @Test
    fun aTitleMayHaveAnythingInIt() {
        for (title in listOf("two\nlines", "a\ttab", "back\\slash \\n", "\r\n", " spaces ")) {
            assertEquals(title, WatchNote.decode(note.id, note.copy(title = title).encode())?.title)
        }
    }

    /** The two apps are updated apart. */
    @Test
    fun whatALaterVersionAddsIsPassedOver() {
        val later = note.encode().lines().joinToString("\n") { "$it\tsomething new" }
        assertEquals(note, WatchNote.decode(note.id, later))
        assertNull(WatchNote.decode(note.id, "2" + note.encode().drop(1)), "one that says it cannot be read by this version")
    }

    @Test
    fun whatIsDamagedIsNotANote() {
        for (text in listOf("", "1", "1\tx\t1\ttitle", note.encode().replace("1428", "wide"), note.encode().replace("2020", "0"))) {
            assertNull(WatchNote.decode(note.id, text), text)
        }
    }

    @Test
    fun aPlaceIsFoundAgainByItsPath() {
        for (place in listOf(WatchPlace.Note("n1"), WatchPlace.Page("n1", "p1"))) assertEquals(place, WatchPlace.parse(place.path))
        for (path in listOf("", "/notes", "/notes/", "/notes//p", "/notes/a/b/c", "/notes/..", "/notes/a/..", "/other/a")) {
            assertNull(WatchPlace.parse(path), path)
        }
    }
}
