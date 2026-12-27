package com.example.noteapp.ui.note.tools

import android.view.MotionEvent
import com.example.noteapp.core.tools.fingerActionFor
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The toggle's setting, through the real input handler: a finger stroke draws or pans. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class FingerToggleTest {

    private fun CanvasInputFixture.fingerStroke() {
        val from = screenOf(100f, 100f)
        val to = screenOf(300f, 200f)
        straightDrag(MotionEvent.TOOL_TYPE_FINGER, from.first, from.second, to.first, to.second)
    }

    @Test
    fun withFingerDrawingOnAFingerDrawsEvenAfterAPenWasSeen() {
        val f = CanvasInputFixture()
        f.controller.stylusSeen = true
        f.controller.fingerAction = fingerActionFor(true)

        f.fingerStroke()

        assertEquals(1, f.totalStrokes)
    }

    @Test
    fun withFingerDrawingOffAFingerPansAndDrawsNothing() {
        val f = CanvasInputFixture()
        f.controller.fingerAction = fingerActionFor(false)
        val before = f.viewport

        f.fingerStroke()

        assertEquals(0, f.totalStrokes)
        assertEquals(true, f.viewport != before, "the finger should have panned the page")
    }
}
