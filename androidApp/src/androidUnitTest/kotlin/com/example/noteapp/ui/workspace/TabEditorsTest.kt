package com.example.noteapp.ui.workspace

import androidx.lifecycle.ViewModel
import com.example.noteapp.core.workspace.TabId
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * One editor per tab, and - the part that matters - disposed when its tab goes.
 *
 * Disposal is not a memory nicety here. An editor's teardown is what releases the note through
 * `NoteSessions`, and releasing is what writes the snapshot that keeps the next open fast. A tab
 * closed without it would hold a note open for the life of the process and leave its journal
 * uncompacted.
 *
 * Tested against a trivial view model rather than the real editor, which is why [TabEditors] takes
 * its type as a parameter: what is under test is the lifecycle bookkeeping, and the editor would
 * drag the whole Koin graph in with it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TabEditorsTest {

    private class FakeEditor : ViewModel() {
        var cleared = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private var created = 0

    private fun editors(maxLive: Int = 4) =
        TabEditors(FakeEditor::class, maxLive) { created += 1; FakeEditor() }

    private fun tab(n: Int) = TabId("tab$n")

    @Test
    fun oneEditorPerTabAndTheSameOneEachTimeItIsAskedFor() {
        val editors = editors()
        val first = editors.editorFor(tab(1))
        val second = editors.editorFor(tab(2))

        assertSame(first, editors.editorFor(tab(1)))
        assertEquals(2, created)
        assertFalse(first === second)
        assertEquals(2, editors.liveCount)
    }

    @Test
    fun anEditorIsClearedWhenItsTabCloses() {
        val editors = editors()
        val editor = editors.editorFor(tab(1))
        editors.editorFor(tab(2))

        editors.retain(open = setOf(tab(2)), visible = setOf(tab(2)))

        assertTrue(editor.cleared, "closing a tab must release its note")
        assertEquals(1, editors.liveCount)
    }

    @Test
    fun aBackgroundTabKeepsItsEditorSoSwitchingBackIsInstant() {
        val editors = editors()
        val first = editors.editorFor(tab(1))
        editors.editorFor(tab(2))

        // Both tabs are still open; only the second is on screen.
        editors.retain(open = setOf(tab(1), tab(2)), visible = setOf(tab(2)))

        assertFalse(first.cleared, "a background tab should not have been re-read from disk")
        assertSame(first, editors.editorFor(tab(1)))
    }

    /**
     * Each live editor holds a note open, so the number of them has to be bounded.
     *
     * Trimming happens in [TabEditors.retain] rather than on creation, because creation runs
     * pane by pane during composition - before this class can know which tabs the frame will
     * show - and trimming then could dispose the editor the next pane is about to draw with.
     */
    @Test
    fun theLeastRecentlyUsedEditorsAreDisposedPastTheLimit() {
        val editors = editors(maxLive = 2)
        val first = editors.editorFor(tab(1))
        val second = editors.editorFor(tab(2))
        val third = editors.editorFor(tab(3))
        assertEquals(3, editors.liveCount, "creation itself must not evict anything")

        editors.retain(open = setOf(tab(1), tab(2), tab(3)), visible = setOf(tab(3)))

        assertTrue(first.cleared, "the least recently used editor should have gone")
        assertFalse(second.cleared)
        assertFalse(third.cleared)
        assertEquals(2, editors.liveCount)
    }

    @Test
    fun usingAnEditorMakesItRecentAgain() {
        val editors = editors(maxLive = 2)
        val first = editors.editorFor(tab(1))
        val second = editors.editorFor(tab(2))
        editors.editorFor(tab(1))
        val third = editors.editorFor(tab(3))

        editors.retain(open = setOf(tab(1), tab(2), tab(3)), visible = setOf(tab(3)))

        assertFalse(first.cleared, "the editor just used should not be the victim")
        assertTrue(second.cleared)
        assertFalse(third.cleared)
    }

    /** Four panes with a limit of two must not evict the thing being drawn. */
    @Test
    fun aVisibleTabKeepsItsEditorWhateverTheLimitSays() {
        val editors = editors(maxLive = 2)
        val one = editors.editorFor(tab(1))
        val two = editors.editorFor(tab(2))
        val three = editors.editorFor(tab(3))
        val four = editors.editorFor(tab(4))

        editors.retain(
            open = setOf(tab(1), tab(2), tab(3), tab(4)),
            visible = setOf(tab(1), tab(2), tab(3), tab(4)),
        )

        for ((index, editor) in listOf(one, two, three, four).withIndex()) {
            assertFalse(editor.cleared, "pane ${index + 1} lost the editor it is drawing")
        }
    }

    @Test
    fun disposingEverythingClearsEveryEditor() {
        val editors = editors()
        val first = editors.editorFor(tab(1))
        val second = editors.editorFor(tab(2))

        editors.disposeAll()

        assertTrue(first.cleared)
        assertTrue(second.cleared)
        assertEquals(0, editors.liveCount)
    }
}
