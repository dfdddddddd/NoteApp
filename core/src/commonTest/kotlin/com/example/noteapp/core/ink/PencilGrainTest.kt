package com.example.noteapp.core.ink

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PencilGrainTest {
    private val tiles = GrainLayer.entries.associateWith { layer -> PencilGrain.alphas(layer).map { it.toInt() and 0xFF } }

    @Test
    fun eachPassCoversWhatItSays() {
        for ((layer, tile) in tiles) {
            assertEquals(PencilGrain.SIZE * PencilGrain.SIZE, tile.size)
            assertEquals(layer.coverage.toDouble(), tile.average() / 255, 0.09, "$layer")
        }
    }

    @Test
    fun theSpecksOfASparsePassAreInTheDenserOnesToo() {
        for ((sparse, dense) in GrainLayer.entries.zipWithNext()) {
            assertTrue(tiles.getValue(sparse).zip(tiles.getValue(dense)).all { (a, b) -> b >= a - 1 }, "$sparse in $dense")
        }
        assertTrue(GrainLayer.entries.zipWithNext().all { (a, b) -> a.width > b.width && a.coverage < b.coverage })
    }

    @Test
    fun theTileMeetsItselfAtItsEdges() {
        val tile = tiles.getValue(GrainLayer.EDGE)
        val size = PencilGrain.SIZE
        fun difference(a: (Int) -> Int, b: (Int) -> Int) = (0 until size).map { abs(tile[a(it)] - tile[b(it)]) }.average()
        val inside = difference({ it * size + 100 }, { it * size + 101 })
        assertTrue(difference({ it * size + size - 1 }, { it * size }) < inside * 1.6)
        assertTrue(difference({ (size - 1) * size + it }, { it }) < inside * 1.6)
    }

    @Test
    fun thereAreNoStreaks() {
        val tile = tiles.getValue(GrainLayer.EDGE)
        val size = PencilGrain.SIZE
        val across = tile.indices.sumOf { abs(tile[it] - tile[it / size * size + (it + 1) % size]).toDouble() }
        val down = tile.indices.sumOf { abs(tile[it] - tile[(it + size) % tile.size]).toDouble() }
        assertEquals(1.0, across / down, 0.05)
    }
}
