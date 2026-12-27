package com.example.noteapp.ui.math

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.core.math.MathSampleStore
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.ui.theme.NoteAppTheme
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MathSamplesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val folder = TemporaryFolder()

    private val store by lazy { MathSampleStore(FileSystem.SYSTEM, File(folder.root, "samples").toOkioPath()) }
    private val shared = ArrayList<String>()
    private var left = 0
    private lateinit var model: MathSamplesViewModel

    private fun show() {
        model = MathSamplesViewModel(store)
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { MathSamplesScreen(model, { left++ }, { shared += it.decodeToString() }) } }
        until("open") { !model.state.value.loading }
    }

    private fun until(what: String, condition: () -> Boolean) = compose.waitUntil(what, 10_000) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); condition() }
    private fun tap(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun write(from: Float = 50f, id: Int = 0) = compose.onNodeWithTag(MATH_PAD_TAG).performTouchInput {
        down(id, Offset(from, 60f)); moveTo(id, Offset(from + 40f, 90f)); moveTo(id, Offset(from + 60f, 60f)); up(id)
    }
    private val state get() = model.state.value
    private val ink = InkStroke("i", floatArrayOf(1f, 2f), floatArrayOf(1f, 2f), longArrayOf(0, 5))

    @Test
    fun whatIsWrittenIsKeptWhenGoingOnAndIsThereWhenGoingBack() {
        show()
        write()
        write(200f)
        assertEquals(2, state.strokes.size)
        compose.onNodeWithTag(MATH_COUNT_TAG).assertTextContains("1 of ${MathPrompts.ALL.size} written")
        tap(MATH_NEXT_TAG)
        until("second") { state.index == 1 && !state.loading }
        assertEquals(emptyList(), state.strokes)
        assertEquals(2, store.load(MathPrompts.ALL[0])!!.strokes.size)
        tap(MATH_PREVIOUS_TAG)
        until("first") { state.index == 0 && !state.loading }
        assertEquals(2, state.strokes.size)
        assertEquals(1, state.done)
    }

    @Test
    fun theEquationToWriteIsShownAndSaid() {
        show()
        compose.onNodeWithContentDescription("3x+5=20").assertExists()
        tap(MATH_NEXT_TAG)
        until("second") { state.index == 1 && !state.loading }
        compose.onNodeWithContentDescription("7-4=3").assertExists()
        assertEquals(emptySet(), store.written(), "skipped, not written")
    }

    @Test
    fun undoTakesBackTheLastStrokeAndClearAllOfThem() {
        show()
        write(); write(200f); write(300f)
        tap(MATH_UNDO_TAG)
        assertEquals(2, state.strokes.size)
        tap(MATH_CLEAR_TAG)
        assertEquals(0, state.strokes.size)
    }

    @Test
    fun clearingOneThatWasKeptTakesItAway() {
        store.save(MathPrompts.ALL[0], listOf(ink))
        show()
        assertEquals(1, state.index, "opens at the first that is not written")
        tap(MATH_PREVIOUS_TAG)
        until("first") { state.index == 0 && !state.loading }
        tap(MATH_CLEAR_TAG)
        assertEquals(0, state.done)
        tap(MATH_NEXT_TAG)
        until("second") { state.index == 1 && !state.loading }
        assertNull(store.load(MathPrompts.ALL[0]))
    }

    @Test
    fun whatIsWrittenIsKeptWhenTheAppIsLeft() {
        show()
        write()
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        until("kept") { store.written() == setOf(MathPrompts.ALL[0].id) }
    }

    @Test
    @Config(qualifiers = "+xhdpi")
    fun strokesHaveTheirPlaceInDpAndTheirTimes() {
        show()
        assertEquals(2f, compose.density.density)
        write()
        val stroke = state.strokes.single()
        assertEquals(50f, stroke.x.first() * compose.density.density, 0.5f)
        assertTrue(stroke.timeMillis.last() > stroke.timeMillis.first())
        assertEquals(stroke.x.size, stroke.timeMillis.size)
    }

    @Test
    fun aSecondFingerDoesNotSpoilWhatTheFirstOneWrites() {
        show()
        compose.onNodeWithTag(MATH_PAD_TAG).performTouchInput {
            down(0, Offset(50f, 60f)); moveTo(0, Offset(80f, 60f)); down(1, Offset(400f, 200f)); moveTo(1, Offset(420f, 220f)); moveTo(0, Offset(100f, 60f)); up(1); up(0)
        }
        assertTrue(state.strokes.single().x.max() * compose.density.density < 150f)
    }

    @Test
    fun allOfThemAreSharedAsOneFileWithTheOneOnThePaper() {
        store.save(MathPrompts.ALL[5], listOf(ink))
        show()
        write()
        tap(MATH_MORE_TAG)
        tap(MATH_SHARE_TAG)
        until("shared") { shared.isNotEmpty() }
        for (i in listOf(0, 5)) assertTrue("\"id\":\"${MathPrompts.ALL[i].id}\"" in shared.single(), shared.single())
    }

    @Test
    fun withNothingWrittenThereIsNothingToShare() {
        show()
        tap(MATH_MORE_TAG)
        tap(MATH_SHARE_TAG)
        assertEquals(1, org.robolectric.shadows.ShadowToast.shownToastCount())
        assertEquals(emptyList(), shared)
    }

    @Test
    fun aHandRestingOnThePaperWritesNothingOnceThereIsAPen() {
        show()
        fun touch(type: Int, y: Float) {
            // As the system sends them: only the tool tells a pen from a hand.
            val pad = compose.onNodeWithTag(MATH_PAD_TAG).fetchSemanticsNode().boundsInRoot
            val view = compose.activity.window.decorView
            val start = android.os.SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, at: Long) {
                val properties = arrayOf(android.view.MotionEvent.PointerProperties().apply { id = 0; toolType = type })
                val coords = arrayOf(android.view.MotionEvent.PointerCoords().apply { this.x = pad.left + x; this.y = pad.top + y; pressure = 1f; size = 1f })
                val event = android.view.MotionEvent.obtain(start, start + at, action, 1, properties, coords, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
                view.dispatchTouchEvent(event)
                event.recycle()
            }
            send(android.view.MotionEvent.ACTION_DOWN, 50f, 0); send(android.view.MotionEvent.ACTION_MOVE, 90f, 10); send(android.view.MotionEvent.ACTION_UP, 95f, 20)
            compose.waitForIdle()
        }
        touch(android.view.MotionEvent.TOOL_TYPE_FINGER, 40f)
        assertEquals(1, state.strokes.size, "without a pen, a finger writes")
        touch(android.view.MotionEvent.TOOL_TYPE_STYLUS, 80f)
        touch(android.view.MotionEvent.TOOL_TYPE_FINGER, 120f)
        assertEquals(2, state.strokes.size)
    }

    @Test
    fun allAreDeletedOnlyAfterAsking() {
        store.save(MathPrompts.ALL[5], listOf(ink))
        show()
        tap(MATH_MORE_TAG)
        tap(MATH_DELETE_TAG)
        assertEquals(1, store.written().size)
        compose.onNodeWithText("Delete").performClick()
        until("deleted") { store.written().isEmpty() && !state.loading && state.done == 0 }
    }

    @Test
    fun theLastOneEndsIt() {
        for (prompt in MathPrompts.ALL.dropLast(1)) store.save(prompt, listOf(ink))
        show()
        assertEquals(MathPrompts.ALL.lastIndex, state.index)
        write()
        tap(MATH_NEXT_TAG)
        assertEquals(1, left)
    }

    @Test
    fun whatCannotBeKeptStaysOnThePaper() {
        // A file where the folder should be.
        File(folder.root, "samples").writeText("")
        show()
        write()
        tap(MATH_NEXT_TAG)
        until("told") { org.robolectric.shadows.ShadowToast.shownToastCount() > 0 && !state.loading }
        assertEquals(0, state.index)
        assertEquals(1, state.strokes.size)
        File(folder.root, "samples").delete()
        tap(MATH_NEXT_TAG)
        until("kept after all") { state.index == 1 && !state.loading }
        assertEquals(1, store.load(MathPrompts.ALL[0])!!.strokes.size)
    }
}
