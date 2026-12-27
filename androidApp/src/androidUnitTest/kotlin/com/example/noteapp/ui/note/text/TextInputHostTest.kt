package com.example.noteapp.ui.note.text

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.ui.note.canvas.TestClock
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The view the keyboard talks to.
 *
 * ## The bug these exist for
 *
 * On a device, Samsung's keyboard never appeared and a hardware keyboard typed a letter or two and
 * then nothing. One cause was in this file and is pinned below: the view was zero by zero, and
 * from target SDK 28 onwards `View.canTakeFocus` requires a size - so it could never be focused,
 * and the input method framework only ever asks the *focused* view for an `InputConnection`. The
 * keyboard had nothing to attach to and said nothing about it.
 *
 * The other cause was that hardware keys went to whichever of two focus owners happened to hold
 * focus, and only one of them typed. This view now forwards what the IME did not take.
 *
 * ## What is still not covered
 *
 * Whether a real IME then behaves. Robolectric has no input method, so the sequence of calls a
 * keyboard makes - and gesture typing especially - remains a device question.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TextInputHostTest {

    private class Fixture {
        val clock = TestClock()
        private val store = NoteStore(
            FakeFileSystem().apply {
                allowDeletingOpenFiles = true
                allowClobberingEmptyDirectories = true
            },
            "/library".toPath(),
            clock,
            random = kotlin.random.Random(7),
        )
        val note = store.create(
            noteId = NoteId("note000000000013"),
            actor = ActorId("actorAAAAAAA"),
            title = "Keyboard",
        )
        private val block = note.document.addTextBlock(note.state.firstPage()!!)
        val editor = TextEditor(note.document, block, clock)

        val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = TextInputHostView(activity)
        var keys = mutableListOf<Int>()

        init {
            val root = FrameLayout(activity)
            activity.setContentView(root)
            root.addView(host, ViewGroup.LayoutParams(1, 1))
            host.bridge = TextInputBridge(view = host, editorProvider = { editor })
            host.onKey = { event ->
                keys += event.keyCode
                event.keyCode == KeyEvent.KEYCODE_A
            }
            // A real layout pass, which is what gives the view a size to be focusable with.
            root.measure(
                View.MeasureSpec.makeMeasureSpec(1_000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1_400, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 1_000, 1_400)
        }
    }

    /**
     * The one that mattered: a size, whatever the parent offers.
     *
     * Zero means it can never be focused and the keyboard can never attach. Taking the parent's
     * offer - which is what a plain `View` does, and what it did under `AndroidView` - means it is
     * stretched across the whole canvas instead.
     */
    @Test
    fun theHostIsExactlyOnePixelAndNeverZero() {
        val f = Fixture()
        f.host.measure(
            View.MeasureSpec.makeMeasureSpec(1_000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1_400, View.MeasureSpec.EXACTLY),
        )

        assertEquals(1, f.host.measuredWidth)
        assertEquals(1, f.host.measuredHeight)
        assertTrue(f.host.isFocusable)
        assertTrue(f.host.isFocusableInTouchMode)
    }

    /** No frame being edited means no keyboard, even though the view is still in the tree. */
    @Test
    fun theHostIsOnlyATextEditorWhileAFrameIsBeingEdited() {
        val f = Fixture()
        f.host.editing = false
        assertFalse(f.host.onCheckIsTextEditor())
        assertNull(f.host.onCreateInputConnection(EditorInfo()))

        f.host.editing = true
        assertTrue(f.host.onCheckIsTextEditor())
        assertNotNull(f.host.onCreateInputConnection(EditorInfo()))
    }

    /**
     * The keyboard is told where the caret is before it draws its first suggestion.
     *
     * An `EditorInfo` describing offset zero while the caret is elsewhere is how a keyboard comes
     * to replace the wrong word.
     */
    @Test
    fun theEditorInfoCarriesTheCurrentSelection() {
        val f = Fixture()
        f.editor.insert("hello")
        f.host.editing = true

        val info = EditorInfo()
        f.host.onCreateInputConnection(info)

        assertEquals(5, info.initialSelStart)
        assertEquals(5, info.initialSelEnd)
    }

    /**
     * Hardware keys reach the editor from here.
     *
     * While a frame is being edited this view holds focus, so these events never reach the
     * composition. Before, they were simply lost - which is why typing on a Bluetooth keyboard
     * produced a letter or two and then nothing, depending on who held focus at the time.
     */
    @Test
    fun hardwareKeysAreForwardedToTheEditor() {
        val f = Fixture()
        f.host.editing = true

        val taken = f.host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A))
        val ignored = f.host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F5))

        assertEquals(listOf(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_F5), f.keys)
        assertTrue(taken, "a key the editor claimed should be consumed")
        assertFalse(ignored, "a key the editor refused should be passed on")
    }

    /** Asking for the keyboard focuses the view first, because nothing else is listened to. */
    @Test
    fun showingTheKeyboardTakesFocus() {
        val f = Fixture()
        f.host.editing = true

        val shown = f.host.bridge!!.show()

        assertTrue(f.host.hasFocus(), "the host must hold focus or the IME ignores it")
        assertTrue(shown, "show() should report that the keyboard was asked for")
    }
}
