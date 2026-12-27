package com.example.noteapp.ui.note.text

import android.text.InputType
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.text.TextRange

/**
 * The soft keyboard, attached to a canvas.
 *
 * ## Why this is hand-written
 *
 * Android's soft keyboard talks to an [InputConnection], and every ready-made one comes attached to
 * an `EditText` or to Compose's `BasicTextField`. There is no text field here: the text is drawn on
 * the same canvas as the ink, at an arbitrary zoom, inside a frame that may be one of several on
 * the page. So the connection has to be written, and this is the riskiest part of milestone 4 -
 * autocorrect, prediction and gesture typing all come through these methods, and getting the
 * accounting wrong produces the "autocorrect ate my sentence" class of bug.
 *
 * ## The one decision that avoids most of that
 *
 * Composing text goes **into the document** as ordinary characters rather than being held aside
 * until the keyboard commits. So this class never holds a second copy of anything: every method
 * reads the editor's current state and writes back through it, and the keyboard's idea of the text
 * cannot drift from the document's because there is only one. The cost is that an abandoned
 * composition is a real edit that undo has to unwind, which is the right trade - it means a crash
 * mid-word keeps the word.
 *
 * ## What is tested and what is not
 *
 * Robolectric can drive every method here with real `InputConnection` calls, which is what the
 * tests do. What no test here can check is a real keyboard's *sequence* of calls: each vendor's
 * IME differs, gesture typing is undocumented, and the only way to know is to type on a device.
 */
class TextInputBridge(
    private val view: View,
    /** The editor to type into, or null when nothing is being edited. */
    private val editorProvider: () -> TextEditor?,
    /** Called when the keyboard asks for something that should end editing. */
    private val onDone: () -> Unit = {},
) {

    /** Fills in what kind of field this is, so the keyboard offers the right layout. */
    fun populate(outAttrs: EditorInfo) {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        // No action button: Return makes a paragraph, so a "Done" key would be a second, hidden
        // way to do something different.
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION or EditorInfo.IME_ACTION_NONE
        val editor = editorProvider()
        outAttrs.initialSelStart = editor?.let { flatOffsetOf(it, it.selection.start) } ?: 0
        outAttrs.initialSelEnd = editor?.let { flatOffsetOf(it, it.selection.end) } ?: 0
    }

    fun createConnection(): InputConnection = Connection()

    /**
     * Takes focus and asks for the keyboard. False means it did not come up.
     *
     * Three steps, and all three are needed. The framework only talks to the focused view, so
     * focus comes first - and it has to actually succeed, which is why the result is reported
     * rather than assumed. `restartInput` makes the framework ask for a fresh
     * [EditorInfo]: the one it holds describes the frame that *was* being edited, including its
     * selection, and a keyboard working from a stale one applies its corrections to the wrong
     * place. `showSoftInput` then asks, with no flags - `SHOW_IMPLICIT` lets the system decline,
     * which is reasonable for a tapped text field and wrong here, where the user has just chosen
     * the text tool and tapped the paper.
     */
    fun show(): Boolean {
        val focused = view.requestFocus()
        val manager = manager() ?: return false
        manager.restartInput(view)
        val shown = manager.showSoftInput(view, 0)
        return focused && shown
    }

    /**
     * Asks for the keyboard again without disturbing what it is doing.
     *
     * For a tap in text that is already being edited. [show] restarts the input, which is right
     * when the frame changes and wrong here: restarting throws away the keyboard's composing
     * region, so tapping to reposition the caret mid-word would lose the word's correction state.
     *
     * Needed because a keyboard the user dismissed - with the back gesture, or its own hide key -
     * leaves this view still focused and this session still editing, so nothing else notices it
     * has gone. There is no callback for "the keyboard went away". A tap is the signal.
     */
    fun reveal(): Boolean {
        val focused = view.hasFocus() || view.requestFocus()
        val manager = manager() ?: return false
        return focused && manager.showSoftInput(view, 0)
    }

    fun hide() {
        manager()?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /**
     * Makes the framework ask for a fresh [EditorInfo] without disturbing the keyboard.
     *
     * Needed when the caret moves to a *different* frame while editing continues. The keyboard is
     * holding an `EditorInfo` that describes the frame it was given, and a correction offered
     * against that one lands in the wrong place.
     */
    fun restart() {
        manager()?.restartInput(view)
    }

    /**
     * Tells the keyboard the selection moved, so its own state follows.
     *
     * Without this, a keyboard that tracks the caret for prediction and for double-space-to-period
     * keeps using a stale position, and its suggestions apply to the wrong word.
     */
    fun notifySelectionChanged() {
        val editor = editorProvider() ?: return
        val start = flatOffsetOf(editor, editor.selection.start)
        val end = flatOffsetOf(editor, editor.selection.end)
        val composing = editor.composingRange
        manager()?.updateSelection(
            view,
            start,
            end,
            composing?.let { flatOffsetOf(editor, it.start) } ?: -1,
            composing?.let { flatOffsetOf(editor, it.end) } ?: -1,
        )
    }

    private fun manager(): InputMethodManager? =
        view.context.getSystemService(InputMethodManager::class.java)

    private inner class Connection : BaseInputConnection(view, true) {

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val editor = editorProvider() ?: return false
            val value = text?.toString() ?: return false
            // A commit ends the composition and inserts the text: setComposing then finish, so
            // that whatever was being composed is replaced rather than appended to.
            if (editor.composingRange != null) {
                editor.setComposing(value)
                editor.finishComposing()
            } else {
                editor.insert(value)
            }
            notifySelectionChanged()
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val editor = editorProvider() ?: return false
            editor.setComposing(text?.toString().orEmpty())
            notifySelectionChanged()
            return true
        }

        override fun finishComposingText(): Boolean {
            editorProvider()?.finishComposing()
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            // The keyboard is asking to recompose text already in the document - which is what it
            // does to offer a correction on a word typed a moment ago. Marked, not selected: the
            // caret stays where it is, and if the user goes on to type a space instead, the word
            // is still there.
            val editor = editorProvider() ?: return false
            val from = positionOf(editor, minOf(start, end)) ?: return false
            val to = positionOf(editor, maxOf(start, end)) ?: return false
            editor.markComposing(TextRange(from, to))
            notifySelectionChanged()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            // Counted in UTF-16 units, not key presses: an emoji is two of them, and pressing
            // Backspace twice for it took the character before it as well.
            val editor = editorProvider() ?: return false
            val start = flatOffsetOf(editor, editor.selection.start)
            val end = flatOffsetOf(editor, editor.selection.end)
            if (afterLength > 0) {
                positionOf(editor, end + afterLength)?.let {
                    editor.deleteBeside(TextRange(editor.selection.end, it))
                }
            }
            if (beforeLength > 0) {
                positionOf(editor, (start - beforeLength).coerceAtLeast(0))?.let {
                    editor.deleteBeside(TextRange(it, editor.selection.start))
                }
            }
            notifySelectionChanged()
            return true
        }

        override fun deleteSurroundingTextInCodePoints(
            beforeLength: Int,
            afterLength: Int,
        ): Boolean {
            val editor = editorProvider() ?: return false
            val text = flatText(editor)
            val start = flatOffsetOf(editor, editor.selection.start).coerceIn(0, text.length)
            val end = flatOffsetOf(editor, editor.selection.end).coerceIn(0, text.length)
            val before = beforeLength.coerceIn(0, text.codePointCount(0, start))
            val after = afterLength.coerceIn(0, text.codePointCount(end, text.length))
            return deleteSurroundingText(
                start - text.offsetByCodePoints(start, -before),
                text.offsetByCodePoints(end, after) - end,
            )
        }

        override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence {
            val editor = editorProvider() ?: return ""
            val flat = flatText(editor)
            val end = flatOffsetOf(editor, editor.selection.start).coerceIn(0, flat.length)
            return flat.substring((end - length).coerceAtLeast(0), end)
        }

        override fun getTextAfterCursor(length: Int, flags: Int): CharSequence {
            val editor = editorProvider() ?: return ""
            val flat = flatText(editor)
            val start = flatOffsetOf(editor, editor.selection.end).coerceIn(0, flat.length)
            return flat.substring(start, (start + length).coerceAtMost(flat.length))
        }

        override fun getSelectedText(flags: Int): CharSequence? {
            val editor = editorProvider() ?: return null
            if (!editor.hasSelection) return null
            return editor.copy()?.joinToString("\n") { it.text }
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            val editor = editorProvider() ?: return false
            val from = positionOf(editor, start) ?: return false
            val to = positionOf(editor, end) ?: return false
            editor.select(TextRange(from, to))
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            onDone()
            return true
        }

        override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean {
            // Some keyboards send Backspace as a key event rather than as a deletion. Handling it
            // here as well is what stops Backspace doing nothing on those.
            val editor = editorProvider() ?: return false
            if (event == null || event.action != android.view.KeyEvent.ACTION_DOWN) return false
            return when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DEL -> {
                    editor.backspace()
                    notifySelectionChanged()
                    true
                }
                android.view.KeyEvent.KEYCODE_FORWARD_DEL -> {
                    editor.deleteForward()
                    notifySelectionChanged()
                    true
                }
                android.view.KeyEvent.KEYCODE_ENTER -> {
                    editor.splitParagraph()
                    notifySelectionChanged()
                    true
                }
                else -> false
            }
        }
    }

    companion object {
        /**
         * The whole frame's text as one string, which is the only shape an [InputConnection]
         * understands.
         *
         * Paragraphs are separate objects here, so this is a flattening with a newline between
         * each - and [flatOffsetOf] and [positionOf] are its inverse. The keyboard only ever asks
         * for a few characters either side of the caret, so this is not on the typing path; it is
         * on the *prediction* path, which runs after.
         */
        fun flatText(editor: TextEditor): String =
            editor.paragraphs.joinToString("\n") { it.text }

        /** A position as an offset into [flatText]. */
        fun flatOffsetOf(editor: TextEditor, position: TextPosition): Int {
            val paragraphs = editor.paragraphs
            var offset = 0
            val index = position.paragraph.coerceIn(0, maxOf(0, paragraphs.lastIndex))
            for (which in 0 until index) {
                offset += paragraphs[which].length + 1
            }
            return offset + position.offset.coerceAtLeast(0)
        }

        /** An offset into [flatText] back as a position, or null when it is out of range. */
        fun positionOf(editor: TextEditor, flatOffset: Int): TextPosition? {
            if (flatOffset < 0) return null
            val paragraphs = editor.paragraphs
            if (paragraphs.isEmpty()) return TextPosition.START
            var remaining = flatOffset
            for ((index, paragraph) in paragraphs.withIndex()) {
                if (remaining <= paragraph.length) return TextPosition(index, remaining)
                remaining -= paragraph.length + 1
            }
            return TextPosition(paragraphs.lastIndex, paragraphs.last().length)
        }
    }
}
