package com.example.noteapp.core.math.graph

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GraphEquationTest {
    private val window = GraphWindow(-10.0, 10.0, -10.0, 10.0)

    private fun read(typed: String): GraphEquation = when (val it = GraphEquation.read(typed)) {
        is GraphEquation.Reading.Good -> it.equation
        is GraphEquation.Reading.Bad -> throw AssertionError("$typed: ${it.problem}")
    }
    private fun problem(typed: String) = assertIs<GraphEquation.Reading.Bad>(GraphEquation.read(typed), typed).problem
    private fun value(typed: String, x: Double, vararg letters: Pair<String, Double>) = read(typed).with(mapOf(*letters))(x, 0.0)
    private fun near(expected: Double, actual: Double, what: String = "") = assertTrue(abs(expected - actual) < 1e-9, "$what: $expected, but $actual")
    private fun curve(typed: String, vararg letters: Pair<String, Double>) = GraphCurve.of(read(typed), mapOf(*letters), window)
    private fun GraphCurve.points() = lines.flatMap { line -> line.toList().chunked(2) { it[0] to it[1] } }

    @Test
    fun everyLetterButTheAxesIsASlider() {
        val line = read("y = ax + b")
        assertEquals(listOf("a", "b"), line.letters.map { it.key })
        near(7.0, line.with(mapOf("a" to 2.0, "b" to 1.0))(3.0, 0.0))
        assertEquals("α", read("y = alpha x").letters.single().shown)
        assertEquals(emptyList(), read("y = e^x + pi").letters)
    }

    @Test
    fun readsWhatPeopleType() {
        near(1024.0, value("y = x^10", 2.0))
        near(0.125, value("x^-3", 2.0))
        near(3.0, value("y = sqrt(x)", 9.0))
        near(4.0, value("y = abs(x - 1) + 0", -3.0))
        near(5.0, value("y = sqrt(abs(x)) + sqrt((x+5)^2)", -4.0) + 2.0, "one inside the other")
        near(1.5, value("y = 0,5x", 3.0))
        near(3 * sin(2.0), value("y = asin(2x)", 1.0, "a" to 3.0), "a times a sine")
        near(sin(PI / 6), value("f(x) = sin x", PI / 6), "in radians")
        near(PI / 2, value("y = arcsin(x)", 1.0))
        near(6.0, value("y = 2(x + 1)", 2.0))
        near(4.0, value("y = \\frac{x^2}{4}", 4.0))
        near(2.0, value("y = log(x)", 100.0))
    }

    @Test
    fun aFunctionMayGoByAnotherLetter() {
        val way = read("s(t) = v t + 1")
        assertEquals("t" to "s", way.across to way.up)
        assertEquals(listOf("v"), way.letters.map { it.key })
        near(7.0, way.with(mapOf("v" to 2.0))(3.0, 0.0))
    }

    @Test
    fun saysWhatItCannotDraw() {
        assertEquals(GraphEquation.Problem.EMPTY, problem("  "))
        assertEquals(GraphEquation.Problem.UNREADABLE, problem("y = 2 +"))
        assertEquals(GraphEquation.Problem.UNREADABLE, problem("y = (x"))
        assertEquals(GraphEquation.Problem.NOT_ONE_EQUATION, problem("y < x"))
        assertEquals(GraphEquation.Problem.NOT_ONE_EQUATION, problem("y = x = 2"))
        assertEquals(GraphEquation.Problem.NO_AXIS, problem("a + b = 2"))
        assertEquals(GraphEquation.Problem.TOO_MANY_LETTERS, problem("y = a + b + c + d + k + m + n + x"))
        assertEquals(GraphEquation.Problem.CANNOT_DRAW, problem("y = f(x)"))
        for (odd in listOf("\\", "^", "y = ^2", "|||", "y=\\frac{x}", "abs", "abs(", "ééé", "😀 = x", "y = 1/0", "y = \\begin{pmatrix}1\\end{pmatrix}", "=")) GraphEquation.read(odd)
    }

    @Test
    fun drawsAStraightLineInOnePiece() {
        val line = curve("y = 2x + 1").lines.single()
        assertTrue(line.toList().chunked(2).all { (x, y) -> abs(y - (2 * x + 1)) < 1e-9 && y in -10.0..10.0 })
        near(-10.0, line[1]); near(10.0, line.last())
    }

    @Test
    fun doesNotDrawALineWhereThereIsAGap() {
        assertEquals(2, curve("y = 1/x").lines.size)
        assertEquals(6, curve("y = tan(x)").lines.size.coerceAtMost(6))
        // Steep is no gap.
        assertEquals(1, curve("y = x^9").lines.size)
        assertTrue(curve("y = 1/x").points().all { (x, y) -> abs(x * y - 1) < 0.2 })
        assertTrue(curve("y = x^2 + 50").isEmpty)
    }

    @Test
    fun goesRightUpToWhereItEnds() {
        val half = curve("y = sqrt(9 - x^2)").lines.single()
        assertTrue(abs(half[0] + 3) < 1e-6 && abs(half[1]) < 1e-3, "starts at ${half[0]}, ${half[1]}")
    }

    @Test
    fun findsACircleAndAnUprightLine() {
        val circle = curve("x^2 + y^2 = r^2", "r" to 5.0).points()
        assertTrue(circle.size > 200 && circle.all { (x, y) -> abs(hypot(x, y) - 5) < 0.01 })
        assertTrue(curve("x = 3").points().let { all -> all.isNotEmpty() && all.all { it.first == 3.0 } })
        assertTrue(curve("x = y^2").points().all { (x, y) -> abs(x - y * y) < 0.05 })
        // Changes its sign at x = 0 without being anything there.
        assertTrue(curve("y^2 + 1/x = 0").points().all { (x, _) -> x < 0 })
    }

    @Test
    fun anAxisHasRoundNumbers() {
        assertEquals(listOf(-10.0, -5.0, 0.0, 5.0, 10.0), GraphTicks.between(-10.0, 10.0, 4))
        assertEquals("0.25", GraphTicks.label(0.25, 0.05))
        assertEquals("-3", GraphTicks.label(-3.0, 1.0))
        assertEquals("0", GraphTicks.label(-0.0, 1.0))
        assertEquals(listOf("0", "0.1", "0.2", "0.3"), GraphTicks.between(0.0, 0.3, 3).map { GraphTicks.label(it, 0.1) })
    }
}
