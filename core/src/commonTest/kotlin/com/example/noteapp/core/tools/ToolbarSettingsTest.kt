package com.example.noteapp.core.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ToolbarSettingsTest {
    private fun edge(x: Float, y: Float) = ToolbarSettings.edgeNear(x, y, width = 400f, height = 800f, reach = 50f)

    @Test
    fun theNearestEdgeWithinReachTakesIt() {
        assertEquals(ToolbarPosition.LEFT, edge(49f, 400f))
        assertNull(edge(51f, 400f))
        assertEquals(ToolbarPosition.RIGHT, edge(360f, 400f))
        assertEquals(ToolbarPosition.TOP, edge(200f, 0f))
        assertEquals(ToolbarPosition.BOTTOM, edge(200f, 799f))
        // In a corner.
        assertEquals(ToolbarPosition.LEFT, edge(10f, 780f))
        assertEquals(ToolbarPosition.BOTTOM, edge(30f, 790f))
        // Outside, where a finger can go.
        assertEquals(ToolbarPosition.RIGHT, edge(420f, 400f))
    }

    private fun ToolbarSettings.dropped() = droppedAt(100f, 400f, 400f, 800f, reach = 50f)

    @Test
    fun awayFromTheEdgesItFloatsWhereItIsAndAsItWas() {
        val floating = ToolbarSettings(ToolbarPosition.LEFT).dropped()
        assertEquals(ToolbarSettings(ToolbarPosition.FLOATING, x = 0.25f, y = 0.5f, stands = true), floating)
        assertEquals(true, floating.dropped().isUpright)
        assertEquals(false, floating.at(ToolbarPosition.TOP).at(ToolbarPosition.FLOATING).isUpright)
    }
}
