package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.cursorOver
import com.example.noteapp.ui.note.canvas.turnedBy
import com.example.noteapp.ui.note.ink.CanvasEvent
import com.example.noteapp.ui.note.ink.PointerReader
import com.example.noteapp.ui.note.ink.Pointers
import com.example.noteapp.ui.note.ink.actionMasked
import com.example.noteapp.ui.note.ink.getPointerId
import com.example.noteapp.ui.note.ink.getToolType
import com.example.noteapp.ui.note.ink.getX
import com.example.noteapp.ui.note.ink.pointerCount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MouseTest {
    private val start = Viewport(scale = 1f, offsetXPx = 100f, offsetYPx = 50f)
    private val at = Offset(300f, 200f)

    @Test
    fun theWheelScrollsAndWithCtrlItZoomsWhereThePointerIs() {
        val down = start.turnedBy(Offset(0f, 1f), at, ctrl = false, shift = false)
        assertTrue(down.offsetYPx < start.offsetYPx && down.offsetXPx == start.offsetXPx, "what is below comes up")
        for (turned in listOf(Offset(0f, 1f), Offset(1f, 0f))) {
            val aside = start.turnedBy(turned, at, ctrl = false, shift = true)
            assertTrue(aside.offsetXPx < start.offsetXPx && aside.offsetYPx == start.offsetYPx)
        }
        val both = start.turnedBy(Offset(0.5f, 0.25f), at, ctrl = false, shift = false)
        assertTrue(both.offsetXPx < start.offsetXPx && both.offsetYPx < start.offsetYPx, "two fingers on a touchpad")
        val closer = start.turnedBy(Offset(0f, -1f), at, ctrl = true, shift = false)
        assertTrue(closer.scale > 1f)
        assertEquals(start.toPageX(at.x), closer.toPageX(at.x), 0.01f)
        assertEquals(start.toPageY(at.y), closer.toPageY(at.y), 0.01f)
    }

    @Test
    fun withTheZoomLockedTheWheelOnlyScrolls() {
        val locked = start.copy(zoomLocked = true)
        assertEquals(locked, locked.turnedBy(Offset(0f, -1f), at, ctrl = true, shift = false))
        assertTrue(locked.turnedBy(Offset(0f, 1f), at, ctrl = false, shift = false).offsetYPx < locked.offsetYPx)
    }

    @Test
    fun thePointerShowsWhatAClickDoes() {
        assertEquals(PointerIcon.Crosshair, cursorOver(Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)))
        assertEquals(PointerIcon.Text, cursorOver(Tool.Text))
    }

    private fun change(id: Long, x: Float, pressed: Boolean, before: Boolean, type: PointerType = PointerType.Mouse) =
        PointerInputChange(
            PointerId(id), 10, Offset(x, 0f), pressed, 1f, 9, Offset(x, 0f), before, false, type,
        )

    private val reader = PointerReader()
    private fun read(vararg changes: PointerInputChange): List<CanvasEvent> = reader.read(PointerEvent(changes.toList()))

    @Test
    fun aDragIsReportedAsAndroidWould() {
        val down = read(change(1, 5f, pressed = true, before = false)).single()
        assertEquals(Pointers.ACTION_DOWN, down.actionMasked)
        assertEquals(Pointers.TOOL_TYPE_MOUSE, down.getToolType(0))
        val move = read(change(1, 9f, pressed = true, before = true)).single()
        assertEquals(Pointers.ACTION_MOVE, move.actionMasked)
        assertEquals(9f, move.getX(0))
        assertEquals(Pointers.ACTION_UP, read(change(1, 9f, pressed = false, before = true)).single().actionMasked)
    }

    @Test
    fun theHandUnderAPenIsNotThere() {
        fun hand(pressed: Boolean, before: Boolean) = change(1, 0f, pressed, before, PointerType.Touch)
        fun pen(x: Float, pressed: Boolean, before: Boolean) = change(2, x, pressed, before, PointerType.Stylus)
        assertEquals(Pointers.ACTION_DOWN, read(hand(true, false)).single().actionMasked)
        // The pen comes: what the hand began is taken back, and the pen begins by itself.
        val comes = read(hand(true, true), pen(5f, true, false))
        assertEquals(listOf(Pointers.ACTION_CANCEL, Pointers.ACTION_DOWN), comes.map { it.actionMasked })
        assertEquals(1 to Pointers.TOOL_TYPE_STYLUS, comes.last().pointerCount to comes.last().getToolType(0))
        assertTrue(reader.isPalm(PointerId(1)))
        val another = change(3, 9f, true, false, PointerType.Touch)
        assertEquals(listOf(Pointers.ACTION_MOVE to 1), read(hand(true, true), pen(8f, true, true), another).map { it.actionMasked to it.pointerCount })
        assertEquals(listOf(Pointers.ACTION_UP to 1), read(hand(true, true), pen(8f, false, true)).map { it.actionMasked to it.pointerCount })
        assertEquals(emptyList(), read(hand(true, true)), "still lying there after the pen has left")
        assertEquals(emptyList(), read(hand(false, true)))
        assertEquals(Pointers.ACTION_DOWN, read(hand(true, false)).single().actionMasked, "a finger again")
    }

    @Test
    fun whatTheSystemTakesAwayIsCancelled() {
        assertEquals(null, reader.lost(PointerEvent(listOf(change(1, 5f, pressed = false, before = true)))), "nothing was begun")
        read(change(1, 5f, pressed = true, before = false))
        assertEquals(null, reader.lost(PointerEvent(listOf(change(1, 5f, pressed = true, before = true)))), "somebody else's use of it")
        assertEquals(Pointers.ACTION_CANCEL, reader.lost(PointerEvent(listOf(change(1, 5f, pressed = false, before = true))))?.actionMasked)
        assertEquals(null, reader.lost(PointerEvent(listOf(change(1, 5f, pressed = false, before = true)))), "once")
        read(change(1, 5f, pressed = true, before = false))
        read(change(1, 5f, pressed = false, before = true))
        assertEquals(null, reader.lost(PointerEvent(listOf(change(1, 5f, pressed = false, before = true)))), "it was finished before")
    }

    @Test
    fun fingersComeAndGoOneByOne() {
        val both = read(change(1, 0f, true, false, PointerType.Touch), change(2, 50f, true, false, PointerType.Touch))
        assertEquals(listOf(Pointers.ACTION_DOWN to 1, Pointers.ACTION_POINTER_DOWN to 2), both.map { it.actionMasked to it.pointerCount })
        val one = read(change(1, 0f, false, true, PointerType.Touch), change(2, 50f, true, true, PointerType.Touch)).single()
        assertEquals(Pointers.ACTION_POINTER_UP, one.actionMasked)
        assertEquals(2, one.pointerCount, "the one that leaves is still among them")
        val last = read(change(2, 50f, false, true, PointerType.Touch)).single()
        assertEquals(Pointers.ACTION_UP to 2, last.actionMasked to last.getPointerId(0))
    }
}
