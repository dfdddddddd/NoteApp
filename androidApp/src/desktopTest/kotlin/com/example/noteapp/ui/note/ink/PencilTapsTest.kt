package com.example.noteapp.ui.note.ink

import kotlin.test.Test
import kotlin.test.assertEquals

class PencilTapsTest {
    @Test
    fun withTwoNotesSideBySideATapIsForTheOneUsedLast() {
        val left = Any(); val right = Any()
        fun heard(action: Int) = listOf(left, right).map { PenTaps.isFor(it, action) }
        PenTaps.usedOn(left)
        PenTaps.usedOn(right)
        assertEquals(listOf(false, true), heard(Pointers.ACTION_PEN_TAPPED))
        PenTaps.usedOn(left)
        assertEquals(listOf(true, false), heard(Pointers.ACTION_PEN_SQUEEZED))
        assertEquals(listOf(true, true), heard(Pointers.ACTION_PEN_LET_GO), "one of them would go on erasing")
        assertEquals(listOf(true, true), heard(Pointers.ACTION_PEN_SQUEEZE_LOST))
        PenTaps.gone(left)
        assertEquals(listOf(false, true), heard(Pointers.ACTION_PEN_TAPPED), "the other note was closed")
        PenTaps.gone(right)
    }
}
