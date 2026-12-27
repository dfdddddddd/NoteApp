package com.example.noteapp.ui.note.canvas

import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.NoteEditorScreen
import kotlin.test.assertEquals
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The canvas for someone who cannot see it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageReaderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val library = LibraryFixture()
    @After fun close() = library.close()

    private fun talkBack(on: Boolean) = compose.runOnUiThread {
        shadowOf(compose.activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(on)
    }
    private val reader get() = compose.onNodeWithTag(PAGE_READER_TAG)
    private fun said() = reader.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
    private fun actions() = reader.fetchSemanticsNode().config[SemanticsActions.CustomActions]
    private fun hears(words: String) = compose.waitUntil(10_000) { library.idle(); compose.waitForIdle(); compose.mainClock.advanceTimeBy(500); said() == words }

    @Test
    fun thePageIsReadOutOnlyWhileSomethingReadsTheScreen() {
        val id = library.note(1, "Forces") { note ->
            note.document.addPage()
            note.document.addTextBox(note.state.pages()[0], RectPt(40f, 40f, 400f, 200f), initial = RichParagraph.of("The first law"))
        }
        val editor = library.editor(id)
        compose.setContent { NoteEditorScreen(editor, onBack = {}, showToolbar = false) }
        compose.waitUntil(10_000) { library.idle(); editor.state.value.pages.size == 2 }
        compose.waitForIdle()
        reader.assertDoesNotExist()

        talkBack(true)
        hears("Page 1 of 2\nThe first law")
        assertEquals(listOf("Next page"), actions().map { it.label })

        compose.runOnUiThread { actions().single().action() }
        hears("Page 2 of 2\nNothing to read on this page")
        assertEquals(listOf("Previous page"), actions().map { it.label })

        talkBack(false)
        compose.waitForIdle()
        reader.assertDoesNotExist()
    }

    @Test
    fun whatChangesOnThePageIsReadAsItIsNow() {
        talkBack(true)
        val page = CanvasInputFixture(pageCount = 1).layout.pages.first()
        var revision by mutableIntStateOf(0)
        var words = "One"
        compose.setContent { PageReader(page, 1, revision, { words }, {}) }
        hears("Page 1 of 1\nOne")
        words = "Two"
        revision = 1
        hears("Page 1 of 1\nTwo")
    }
}
