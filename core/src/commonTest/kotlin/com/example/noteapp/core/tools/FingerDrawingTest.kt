package com.example.noteapp.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FingerDrawingTest {
    @Test
    fun theToggleShowsWhatAFingerWillDo() {
        assertTrue(fingerDraws(FingerAction.DRAW, stylusSeen = true))
        assertFalse(fingerDraws(FingerAction.PAN_AND_ZOOM, stylusSeen = false))
        assertTrue(fingerDraws(FingerAction.AUTO, stylusSeen = false), "no pen yet: a finger draws")
        assertFalse(fingerDraws(FingerAction.AUTO, stylusSeen = true), "a pen was seen: a finger pans")
    }

    /** Once chosen, a pen turning up must not quietly undo the choice. */
    @Test
    fun theToggleAlwaysChoosesExplicitly() {
        assertEquals(FingerAction.DRAW, fingerActionFor(true))
        assertEquals(FingerAction.PAN_AND_ZOOM, fingerActionFor(false))
        assertTrue(fingerDraws(fingerActionFor(true), stylusSeen = true))
    }

    /** What the router does must agree with what the toggle says. */
    @Test
    fun theRouterAgreesWithTheToggle() {
        val pen = Tool.Pen(ToolPalette().activePen)
        for (draws in listOf(true, false)) {
            val intent = InputRouter.decide(
                pointer = PointerTool.FINGER,
                activeTool = pen,
                palette = ToolPalette(),
                fingerAction = fingerActionFor(draws),
                stylusSeen = true,
            )
            assertEquals(draws, intent is PointerIntent.Draw, "draws=$draws gave $intent")
        }
    }

    @Test
    fun twoFingersPanWhateverTheToggleSays() {
        val intent = InputRouter.decide(
            pointer = PointerTool.FINGER,
            activeTool = Tool.Pen(ToolPalette().activePen),
            palette = ToolPalette(),
            fingerAction = FingerAction.DRAW,
            concurrentPointers = 2,
        )
        assertEquals(PointerIntent.Pan, intent)
    }
}
