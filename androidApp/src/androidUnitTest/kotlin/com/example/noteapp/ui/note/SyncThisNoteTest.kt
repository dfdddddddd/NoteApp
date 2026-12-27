package com.example.noteapp.ui.note

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.sync.FakeCloudProvider
import com.example.noteapp.sync.MapStorage
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.noteActionTag
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The open note's own menu syncs that note, with what was just written in it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1280dp-h800dp-mdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class SyncThisNoteTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val cloud = MapStorage()
    private val library = LibraryFixture(clouds = listOf(FakeCloudProvider(cloud)))

    @After
    fun tearDown() = library.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { library.idle(); condition() }

    @Test
    fun theOpenNoteIsSyncedFromItsMenuOnceSyncIsOn() {
        val note = library.note(1, "Physics")
        val other = library.note(2, "Maths")
        val editor = library.editor(note)
        compose.setContent { NoteEditorScreen(editor, onBack = {}) }
        waitFor { editor.state.value.pages.isNotEmpty() }
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.HISTORY)).assertExists()
        compose.onNodeWithTag(noteActionTag(NoteAction.SYNC)).assertDoesNotExist()
        compose.onNodeWithTag(noteActionTag(NoteAction.HISTORY)).performClick()

        library.settings.update { it.copy(sync = it.sync.copy(service = CloudService.GOOGLE_DRIVE)) }
        // The service looks at the settings when it is made, or signed in to.
        library.koin.get<com.example.noteapp.sync.SyncService>().request()
        waitFor { editor.canSync && cloud.runs.get() == 1 && !library.koin.get<com.example.noteapp.sync.SyncService>().status.value.running }
        editor.addPage(after = null)
        waitFor { editor.state.value.pages.size == 2 }
        val before = cloud.paths

        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.SYNC)).performClick()
        waitFor { compose.onNodeWithText("This note is up to date").let { runCatching { it.assertExists() }.isSuccess } }
        val sent = cloud.paths - before
        assertTrue(sent.any { note.value in it }, "the new page was not sent: $sent")
        assertTrue(sent.none { other.value in it })
    }
}
