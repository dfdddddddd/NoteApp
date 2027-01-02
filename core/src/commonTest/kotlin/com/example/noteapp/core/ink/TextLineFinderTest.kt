package com.example.noteapp.core.ink

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A line of text is found from where there is ink, whoever wrote it. */
class TextLineFinderTest {

    /**
     * Letters 3 wide every 5 points: small ones from [top] to [top] + [body], each third one reaching [body]/2 higher
     * and each seventh as much lower.
     */
    private fun text(top: Float, body: Float): (Float, Float) -> Boolean = { x, y ->
        val letter = (x / 5f).toInt()
        val upper = top - if (letter % 3 == 0) body / 2 else 0f
        val lower = top + body + if (letter % 7 == 0) body / 2 else 0f
        x in 50f..400f && x % 5f < 3f && y in upper..lower
    }

    private fun find(x0: Float, y0: Float, x1: Float, y1: Float, angle: Float = 0f, marked: (Float, Float) -> Boolean): TextLine? =
        TextLineFinder(x0, y0, x1, y1, angle).apply { fill(marked) }.line()

    @Test
    fun aLineIsAsHighAsItsTallestLettersReach() {
        val line = assertNotNull(find(100f, 105f, 300f, 105f, marked = text(100f, 10f)))
        // From 95 to 115, and a little room round it.
        assertEquals(105f, line.y, 1f)
        assertEquals(22f, line.height, 3f)
    }

    @Test
    fun biggerTextGetsAThickerLine() {
        val small = assertNotNull(find(100f, 102f, 300f, 102f, marked = text(100f, 5f)))
        val big = assertNotNull(find(100f, 110f, 300f, 110f, marked = text(100f, 24f)))
        assertEquals(24f / 5f, big.height / small.height, 1f)
    }

    @Test
    fun theLineUnderThePenIsTakenAndNotTheNextOne() {
        val lines = listOf(100f, 122f, 144f).map { text(it, 8f) }
        val page = { x: Float, y: Float -> lines.any { it(x, y) } }
        for (top in listOf(100f, 122f, 144f)) {
            val line = assertNotNull(find(100f, top + 6f, 300f, top + 6f, marked = page))
            assertEquals(top + 4f, line.y, 1.5f)
        }
    }

    @Test
    fun aLineALittleBesideThePenIsFound() {
        assertEquals(105f, assertNotNull(find(100f, 119f, 300f, 119f, marked = text(100f, 10f))).y, 1.5f)
    }

    @Test
    fun whereThereIsNoTextThereIsNoLine() {
        assertNull(find(100f, 105f, 300f, 105f) { _, _ -> false })
        assertNull(find(100f, 190f, 300f, 190f, marked = text(100f, 10f)))
    }

    @Test
    fun aPhotographIsNoLineOfText() = assertNull(find(100f, 105f, 300f, 105f) { x, y -> (x.toInt() * 7 + y.toInt() * 13) % 3 != 0 })

    @Test
    fun theRulingOfScannedPaperIsNoText() {
        val ruled = { x: Float, y: Float -> text(100f, 10f)(x, y) || abs(y - 118f) < 0.6f || abs(y - 90f) < 0.6f }
        val line = assertNotNull(find(100f, 105f, 300f, 105f, marked = ruled))
        assertEquals(105f, line.y, 1.5f)
        assertNull(find(100f, 200f, 300f, 200f) { _, y -> abs(y - 200f) < 0.6f })
    }

    @Test
    fun textInAPictureThatWasTurnedIsFound() {
        val angle = 0.3f
        val turned = { x: Float, y: Float -> text(100f, 10f)(x * cos(angle) + y * sin(angle), -x * sin(angle) + y * cos(angle)) }
        fun at(x: Float, y: Float) = (x * cos(angle) - y * sin(angle)) to (x * sin(angle) + y * cos(angle))
        val (x0, y0) = at(100f, 105f); val (x1, y1) = at(300f, 105f)
        val line = assertNotNull(find(x0, y0, x1, y1, angle, turned))
        assertEquals(22f, line.height, 3f)
        assertEquals(angle, line.angle)
    }

    @Test
    fun aStrokeAcrossTheLinesIsNotAlongAnyOfThem() = assertNull(find(200f, 60f, 200f, 200f, marked = text(100f, 10f)))

    @Test
    fun handwritingIsFoundFromItsStrokes() {
        val finder = TextLineFinder(100f, 105f, 300f, 105f, 0f)
        // Ups and downs between 98 and 112.
        for (i in 0 until 40) finder.stroke(floatArrayOf(90f + i * 5f, 92f + i * 5f, 94f + i * 5f), floatArrayOf(98f, 112f, 98f), 0.8f)
        val line = assertNotNull(finder.line())
        assertEquals(105f, line.y, 1.5f)
        assertEquals(18f, line.height, 3f)
    }
}
