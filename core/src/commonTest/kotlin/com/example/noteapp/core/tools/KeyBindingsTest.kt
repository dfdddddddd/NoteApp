package com.example.noteapp.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The keyboard table.
 *
 * These are the mistakes a keyboard interface makes that nobody notices until they matter:
 * Ctrl-B typing a letter into the document, Tab indenting instead of moving to the next table
 * cell, a bare P selecting the pen while the user is typing the word "page".
 */
class KeyBindingsTest {

    private fun canvas(stroke: KeyStroke) = KeyBindings.resolve(stroke, KeyContext.CANVAS)
    private fun text(stroke: KeyStroke) = KeyBindings.resolve(stroke, KeyContext.TEXT)
    private fun cell(stroke: KeyStroke) = KeyBindings.resolve(stroke, KeyContext.TABLE_CELL)

    @Test
    fun undoAndRedoWorkWhereverTheFocusIs() {
        for (context in KeyContext.entries) {
            assertEquals(
                KeyCommand.UNDO,
                KeyBindings.resolve(KeyStroke.ctrl(KeyName.Z), context)?.command,
            )
            assertEquals(
                KeyCommand.REDO,
                KeyBindings.resolve(KeyStroke.ctrlShift(KeyName.Z), context)?.command,
            )
            assertEquals(
                KeyCommand.REDO,
                KeyBindings.resolve(KeyStroke.ctrl(KeyName.Y), context)?.command,
            )
        }
    }

    @Test
    fun clipboardChordsWorkWhereverTheFocusIs() {
        for (context in KeyContext.entries) {
            assertEquals(
                KeyCommand.COPY,
                KeyBindings.resolve(KeyStroke.ctrl(KeyName.C), context)?.command,
            )
            assertEquals(
                KeyCommand.PASTE,
                KeyBindings.resolve(KeyStroke.ctrl(KeyName.V), context)?.command,
            )
        }
    }

    @Test
    fun ctrlShiftVPastesWithoutFormatting() {
        assertEquals(KeyCommand.PASTE_PLAIN, text(KeyStroke.ctrlShift(KeyName.V))?.command)
    }

    @Test
    fun aBareLetterPicksAToolOnlyOnTheCanvas() {
        // A shortcut that eats typing is worse than no shortcut.
        assertEquals(KeyCommand.SELECT_PEN, canvas(KeyStroke.of(KeyName.P))?.command)
        assertEquals(KeyCommand.SELECT_ERASER, canvas(KeyStroke.of(KeyName.E))?.command)
        assertEquals(KeyCommand.SELECT_LASSO, canvas(KeyStroke.of(KeyName.L))?.command)
        assertNull(text(KeyStroke.of(KeyName.P)))
        assertNull(text(KeyStroke.of(KeyName.E)))
        assertNull(text(KeyStroke.of(KeyName.L)))
    }

    @Test
    fun aCapitalLetterIsALetterEvenOnTheCanvas() {
        assertNull(canvas(KeyStroke(KeyName.P, shift = true)))
    }

    @Test
    fun aPrintableKeyInATextFrameIsTyping() {
        assertTrue(KeyBindings.isTyping(KeyStroke.of(KeyName.P), KeyContext.TEXT))
        assertTrue(KeyBindings.isTyping(KeyStroke(KeyName.A, shift = true), KeyContext.TEXT))
        assertTrue(KeyBindings.isTyping(KeyStroke.of(KeyName.SPACE), KeyContext.TEXT))
        assertFalse(KeyBindings.isTyping(KeyStroke.ctrl(KeyName.P), KeyContext.TEXT))
        assertFalse(KeyBindings.isTyping(KeyStroke.of(KeyName.LEFT), KeyContext.TEXT))
    }

    @Test
    fun nothingIsTypingOnTheCanvas() {
        assertFalse(KeyBindings.isTyping(KeyStroke.of(KeyName.P), KeyContext.CANVAS))
    }

    @Test
    fun formattingChordsAreBoundOnlyWhereThereIsTextToFormat() {
        // Ctrl-B on the canvas must do nothing rather than silently format a frame the user is
        // not in.
        assertEquals(KeyCommand.BOLD, text(KeyStroke.ctrl(KeyName.B))?.command)
        assertEquals(KeyCommand.ITALIC, text(KeyStroke.ctrl(KeyName.I))?.command)
        assertEquals(KeyCommand.UNDERLINE, text(KeyStroke.ctrl(KeyName.U))?.command)
        assertNull(canvas(KeyStroke.ctrl(KeyName.B)))
        assertNull(canvas(KeyStroke.ctrl(KeyName.I)))
    }

    @Test
    fun formattingChordsAlsoWorkInsideATableCell() {
        assertEquals(KeyCommand.BOLD, cell(KeyStroke.ctrl(KeyName.B))?.command)
    }

    @Test
    fun tabBelongsToTheInnermostThingThatWantsIt() {
        assertEquals(KeyCommand.NEXT_CELL, cell(KeyStroke.of(KeyName.TAB))?.command)
        assertEquals(
            KeyCommand.PREVIOUS_CELL,
            cell(KeyStroke(KeyName.TAB, shift = true))?.command,
        )
        assertEquals(KeyCommand.INDENT, text(KeyStroke.of(KeyName.TAB))?.command)
        assertEquals(
            KeyCommand.OUTDENT,
            text(KeyStroke(KeyName.TAB, shift = true))?.command,
        )
        assertNull(canvas(KeyStroke.of(KeyName.TAB)))
    }

    @Test
    fun returnMakesAParagraphOnlyWhereThereIsText() {
        assertEquals(KeyCommand.NEW_PARAGRAPH, text(KeyStroke.of(KeyName.ENTER))?.command)
        assertNull(canvas(KeyStroke.of(KeyName.ENTER)))
    }

    @Test
    fun shiftExtendsAMovementAndIsNotPartOfTheChord() {
        val plain = assertNotNull(text(KeyStroke.of(KeyName.RIGHT)))
        assertEquals(KeyCommand.MOVE_RIGHT, plain.command)
        assertFalse(plain.extendSelection)

        val shifted = assertNotNull(text(KeyStroke(KeyName.RIGHT, shift = true)))
        assertEquals(KeyCommand.MOVE_RIGHT, shifted.command)
        assertTrue(shifted.extendSelection)
    }

    @Test
    fun ctrlArrowMovesByWordAndShiftStillExtends() {
        val action = assertNotNull(text(KeyStroke(KeyName.LEFT, ctrl = true, shift = true)))
        assertEquals(KeyCommand.MOVE_WORD_LEFT, action.command)
        assertTrue(action.extendSelection)
    }

    @Test
    fun homeAndEndAreLineOperationsUntilCtrlIsHeld() {
        assertEquals(KeyCommand.MOVE_LINE_START, text(KeyStroke.of(KeyName.HOME))?.command)
        assertEquals(
            KeyCommand.MOVE_DOCUMENT_START,
            text(KeyStroke.ctrl(KeyName.HOME))?.command,
        )
    }

    @Test
    fun backspaceDeletesTextButRemovesASelectionOnTheCanvas() {
        // On the canvas there is no caret to go backwards from; Backspace means "delete what is
        // selected", which is what the key does in every drawing app.
        assertEquals(KeyCommand.DELETE_BACKWARD, text(KeyStroke.of(KeyName.BACKSPACE))?.command)
        assertEquals(KeyCommand.DELETE_FORWARD, canvas(KeyStroke.of(KeyName.BACKSPACE))?.command)
    }

    @Test
    fun ctrlBackspaceDeletesAWord() {
        assertEquals(
            KeyCommand.DELETE_WORD_BACKWARD,
            text(KeyStroke.ctrl(KeyName.BACKSPACE))?.command,
        )
        assertEquals(
            KeyCommand.DELETE_WORD_FORWARD,
            text(KeyStroke.ctrl(KeyName.DELETE))?.command,
        )
    }

    @Test
    fun theZoomChordsAreTheOnesEveryoneExpects() {
        assertEquals(KeyCommand.ZOOM_IN, canvas(KeyStroke.ctrl(KeyName.EQUALS))?.command)
        assertEquals(KeyCommand.ZOOM_IN, canvas(KeyStroke.ctrl(KeyName.PLUS))?.command)
        assertEquals(KeyCommand.ZOOM_OUT, canvas(KeyStroke.ctrl(KeyName.MINUS))?.command)
        assertEquals(KeyCommand.ZOOM_RESET, canvas(KeyStroke.ctrl(KeyName.DIGIT_0))?.command)
    }

    @Test
    fun zoomChordsStillWorkWhileTypingSoTheyAreNotAModeTrap() {
        assertEquals(KeyCommand.ZOOM_IN, text(KeyStroke.ctrl(KeyName.EQUALS))?.command)
    }

    @Test
    fun theHeadingChordsAreBoundToTheDigits() {
        assertEquals(KeyCommand.STYLE_HEADING_1, text(KeyStroke.ctrl(KeyName.DIGIT_1))?.command)
        assertEquals(KeyCommand.STYLE_HEADING_2, text(KeyStroke.ctrl(KeyName.DIGIT_2))?.command)
        assertNull(canvas(KeyStroke.ctrl(KeyName.DIGIT_1)))
    }

    @Test
    fun ctrlLIsABulletListInTextAndNothingOnTheCanvas() {
        assertEquals(KeyCommand.BULLET_LIST, text(KeyStroke.ctrl(KeyName.L))?.command)
        assertNull(canvas(KeyStroke.ctrl(KeyName.L)))
    }

    @Test
    fun escapeIsBoundEverywhereSoThereIsAlwaysAWayOut() {
        for (context in KeyContext.entries) {
            assertEquals(
                KeyCommand.ESCAPE,
                KeyBindings.resolve(KeyStroke.of(KeyName.ESCAPE), context)?.command,
            )
        }
    }

    @Test
    fun anUnknownKeyIsNeverBound() {
        for (context in KeyContext.entries) {
            assertNull(KeyBindings.resolve(KeyStroke.of(KeyName.UNKNOWN), context))
            assertNull(KeyBindings.resolve(KeyStroke.ctrl(KeyName.UNKNOWN), context))
        }
    }

    @Test
    fun altAloneNeverTriggersAShortcut() {
        // Alt combinations belong to the platform's own menus and to character entry.
        assertNull(canvas(KeyStroke(KeyName.P, alt = true)))
        assertNull(text(KeyStroke(KeyName.B, alt = true)))
    }

    @Test
    fun noTwoShortcutsCollideWithinAContext() {
        // The property that a hand-written table loses first.
        for (context in KeyContext.entries) {
            val seen = mutableMapOf<KeyStroke, KeyCommand>()
            for (stroke in allStrokes()) {
                val action = KeyBindings.resolve(stroke, context) ?: continue
                val previous = seen.put(stroke, action.command)
                assertNull(previous, "$stroke resolved twice in $context")
            }
        }
    }

    @Test
    fun noShortcutShadowsTypingInATextFrame() {
        // The rule the whole table exists to protect: if a key would type a character, it must not
        // also be a command.
        for (stroke in allStrokes()) {
            if (!KeyBindings.isTyping(stroke, KeyContext.TEXT)) continue
            assertNull(
                KeyBindings.resolve(stroke, KeyContext.TEXT),
                "$stroke is both typing and a command",
            )
        }
    }

    @Test
    fun theHelpSheetIsDerivedFromTheTableRatherThanWrittenBesideIt() {
        val canvasHelp = KeyBindings.documented(KeyContext.CANVAS)
        val textHelp = KeyBindings.documented(KeyContext.TEXT)
        assertTrue(canvasHelp.any { it.second == KeyCommand.SELECT_PEN })
        assertTrue(canvasHelp.none { it.second == KeyCommand.BOLD })
        assertTrue(textHelp.any { it.second == KeyCommand.BOLD })
        assertTrue(textHelp.none { it.second == KeyCommand.SELECT_PEN })
        // Every listed entry must actually resolve to what it claims.
        for ((stroke, command) in textHelp) {
            assertEquals(command, KeyBindings.resolve(stroke, KeyContext.TEXT)?.command)
        }
    }

    // ---------------------------------------------------------------- tabs and panes

    /**
     * The browser's chords mean what a browser means by them.
     *
     * This is the whole reason for choosing them: a user who has ever closed a browser tab already
     * knows how to close a note, and a shortcut they have to learn is a shortcut they will not use.
     */
    @Test
    fun tabsAndPanesUseTheBrowsersChords() {
        assertEquals(KeyCommand.NEW_TAB, canvas(KeyStroke.ctrl(KeyName.T))?.command)
        assertEquals(KeyCommand.CLOSE_TAB, canvas(KeyStroke.ctrl(KeyName.W))?.command)
        assertEquals(
            KeyCommand.REOPEN_CLOSED_TAB,
            canvas(KeyStroke.ctrlShift(KeyName.T))?.command,
        )
        assertEquals(KeyCommand.CLOSE_PANE, canvas(KeyStroke.ctrlShift(KeyName.W))?.command)
        assertEquals(KeyCommand.NEXT_TAB, canvas(KeyStroke.ctrl(KeyName.TAB))?.command)
        assertEquals(KeyCommand.PREVIOUS_TAB, canvas(KeyStroke.ctrlShift(KeyName.TAB))?.command)
        assertEquals(KeyCommand.NEXT_TAB, canvas(KeyStroke.ctrl(KeyName.PAGE_DOWN))?.command)
        assertEquals(KeyCommand.PREVIOUS_TAB, canvas(KeyStroke.ctrl(KeyName.PAGE_UP))?.command)
        assertEquals(KeyCommand.SPLIT_BESIDE, canvas(KeyStroke.ctrl(KeyName.BACKSLASH))?.command)
        assertEquals(KeyCommand.SPLIT_BELOW, canvas(KeyStroke.ctrlShift(KeyName.BACKSLASH))?.command)
    }

    /**
     * And they work while typing, because closing a tab is not an edit to a note.
     *
     * The formatting chords are deliberately the other way round - Ctrl-B on the canvas does
     * nothing - so this is worth pinning: the rule is about what the command acts on, not about
     * whether it has a modifier.
     */
    @Test
    fun aTabChordWorksWhileTypingAndInATableCell() {
        for (stroke in listOf(KeyStroke.ctrl(KeyName.W), KeyStroke.ctrl(KeyName.TAB))) {
            assertNotNull(text(stroke), "$stroke should work while typing")
            assertNotNull(cell(stroke), "$stroke should work in a table cell")
        }
        assertEquals(KeyCommand.CLOSE_TAB, text(KeyStroke.ctrl(KeyName.W))?.command)
        // Bare Tab still belongs to the innermost thing that wants it.
        assertEquals(KeyCommand.NEXT_CELL, cell(KeyStroke.of(KeyName.TAB))?.command)
        assertEquals(KeyCommand.INDENT, text(KeyStroke.of(KeyName.TAB))?.command)
    }

    @Test
    fun movingBetweenPanesIsOnCtrlAltAndDoesNotEatCtrlArrow() {
        assertEquals(
            KeyCommand.FOCUS_NEXT_PANE,
            canvas(KeyStroke(KeyName.RIGHT, ctrl = true, alt = true))?.command,
        )
        assertEquals(
            KeyCommand.FOCUS_PREVIOUS_PANE,
            canvas(KeyStroke(KeyName.LEFT, ctrl = true, alt = true))?.command,
        )
        // Without this being its own table, Ctrl-Alt-Right would resolve as Ctrl-Right and move
        // the caret a word instead.
        assertEquals(KeyCommand.MOVE_WORD_RIGHT, text(KeyStroke.ctrl(KeyName.RIGHT))?.command)
    }

    /** Ctrl-T went to the new tab, so the table moved to Ctrl-Alt-T rather than losing its key. */
    @Test
    fun insertingATableMovedToCtrlAltT() {
        assertEquals(
            KeyCommand.INSERT_TABLE,
            canvas(KeyStroke(KeyName.T, ctrl = true, alt = true))?.command,
        )
        assertEquals(
            KeyCommand.INSERT_TABLE,
            text(KeyStroke(KeyName.T, ctrl = true, alt = true))?.command,
        )
    }

    /**
     * The numbers stay with the styles and the zoom.
     *
     * A browser would put tabs on Ctrl-1 to Ctrl-9. Here those are headings and zoom levels, which
     * a note app uses far more often, and binding them to both would mean the same key doing two
     * different things depending on whether the caret happened to be in a paragraph.
     */
    @Test
    fun theNumberChordsStillBelongToStylesAndZoom() {
        assertEquals(KeyCommand.STYLE_HEADING_1, text(KeyStroke.ctrl(KeyName.DIGIT_1))?.command)
        assertEquals(KeyCommand.ZOOM_RESET, canvas(KeyStroke.ctrl(KeyName.DIGIT_0))?.command)
        assertEquals(KeyCommand.ZOOM_TO_FIT, canvas(KeyStroke.ctrl(KeyName.DIGIT_9))?.command)
        assertEquals(KeyCommand.ZOOM_TO_WIDTH, canvas(KeyStroke.ctrl(KeyName.DIGIT_8))?.command)
        for (digit in listOf(KeyName.DIGIT_1, KeyName.DIGIT_2, KeyName.DIGIT_3)) {
            assertNull(canvas(KeyStroke.ctrl(digit)), "$digit should do nothing on the canvas")
        }
    }

    /** The editor has to know which commands are not its to run. */
    @Test
    fun workspaceCommandsAreMarkedAsSuch() {
        val workspace = setOf(
            KeyCommand.NEW_TAB,
            KeyCommand.CLOSE_TAB,
            KeyCommand.REOPEN_CLOSED_TAB,
            KeyCommand.NEXT_TAB,
            KeyCommand.PREVIOUS_TAB,
            KeyCommand.SPLIT_BESIDE,
            KeyCommand.SPLIT_BELOW,
            KeyCommand.CLOSE_PANE,
            KeyCommand.FOCUS_NEXT_PANE,
            KeyCommand.FOCUS_PREVIOUS_PANE,
        )
        for (command in KeyCommand.entries) {
            assertEquals(command in workspace, command.isWorkspaceCommand, "$command")
        }
        // The one that reads like a tab command and is not: inserting a table edits the document.
        assertFalse(KeyCommand.INSERT_TABLE.isWorkspaceCommand)
        // Nothing can be both: the editor would have to guess which half meant it.
        for (command in KeyCommand.entries) {
            assertFalse(
                command.isWorkspaceCommand && command.isTextCommand,
                "$command claims to be both a workspace and a text command",
            )
        }
    }

    @Test
    fun ctrlFSearchesTheNoteFromTheCanvasAndFromText() {
        for (context in KeyContext.entries) {
            assertEquals(KeyCommand.FIND, KeyBindings.resolve(KeyStroke.ctrl(KeyName.F), context)?.command, "$context")
            assertEquals(KeyCommand.REPLACE, KeyBindings.resolve(KeyStroke.ctrl(KeyName.H), context)?.command, "$context")
        }
        assertFalse(KeyCommand.FIND.isTextCommand || KeyCommand.FIND.isWorkspaceCommand)
    }

    @Test
    fun theHelpSheetListsTheTabAndPaneChords() {
        val listed = KeyBindings.documented(KeyContext.CANVAS).map { it.second }
        for (command in listOf(
            KeyCommand.NEW_TAB,
            KeyCommand.CLOSE_TAB,
            KeyCommand.NEXT_TAB,
            KeyCommand.SPLIT_BESIDE,
            KeyCommand.FOCUS_NEXT_PANE,
            KeyCommand.INSERT_TABLE,
        )) {
            assertTrue(command in listed, "$command is not in the help sheet")
        }
    }

    private fun allStrokes(): List<KeyStroke> = buildList {
        for (key in KeyName.entries) {
            for (ctrl in listOf(false, true)) {
                for (shift in listOf(false, true)) {
                    for (alt in listOf(false, true)) {
                        add(KeyStroke(key, ctrl = ctrl, shift = shift, alt = alt))
                    }
                }
            }
        }
    }
}

class MouseInputTest {

    private val palette = ToolPalette()
    private val pen = Tool.Pen(palette.activePen)

    @Test
    fun rightClickNeverMarksThePage() {
        // A context menu that sometimes drew a line instead would be unusable.
        assertEquals(
            MouseIntent.ContextMenu,
            MouseInput.decide(MouseButton.SECONDARY, pen, palette),
        )
        assertEquals(
            MouseIntent.ContextMenu,
            MouseInput.decide(MouseButton.SECONDARY, Tool.Lasso, palette),
        )
    }

    @Test
    fun middleDragAlwaysPans() {
        assertEquals(
            MouseIntent.Pan,
            MouseInput.decide(MouseButton.TERTIARY, pen, palette),
        )
    }

    @Test
    fun spaceAndDragPansForAMouseWithNoMiddleButton() {
        assertEquals(
            MouseIntent.Pan,
            MouseInput.decide(MouseButton.PRIMARY, pen, palette, spaceHeld = true),
        )
    }

    @Test
    fun theLeftButtonUsesTheActiveTool() {
        val intent = MouseInput.decide(MouseButton.PRIMARY, pen, palette)
        assertTrue(intent is MouseIntent.UseTool)
        assertTrue((intent as MouseIntent.UseTool).intent is PointerIntent.Draw)
    }

    @Test
    fun clickingTextWhileEditingPlacesTheCaret() {
        assertEquals(
            MouseIntent.PlaceCaret,
            MouseInput.decide(
                button = MouseButton.PRIMARY,
                activeTool = pen,
                palette = palette,
                target = HoverTarget.TEXT,
                editingText = true,
            ),
        )
    }

    @Test
    fun theTextToolPlacesTheCaretWhereverItIsClicked() {
        assertEquals(
            MouseIntent.PlaceCaret,
            MouseInput.decide(MouseButton.PRIMARY, Tool.Text, palette),
        )
    }

    @Test
    fun clickingTextWithThePenStillDraws() {
        // Writing on top of typed text is a real thing to want, and milestone 8 is where
        // handwriting becomes text.
        val intent = MouseInput.decide(
            button = MouseButton.PRIMARY,
            activeTool = pen,
            palette = palette,
            target = HoverTarget.TEXT,
            editingText = false,
        )
        assertTrue(intent is MouseIntent.UseTool)
    }

    @Test
    fun theWheelScrollsAndCtrlZooms() {
        // The other way round means a user reading a long note zooms it by accident every flick.
        assertEquals(WheelIntent.SCROLL_VERTICAL, MouseInput.wheel(ctrl = false, shift = false))
        assertEquals(WheelIntent.ZOOM, MouseInput.wheel(ctrl = true, shift = false))
        assertEquals(
            WheelIntent.SCROLL_HORIZONTAL,
            MouseInput.wheel(ctrl = false, shift = true),
        )
    }

    @Test
    fun zoomingIsMultiplicativeSoEveryFlickChangesTheScaleEqually() {
        val one = MouseInput.zoomFactorFor(1f)
        val two = MouseInput.zoomFactorFor(2f)
        assertEquals(one * one, two, 0.0001f)
    }

    @Test
    fun zoomingInAndOutByTheSameAmountReturnsToWhereItStarted() {
        val inFactor = MouseInput.zoomFactorFor(3f)
        val outFactor = MouseInput.zoomFactorFor(-3f)
        assertEquals(1f, inFactor * outFactor, 0.0001f)
    }

    @Test
    fun aLargeTrackpadDeltaIsCappedRatherThanJumpingToTheLimit() {
        val capped = MouseInput.zoomFactorFor(1_000f)
        val atCap = MouseInput.zoomFactorFor(MouseInput.MAX_STEPS_PER_EVENT)
        assertEquals(atCap, capped, 0.0001f)
    }

    @Test
    fun aStillWheelChangesNothing() {
        assertEquals(1f, MouseInput.zoomFactorFor(0f))
        assertEquals(0f, MouseInput.scrollPixelsFor(0f))
    }

    @Test
    fun scrollingDownMovesTheContentUp() {
        assertTrue(MouseInput.scrollPixelsFor(-1f) > 0f)
    }

    @Test
    fun theCursorSaysWhatAClickWillDo() {
        assertEquals(CursorShape.CROSSHAIR, MouseInput.cursorFor(pen, HoverTarget.NOTHING))
        assertEquals(CursorShape.TEXT, MouseInput.cursorFor(Tool.Text, HoverTarget.NOTHING))
        assertEquals(CursorShape.TEXT, MouseInput.cursorFor(pen, HoverTarget.TEXT))
        assertEquals(CursorShape.GRAB, MouseInput.cursorFor(Tool.Pan, HoverTarget.NOTHING))
    }

    @Test
    fun aHandleUnderThePointerWinsOverTheTool() {
        // The handle is the more specific thing and is what the user is aiming at.
        assertEquals(
            CursorShape.ROTATE,
            MouseInput.cursorFor(pen, HoverTarget.SELECTION_HANDLE_ROTATE),
        )
        assertEquals(
            CursorShape.RESIZE_DIAGONAL_DOWN,
            MouseInput.cursorFor(pen, HoverTarget.SELECTION_HANDLE_CORNER),
        )
        assertEquals(
            CursorShape.MOVE,
            MouseInput.cursorFor(pen, HoverTarget.SELECTION_INTERIOR),
        )
    }

    @Test
    fun aTableBorderShowsTheRightResizeCursor() {
        assertEquals(
            CursorShape.RESIZE_HORIZONTAL,
            MouseInput.cursorFor(Tool.Text, HoverTarget.TABLE_COLUMN_BORDER),
        )
        assertEquals(
            CursorShape.RESIZE_VERTICAL,
            MouseInput.cursorFor(Tool.Text, HoverTarget.TABLE_ROW_BORDER),
        )
    }

    @Test
    fun panningShowsAClosedHandWhateverIsUnderIt() {
        assertEquals(
            CursorShape.GRABBING,
            MouseInput.cursorFor(pen, HoverTarget.SELECTION_HANDLE_CORNER, panning = true),
        )
    }
}
