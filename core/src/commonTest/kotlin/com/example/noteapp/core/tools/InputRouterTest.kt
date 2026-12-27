package com.example.noteapp.core.tools

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Palm rejection and stylus-button behaviour, enumerated.
 *
 * These are the rules that decide whether the app is pleasant or infuriating to write on, and they
 * are pure decisions over a handful of inputs - so every combination that matters is pinned here
 * rather than discovered on a device.
 */
class InputRouterTest {

    private val palette = ToolPalette()
    private val pen = Tool.Pen(BrushSpec.of(PenKind.BALLPOINT))
    private val eraserTool = Tool.Eraser(EraserSettings())

    private fun decide(
        pointer: PointerTool,
        palette: ToolPalette = this.palette,
        activeTool: Tool = pen,
        stylusSettings: StylusSettings = StylusSettings(),
        fingerAction: FingerAction = FingerAction.AUTO,
        stylusSeen: Boolean = false,
        stylusButtonDown: Boolean = false,
        stylusCurrentlyDown: Boolean = false,
        concurrentPointers: Int = 1,
    ) = InputRouter.decide(
        pointer = pointer,
        activeTool = activeTool,
        palette = palette,
        stylusSettings = stylusSettings,
        fingerAction = fingerAction,
        stylusSeen = stylusSeen,
        stylusButtonDown = stylusButtonDown,
        stylusCurrentlyDown = stylusCurrentlyDown,
        concurrentPointers = concurrentPointers,
    )

    // ----------------------------------------------------------------- palm rejection

    @Test
    fun aClassifiedPalmNeverMarksThePage() {
        for (stylusDown in listOf(true, false)) {
            assertEquals(
                PointerIntent.Ignore,
                decide(PointerTool.PALM, stylusCurrentlyDown = stylusDown),
                "a palm must never draw",
            )
        }
    }

    /** The single most important rule: a hand resting beside a writing pen must leave no mark. */
    @Test
    fun aFingerIsIgnoredWhileTheStylusIsWriting() {
        for (finger in FingerAction.entries) {
            assertEquals(
                PointerIntent.Ignore,
                decide(
                    PointerTool.FINGER,
                    fingerAction = finger,
                    stylusCurrentlyDown = true,
                ),
                "finger action $finger must not override palm rejection",
            )
        }
    }

    @Test
    fun theStylusDrawsEvenWhileFingersAreOnTheScreen() {
        assertIs<PointerIntent.Draw>(
            decide(PointerTool.STYLUS, concurrentPointers = 3),
        )
    }

    // ----------------------------------------------------------------- finger behaviour

    @Test
    fun aFingerDrawsOnADeviceThatHasNeverSeenAPen() {
        assertIs<PointerIntent.Draw>(
            decide(PointerTool.FINGER, fingerAction = FingerAction.AUTO, stylusSeen = false),
        )
    }

    @Test
    fun aFingerPansOnceAPenHasBeenUsed() {
        assertEquals(
            PointerIntent.Pan,
            decide(PointerTool.FINGER, fingerAction = FingerAction.AUTO, stylusSeen = true),
        )
    }

    @Test
    fun theFingerSettingIsHonouredWhenItIsExplicit() {
        assertEquals(
            PointerIntent.Pan,
            decide(PointerTool.FINGER, fingerAction = FingerAction.PAN_AND_ZOOM, stylusSeen = false),
        )
        assertIs<PointerIntent.Draw>(
            decide(PointerTool.FINGER, fingerAction = FingerAction.DRAW, stylusSeen = true),
        )
    }

    @Test
    fun twoFingersAlwaysMeanAGesture() {
        assertEquals(
            PointerIntent.Pan,
            decide(
                PointerTool.FINGER,
                fingerAction = FingerAction.DRAW,
                concurrentPointers = 2,
            ),
            "a second finger means pinch or pan, never a second line",
        )
    }

    @Test
    fun aFingerPansWhenAPanToolIsSelected() {
        assertEquals(PointerIntent.Pan, decide(PointerTool.FINGER, activeTool = Tool.Pan))
    }

    // ----------------------------------------------------------------- stylus button

    @Test
    fun holdingTheButtonErasesByDefault() {
        val intent = decide(PointerTool.STYLUS, stylusButtonDown = true)
        val erase = assertIs<PointerIntent.Erase>(intent)
        assertEquals(EraserMode.WHOLE_STROKE, erase.settings.mode)
    }

    /** One eraser, however it is reached: the button gives what the eraser in the toolbar would. */
    @Test
    fun holdingTheButtonErasesExactlyAsTheEraserIsSet() {
        for (eraser in EraserMode.entries.flatMap { mode ->
            listOf(
                EraserSettings(mode, sizePoints = 40f),
                EraserSettings(mode, highlighterOnly = true),
                EraserSettings(mode, tapeOnly = true),
            )
        }) {
            val palette = ToolPalette(eraser = eraser)
            val held = decide(PointerTool.STYLUS, palette = palette, stylusButtonDown = true)
            assertEquals(eraser, assertIs<PointerIntent.Erase>(held).settings)
            assertEquals(decide(PointerTool.STYLUS, activeTool = Tool.Eraser(eraser), palette = palette), held)
        }
    }

    /** Letting go must give back the pen the user chose; a mode that stuck would be a trap. */
    @Test
    fun releasingTheButtonRestoresTheChosenPen() {
        val chosen = Tool.Pen(BrushSpec.of(PenKind.FOUNTAIN))
        val intent = decide(PointerTool.STYLUS, activeTool = chosen, stylusButtonDown = false)
        assertEquals(PenKind.FOUNTAIN, assertIs<PointerIntent.Draw>(intent).brush.pen)
    }

    @Test
    fun theButtonCanBeMappedToTheHighlighter() {
        val intent = decide(
            PointerTool.STYLUS,
            stylusButtonDown = true,
            stylusSettings = StylusSettings(holdAction = StylusButtonAction.HIGHLIGHTER),
        )
        assertTrue(assertIs<PointerIntent.Draw>(intent).brush.drawsBeneathInk)
    }

    @Test
    fun theButtonCanBeMappedToPanning() {
        assertEquals(
            PointerIntent.Pan,
            decide(
                PointerTool.STYLUS,
                stylusButtonDown = true,
                stylusSettings = StylusSettings(holdAction = StylusButtonAction.PAN),
            ),
        )
    }

    @Test
    fun aMomentaryActionMappedToHoldJustKeepsDrawing() {
        // Undo is a command, not a mode; holding the button must not undo repeatedly.
        val intent = decide(
            PointerTool.STYLUS,
            stylusButtonDown = true,
            stylusSettings = StylusSettings(holdAction = StylusButtonAction.UNDO),
        )
        assertIs<PointerIntent.Draw>(intent)
    }

    @Test
    fun momentaryActionsAreClassifiedCorrectly() {
        assertTrue(InputRouter.isMomentary(StylusButtonAction.UNDO))
        assertTrue(InputRouter.isMomentary(StylusButtonAction.REDO))
        assertTrue(InputRouter.isMomentary(StylusButtonAction.TOGGLE_PEN_ERASER))
        assertTrue(!InputRouter.isMomentary(StylusButtonAction.ERASER))
        assertTrue(!InputRouter.isMomentary(StylusButtonAction.PAN))
    }

    // ----------------------------------------------------------------- eraser tip

    @Test
    fun theEraserEndOfThePenErases() {
        assertIs<PointerIntent.Erase>(decide(PointerTool.ERASER_TIP))
    }

    @Test
    fun theEraserTipCanBeTurnedOff() {
        val intent = decide(
            PointerTool.ERASER_TIP,
            stylusSettings = StylusSettings(useEraserTip = false),
        )
        assertIs<PointerIntent.Draw>(intent)
    }

    // ----------------------------------------------------------------- other pointers

    @Test
    fun aMouseDraws() {
        assertIs<PointerIntent.Draw>(decide(PointerTool.MOUSE))
    }

    @Test
    fun anEraserToolErasesWhateverIsPointing() {
        for (pointer in listOf(PointerTool.STYLUS, PointerTool.FINGER, PointerTool.MOUSE)) {
            assertIs<PointerIntent.Erase>(
                decide(pointer, activeTool = eraserTool, fingerAction = FingerAction.DRAW),
                "pointer $pointer with the eraser selected should erase",
            )
        }
    }

    /** Tools that are not built yet must do nothing rather than scribble. */
    @Test
    fun unimplementedToolsDoNotMarkThePage() {
        assertEquals(PointerIntent.Ignore, decide(PointerTool.STYLUS, activeTool = Tool.Text))
    }

    @Test
    fun theSelectionToolsDrawALoopRatherThanInk() {
        assertEquals(
            PointerIntent.Select(rectangle = false),
            decide(PointerTool.STYLUS, activeTool = Tool.Lasso),
        )
        assertEquals(
            PointerIntent.Select(rectangle = true),
            decide(PointerTool.STYLUS, activeTool = Tool.RectangleSelect),
        )
    }

    /** Reported from use: with drawing by finger off, a finger still drew a loop instead of moving the page. */
    @Test
    fun aFingerSelectsOnlyWhereAFingerDraws() {
        for ((tool, select) in listOf(Tool.Lasso to PointerIntent.Select(rectangle = false), Tool.RectangleSelect to PointerIntent.Select(rectangle = true))) {
            assertEquals(select, decide(PointerTool.FINGER, activeTool = tool, fingerAction = FingerAction.DRAW, stylusSeen = true))
            assertEquals(PointerIntent.Pan, decide(PointerTool.FINGER, activeTool = tool, fingerAction = FingerAction.PAN_AND_ZOOM))
            // Left to itself, a tablet whose pen has never been seen has to be usable without one.
            assertEquals(select, decide(PointerTool.FINGER, activeTool = tool, fingerAction = FingerAction.AUTO, stylusSeen = false))
            assertEquals(PointerIntent.Pan, decide(PointerTool.FINGER, activeTool = tool, fingerAction = FingerAction.AUTO, stylusSeen = true))
        }
        // Two fingers are still a gesture, not a selection.
        assertEquals(
            PointerIntent.Pan,
            decide(PointerTool.FINGER, activeTool = Tool.Lasso, concurrentPointers = 2),
        )
        // And a hand resting beside a writing pen is still rejected.
        assertEquals(
            PointerIntent.Ignore,
            decide(PointerTool.FINGER, activeTool = Tool.Lasso, stylusCurrentlyDown = true),
        )
    }

    /** The spec maps the stylus button to the lasso, which now has something to do. */
    @Test
    fun holdingTheStylusButtonCanLasso() {
        assertEquals(
            PointerIntent.Select(rectangle = false),
            decide(
                PointerTool.STYLUS,
                stylusSettings = StylusSettings(holdAction = StylusButtonAction.LASSO),
                stylusButtonDown = true,
            ),
        )
    }

    @Test
    fun anUnknownPointerPansRatherThanDraws() {
        assertEquals(PointerIntent.Pan, decide(PointerTool.UNKNOWN))
        assertEquals(
            PointerIntent.Ignore,
            decide(PointerTool.UNKNOWN, stylusCurrentlyDown = true),
        )
    }
}
