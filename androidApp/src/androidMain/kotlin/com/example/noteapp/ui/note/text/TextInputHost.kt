package com.example.noteapp.ui.note.text

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.viewinterop.AndroidView
import com.example.noteapp.core.text.TextEditor
import android.view.KeyEvent as AndroidKeyEvent

/**
 * An all-but-invisible view that owns the keyboard's connection to the canvas.
 *
 * ## Why a view at all
 *
 * Android's input method framework talks to a `View`: `onCreateInputConnection` is a view method,
 * `showSoftInput` takes a view, `updateSelection` takes a view, and the framework will only talk
 * to the view that currently holds **focus**. The text here is drawn on a canvas, which in the
 * Compose path is not a view of its own. So the keyboard is given a tiny view to talk to, and it
 * forwards everything to the shared editor. Both canvas surfaces then get the keyboard from the
 * same code.
 *
 * ## One pixel, not none
 *
 * This view used to be zero by zero, which is the obvious thing to make an invisible view and the
 * reason the keyboard never appeared. From target SDK 28 onwards `View.canTakeFocus` requires the
 * view to have a size, so a zero-sized view can never be focused, and an unfocused view is never
 * asked for an `InputConnection`. It now measures itself to exactly one pixel and ignores whatever
 * the parent offers - which also stops it being stretched over the canvas, as a plain `View` under
 * Compose's `AndroidView` otherwise is.
 *
 * ## Why it handles hardware keys too
 *
 * A physical keyboard's events go to the focused view. While a frame is being edited that is this
 * view, not the composition, so a key the keyboard's IME did not swallow has to be forwarded from
 * here into the same table-driven handler the composition uses. Without that the two focus owners
 * each had half the keyboard: a hardware key either typed or vanished depending on which of them
 * happened to hold focus, which is exactly how it behaved.
 */
class TextInputHostView(context: Context) : View(context) {

    var bridge: TextInputBridge? = null

    /**
     * True while a frame is being edited.
     *
     * Gates [onCheckIsTextEditor], so the keyboard comes up when there is somewhere to type and
     * not merely because this view took focus.
     */
    var editing: Boolean = false

    /** Hardware keys the IME did not consume. Returns true when the editor took the key. */
    var onKey: ((AndroidKeyEvent) -> Boolean)? = null

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        // One pixel with nothing to say; what is typed is heard from the page.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        // Nothing is drawn; it exists to hold a connection. It must be in the hierarchy and
        // attached to the window, or the keyboard has nothing to target.
        layoutParams = ViewGroup.LayoutParams(1, 1)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Deliberately not `getDefaultSize`: that returns whatever the parent offers, which under
        // `AndroidView` is the whole canvas.
        setMeasuredDimension(1, 1)
    }

    override fun onCheckIsTextEditor(): Boolean = editing && bridge != null

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val bridge = bridge ?: return null
        if (!editing) return null
        bridge.populate(outAttrs)
        return bridge.createConnection()
    }

    override fun onKeyDown(keyCode: Int, event: AndroidKeyEvent): Boolean =
        onKey?.invoke(event) == true || super.onKeyDown(keyCode, event)
}

/**
 * Puts a [TextInputHostView] in the composition and wires a bridge to it.
 *
 * The bridge is created once per view rather than per recomposition: a new
 * [android.view.inputmethod.InputConnection] mid-composition makes the keyboard restart, which
 * loses the composing word.
 */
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
    val holder = remember { arrayOfNulls<TextInputHostView>(1) }
    // The editor the keyboard was last told about. Moving the caret into another text box keeps
    // `editing` true, so nothing else would notice that the EditorInfo now describes the wrong
    // frame - and a correction offered against the old one lands in the wrong place.
    val lastEditor = remember { arrayOfNulls<Any>(1) }

    AndroidView(
        factory = { context ->
            TextInputHostView(context).also { view ->
                view.bridge = TextInputBridge(
                    view = view,
                    editorProvider = editorProvider,
                    onDone = onDone,
                )
                holder[0] = view
            }
        },
        modifier = modifier,
        update = { view ->
            // Set during the apply pass, before the effects below run, so the view already claims
            // to be a text editor by the time the keyboard is asked for.
            view.editing = editing
            view.onKey = { onKey(KeyEvent(it)) }
            holder[0] = view
        },
    )

    LaunchedEffect(editing) {
        val view = holder[0] ?: return@LaunchedEffect
        if (editing) {
            if (!view.bridge!!.show()) onKeyboardUnavailable()
        } else {
            view.bridge?.hide()
            view.clearFocus()
        }
    }

    // A tap in the text asks for the keyboard again, whether or not it was already asked. This is
    // what makes a dismissed keyboard come back without leaving and re-entering the text tool.
    LaunchedEffect(keyboardRequest) {
        val view = holder[0] ?: return@LaunchedEffect
        if (!editing) return@LaunchedEffect
        if (view.bridge?.reveal() == false) onKeyboardUnavailable()
    }

    LaunchedEffect(selectionRevision, editing) {
        val view = holder[0] ?: return@LaunchedEffect
        if (!editing) {
            lastEditor[0] = null
            return@LaunchedEffect
        }
        val editor = editorProvider()
        if (editor !== lastEditor[0]) {
            lastEditor[0] = editor
            view.bridge?.restart()
        }
        if (!view.hasFocus()) {
            if (!view.bridge!!.show()) onKeyboardUnavailable()
        } else {
            view.bridge?.notifySelectionChanged()
        }
    }
}

/** The character the key produces, with the keyboard's own layout and shift state applied. */
actual fun KeyEvent.typedText(): String? = nativeKeyEvent.unicodeChar.takeIf { it != 0 }?.let { String(Character.toChars(it)) }
