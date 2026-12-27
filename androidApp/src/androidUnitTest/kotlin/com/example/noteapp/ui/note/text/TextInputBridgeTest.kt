package com.example.noteapp.ui.note.text

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.text.TextRange
import com.example.noteapp.ui.note.canvas.TestClock
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The soft keyboard's connection to the canvas.
 *
 * ## What this can and cannot establish
 *
 * Robolectric gives a real [InputConnection] and a real [View], so every method the input method
 * framework calls can be driven here, and the accounting those methods do - which is where the
 * "autocorrect ate my sentence" class of bug lives - is checked.
 *
 * What it cannot establish is the *sequence* a real keyboard uses. Gesture typing is undocumented,
 * every vendor's IME differs, and whether Samsung's keyboard composes a whole word or commits each
 * letter is something only a device will say. So these tests cover the contract; the behaviour
 * remains unverified, and the known-issues list says so.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TextInputBridgeTest {

    private class Fixture {
        val clock = TestClock()
        private val store = NoteStore(
            FakeFileSystem().apply {
                allowDeletingOpenFiles = true
                allowClobberingEmptyDirectories = true
            },
            "/library".toPath(),
            clock,
            random = kotlin.random.Random(3),
        )
        val note = store.create(
            noteId = NoteId("note000000000011"),
            actor = ActorId("actorAAAAAAA"),
            title = "Typing",
        )
        val block = note.document.addTextBlock(note.state.firstPage()!!)
        val editor = TextEditor(note.document, block, clock)
        val view: View = Robolectric.buildActivity(Activity::class.java).setup().get()
            .let { View(it) }
        val bridge = TextInputBridge(view = view, editorProvider = { editor })
        val connection: InputConnection = bridge.createConnection()

        val texts: List<String> get() = note.state.richParagraphsOf(block).map { it.text }

        fun given(vararg lines: String) {
            val ids = note.state.paragraphIdsOf(block)
            note.document.setParagraph(ids.first(), RichParagraph(lines.first()))
            for (line in lines.drop(1)) {
                note.document.addParagraph(block, RichParagraph(line))
            }
        }
    }

    @Test
    fun committedTextGoesIntoTheDocument() {
        val f = Fixture()
        f.connection.commitText("hello", 1)
        assertEquals(listOf("hello"), f.texts)
    }

    @Test
    fun composingTextIsVisibleBeforeItIsCommitted() {
        // Held outside the document it could not be drawn, and a crash mid-word would lose it.
        val f = Fixture()
        f.connection.setComposingText("hel", 1)
        assertEquals(listOf("hel"), f.texts)
        assertEquals(
            TextRange(TextPosition(0, 0), TextPosition(0, 3)),
            f.editor.composingRange,
        )
    }

    @Test
    fun aSecondCompositionReplacesTheFirst() {
        // The classic bug: the editor's idea of the composing region drifting from the keyboard's.
        val f = Fixture()
        f.connection.setComposingText("hel", 1)
        f.connection.setComposingText("hello", 1)
        assertEquals(listOf("hello"), f.texts)
    }

    @Test
    fun committingAfterComposingReplacesRatherThanAppends() {
        val f = Fixture()
        f.connection.setComposingText("hel", 1)
        f.connection.commitText("hello", 1)
        assertEquals(listOf("hello"), f.texts)
        assertNull(f.editor.composingRange)
    }

    @Test
    fun finishingComposingLeavesTheTextAlone() {
        val f = Fixture()
        f.connection.setComposingText("word", 1)
        f.connection.finishComposingText()
        assertEquals(listOf("word"), f.texts)
        assertNull(f.editor.composingRange)
    }

    @Test
    fun theKeyboardCanReadTheTextAroundTheCaret() {
        // What prediction and autocorrect ask for. Getting the two sides the wrong way round is
        // how a keyboard ends up correcting the word after the one being typed.
        val f = Fixture()
        f.given("hello world")
        f.editor.moveTo(TextPosition(0, 5))
        assertEquals("hello", f.connection.getTextBeforeCursor(20, 0))
        assertEquals(" world", f.connection.getTextAfterCursor(20, 0))
    }

    @Test
    fun readingAroundTheCaretIsBoundedByWhatWasAsked() {
        val f = Fixture()
        f.given("hello world")
        f.editor.moveTo(TextPosition(0, 5))
        assertEquals("llo", f.connection.getTextBeforeCursor(3, 0))
        assertEquals(" wo", f.connection.getTextAfterCursor(3, 0))
    }

    @Test
    fun theTextAroundTheCaretSpansParagraphs() {
        // The connection sees one string with newlines; the document has separate objects.
        val f = Fixture()
        f.given("one", "two")
        f.editor.moveTo(TextPosition(1, 0))
        assertEquals("one\n", f.connection.getTextBeforeCursor(10, 0))
        assertEquals("two", f.connection.getTextAfterCursor(10, 0))
    }

    @Test
    fun theSelectedTextIsReportedForTheKeyboardsOwnMenu() {
        val f = Fixture()
        f.given("hello world")
        f.editor.select(TextRange(TextPosition(0, 0), TextPosition(0, 5)))
        assertEquals("hello", f.connection.getSelectedText(0))
    }

    @Test
    fun nothingSelectedReportsNothing() {
        val f = Fixture()
        f.given("hello")
        assertNull(f.connection.getSelectedText(0))
    }

    @Test
    fun deletingAroundTheCaretRemovesWhatWasAsked() {
        val f = Fixture()
        f.given("hello world")
        f.editor.moveTo(TextPosition(0, 5))
        // Two before the caret removes "lo"; three after removes " wo".
        f.connection.deleteSurroundingText(2, 3)
        assertEquals(listOf("helrld"), f.texts)
    }

    @Test
    fun deletingByCodePointsIsTheSameOperation() {
        // The editor already moves by grapheme cluster, which is a stronger guarantee.
        val f = Fixture()
        f.given("hello")
        f.editor.moveTo(TextPosition(0, 5))
        f.connection.deleteSurroundingTextInCodePoints(2, 0)
        assertEquals(listOf("hel"), f.texts)
    }

    @Test
    fun theKeyboardCanMoveTheCaret() {
        val f = Fixture()
        f.given("hello world")
        f.connection.setSelection(6, 11)
        assertEquals(TextPosition(0, 6), f.editor.selection.start)
        assertEquals(TextPosition(0, 11), f.editor.selection.end)
    }

    @Test
    fun aCaretPositionBeyondTheTextIsClampedRatherThanThrowing() {
        val f = Fixture()
        f.given("hi")
        f.connection.setSelection(900, 900)
        assertEquals(TextPosition(0, 2), f.editor.caret)
    }

    @Test
    fun backspaceArrivingAsAKeyEventStillDeletes() {
        // Some keyboards send it as a key event rather than as a deletion, and a bridge that only
        // handled the deletion would make Backspace do nothing on those.
        val f = Fixture()
        f.given("hello")
        f.editor.moveTo(TextPosition(0, 5))
        f.connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals(listOf("hell"), f.texts)
    }

    @Test
    fun returnArrivingAsAKeyEventMakesAParagraph() {
        val f = Fixture()
        f.given("hello")
        f.editor.moveTo(TextPosition(0, 5))
        f.connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        assertEquals(listOf("hello", ""), f.texts)
    }

    @Test
    fun aKeyUpIsNotActedOnTwice() {
        val f = Fixture()
        f.given("hello")
        f.editor.moveTo(TextPosition(0, 5))
        f.connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        assertEquals(listOf("hello"), f.texts)
    }

    @Test
    fun theEditorInfoSaysItIsMultiLineTextWithNoActionKey() {
        // Return makes a paragraph, so an action key would be a second, hidden way to do
        // something different.
        val f = Fixture()
        val info = EditorInfo()
        f.bridge.populate(info)
        assertTrue(info.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0)
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0)
    }

    @Test
    fun theEditorInfoCarriesTheCurrentSelection() {
        val f = Fixture()
        f.given("hello world")
        f.editor.select(TextRange(TextPosition(0, 2), TextPosition(0, 6)))
        val info = EditorInfo()
        f.bridge.populate(info)
        assertEquals(2, info.initialSelStart)
        assertEquals(6, info.initialSelEnd)
    }

    @Test
    fun flatOffsetsAndPositionsAreInverses() {
        // The whole mapping between the connection's one string and the document's objects.
        val f = Fixture()
        f.given("one", "two", "three")
        for (paragraph in 0..2) {
            val length = f.editor.paragraphs[paragraph].length
            for (offset in 0..length) {
                val position = TextPosition(paragraph, offset)
                val flat = TextInputBridge.flatOffsetOf(f.editor, position)
                assertEquals(
                    position,
                    TextInputBridge.positionOf(f.editor, flat),
                    "round trip failed at $position (flat $flat)",
                )
            }
        }
    }

    @Test
    fun theFlatTextIsTheParagraphsJoinedByNewlines() {
        val f = Fixture()
        f.given("one", "two")
        assertEquals("one\ntwo", TextInputBridge.flatText(f.editor))
    }

    /** What a keyboard does when the caret comes to rest on a word it might correct. */
    @Test
    fun aWordMarkedForCorrectionIsNotReplacedByTheNextSpace() {
        val f = Fixture()
        f.given("one two")
        f.connection.setSelection(7, 7)
        f.connection.setComposingRegion(4, 7)
        assertEquals(TextRange.collapsed(TextPosition(0, 7)), f.editor.selection, "the word was selected")

        f.connection.finishComposingText()
        f.connection.commitText(" ", 1)

        assertEquals(listOf("one two "), f.texts)
    }

    @Test
    fun aWordMarkedForCorrectionIsWhatTheCorrectionReplaces() {
        val f = Fixture()
        f.given("one teh three")
        f.connection.setSelection(7, 7)
        f.connection.setComposingRegion(4, 7)
        f.connection.commitText("the", 1)
        assertEquals(listOf("one the three"), f.texts)
    }

    @Test
    fun deletingAnEmojiLeavesTheLetterBeforeIt() {
        val f = Fixture()
        f.given("ab\uD83D\uDE00")
        f.connection.setSelection(4, 4)
        f.connection.deleteSurroundingText(2, 0)
        assertEquals(listOf("ab"), f.texts)
    }

    @Test
    fun deletingHalfAnEmojiTakesAllOfIt() {
        val f = Fixture()
        f.given("ab\uD83D\uDE00c")
        f.connection.setSelection(4, 4)
        f.connection.deleteSurroundingText(1, 0)
        assertEquals(listOf("abc"), f.texts)
    }

    @Test
    fun deletingOneCodePointTakesOneEmoji() {
        val f = Fixture()
        f.given("a\uD83D\uDE00\uD83D\uDE00")
        f.connection.setSelection(5, 5)
        f.connection.deleteSurroundingTextInCodePoints(1, 0)
        assertEquals(listOf("a\uD83D\uDE00"), f.texts)
    }

    @Test
    fun deletingAroundASelectionLeavesTheSelection() {
        val f = Fixture()
        f.given("one two three")
        f.connection.setSelection(4, 7)
        f.connection.deleteSurroundingText(4, 6)
        assertEquals(listOf("two"), f.texts)
        assertEquals(TextRange(TextPosition(0, 0), TextPosition(0, 3)), f.editor.selection)
    }

    @Test
    fun deletingBackPastTheStartOfALineJoinsItToTheOneAbove() {
        val f = Fixture()
        f.given("one", "two")
        f.connection.setSelection(4, 4)
        f.connection.deleteSurroundingText(1, 0)
        assertEquals(listOf("onetwo"), f.texts)
        assertEquals(TextRange.collapsed(TextPosition(0, 3)), f.editor.selection)
    }
}
