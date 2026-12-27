package com.example.noteapp.ui.compose

import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.ui.note.canvas.TestClock
import com.example.noteapp.ui.note.text.TextInputAnchor
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Getting the keyboard back after it has been dismissed.
 *
 * ## The bug this exists for
 *
 * Reported from a device: once Samsung's keyboard went away - the back gesture, or its own hide
 * key - the only way back was to turn the text tool off and on again. Nothing was broken: a
 * dismissed keyboard leaves this view focused and the session still editing, and Android offers no
 * callback that says "the keyboard went away". Everything on this side looked exactly as it had
 * when the keyboard was up, so nothing asked for it again.
 *
 * A tap in the text is the signal, which is what the user asked for and the right answer anyway:
 * asking on every caret movement would mean asking on every letter typed, and asking on a timer
 * would fight a user who wanted it gone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class KeyboardRequestTest {

    @get:Rule
    val compose = createComposeRule()

    private fun editor(): TextEditor {
        val clock = TestClock()
        val store = NoteStore(
            FakeFileSystem().apply {
                allowDeletingOpenFiles = true
                allowClobberingEmptyDirectories = true
            },
            "/library".toPath(),
            clock,
            random = kotlin.random.Random(11),
        )
        val note = store.create(
            noteId = NoteId("note000000000017"),
            actor = ActorId("actorAAAAAAA"),
            title = "Keyboard",
        )
        val block = note.document.addTextBlock(note.state.firstPage()!!)
        return TextEditor(note.document, block, clock)
    }

    private val softInputVisible: Boolean
        get() = Shadows.shadowOf(
            RuntimeEnvironment.getApplication().getSystemService(InputMethodManager::class.java),
        ).isSoftInputVisible

    @Test
    fun aTapAsksForTheKeyboardAgainAfterItWasDismissed() {
        val editor = editor()
        var request by mutableIntStateOf(0)

        compose.setContent {
            TextInputAnchor(
                editorProvider = { editor },
                editing = true,
                selectionRevision = 0,
                keyboardRequest = request,
                onDone = {},
                onKey = { false },
            )
        }
        compose.waitForIdle()
        assertTrue(softInputVisible, "entering a frame should bring the keyboard up")

        // The user dismisses it - the back gesture, or the keyboard's own hide key. Nothing on
        // this side is told; there is no callback for it.
        RuntimeEnvironment.getApplication()
            .getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(null, 0)
        assertFalse(softInputVisible)

        // A tap in the text: the caret moves, which bumps this.
        request += 1
        compose.waitForIdle()

        assertTrue(softInputVisible, "a tap in the text should bring the keyboard back")
    }

    /** And a tap while nothing is being edited does not summon it. */
    @Test
    fun aTapWithNothingBeingEditedDoesNotRaiseTheKeyboard() {
        val editor = editor()
        var request by mutableIntStateOf(0)

        compose.setContent {
            TextInputAnchor(
                editorProvider = { editor },
                editing = false,
                selectionRevision = 0,
                keyboardRequest = request,
                onDone = {},
                onKey = { false },
            )
        }
        compose.waitForIdle()
        request += 1
        compose.waitForIdle()

        assertFalse(softInputVisible, "the keyboard should stay down when there is no caret")
    }
}
