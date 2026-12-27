package com.example.noteapp.ui.library

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.LibraryShelf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The app was removed and installed again, or another one signed with another key finds the notes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class LibraryAfterReinstallTest {
    private fun LibraryFixture.waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (true) {
            idle()
            if (condition()) return
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    @Test
    fun theLibraryIsAsItWasLeft() {
        val first = LibraryFixture()
        val kept = File(first.directory.parentFile, first.directory.name + "-kept")
        val maths = first.folder("Maths")
        val (inside, thrown) = first.note(1, "Sums", maths) to first.note(2, "Thrown away")
        first.viewModel
        first.waitFor("the library") { first.viewModel.state.value.allNotes.size == 2 }
        first.viewModel.trash(first.repository.note(thrown)!!)
        val shelf = File(first.directory, LibraryShelf.FILE_NAME)
        first.waitFor("the trash to be written down") { shelf.exists() && "trashed" in shelf.readText() }
        // What is half written when it is looked at may be gone when it is copied.
        first.directory.copyRecursively(kept, onError = { file, reason -> if (file.name.endsWith(".tmp")) OnErrorAction.SKIP else throw reason })
        first.close()

        val second = LibraryFixture(directory = kept)
        try {
            second.viewModel
            second.waitFor("the library") { !second.viewModel.state.value.loading }
            val state = second.viewModel.state.value
            assertEquals(listOf("Maths"), state.allFolders.map { it.name })
            assertEquals(mapOf<NoteId, Any?>(inside to maths), state.allNotes.associate { it.id to it.folderId })
            assertEquals(1, state.trashCount)
            assertTrue(second.store.exists(thrown))
        } finally {
            second.close()
        }
    }
}
