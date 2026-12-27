package com.example.noteapp.ui.note.text

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import com.example.noteapp.core.text.TextEditor

/** What a key types, or null where the keyboard tells the [TextInputAnchor] instead. */
expect fun KeyEvent.typedText(): String?

/**
 * Has the keyboard type into the text on the canvas.
 *
 * The text is drawn and not a field, so something unseen in the composition is what the system's keyboard
 * talks to: the one on the screen, and whatever puts an accent on a letter.
 */
@Composable
expect fun TextInputAnchor(
    editorProvider: () -> TextEditor?,
    /** True while a frame is being edited, which is when the keyboard should be up. */
    editing: Boolean,
    /**
     * Bumped whenever the caret moves, so the keyboard is told.
     *
     * Without it a keyboard that tracks the caret for prediction and for double-space-to-period
     * keeps using the position it last saw, and its suggestions replace the wrong word. The
     * keyboard hears about its own edits through the connection; this covers every other way the
     * caret moves - a tap, an arrow key, undo.
     *
     * It doubles as the repair tick. Focus can be taken away by anything - a dialog, a sheet, a
     * toolbar button - and nothing tells us when. Rather than trust a single request made when
     * editing began, every caret movement checks that this view still holds focus and asks again
     * if it does not.
     */
    selectionRevision: Int,
    onDone: () -> Unit,
    /**
     * Bumped whenever a *pointer* put the caret somewhere - a tap in a frame, or a new one.
     *
     * Separate from [selectionRevision], which every keystroke moves too. A keyboard the user
     * dismissed leaves this view focused and this session editing, so nothing notices it has gone
     * and there is no callback that would say. A tap in the text is the signal to ask for it back,
     * and only a tap: asking on every caret movement would mean asking on every letter typed.
     */
    keyboardRequest: Int,
    /** Hardware keys arriving while this view holds focus. */
    onKey: (KeyEvent) -> Boolean,
    /**
     * The keyboard refused to appear.
     *
     * Reported rather than swallowed: a soft keyboard that silently does not come up is the single
     * hardest thing to diagnose from a bug report, and the framework does tell us.
     */
    onKeyboardUnavailable: () -> Unit = {},
    modifier: Modifier = Modifier,
)
