package com.example.noteapp.ui.note.text

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.text.TextEditor
import kotlinx.coroutines.delay

/** The keyboard types into the field of [TextInputAnchor], which knows about dead keys and other ways of writing. */
actual fun KeyEvent.typedText(): String? = null

/**
 * What is being typed into the field, on its way to the text on the canvas.
 *
 * The field keeps what was typed for a while. Emptying it after each letter would be simpler, but the next
 * letter may be there before the field knows it is empty, and would bring the ones before it along.
 *
 * @param base stands in the field before anything is typed, and is never in the note. A keyboard on glass has no
 *   backspace *key* that could be heard: it takes a letter out of the field, and out of an empty one it cannot.
 */
internal class TypedText(private val base: String = "", private val editor: () -> TextEditor?) {
    var field by mutableStateOf(TextFieldValue(base, TextRange(base.length)))
        private set

    /** How much of the field, from its beginning, is finished and in the note. */
    private var taken = base

    fun changed(value: TextFieldValue) {
        val editor = editor()
        if (editor == null) { reset(); return }
        val kept = value.text.commonPrefixWith(taken)
        // The keyboard took back something finished, to write it differently: `´` and then `e`.
        repeat(taken.length - kept.length) { editor.backspace() }
        val unfinished = value.composition
        val finished = value.text.substring(kept.length, unfinished?.min?.coerceAtLeast(kept.length) ?: value.text.length)
        if (editor.composingRange != null && (finished.isNotEmpty() || unfinished == null)) {
            editor.setComposing(finished)
            editor.finishComposing()
        } else if (finished.isNotEmpty()) {
            editor.insert(finished)
        }
        taken = kept + finished
        if (unfinished != null) editor.setComposing(value.text.substring(taken.length))
        // All of the base was taken away: there has to be something for the next backspace.
        if (base.isNotEmpty() && value.text.isEmpty()) reset() else field = value
    }

    /** Nothing has been typed for a while, so nothing is on its way. */
    fun rest() { if (field.composition == null) reset() }

    /** What was begun is left as it is. */
    fun leave() {
        editor()?.takeIf { it.composingRange != null }?.finishComposing()
        reset()
    }

    private fun reset() { field = TextFieldValue(base, TextRange(base.length)); taken = base }
}

/** See [TypedText]. More than one, for a finger that stays on the backspace. Empty where that is a key. */
internal expect val typedTextBase: String

@Composable
actual fun TextInputAnchor(
    editorProvider: () -> TextEditor?,
    editing: Boolean,
    selectionRevision: Int,
    onDone: () -> Unit,
    keyboardRequest: Int,
    onKey: (KeyEvent) -> Boolean,
    onKeyboardUnavailable: () -> Unit,
    modifier: Modifier,
) {
    if (!editing) return
    val focus = remember { FocusRequester() }
    val typed = remember { TypedText(typedTextBase, editorProvider) }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        typed.field, typed::changed,
        // Seen by nobody, but there: what has no size is given no letters.
        modifier.size(1.dp).alpha(0f).focusRequester(focus).onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent(onKey),
        // The field does not know what stands before it in the note, so it would begin a sentence after every rest.
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
    )
    LaunchedEffect(typed.field) {
        delay(REST_MILLIS)
        typed.rest()
    }
    LaunchedEffect(keyboardRequest, selectionRevision) { if (!focused) runCatching { focus.requestFocus() } }
    DisposableEffect(typed) { onDispose { typed.leave() } }
}

private const val REST_MILLIS = 2_000L
