package com.example.noteapp.core.format

import com.example.noteapp.core.common.NoteId
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/** On a real file system, where ".." means what it says and the in-memory one does not model it. */
class NoteMirrorRealFilesTest {

    @Test
    fun aTamperedRecordCannotReachOutsideTheLibraryFolder() = runBlocking {
        val base = Files.createTempDirectory("mirror-real").toFile().apply { deleteOnExit() }
        val library = java.io.File(base, "library").apply { mkdirs() }
        val outside = java.io.File(base, "outside.inknote").apply { writeText("not yours") }
        java.io.File(library, NoteMirror.STATE_FILE).writeText(
            """{"note000000000001":{"file":"../outside.inknote","modifiedAtMillis":1}}""",
        )
        val id = NoteId("note000000000001")
        val mirror = NoteMirror(
            FileSystem.SYSTEM, library.toOkioPath(),
            pack = { _, destination -> FileSystem.SYSTEM.write(destination) { writeUtf8("x") } },
            readManifest = { NoteManifest(noteId = it, title = "t", modifiedAtMillis = 5) },
        )
        mirror.sync(listOf(NoteMirror.Target(id, "Renamed", 100)))
        assertTrue(outside.exists(), "a rename deleted a file outside the folder")
        mirror.sync(emptyList())
        assertTrue(outside.exists(), "removing a copy deleted a file outside the folder")
        java.io.File(library, NoteMirror.STATE_FILE).writeText(
            """{"note000000000001":{"file":"../outside.inknote","modifiedAtMillis":1}}""",
        )
        NoteMirror.removeCopies(FileSystem.SYSTEM, library.toOkioPath())
        assertTrue(outside.exists(), "clearing a left folder deleted a file outside it")
    }
}
