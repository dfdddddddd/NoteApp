package com.example.noteapp.ui.note.tools

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class SelectionMenuPlaceTest {
    /** A menu of 400 by 48 on a screen of 1000 by 800. The turning handle is [handle] over what is selected. */
    private fun place(left: Float, top: Float, right: Float, bottom: Float, handle: Float = 40f, width: Int = 400, height: Int = 800) = placeSelectionMenu(
        SelectionOnScreen(left, top, right, bottom, top - handle), IntSize(width, 48), IntSize(1000, height),
        clearance = 30f, far = 96f, topInset = 8f, bottomInset = 72f,
    )

    @Test fun itIsOverTheMiddleOfWhatIsSelectedAndClearOfTheHandleThatTurnsIt() =
        assertEquals(IntOffset(300, 400 - 40 - 30 - 48), place(450f, 400f, 550f, 500f))

    @Test fun itIsBelowWhereThereIsNoRoomAbove() {
        assertEquals(IntOffset(300, 8), place(450f, 8f + 48 + 30 + 40, 550f, 200f))
        assertEquals(IntOffset(300, 230), place(450f, 8f + 48 + 30 + 39, 550f, 200f))
    }

    @Test fun itIsBelowWhereTheHandleIsFarUp() {
        assertEquals(530, place(450f, 400f, 550f, 500f, handle = 97f).y)
        // Unless there is no room there.
        assertEquals(500 - 97 - 30 - 48, place(450f, 500f, 550f, 700f, handle = 97f).y)
    }

    @Test fun itIsAtTheTopWhereWhatIsSelectedFillsTheScreen() =
        assertEquals(IntOffset(300, 8), place(0f, 20f, 1000f, 790f))

    @Test fun itNeverLeavesTheScreen() {
        assertEquals(0, place(0f, 400f, 50f, 500f).x)
        assertEquals(600, place(950f, 400f, 1000f, 500f).x)
        // Scrolled away: up, down, and to the side.
        assertEquals(8, place(450f, -900f, 550f, -800f).y)
        assertEquals(800 - 72 - 48, place(450f, 1900f, 550f, 2000f).y)
        assertEquals(0, place(-900f, 400f, -800f, 500f).x)
        // Wider than the screen, and on a screen with room for nothing.
        assertEquals(0, place(450f, 400f, 550f, 500f, width = 1200).x)
        assertEquals(8, place(450f, 60f, 550f, 90f, height = 100).y)
    }

    @Test fun itIsAtTheTopWhileItIsNotKnownWhereTheSelectionIs() =
        assertEquals(IntOffset(300, 8), placeSelectionMenu(null, IntSize(400, 48), IntSize(1000, 800), 30f, 96f, 8f, 72f))
}
