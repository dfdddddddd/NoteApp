package com.example.noteapp.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okio.buffer

/** Folders, files and there being only one of the app. */
class ComputerTest {
    private val home: File = Files.createTempDirectory("home").toFile()

    private fun linux(vararg environment: Pair<String, String>) = DesktopFolders(false, home, environment.toMap()::get, { error("Windows was asked") })

    @Test
    fun linuxKeepsThingsWhereItSays() {
        assertEquals(File(home, "Documents/NoteApp"), linux().library)
        assertEquals(File(home, ".local/share/noteapp"), linux().kept)
        assertEquals(File(home, ".cache/noteapp"), linux().cache)
        assertEquals(File("/data/noteapp"), linux("XDG_DATA_HOME" to "/data").kept)
        // The standard says that one which is not a whole path is to be passed over.
        assertEquals(File(home, ".cache/noteapp"), linux("XDG_CACHE_HOME" to "cache").cache)
    }

    @Test
    fun linuxDocumentsAreInTheLanguageOfTheDesktop() {
        val list = File(home, ".config/user-dirs.dirs").apply { parentFile.mkdirs() }
        list.writeText("# comment\nXDG_MUSIC_DIR=\"\$HOME/Hudba\"\nXDG_DOCUMENTS_DIR=\"\$HOME/Dokumenty\"\n")
        assertEquals(File(home, "Dokumenty/NoteApp"), linux().library)
        list.writeText("XDG_DOCUMENTS_DIR=\"/mnt/big/Docs\"\n")
        assertEquals(File("/mnt/big/Docs/NoteApp"), linux().library)
        // How a desktop says there is none: notes strewn over the home folder would be a poor answer.
        list.writeText("XDG_DOCUMENTS_DIR=\"\$HOME/\"\n")
        assertEquals(File(home, "Documents/NoteApp"), linux().library)
    }

    @Test
    fun windowsKeepsThingsWhereItSays() {
        val moved = File(home, "OneDrive/Dokumenty")
        val folders = DesktopFolders(true, home, mapOf("APPDATA" to "$home/R", "LOCALAPPDATA" to "$home/L")::get, { moved })
        assertEquals(File(moved, "NoteApp"), folders.library)
        assertEquals(File(home, "R/NoteApp"), folders.kept)
        assertEquals(File(home, "L/NoteApp/Cache"), folders.cache)
    }

    @Test
    fun aFileInAFolderNeverReplacesAnother() {
        val folder = File(home, "out")
        val sink = PlainFolderSink(folder)
        for (text in listOf("one", "two", "three")) assertNotNull(sink.create("Notes.v2.pdf", "application/pdf")).buffer().use { it.writeUtf8(text) }
        assertEquals(mapOf("Notes.v2.pdf" to "one", "Notes.v2 (2).pdf" to "two", "Notes.v2 (3).pdf" to "three"), folder.listFiles()!!.associate { it.name to it.readText() })
    }

    @Test
    fun anEndingIsKnownForEveryKindOfFileThatIsAskedFor() {
        assertEquals(listOf("pdf"), endingsOf(listOf("application/pdf")))
        assertEquals(listOf("xlsx", "xltx", "xlsm"), endingsOf(com.example.noteapp.ui.note.office.OfficeTypes.SHEETS))
        assertTrue("jpeg" in endingsOf(listOf("image/*")))
        assertEquals(emptyList(), endingsOf(listOf("*/*")), "any file")
    }

    @Test
    fun theSecondOneHandsItsFileToTheFirst() = runBlocking {
        val folder = File(home, "running")
        val note = File(home, "a.inknote").apply { writeText("x") }
        val first = OnlyOne(folder)
        assertTrue(first.begin(null))
        assertFalse(OnlyOne(folder).begin(note))
        assertFalse(OnlyOne(folder).begin(null))
        val told = mutableListOf<File?>()
        withTimeoutOrNull(1_000) { first.others { told += it } }
        assertEquals(setOf(note, null), told.toSet())
        assertEquals(2, told.size, "each is told of once")
    }

    @Test
    fun whateverWasLeftByAnEarlierRunIsForgotten() = runBlocking {
        val folder = File(home, "running2").apply { mkdirs() }
        File(folder, "1.request").writeText("/gone")
        val first = OnlyOne(folder)
        assertTrue(first.begin(null))
        var told = 0
        withTimeoutOrNull(300) { first.others { told++ } }
        assertEquals(0, told)
    }
}
