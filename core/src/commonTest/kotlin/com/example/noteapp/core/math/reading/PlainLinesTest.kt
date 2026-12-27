package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A line through [points], x and y in turn, as densely as a pen draws one. */
internal fun drawn(id: String, vararg points: Int): InkStroke {
    val (x, y) = ArrayList<Float>() to ArrayList<Float>()
    for (i in 0 until points.size / 2 - 1) for (k in 0 until 8) {
        x += points[i * 2] + (points[i * 2 + 2] - points[i * 2]) * k / 8f
        y += points[i * 2 + 1] + (points[i * 2 + 3] - points[i * 2 + 1]) * k / 8f
    }
    x += points[points.size - 2].toFloat(); y += points.last().toFloat()
    return InkStroke(id, x.toFloatArray(), y.toFloatArray(), LongArray(x.size))
}

/** Writing of size 100, with a capital 70 high. */
class PlainLinesTest {
    private fun of(vararg strokes: InkStroke) = PlainLines.of(strokes.toList(), 100f)?.takeIf { it.chance > 0.5f }?.label

    @Test
    fun twoLinesThatCrossAreAPlusHoweverUneven() {
        assertEquals("+", of(drawn("a", 0, 25, 50, 20), drawn("b", 25, 0, 22, 50)))
        // The line across is high and short, and the pen went back a little where it set down.
        assertEquals("+", of(drawn("a", 8, 21, 5, 20, 40, 18), drawn("b", 26, 0, 20, 58)))
        assertEquals("+", of(drawn("b", 26, 0, 20, 58), drawn("a", 5, 20, 40, 18)))
        assertEquals("+", of(drawn("a", 5, 8, 40, 8), drawn("b", 22, 0, 22, 40)), "a small one with its line near the top")
        assertNull(of(drawn("a", 0, 14, 30, 14), drawn("b", 15, 0, 15, 70)), "a t")
        assertNull(of(drawn("a", 0, 25, 50, 20), drawn("b", 70, 0, 70, 50)), "side by side")
        assertEquals("x", of(drawn("a", 0, 0, 40, 50), drawn("b", 45, 0, 5, 50)))
    }

    @Test
    fun twoBarsAreAnEqualsSignWithHooksAndBends() {
        assertEquals("=", of(drawn("a", 0, 0, 45, 0), drawn("b", 5, 16, 50, 14)))
        assertEquals("=", of(drawn("a", 4, 1, 0, 0, 14, -5, 28, -5, 40, 0), drawn("b", 12, 14, 8, 15, 48, 10)))
        assertNull(of(drawn("a", 0, 0, 30, 0), drawn("b", 0, 20, 90, 20)), "a minus on a fraction bar")
        assertNull(of(drawn("a", 0, 0, 40, 0), drawn("b", 50, 5, 90, 5)), "one after the other")
        assertEquals("\\equiv", of(drawn("a", 0, 0, 45, 0), drawn("b", 0, 12, 45, 12), drawn("c", 0, 24, 45, 24)))
    }

    @Test
    fun aPlusWithABarBelowIsPlusMinus() {
        val (a, b) = drawn("a", 0, 22, 45, 22) to drawn("b", 22, 0, 22, 44)
        assertEquals("\\pm", of(a, b, drawn("c", 0, 58, 45, 58)))
        assertNull(of(a, b, drawn("c", 0, 95, 45, 95)))
    }

    @Test
    fun aLineAndItsTipAreAnArrowAndAMinusBeforeAThreeIsNot() {
        val shaft = drawn("a", 0, 25, 40, 25)
        assertEquals("\\to", of(shaft, drawn("b", 45, 5, 65, 25, 45, 45)))
        assertNull(of(shaft, drawn("b", 45, 0, 65, 10, 48, 22, 66, 34, 45, 48)), "a 3")
        assertNull(of(shaft, drawn("b", 45, 5, 52, 28, 68, 5, 45, 55)), "a y")
        assertNull(of(shaft, drawn("b", 45, -40, 65, 25, 45, 90)), "a bracket")
        assertNull(of(shaft, drawn("b", 75, 5, 95, 25, 75, 45)), "too far away")
    }

    @Test
    fun aTouchOfThePenIsADotAndAFlatLineAMinus() {
        assertEquals("\\cdot", of(drawn("a", 0, 0, 3, 2, 1, 5)))
        assertEquals("-", of(drawn("a", 0, 0, 20, -3, 40, 1)))
        assertNull(of(drawn("a", 0, 0, 40, 40)))
        assertNull(of(drawn("a", 0, 30, 6, 50, 12, 0, 220, 0)), "a root with a long roof")
    }

    @Test
    fun twoRingsAndASlashArePerCent() {
        val slash = drawn("a", 60, 0, 0, 80)
        val (above, below) = drawn("b", 5, 0, 20, 0, 20, 18, 5, 18, 5, 2) to drawn("c", 45, 55, 60, 55, 60, 73, 45, 73, 45, 57)
        assertEquals("\\%", of(above, slash, below))
        assertNull(of(above, slash, drawn("c", 45, 50, 60, 73)), "a line is no ring")
    }

    @Test
    fun theStemOfAFourIsToldFromAOneAfterABracket() {
        val angle = drawn("a", 25, 0, 0, 40, 30, 40)
        assertTrue(PlainLines.isStemOfFour(angle, drawn("b", 36, 15, 32, 70), 100f))
        assertFalse(PlainLines.isStemOfFour(angle, drawn("b", 60, 15, 60, 70), 100f), "too far")
        assertFalse(PlainLines.isStemOfFour(angle, drawn("b", 36, -40, 36, 35), 100f), "does not go below")
        assertFalse(PlainLines.isStemOfFour(drawn("a", 0, 20, 25, 0, 25, 60), drawn("b", 32, 25, 32, 80), 100f), "a 1")
    }

    @Test
    fun theLineOnAFiveBeginsWhereTheFiveDoes() {
        val body = listOf(drawn("a", 5, 0, 3, 28, 28, 35, 20, 65, 0, 65))
        assertTrue(PlainLines.isCapOf(drawn("b", 8, -4, 45, -6), body, 100f))
        assertFalse(PlainLines.isCapOf(drawn("b", -10, -4, 35, -6), body, 100f), "a bar over it")
        assertFalse(PlainLines.isCapOf(drawn("b", 8, -40, 45, -42), body, 100f), "far above")
    }

    @Test
    fun aRootIsMadeLongerOnlyFromItsEnd() {
        val root = drawn("a", 0, 40, 15, 100, 25, 0, 180, 0)
        assertTrue(PlainLines.isMoreRoof(root, drawn("b", 185, -3, 250, -5, 252, 20), 100f))
        assertFalse(PlainLines.isMoreRoof(root, drawn("b", 185, 60, 250, 60), 100f))
        assertFalse(PlainLines.isMoreRoof(root, drawn("b", 60, 40, 100, 40), 100f))
    }

    @Test
    fun whatCrossesBelongsTogetherAndWhatOnlyMeetsNeedNot() {
        assertTrue(PlainLines.cross(drawn("a", 0, 20, 40, 20), drawn("b", 20, 0, 20, 40), 100f))
        assertFalse(PlainLines.cross(drawn("a", 0, 20, 40, 20), drawn("b", 40, 0, 40, 40), 100f))
        // The line in an ∈ need not reach the curve.
        assertTrue(PlainLines.cross(drawn("a", 30, 0, 0, 40, 30, 80), drawn("b", 6, 40, 30, 40), 100f))
    }

    @Test
    fun aComparisonWithItsLineFarBelow() {
        val more = drawn("a", 0, 0, 64, 12, 1, 34)
        assertEquals("\\ge", of(more, drawn("b", 7, 57, 53, 54)))
        assertEquals("\\le", of(drawn("a", 64, 0, 0, 14, 62, 34), drawn("b", 5, 52, 60, 54)))
        assertNull(of(more, drawn("b", 7, 95, 53, 94)), "too far")
        assertNull(of(more, drawn("b", 70, 57, 120, 55)), "beside it")
        assertNull(of(more, drawn("b", -60, 45, 120, 45)), "a fraction bar")
        assertNull(of(drawn("a", 0, 0, 50, 2, 10, 60), drawn("b", 0, 75, 45, 75)), "a 7")
        // A c above a line bends all the way.
        val c = FloatArray(40) { -0.9f - it * (6.28f - 1.8f) / 39 }
        assertNull(of(InkStroke("c", FloatArray(40) { 25 + 25 * kotlin.math.cos(c[it]) }, FloatArray(40) { 25 + 25 * kotlin.math.sin(c[it]) }, LongArray(40)), drawn("b", 0, 65, 45, 65)), "a c")
    }
}
