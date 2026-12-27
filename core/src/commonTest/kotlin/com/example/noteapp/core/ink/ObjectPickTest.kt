package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Picking a text box or a table with a loop or a tap.
 *
 * The device report behind this: *when I select it with the lasso, make it so only a part of it
 * needs to be selected, not the whole table.* A table is often half a page, so a loop that
 * encloses all of it is a loop round the whole page.
 */
class ObjectPickTest {

    private val table = PickableObject(ObjectId("table00000001"), RectPt(100f, 100f, 400f, 300f), isTable = true)
    private val box = PickableObject(ObjectId("box000000001"), RectPt(150f, 150f, 250f, 200f))

    private fun loop(left: Float, top: Float, right: Float, bottom: Float) =
        LassoPath.rectangle(left, top, right, bottom)

    @Test
    fun aLoopClippingACornerCatchesTheTable() {
        val clipped = loop(60f, 60f, 140f, 140f)

        assertEquals(table.id, ObjectPick.touchedBy(clipped, listOf(table))?.id)
    }

    @Test
    fun aLoopRightThroughTheMiddleCatchesIt() {
        // Crosses the table from side to side without containing any corner of it.
        val crossing = loop(50f, 180f, 500f, 220f)

        assertEquals(table.id, ObjectPick.touchedBy(crossing, listOf(table))?.id)
    }

    @Test
    fun aLoopDrawnInsideTheTableCatchesIt() {
        val inside = loop(200f, 200f, 260f, 260f)

        assertEquals(table.id, ObjectPick.touchedBy(inside, listOf(table))?.id)
    }

    @Test
    fun aLoopEnclosingTheWholeTableStillCatchesIt() {
        val around = loop(20f, 20f, 600f, 500f)

        assertEquals(table.id, ObjectPick.touchedBy(around, listOf(table))?.id)
    }

    @Test
    fun aLoopNowhereNearItCatchesNothing() {
        val elsewhere = loop(500f, 500f, 600f, 600f)

        assertNull(ObjectPick.touchedBy(elsewhere, listOf(table, box)))
    }

    /** A box on a table is the smaller thing, so it is the one being pointed at. */
    @Test
    fun theSmallestObjectWins() {
        val overBoth = loop(160f, 160f, 200f, 190f)

        assertEquals(box.id, ObjectPick.touchedBy(overBoth, listOf(table, box))?.id)
        assertEquals(box.id, ObjectPick.at(180f, 170f, listOf(table, box))?.id)
    }

    @Test
    fun aTapInsideTheTableButOutsideTheBoxPicksTheTable() {
        assertEquals(table.id, ObjectPick.at(350f, 280f, listOf(table, box))?.id)
    }

    @Test
    fun aTapOnNothingPicksNothing() {
        assertNull(ObjectPick.at(10f, 10f, listOf(table, box)))
    }

    /** A loop that is really a tap encloses nothing; the caller treats it as a tap. */
    @Test
    fun theLoopItselfKnowsWhenItIsATap() {
        val tap = loop(200f, 200f, 201f, 201f)

        assertTrue(!tap.enclosesAnything)
    }
}
