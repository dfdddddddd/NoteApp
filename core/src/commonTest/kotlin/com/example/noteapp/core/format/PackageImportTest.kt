package com.example.noteapp.core.format

import com.example.noteapp.core.common.NoteId
import kotlin.test.Test
import kotlin.test.assertEquals

class PackageImportTest {
    private fun manifest(at: Long) = NoteManifest(noteId = NoteId("note000000000001"), modifiedAtMillis = at)

    @Test fun aNoteTheLibraryDoesNotHaveIsAdded() =
        assertEquals(PackageImport.AddAsItIs, PackageImport.decide(manifest(5), null, false))

    @Test fun theLibrarysOwnCopyOfANoteOpensTheNote() =
        assertEquals(PackageImport.OpenExisting, PackageImport.decide(manifest(100), manifest(100), false))

    @Test fun anOlderFileOfANoteOpensTheNoteAsItIsNow() =
        assertEquals(PackageImport.OpenExisting, PackageImport.decide(manifest(50), manifest(100), false))

    @Test fun aNewerFileIsKeptAsASeparateNoteSoNoEditIsLost() =
        assertEquals(PackageImport.AddAsCopy, PackageImport.decide(manifest(200), manifest(100), false))

    @Test fun aFileOfATrashedNoteComesBackAsItsOwnNote() =
        assertEquals(PackageImport.AddAsCopy, PackageImport.decide(manifest(100), manifest(100), true))
}
