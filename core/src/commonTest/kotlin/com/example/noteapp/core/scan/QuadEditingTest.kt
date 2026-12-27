package com.example.noteapp.core.scan

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuadEditingTest {
    private val quad = Quad(ScanPoint(100f, 100f), ScanPoint(300f, 100f), ScanPoint(300f, 250f), ScanPoint(100f, 250f))

    @Test
    fun aCornerFollowsTheFinger() {
        val moved = QuadEditing.moveCorner(quad, 0, ScanPoint(80f, 90f), 400f, 300f)
        assertEquals(ScanPoint(80f, 90f), moved.topLeft)
        assertEquals(quad.topRight, moved.topRight, "another corner moved")
    }

    @Test
    fun aCornerCannotLeaveThePhoto() {
        val moved = QuadEditing.moveCorner(quad, 2, ScanPoint(900f, 260f), 400f, 300f)
        assertEquals(ScanPoint(400f, 260f), moved.bottomRight)

        val below = QuadEditing.moveCorner(quad, 2, ScanPoint(310f, 999f), 400f, 300f)
        assertEquals(ScanPoint(310f, 300f), below.bottomRight)
    }

    /** Dragging one corner across the opposite one folds the page into a bow-tie. */
    @Test
    fun aMoveThatFoldsTheOutlineIsRefused() {
        val folded = QuadEditing.moveCorner(quad, 0, ScanPoint(350f, 240f), 400f, 300f)
        assertEquals(quad, folded)
    }

    @Test
    fun aMoveThatDentsTheOutlineInwardsIsRefused() {
        // Pulling the bottom-right corner well inside the triangle of the other three makes a dent.
        val dented = QuadEditing.moveCorner(quad, 2, ScanPoint(150f, 130f), 400f, 300f)
        assertEquals(quad, dented)
    }

    @Test
    fun theNearestCornerWithinReachIsFound() {
        assertEquals(1, QuadEditing.cornerNear(quad, ScanPoint(305f, 105f), reach = 30f))
        assertEquals(3, QuadEditing.cornerNear(quad, ScanPoint(95f, 260f), reach = 30f))
    }

    @Test
    fun aTouchAwayFromEveryCornerFindsNone() {
        assertNull(QuadEditing.cornerNear(quad, ScanPoint(200f, 175f), reach = 30f))
    }

    @Test
    fun whenTwoCornersAreInReachTheNearerWins() {
        val tight = Quad(ScanPoint(0f, 0f), ScanPoint(20f, 0f), ScanPoint(20f, 200f), ScanPoint(0f, 200f))
        assertEquals(1, QuadEditing.cornerNear(tight, ScanPoint(14f, 3f), reach = 40f))
    }

    @Test
    fun aSliverIsNotUsableAndAPageIs() {
        val sliver = Quad(ScanPoint(0f, 100f), ScanPoint(400f, 100f), ScanPoint(400f, 104f), ScanPoint(0f, 104f))
        assertFalse(QuadEditing.isUsable(sliver, 400f, 300f))
        assertTrue(QuadEditing.isUsable(quad, 400f, 300f))
    }
}
