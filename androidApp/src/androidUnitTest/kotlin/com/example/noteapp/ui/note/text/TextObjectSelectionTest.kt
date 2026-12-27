package com.example.noteapp.ui.note.text

import android.view.MotionEvent
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Selecting a table or a text box as an *object*, by tapping it or by looping round part of it.
 *
 * The device report this answers has three parts, and they are all the same missing idea: a
 * selection that is not a caret. *"Make the table an editable object even after I click off it"*,
 * *"when I select it with the lasso, only a part of it needs to be selected"*, and *"the text box,
 * make movable and editable by selecting it with the lasso"*.
 *
 * Real `MotionEvent`s through the real input handler, because the question is which layer takes
 * the pointer - and that decision is the one that was wrong.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
// Real text measurement, or every frame is zero wide and nothing can be hit-tested.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextObjectSelectionTest {

    private fun fixture() = CanvasInputFixture(withText = true)

    private fun CanvasInputFixture.tap(
        x: Float,
        y: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_FINGER,
    ) {
        val (screenX, screenY) = screenOf(x, y)
        val pointer = CanvasInputFixture.Pointer(0, screenX, screenY, toolType)
        send(MotionEvent.ACTION_DOWN, listOf(pointer))
        send(MotionEvent.ACTION_UP, listOf(pointer))
    }

    /** Draws a loop with the lasso tool, in canvas coordinates. */
    private fun CanvasInputFixture.loop(path: List<Pair<Float, Float>>) {
        controller.tool = Tool.Lasso
        syncText()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val screen = path.map { (x, y) -> screenOf(x, y) }
        fun at(point: Pair<Float, Float>) =
            listOf(CanvasInputFixture.Pointer(0, point.first, point.second, finger))
        send(MotionEvent.ACTION_DOWN, at(screen.first()))
        for (point in screen.drop(1).dropLast(1)) send(MotionEvent.ACTION_MOVE, at(point))
        send(MotionEvent.ACTION_UP, at(screen.last()))
    }

    /** A table in the top-left of the first page, 240 by 60 points. */
    private fun CanvasInputFixture.addTable(): com.example.noteapp.core.common.ObjectId {
        val id = note.document.addTable(
            page = pageIds.first(),
            bounds = RectPt(40f, 40f, 280f, 100f),
            spec = TableSpec.of(rows = 2, columns = 2).copy(columnWidthsPoints = listOf(120f, 120f)),
        )
        syncText()
        return id
    }

    private fun CanvasInputFixture.addBox(): com.example.noteapp.core.common.ObjectId {
        val id = note.document.addTextBox(
            page = pageIds.first(),
            bounds = RectPt(300f, 300f, 420f, 340f),
        )
        syncText()
        return id
    }

    // ------------------------------------------------------------------ tapping

    /**
     * The report's first line: a table is still reachable after tapping away from it.
     *
     * Before this, a finger only reached the text layer if the text *tool* was chosen or the tap
     * landed in the frame already being edited - so clicking off a table made it furniture.
     */
    @Test
    fun aFingerTapOnATableSelectsItEvenWithTheDrawingToolChosen() {
        val f = fixture()
        val table = f.addTable()
        f.controller.tool = Tool.Pen(com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT)

        f.tap(60f, 60f)

        assertEquals(table, f.textController!!.selectedObjectId)
        assertEquals(0, f.totalStrokes, "a tap on a table should not have drawn")
    }

    /**
     * Tapping selects and never types, however many times.
     *
     * It used to be select-then-tap-again-to-edit, which left no way to *not* be editing: a pen
     * could not draw on a table you had tapped twice. Typing is a mode now, switched on by the
     * menu's Edit.
     */
    @Test
    fun tappingATableNeverPutsTheCaretIn() {
        val f = fixture()
        f.addTable()
        f.controller.tool = Tool.Pen(com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT)

        repeat(3) { f.tap(60f, 60f) }

        assertFalse(f.textController!!.isEditing, "a tap started typing")
    }

    @Test
    fun aTapOnBarePaperDropsTheSelection() {
        val f = fixture()
        f.addTable()
        f.tap(60f, 60f)
        assertNotNull(f.textController!!.selectedObjectId)

        f.tap(500f, 600f)

        assertNull(f.textController!!.selectedObjectId)
    }

    /** A stylus still writes across a table, which is what annotating your own notes is. */
    @Test
    fun aStylusStrokeAcrossATableIsStillAStroke() {
        val f = fixture()
        f.addTable()
        f.controller.tool = Tool.Pen(com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT)
        f.controller.stylusSeen = true

        val from = f.screenOf(50f, 50f)
        val to = f.screenOf(200f, 90f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)

        assertEquals(1, f.totalStrokes)
        assertNull(f.textController!!.selectedObjectId, "a pen stroke is not a selection")
    }

    @Test
    fun aTextBoxIsSelectedByATapToo() {
        val f = fixture()
        val box = f.addBox()

        f.tap(320f, 310f)

        assertEquals(box, f.textController!!.selectedObjectId)
    }

    // ------------------------------------------------------------------ the lasso

    /**
     * The report's second line: a loop over *part* of a table selects it.
     *
     * A table is often half a page, so a rule that wanted the whole of one inside the loop meant
     * circling a table selected nothing at all.
     */
    @Test
    fun aLoopOverACornerOfTheTableSelectsTheTable() {
        val f = fixture()
        val table = f.addTable()

        // A small loop over the table's top-left corner only.
        f.loop(
            listOf(
                20f to 20f,
                90f to 20f,
                90f to 70f,
                20f to 70f,
                20f to 20f,
            ),
        )

        assertEquals(table, f.textController!!.selectedObjectId)
    }

    @Test
    fun aLoopRoundATextBoxSelectsIt() {
        val f = fixture()
        val box = f.addBox()

        f.loop(
            listOf(
                290f to 290f,
                430f to 290f,
                430f to 350f,
                290f to 350f,
                290f to 290f,
            ),
        )

        assertEquals(box, f.textController!!.selectedObjectId)
    }

    @Test
    fun aLoopNowhereNearAnObjectSelectsNothing() {
        val f = fixture()
        f.addTable()

        f.loop(
            listOf(
                400f to 500f,
                500f to 500f,
                500f to 600f,
                400f to 600f,
                400f to 500f,
            ),
        )

        assertNull(f.textController!!.selectedObjectId)
    }

    // ------------------------------------------------------------------ the lock

    /** A locked table is selected but not typed into, so it can be unlocked and nothing else. */
    @Test
    fun aLockedTableSelectsButRefusesTheCaret() {
        val f = fixture()
        val table = f.addTable()
        f.note.document.setObjectLocked(table, true)
        f.syncText()

        f.tap(60f, 60f)

        assertEquals(table, f.textController!!.selectedObjectId)
        assertFalse(f.textController!!.toggleEditSelected())
        assertFalse(f.textController!!.isEditing, "a locked table was typed into")
        assertTrue(f.textController!!.selectedObjectIsLocked)
    }

    @Test
    fun unlockingLetsEditBeSwitchedOn() {
        val f = fixture()
        val table = f.addTable()
        f.note.document.setObjectLocked(table, true)
        f.syncText()
        f.tap(60f, 60f)
        assertFalse(f.textController!!.toggleEditSelected(), "a locked table was edited")

        f.note.document.setObjectLocked(table, false)
        f.syncText()

        assertTrue(f.textController!!.toggleEditSelected())
        assertTrue(f.textController!!.isEditing)
    }

    // ------------------------------------------------------------------ the Edit toggle

    private fun CanvasInputFixture.selectTable(): com.example.noteapp.core.common.ObjectId {
        val table = addTable()
        controller.tool = Tool.Pen(com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT)
        controller.stylusSeen = true
        tap(60f, 60f)
        assertEquals(table, textController!!.selectedObjectId)
        return table
    }

    private fun CanvasInputFixture.penTap(x: Float, y: Float) = tap(
        x,
        y,
        toolType = MotionEvent.TOOL_TYPE_STYLUS,
    )

    /** The report: a table is editable *only after* Edit has been switched on. */
    @Test
    fun editSwitchesTypingOnAndTheCaretGoesIn() {
        val f = fixture()
        f.selectTable()
        assertFalse(f.textController!!.isEditing)

        assertTrue(f.textController!!.toggleEditSelected())

        assertTrue(f.textController!!.isEditing)
        assertNotNull(f.textController!!.editModeObjectId)
    }

    /** It is a toggle: the second press is the way out, and it hands the pen back. */
    @Test
    fun editPressedAgainSwitchesTypingOff() {
        val f = fixture()
        val table = f.selectTable()
        f.textController!!.toggleEditSelected()

        assertFalse(f.textController!!.toggleEditSelected(), "it should now be off")

        assertFalse(f.textController!!.isEditing)
        assertNull(f.textController!!.editModeObjectId)
        assertEquals(table, f.textController!!.selectedObjectId, "the table stays selected")
    }

    /** With Edit on, a finger on another cell moves the caret there. */
    @Test
    fun withEditOnAFingerTapMovesTheCaretToAnotherCell() {
        val f = fixture()
        f.selectTable()
        f.textController!!.toggleEditSelected()
        val before = f.textController!!.activeCell

        // The table's second column, second row: a different cell from the first.
        f.tap(220f, 85f)

        val after = f.textController!!.activeCell
        assertNotNull(after)
        assertTrue(after != before, "the caret did not move: $before -> $after")
    }

    /**
     * With Edit on, the *pen* types too.
     *
     * While you are typing into a table, a pen tap that drew a dot instead of moving the caret
     * would be the wrong half of the choice. It is a mode: switch it off and the pen draws.
     */
    @Test
    fun withEditOnAPenTapMovesTheCaretInsteadOfDrawing() {
        val f = fixture()
        f.selectTable()
        f.textController!!.toggleEditSelected()
        val before = f.textController!!.activeCell

        f.penTap(220f, 85f)

        assertEquals(0, f.totalStrokes, "the pen drew while Edit was on")
        assertTrue(f.textController!!.activeCell != before, "the caret did not move")
    }

    @Test
    fun withEditOffThePenDrawsAcrossTheTable() {
        val f = fixture()
        f.selectTable()
        f.textController!!.toggleEditSelected()
        f.textController!!.toggleEditSelected() // and off again

        val from = f.screenOf(50f, 50f)
        val to = f.screenOf(200f, 90f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)

        assertEquals(1, f.totalStrokes, "the pen could not draw once Edit was off")
        assertFalse(f.textController!!.isEditing)
    }

    /** Edit is for one object: the pen off the table is unaffected, and ends editing. */
    @Test
    fun aPenStrokeAwayFromTheTableEndsEditing() {
        val f = fixture()
        f.selectTable()
        f.textController!!.toggleEditSelected()

        val from = f.screenOf(400f, 500f)
        val to = f.screenOf(500f, 560f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)

        assertEquals(1, f.totalStrokes)
        assertFalse(f.textController!!.isEditing)
        assertNull(f.textController!!.editModeObjectId)
    }

    @Test
    fun tappingBarePaperEndsEditAndDropsTheSelection() {
        val f = fixture()
        f.selectTable()
        f.textController!!.toggleEditSelected()

        f.tap(500f, 600f)

        assertFalse(f.textController!!.isEditing)
        assertNull(f.textController!!.selectedObjectId)
        assertNull(f.textController!!.editModeObjectId)
    }

    @Test
    fun lockingATableEndsEditingIt() {
        val f = fixture()
        val table = f.selectTable()
        f.textController!!.toggleEditSelected()

        f.textController!!.releaseEditing(table)

        assertFalse(f.textController!!.isEditing, "a caret was left in a table about to be locked")
        assertNull(f.textController!!.editModeObjectId)
    }

    @Test
    fun deletingATableEndsEditMode() {
        val f = fixture()
        val table = f.selectTable()
        f.textController!!.toggleEditSelected()

        f.textController!!.deleteObject(table)

        assertNull(f.textController!!.editModeObjectId)
        assertFalse(f.textController!!.isEditing)
    }

    /** The text tool is its own, explicit way to type, and is unchanged. */
    @Test
    fun theTextToolStillTypesIntoATableWithoutEdit() {
        val f = fixture()
        f.addTable()
        f.controller.tool = Tool.Text
        f.syncText()

        f.tap(60f, 60f)

        assertTrue(f.textController!!.isEditing)
    }
}

