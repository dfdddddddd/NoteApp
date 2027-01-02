package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.backup.BackupService
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.sync.FakeCloudProvider
import com.example.noteapp.sync.MapStorage
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1000dp")
class BackupSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private var status by mutableStateOf(BackupStatus())
    private val done = mutableListOf<String>()
    private val on = BackupStatus(service = CloudService.ONEDRIVE, user = CloudUser("1", "me@example.com"))

    private fun show() = compose.setContent {
        NoteAppTheme {
            Column {
                BackupSectionContent(status, listOf(CloudService.GOOGLE_DRIVE, CloudService.ONEDRIVE), { done += "in $it" }, { done += "now" }, { done += "notes" }, { done += "stop" })
            }
        }
    }

    @Test
    fun aPlaceIsChosenBySigningInToIt() {
        show()
        compose.onNodeWithTag(BACKUP_NOW_TAG).assertDoesNotExist()
        compose.onNodeWithTag(backupSignInTag(CloudService.ONEDRIVE)).performClick()
        assertEquals(listOf("in ONEDRIVE"), done)
        status = BackupStatus(signInTrouble = SyncTrouble.SamePlace)
        compose.onNodeWithText("Your notes are kept there already.", substring = true).assertExists()
    }

    @Test
    fun itSaysHowItIsGoingAndWhenItLastWentWell() {
        status = on
        show()
        compose.onNodeWithText("OneDrive · me@example.com").assertExists()
        fun says(text: String, last: String, now: BackupStatus) {
            status = now
            compose.onNodeWithTag(BACKUP_STATUS_TAG).assertTextEquals(text)
            compose.onNodeWithTag(BACKUP_LAST_TAG).assertTextContains(last, substring = true)
        }
        val good = on.copy(lastGoodMillis = System.currentTimeMillis())
        says("Copying…", "No complete copy yet", on.copy(running = true))
        says("All notes of this device are in the backup", "just now", good)
        says("1 note could not be copied. It will be tried again.", "just now", good.copy(trouble = SyncTrouble.SomeNotes(1)))
        says("All but 2 big files are there", "No complete copy yet", on.copy(waitingFiles = 2))
        says("2 locked notes are copied once you have typed the password", "just now", good.copy(lockedNotes = 2))
        compose.onNodeWithTag(BACKUP_NOW_TAG).performClick()
        compose.onNodeWithTag(BACKUP_NOTES_TAG).performClick()
        status = on.copy(trouble = SyncTrouble.SignIn)
        compose.onNodeWithTag(BACKUP_NOW_TAG).assertDoesNotExist()
        compose.onNodeWithTag(backupSignInTag(CloudService.ONEDRIVE)).performClick()
        assertEquals(listOf("now", "notes", "in ONEDRIVE"), done)
    }

    @Test
    fun stoppingIsAskedAboutFirst() {
        status = on
        show()
        compose.onNodeWithTag(BACKUP_STOP_TAG).performClick()
        assertEquals(emptyList(), done)
        compose.onNodeWithText("Stop").performClick()
        assertEquals(listOf("stop"), done)
    }

    @Test
    fun notesAreGotBackFromTheList() {
        val library = LibraryFixture(backups = listOf(FakeCloudProvider(MapStorage(), signedInAs = "second")))
        try {
            library.settings.load()
            library.settings.update { it.copy(sync = it.sync.copy(backup = CloudService.GOOGLE_DRIVE)) }
            val (gone, here, unwanted) = Triple(library.note(1, "Physics"), library.note(2, "Maths"), library.note(3, "Scribble"))
            val service: BackupService = library.koin.get()
            runBlocking { assertNotNull(service.request(all = true, byPerson = true)).join() }
            for (id in listOf(gone, unwanted)) { library.store.deleteNoteDirectory(id); library.repository.dropNote(id) }
            compose.setContent { NoteAppTheme { BackupNotesDialog(service) {} } }
            fun there(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
            fun said(text: String) = compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag(BACKUP_SAID_TAG).assertTextContains(text, substring = true) }.isSuccess }

            val kept = runBlocking { service.notes() }.associateBy { it.id }
            compose.waitUntil(10_000) { there(backupNoteTag(kept.getValue(gone))) }
            compose.onNodeWithText("Get back all 2 notes that are not here").assertExists()

            // One nobody wants any more.
            compose.onNodeWithTag(backupNoteTag(kept.getValue(unwanted))).performClick()
            compose.onNodeWithTag(BACKUP_FORGET_TAG).performClick()
            compose.onNodeWithText("Delete permanently").performClick()
            compose.waitUntil(10_000) { there(backupNoteTag(kept.getValue(gone))) && !there(backupNoteTag(kept.getValue(unwanted))) }

            // One that is still here stays as it is.
            compose.onNodeWithTag(backupNoteTag(kept.getValue(here))).performClick()
            compose.onNodeWithTag(BACKUP_FORGET_TAG).assertDoesNotExist()
            compose.onNodeWithTag(BACKUP_BRING_TAG).performClick()
            said("“Maths” is back in the library")
            assertEquals(1, library.repository.allNotes().count { it.title == "Maths (backup)" })
            assertEquals("Maths", library.repository.note(here)?.title)

            assertNull(library.repository.note(gone))
            compose.waitUntil(10_000) { there(BACKUP_BRING_ALL_TAG) }
            compose.onNodeWithTag(BACKUP_BRING_ALL_TAG).performClick()
            compose.onNodeWithText("Get back").performClick()
            said("1 note is back in the library")
            assertEquals("Physics", library.repository.note(gone)?.title)
        } finally {
            library.close()
        }
    }
}
