package com.example.noteapp.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

class LibraryOwnerTest {
    private val files = FakeFileSystem()
    private val root = "/Documents/NoteApp".toPath()
    private val owner = LibraryOwner(files, root)
    private val installed = mutableSetOf(TEST, SIGNED)
    private fun other(me: String, usedBefore: Boolean = false) =
        owner.otherThan(me, usedBefore, listOf(TEST, SIGNED)) { if (it == TEST || it == SIGNED) it in installed else null }
    private fun someNotes() { files.createDirectories(root); files.write(root / "settings.json") { writeUtf8("{}") } }

    @Test
    fun theAppThatUsesItGoesAheadAndAnotherAsks() {
        owner.take(TEST)
        assertNull(other(TEST))
        assertEquals(TEST, other(SIGNED))
        // Having had it open once is no reason to go ahead while another has it.
        assertEquals(TEST, other(SIGNED, usedBefore = true))
        owner.take(SIGNED)
        assertNull(other(SIGNED))
        assertEquals(SIGNED, other(TEST, usedBefore = true))
    }

    @Test
    fun anAppThatWasRemovedIsNotAskedAbout() {
        owner.take(TEST)
        installed -= TEST
        assertNull(other(SIGNED))
    }

    @Test
    fun oneAndroidWillNotTellAboutIs() {
        owner.take("org.somebody.notes")
        assertEquals("org.somebody.notes", other(SIGNED))
    }

    /** Builds up to 0.9.10 use the folder and say nothing. */
    @Test
    fun aLibraryWithoutANameIsAskedAboutWhenAnOlderBuildIsThere() {
        someNotes()
        assertEquals(TEST, other(SIGNED))
        assertNull(other(TEST, usedBefore = true))
        installed -= TEST
        assertNull(other(SIGNED))
    }

    @Test
    fun anEmptyFolderIsAnybodys() = assertNull(other(SIGNED))

    private companion object {
        const val TEST = "com.example.noteapp.debug"
        const val SIGNED = "com.example.noteapp"
    }
}
