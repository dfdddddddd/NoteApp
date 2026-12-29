package com.example.noteapp.core.text

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.RecordingSink
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.testDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The editing session: what each key does.
 *
 * These are the behaviours a user feels directly, and the ones a text editor is judged on - where
 * the caret ends up, how far one press of undo goes, whether typing over a selection works. Every
 * one of them is a decision over the paragraph list and so is testable without a keyboard.
 */
class TextEditorTest {

    private class Fixture {
        val sink = RecordingSink()
        val clock = FakeClock()
        val document: NoteDocument
        val block: ObjectId
        val editor: TextEditor
        var changes = 0

        init {
            val (doc, _, _) = testDocument(sink = sink, clock = clock)
            document = doc
            document.initialiseNewNote("Note")
            block = document.addTextBlock(document.state.firstPage()!!)
            editor = TextEditor(document, block, clock) { changes += 1 }
        }

        val texts: List<String> get() = document.state.richParagraphsOf(block).map { it.text }

        val paragraphs: List<RichParagraph> get() = document.state.richParagraphsOf(block)

        fun given(vararg lines: String) {
            val ids = document.state.paragraphIdsOf(block)
            document.setParagraph(ids.first(), RichParagraph(lines.first()))
            for (line in lines.drop(1)) {
                document.addParagraph(block, RichParagraph(line))
            }
            editor.moveTo(TextPosition(0, 0))
        }

        fun at(paragraph: Int, offset: Int) = editor.moveTo(TextPosition(paragraph, offset))

        fun selecting(from: TextPosition, to: TextPosition) =
            editor.select(TextRange(from, to))

        /** Types without a pause, so the keystrokes coalesce as real typing would. */
        fun type(text: String) {
            for (char in text) {
                editor.insert(char.toString())
                clock.advance(50)
            }
        }
    }

    private fun fixture() = Fixture()

    @Test
    fun typingPutsCharactersInAndMovesTheCaret() {
        val f = fixture()
        f.type("hello")
        assertEquals(listOf("hello"), f.texts)
        assertEquals(TextPosition(0, 5), f.editor.caret)
    }

    @Test
    fun typingASentenceIsOneUndoStep() {
        val f = fixture()
        val depth = f.document.undoManager.undoDepth
        f.type("hello there")
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
        f.document.undo()
        assertEquals(listOf(""), f.texts)
    }

    @Test
    fun aPauseStartsANewUndoStep() {
        val f = fixture()
        f.type("hello")
        val depth = f.document.undoManager.undoDepth
        f.clock.advance(TextEditor.BURST_IDLE_MILLIS + 1)
        f.type("!")
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
        f.document.undo()
        assertEquals(listOf("hello"), f.texts)
    }

    @Test
    fun movingTheCaretStartsANewUndoStep() {
        val f = fixture()
        f.type("hello")
        f.at(0, 0)
        val depth = f.document.undoManager.undoDepth
        f.type("X")
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
    }

    @Test
    fun everyKeystrokeIsCommittedEvenThoughUndoGroupsThem() {
        // Durability is per transaction; coalescing is only about undo.
        val f = fixture()
        val before = f.sink.transactions.size
        f.type("abcde")
        assertEquals(5, f.sink.transactions.size - before)
    }

    @Test
    fun typingOverASelectionReplacesItInOneUndoStep() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        val depth = f.document.undoManager.undoDepth

        f.editor.insert("goodbye")
        assertEquals(listOf("goodbye world"), f.texts)
        assertEquals(depth + 1, f.document.undoManager.undoDepth)

        f.document.undo()
        assertEquals(listOf("hello world"), f.texts)
    }

    @Test
    fun backspaceRemovesOneClusterNotOneCodeUnit() {
        val f = fixture()
        f.given("a😀")
        f.at(0, 3)
        f.editor.backspace()
        assertEquals(listOf("a"), f.texts)
    }

    @Test
    fun backspaceAtTheStartOfAParagraphJoinsItToThePrevious() {
        val f = fixture()
        f.given("hello", "world")
        f.at(1, 0)
        f.editor.backspace()
        assertEquals(listOf("helloworld"), f.texts)
        assertEquals(TextPosition(0, 5), f.editor.caret)
    }

    @Test
    fun backspaceInTheFirstParagraphAtOffsetZeroDoesNothing() {
        val f = fixture()
        f.given("hello")
        f.at(0, 0)
        f.editor.backspace()
        assertEquals(listOf("hello"), f.texts)
    }

    @Test
    fun deleteAtTheEndOfAParagraphPullsTheNextOneUp() {
        val f = fixture()
        f.given("hello", "world")
        f.at(0, 5)
        f.editor.deleteForward()
        assertEquals(listOf("helloworld"), f.texts)
        assertEquals(TextPosition(0, 5), f.editor.caret)
    }

    @Test
    fun deletingAWordBackwardsTakesTheWholeWord() {
        val f = fixture()
        f.given("alpha beta gamma")
        f.at(0, 16)
        f.editor.deleteWordBackward()
        assertEquals(listOf("alpha beta "), f.texts)
    }

    @Test
    fun deletingAWordForwardsTakesTheWholeWord() {
        val f = fixture()
        f.given("alpha beta gamma")
        f.at(0, 0)
        f.editor.deleteWordForward()
        assertEquals(listOf("beta gamma"), f.texts)
    }

    @Test
    fun deletingASelectionAcrossParagraphsJoinsWhatIsLeft() {
        val f = fixture()
        f.given("alpha", "beta", "gamma")
        f.selecting(TextPosition(0, 2), TextPosition(2, 3))
        f.editor.deleteSelection()
        assertEquals(listOf("alma"), f.texts)
        assertEquals(TextPosition(0, 2), f.editor.caret)
    }

    @Test
    fun deletingACrossParagraphSelectionWritesOnlyWhatItTouches() {
        // A selection over three paragraphs out of fifty must not rewrite fifty objects. The
        // assertion is on the objects touched rather than the operation count, because rewriting
        // one paragraph writes its text, its runs and its style.
        val f = fixture()
        f.given(*Array(50) { "paragraph $it" })
        f.selecting(TextPosition(10, 2), TextPosition(12, 3))
        val before = f.sink.operations.size
        f.editor.deleteSelection()
        val touched = f.sink.operations.drop(before)
            .map { (it as com.example.noteapp.core.oplog.Operation.SetField).target }
            .distinct()
        assertEquals(3, touched.size)
        assertEquals(48, f.texts.size)
    }

    @Test
    fun returnSplitsTheParagraphAtTheCaret() {
        val f = fixture()
        f.given("hello world")
        f.at(0, 5)
        f.editor.splitParagraph()
        assertEquals(listOf("hello", " world"), f.texts)
        assertEquals(TextPosition(1, 0), f.editor.caret)
    }

    @Test
    fun returnOverASelectionIsOneUndoStep() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 5), TextPosition(0, 6))
        val depth = f.document.undoManager.undoDepth
        f.editor.splitParagraph()
        assertEquals(listOf("hello", "world"), f.texts)
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
        f.document.undo()
        assertEquals(listOf("hello world"), f.texts)
    }

    @Test
    fun aNewlineInInsertedTextBecomesARealParagraphBreak() {
        // A paragraph is an object, so a stored newline would make a line no style could address.
        val f = fixture()
        f.editor.insert("one\ntwo\nthree")
        assertEquals(listOf("one", "two", "three"), f.texts)
        assertEquals(TextPosition(2, 5), f.editor.caret)
    }

    @Test
    fun theSecondHalfOfAnInterruptedSentenceIsNotStranded() {
        val f = fixture()
        f.given("hello world")
        f.at(0, 6)
        f.editor.insert("there\nand ")
        assertEquals(listOf("hello there", "and world"), f.texts)
    }

    // --- character formatting ---

    @Test
    fun boldAppliesToTheSelection() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        assertEquals(
            listOf(StyleRun(0, 5, CharacterStyle(bold = true))),
            f.paragraphs[0].runs,
        )
        assertTrue(f.editor.isBold)
    }

    @Test
    fun boldOnAPartlyBoldSelectionMakesItAllBold() {
        // Alternating per character is what a naive toggle does, and is never what is wanted.
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        f.selecting(TextPosition(0, 0), TextPosition(0, 11))
        f.editor.toggleBold()
        assertEquals(
            listOf(StyleRun(0, 11, CharacterStyle(bold = true))),
            f.paragraphs[0].runs,
        )
    }

    @Test
    fun boldAgainOnAFullyBoldSelectionTurnsItOffAndLeavesNoLitter() {
        // Storing bold = false here would leave a run behind that no longer follows the body
        // style. On body text, "off" means "no override".
        val f = fixture()
        f.given("hello")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        f.editor.toggleBold()
        assertFalse(f.editor.isBold)
        assertTrue(f.paragraphs[0].runs.isEmpty())
    }

    @Test
    fun boldOffInsideAHeadingIsStoredExplicitly() {
        // A heading is bold by its role, so the only way to say "not this word" is an override.
        val f = fixture()
        f.given("Chapter one")
        f.editor.selectAll()
        f.editor.setRole(StyleRole.HEADING_1)
        f.selecting(TextPosition(0, 0), TextPosition(0, 7))
        assertTrue(f.editor.isBold)
        f.editor.toggleBold()
        assertFalse(f.editor.isBold)
        assertEquals(
            listOf(StyleRun(0, 7, CharacterStyle(bold = false))),
            f.paragraphs[0].runs,
        )
        assertFalse(f.paragraphs[0].resolvedStyleAt(0).bold)
        assertTrue(f.paragraphs[0].resolvedStyleAt(8).bold)
    }

    @Test
    fun boldWithNothingSelectedAppliesToWhatIsTypedNext() {
        // Pressing bold and then typing has to produce bold text, or the button appears broken.
        val f = fixture()
        f.editor.toggleBold()
        assertTrue(f.editor.isBold)
        f.type("bold")
        assertEquals(
            listOf(StyleRun(0, 4, CharacterStyle(bold = true))),
            f.paragraphs[0].runs,
        )
    }

    @Test
    fun aPendingStyleIsForgottenWhenTheCaretMoves() {
        // One that survived a click would format somewhere the user never asked for.
        val f = fixture()
        f.given("hello")
        f.editor.toggleBold()
        f.at(0, 2)
        assertFalse(f.editor.isBold)
        f.type("X")
        assertTrue(f.paragraphs[0].runs.isEmpty())
    }

    @Test
    fun formattingSpansEveryParagraphOfTheSelection() {
        val f = fixture()
        f.given("alpha", "beta", "gamma")
        f.selecting(TextPosition(0, 2), TextPosition(2, 3))
        f.editor.toggleItalic()
        assertEquals(listOf(StyleRun(2, 5, CharacterStyle(italic = true))), f.paragraphs[0].runs)
        assertEquals(listOf(StyleRun(0, 4, CharacterStyle(italic = true))), f.paragraphs[1].runs)
        assertEquals(listOf(StyleRun(0, 3, CharacterStyle(italic = true))), f.paragraphs[2].runs)
    }

    @Test
    fun formattingASentenceAcrossParagraphsIsOneUndoStep() {
        val f = fixture()
        f.given("alpha", "beta")
        f.selecting(TextPosition(0, 0), TextPosition(1, 4))
        val depth = f.document.undoManager.undoDepth
        f.editor.toggleUnderline()
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
    }

    @Test
    fun clearingFormattingStripsEveryOverride() {
        val f = fixture()
        f.given("hello")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        f.editor.toggleItalic()
        f.editor.clearCharacterStyle()
        assertTrue(f.paragraphs[0].runs.isEmpty())
    }

    @Test
    fun aColourIsAppliedRatherThanToggled() {
        val f = fixture()
        f.given("hello")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        val red = com.example.noteapp.core.doc.ArgbColor.of(0xFF, 0xD0, 0x20, 0x20)
        f.editor.applyCharacterStyle(CharacterStyle(color = red))
        assertEquals(red, f.paragraphs[0].runs.single().style.color)
    }

    @Test
    fun theToolbarCanTellWhatTheCaretIsIn() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        f.at(0, 3)
        assertTrue(f.editor.isBold)
        f.at(0, 9)
        assertFalse(f.editor.isBold)
    }

    // --- paragraph formatting ---

    @Test
    fun aRoleAppliesToEveryParagraphTheSelectionTouches() {
        val f = fixture()
        f.given("Title", "body")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.setRole(StyleRole.HEADING_1)
        assertEquals(StyleRole.HEADING_1, f.paragraphs[0].style.role)
        assertEquals(StyleRole.BODY, f.paragraphs[1].style.role)
        assertEquals(StyleRole.HEADING_1, f.editor.commonRole)
    }

    @Test
    fun theCommonRoleIsNullWhenTheSelectionIsMixed() {
        val f = fixture()
        f.given("Title", "body")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.setRole(StyleRole.HEADING_1)
        f.selecting(TextPosition(0, 0), TextPosition(1, 4))
        assertNull(f.editor.commonRole)
    }

    @Test
    fun alignmentIsSetOnTheSelectedParagraphs() {
        val f = fixture()
        f.given("one", "two")
        f.selecting(TextPosition(0, 0), TextPosition(1, 3))
        f.editor.setAlignment(TextAlign.CENTER)
        assertEquals(TextAlign.CENTER, f.editor.commonAlignment)
    }

    /**
     * Bold on, type, bold off, type: the second word is not bold.
     *
     * Reported from a device: bold stayed on after it was switched off. At a caret there is nothing to rewrite,
     * so the toggle stores an override on what comes next - and "off" was stored as null, meaning
     * inherit. What it inherited from was the bold word just typed, so the button went dark and
     * the next letter came out bold regardless. The fix is that "off" against text that is on has
     * to be an explicit false.
     */
    @Test
    fun boldCanBeTurnedOffAgainAfterTypingBoldText() {
        val f = fixture()
        f.given("")
        f.editor.toggleBold()
        f.type("on")
        assertTrue(f.editor.isBold, "typing after the toggle should be bold")

        f.editor.toggleBold()
        assertFalse(f.editor.isBold, "the button should have gone off")
        f.type("off")

        val runs = f.paragraphs[0].resolvedSpans(StyleRole.BODY.characterDefaults())
        val bold = runs.filter { it.style.bold }.joinToString("") { f.paragraphs[0].text.substring(it.from, it.to) }
        assertEquals("on", bold, "only the first word should be bold, text is '${f.paragraphs[0].text}'")
        assertEquals("onoff", f.paragraphs[0].text)
    }

    /** The same for the other three, since they share one code path and one bug. */
    @Test
    fun everyCharacterToggleCanBeTurnedOffAgainMidParagraph() {
        for (toggle in 0..3) {
            val f = fixture()
            f.given("")
            val press: () -> Unit = when (toggle) {
                0 -> f.editor::toggleBold
                1 -> f.editor::toggleItalic
                2 -> f.editor::toggleUnderline
                else -> f.editor::toggleStrikethrough
            }
            val read: () -> Boolean = when (toggle) {
                0 -> { { f.editor.isBold } }
                1 -> { { f.editor.isItalic } }
                2 -> { { f.editor.isUnderlined } }
                else -> { { f.editor.isStruckThrough } }
            }
            press()
            f.type("on")
            assertTrue(read(), "toggle $toggle should be on after typing")
            press()
            assertFalse(read(), "toggle $toggle should be off again")
            f.type("x")
            assertFalse(read(), "toggle $toggle came back on while typing")
        }
    }

    /**
     * Inside a heading, off then on again leaves no override behind.
     *
     * A heading is bold by its role, so "off" there has to be an explicit `false` - and turning it
     * back on must clear that rather than writing `true`. Not tidiness for its own sake: a run
     * that states `bold = true` stops following the heading style, so restyling the heading
     * afterwards would leave that word behind.
     */
    @Test
    fun offThenOnAgainInAHeadingLeavesNoOverride() {
        val f = fixture()
        f.given("heading")
        f.selecting(TextPosition(0, 0), TextPosition(0, 7))
        f.editor.setRole(StyleRole.HEADING_1)
        f.at(0, 7)
        assertTrue(f.editor.isBold, "a heading is bold by its role")

        f.editor.toggleBold()
        assertFalse(f.editor.isBold)
        f.type("a")

        f.editor.toggleBold()
        assertTrue(f.editor.isBold)
        f.type("b")

        assertEquals("headingab", f.paragraphs[0].text)
        // Both letters need to say what they are, and for opposite reasons: the 'a' because its
        // role says bold, the 'b' because the letter it follows says not bold. Overrides are
        // written where they are load-bearing and nowhere else.
        assertEquals(false, f.paragraphs[0].styleAt(7).bold, "the unbold letter needs an override")
        assertEquals(true, f.paragraphs[0].styleAt(8).bold, "the bold letter needs one too")
        assertEquals(
            listOf(true, true, true, true, true, true, true, false, true),
            f.paragraphs[0].resolvedSpans(StyleRole.HEADING_1.characterDefaults())
                .flatMap { span -> (span.from until span.to).map { span.style.bold } },
        )
    }

    /**
     * On and off again in ordinary text leaves nothing behind.
     *
     * The counterpart to the heading case: where nothing is inherited, "off" is the absence of an
     * override rather than a `false`, so changing one's mind twice costs the file nothing. A run
     * that says `bold = false` on body text would stop following the body style.
     */
    @Test
    fun onAndOffAgainInPlainTextWritesNoOverrideAtAll() {
        val f = fixture()
        f.given("plain")
        f.at(0, 5)

        f.editor.toggleBold()
        f.editor.toggleBold()
        f.type("x")

        assertEquals("plainx", f.paragraphs[0].text)
        assertFalse(f.editor.isBold)
        assertTrue(
            f.paragraphs[0].runs.isEmpty(),
            "nothing should have been written, got ${f.paragraphs[0].runs}",
        )
    }

    @Test
    fun makingAListAndMakingItAgainTurnsItOff() {
        val f = fixture()
        f.given("one", "two")
        f.selecting(TextPosition(0, 0), TextPosition(1, 3))
        f.editor.toggleList(ListKind.BULLET)
        assertEquals(ListKind.BULLET, f.editor.commonListKind)
        f.editor.toggleList(ListKind.BULLET)
        assertEquals(ListKind.NONE, f.editor.commonListKind)
    }

    /**
     * Choosing a different marker for the same kind restyles the list; it does not unmake it.
     *
     * The off switch is "ask for what is already in force". A menu of marker styles asks for the
     * same *kind* every time, so without this distinction picking "letters" on a numbered list
     * would have turned the list off.
     */
    @Test
    fun choosingAnotherMarkerForTheSameKindKeepsTheList() {
        val f = fixture()
        f.given("one", "two")
        f.selecting(TextPosition(0, 0), TextPosition(1, 3))
        f.editor.toggleList(ListKind.NUMBERED)
        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)

        f.editor.toggleList(ListKind.NUMBERED, ListMarkerStyle.LOWER_ALPHA)

        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)
        assertEquals(ListMarkerStyle.LOWER_ALPHA, f.editor.commonListMarker)
    }

    @Test
    fun theMarkerStyleCanBeChangedOnItsOwn() {
        val f = fixture()
        f.given("one", "two")
        f.selecting(TextPosition(0, 0), TextPosition(1, 3))
        f.editor.toggleList(ListKind.NUMBERED)

        f.editor.setListMarker(ListMarkerStyle.UPPER_ROMAN)

        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)
        assertEquals(ListMarkerStyle.UPPER_ROMAN, f.editor.commonListMarker)
        // Its own undo step: "make these roman" is not "make this a list", and one undo has to
        // get back to the list that was there.
        f.document.undo()
        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)
    }

    /** Squares on a numbered list is not a thing to store. */
    @Test
    fun aMarkerThatDoesNotFitTheKindIsRefused() {
        val f = fixture()
        f.given("one")
        f.selecting(TextPosition(0, 0), TextPosition(0, 3))
        f.editor.toggleList(ListKind.NUMBERED)

        f.editor.setListMarker(ListMarkerStyle.SQUARE)

        assertEquals(ListMarkerStyle.AUTO, f.paragraphs[0].style.listMarker)
        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)
    }

    /** Turning a list off forgets its markers, so turning one on again starts clean. */
    @Test
    fun removingAListClearsItsMarkerStyle() {
        val f = fixture()
        f.given("one")
        f.selecting(TextPosition(0, 0), TextPosition(0, 3))
        f.editor.toggleList(ListKind.NUMBERED, ListMarkerStyle.UPPER_ALPHA)
        assertEquals(ListMarkerStyle.UPPER_ALPHA, f.paragraphs[0].style.listMarker)

        f.editor.toggleList(ListKind.NUMBERED, ListMarkerStyle.UPPER_ALPHA)

        assertEquals(ListKind.NONE, f.paragraphs[0].style.listKind)
        assertEquals(ListMarkerStyle.AUTO, f.paragraphs[0].style.listMarker)
    }

    @Test
    fun switchingListKindDoesNotTurnTheListOff() {
        val f = fixture()
        f.given("one")
        f.editor.toggleList(ListKind.BULLET)
        f.editor.toggleList(ListKind.NUMBERED)
        assertEquals(ListKind.NUMBERED, f.editor.commonListKind)
    }

    @Test
    fun tabNestsAListItemAndShiftTabBringsItBack() {
        val f = fixture()
        f.given("item")
        f.editor.toggleList(ListKind.BULLET)
        f.editor.indent()
        assertEquals(1, f.paragraphs[0].style.listLevel)
        f.editor.outdent()
        assertEquals(0, f.paragraphs[0].style.listLevel)
    }

    @Test
    fun outdentingATopLevelListItemLeavesTheList() {
        // Saves reaching for the bullet button to undo one Tab too many.
        val f = fixture()
        f.given("item")
        f.editor.toggleList(ListKind.BULLET)
        f.editor.outdent()
        assertEquals(ListKind.NONE, f.paragraphs[0].style.listKind)
    }

    @Test
    fun nestingIsCappedSoTheIndentCannotEatTheMeasure() {
        val f = fixture()
        f.given("item")
        f.editor.toggleList(ListKind.BULLET)
        repeat(50) { f.editor.indent() }
        assertEquals(ParagraphStyle.MAX_LIST_LEVEL, f.paragraphs[0].style.listLevel)
    }

    @Test
    fun tabOnOrdinaryProseIndentsIt() {
        val f = fixture()
        f.given("prose")
        f.editor.indent()
        assertEquals(ParagraphStyle.INDENT_STEP_POINTS, f.paragraphs[0].style.indentPoints)
        f.editor.outdent()
        assertEquals(0f, f.paragraphs[0].style.indentPoints)
    }

    @Test
    fun anIndentNeverGoesNegative() {
        val f = fixture()
        f.given("prose")
        repeat(3) { f.editor.outdent() }
        assertEquals(0f, f.paragraphs[0].style.indentPoints)
    }

    @Test
    fun aCheckboxCanBeTickedAndUnticked() {
        val f = fixture()
        f.given("task")
        f.editor.toggleList(ListKind.CHECKBOX)
        f.editor.toggleChecked()
        assertTrue(f.paragraphs[0].style.checked)
        f.editor.toggleChecked()
        assertFalse(f.paragraphs[0].style.checked)
    }

    @Test
    fun tickingDoesNothingToAParagraphThatIsNotATask() {
        val f = fixture()
        f.given("prose")
        f.editor.toggleChecked()
        assertFalse(f.paragraphs[0].style.checked)
        assertEquals(ListKind.NONE, f.paragraphs[0].style.listKind)
    }

    // --- clipboard ---

    @Test
    fun copyingTakesTheSelectionWithItsFormatting() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.toggleBold()
        f.selecting(TextPosition(0, 0), TextPosition(0, 11))
        val copied = assertNotNull(f.editor.copy())
        assertEquals("hello world", copied.single().text)
        assertEquals(listOf(StyleRun(0, 5, CharacterStyle(bold = true))), copied.single().runs)
    }

    @Test
    fun copyingAcrossParagraphsGivesOnePerParagraph() {
        val f = fixture()
        f.given("alpha", "beta", "gamma")
        f.selecting(TextPosition(0, 2), TextPosition(2, 3))
        val copied = assertNotNull(f.editor.copy())
        assertEquals(listOf("pha", "beta", "gam"), copied.map { it.text })
    }

    @Test
    fun copyingNothingGivesNothing() {
        val f = fixture()
        f.given("hello")
        assertNull(f.editor.copy())
    }

    @Test
    fun cuttingRemovesWhatItCopied() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 6))
        val cut = assertNotNull(f.editor.cut())
        assertEquals("hello ", cut.single().text)
        assertEquals(listOf("world"), f.texts)
    }

    @Test
    fun pastingAPhraseIntoASentenceKeepsItASentence() {
        val f = fixture()
        f.given("hello world")
        f.at(0, 6)
        f.editor.paste(listOf(RichParagraph("cruel ")))
        assertEquals(listOf("hello cruel world"), f.texts)
        assertEquals(TextPosition(0, 12), f.editor.caret)
    }

    @Test
    fun pastingKeepsTheFormattingItCarries() {
        val f = fixture()
        f.given("x")
        f.at(0, 1)
        f.editor.paste(
            listOf(RichParagraph("bold", listOf(StyleRun(0, 4, CharacterStyle(bold = true))))),
        )
        assertEquals(
            listOf(StyleRun(1, 5, CharacterStyle(bold = true))),
            f.paragraphs[0].runs,
        )
    }

    @Test
    fun pastingSeveralParagraphsSplicesThemIn() {
        val f = fixture()
        f.given("start end")
        f.at(0, 6)
        f.editor.paste(
            listOf(RichParagraph("one"), RichParagraph("two"), RichParagraph("three")),
        )
        assertEquals(listOf("start one", "two", "threeend"), f.texts)
    }

    @Test
    fun pastingOverASelectionIsOneUndoStep() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        val depth = f.document.undoManager.undoDepth
        f.editor.paste(listOf(RichParagraph("goodbye")))
        assertEquals(listOf("goodbye world"), f.texts)
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
        f.document.undo()
        assertEquals(listOf("hello world"), f.texts)
    }

    @Test
    fun pastingPlainTextSplitsItIntoParagraphs() {
        val f = fixture()
        f.editor.pastePlainText("one\r\ntwo\rthree\nfour")
        assertEquals(listOf("one", "two", "three", "four"), f.texts)
    }

    // --- IME ---

    @Test
    fun composingTextGoesIntoTheDocumentSoItCanBeSeen() {
        val f = fixture()
        f.editor.setComposing("hel")
        assertEquals(listOf("hel"), f.texts)
        assertEquals(TextRange(TextPosition(0, 0), TextPosition(0, 3)), f.editor.composingRange)
    }

    @Test
    fun aSecondCompositionReplacesTheFirstRatherThanAppending() {
        // The classic "autocorrect ate my sentence" bug is the editor's idea of the composing
        // region drifting from the keyboard's.
        val f = fixture()
        f.editor.setComposing("hel")
        f.editor.setComposing("hello")
        assertEquals(listOf("hello"), f.texts)
        assertEquals(TextPosition(0, 5), f.editor.caret)
    }

    @Test
    fun finishingACompositionLeavesTheTextAndForgetsTheRegion() {
        val f = fixture()
        f.editor.setComposing("hello")
        f.editor.finishComposing()
        assertEquals(listOf("hello"), f.texts)
        assertNull(f.editor.composingRange)
    }

    @Test
    fun anEmptyCompositionRemovesWhatWasBeingComposed() {
        val f = fixture()
        f.editor.setComposing("hel")
        f.editor.setComposing("")
        assertEquals(listOf(""), f.texts)
        assertNull(f.editor.composingRange)
    }

    @Test
    fun aWholeComposedWordIsOneUndoStep() {
        val f = fixture()
        val depth = f.document.undoManager.undoDepth
        f.editor.setComposing("h")
        f.editor.setComposing("he")
        f.editor.setComposing("hello")
        assertEquals(depth + 1, f.document.undoManager.undoDepth)
    }

    @Test
    fun composingOverASelectionReplacesIt() {
        val f = fixture()
        f.given("hello world")
        f.selecting(TextPosition(0, 0), TextPosition(0, 5))
        f.editor.setComposing("goodbye")
        assertEquals(listOf("goodbye world"), f.texts)
    }

    // --- selection and navigation through the session ---

    @Test
    fun selectAllCoversEveryParagraph() {
        val f = fixture()
        f.given("alpha", "beta")
        f.editor.selectAll()
        assertEquals(TextPosition(0, 0), f.editor.selection.start)
        assertEquals(TextPosition(1, 4), f.editor.selection.end)
    }

    @Test
    fun shiftArrowExtendsTheSelectionFromTheAnchor() {
        val f = fixture()
        f.given("hello")
        f.at(0, 2)
        f.editor.moveRight(extend = true)
        f.editor.moveRight(extend = true)
        assertEquals(TextPosition(0, 2), f.editor.selection.anchor)
        assertEquals(TextPosition(0, 4), f.editor.selection.focus)
    }

    @Test
    fun aPlainArrowCollapsesTheSelection() {
        val f = fixture()
        f.given("hello")
        f.selecting(TextPosition(0, 1), TextPosition(0, 4))
        f.editor.moveRight()
        assertFalse(f.editor.hasSelection)
    }

    @Test
    fun theSessionReportsEveryChangeSoTheUiCanRedraw() {
        val f = fixture()
        val before = f.changes
        f.type("ab")
        f.editor.toggleBold()
        f.at(0, 0)
        assertTrue(f.changes > before + 2)
    }

    @Test
    fun aContinuationFrameEditsItsHeadsParagraphs() {
        // Typing on page two of a flowing body must change the same text, not a second copy.
        val (document, _, clock) = testDocument()
        document.initialiseNewNote("Note")
        val firstPage = document.state.firstPage()!!
        val secondPage = document.addPage()
        val head = document.addTextBlock(firstPage)
        val continuation = document.addTextBlock(secondPage, continuesFrom = head)

        val editor = TextEditor(document, continuation, clock as FakeClock)
        assertEquals(head, editor.container)
        editor.insert("typed on page two")
        assertEquals(
            listOf("typed on page two"),
            document.state.richParagraphsOf(head).map { it.text },
        )
        assertTrue(document.state.paragraphIdsOf(continuation).isEmpty())
    }
}

class TextClipboardTest {

    @Test
    fun formattingIsKeptForAPasteInsideTheApp() {
        val clipboard = TextClipboard()
        val content = listOf(
            RichParagraph("bold", listOf(StyleRun(0, 4, CharacterStyle(bold = true)))),
        )
        clipboard.put(content)
        assertEquals("bold", clipboard.plainText)
        assertEquals(content, clipboard.contentFor("bold"))
    }

    @Test
    fun staleFormattingIsDroppedWhenSomethingElseWasCopiedSince() {
        // A user who copies in another app and then pastes must get what they last copied, not
        // this app's stale clipboard.
        val clipboard = TextClipboard()
        clipboard.put(listOf(RichParagraph("ours")))
        assertNull(clipboard.contentFor("something copied elsewhere"))
    }

    @Test
    fun severalParagraphsJoinWithNewlinesForTheSystemClipboard() {
        val clipboard = TextClipboard()
        clipboard.put(listOf(RichParagraph("one"), RichParagraph("two")))
        assertEquals("one\ntwo", clipboard.plainText)
    }

    @Test
    fun anEmptyClipboardHasNothingToOffer() {
        val clipboard = TextClipboard()
        assertTrue(clipboard.isEmpty)
        assertNull(clipboard.contentFor(""))
    }

    @Test
    fun clearingEmptiesIt() {
        val clipboard = TextClipboard()
        clipboard.put(listOf(RichParagraph("x")))
        clipboard.clear()
        assertTrue(clipboard.isEmpty)
    }

    @Test
    fun plainTextFromOutsideBecomesParagraphs() {
        val paragraphs = TextClipboard.paragraphsOf("one\r\ntwo\rthree\nfour")
        assertEquals(listOf("one", "two", "three", "four"), paragraphs.map { it.text })
    }
}
