package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Solutions between two numbers, inequalities with a sine, and three unknowns with a curve. */
class RangesTest {
    private val degrees = Angles(AngleUnit.DEGREES, AngleUnit.DEGREES)
    private fun parsed(latex: String) = MathParser().parse(latex).orNull() ?: error(latex)
    private fun solve(vararg latex: String) = MathSolver.solve(latex.map(::parsed))
    private fun last(vararg latex: String) = solve(*latex)?.last()?.let { "${it.step}: ${MathPrinter.latex(it.line)}" }
    private fun checked(vararg latex: String) = WorkingChecker().check(latex.map(::parsed)).map { check -> check.verdict.name + check.solutions.joinToString("") { " " + MathPrinter.latex(it) } }
    private fun verdicts(steps: List<SolvedStep>) = steps.zip(WorkingChecker().check(steps.map { parsed(MathPrinter.latex(it.line)) }))
    private val fine = setOf(Verdict.START, Verdict.RIGHT)

    @Test fun onlyThoseBetweenTwoNumbers() {
        val equation = "\\sin x = \\frac{1}{2}"
        assertEquals("IN_RANGE: x=\\frac{\\pi}{6}, x=\\frac{5\\pi}{6}", last(equation, "0 \\le x \\le 2\\pi"))
        assertEquals("IN_RANGE: x=\\frac{\\pi}{6}, x=\\frac{5\\pi}{6}", last("x \\in [0, 2\\pi]", equation))
        assertEquals("IN_RANGE: x=\\frac{\\pi}{6}, x=\\frac{5\\pi}{6}", last("\\begin{cases}$equation\\\\0 \\le x \\le 2\\pi\\end{cases}"))
        assertEquals("NO_SOLUTION: x\\in\\emptyset", last(equation, "1 < x < 2"))
        assertEquals("ABOUT: x\\approx0.3047, x\\approx2.8369", last("\\sin x = 0.3", "0 \\le x \\le 2\\pi"))
        // The ends belong to it only where the sign says so.
        assertEquals("IN_RANGE: x=0, x=\\pi", last("\\sin x = 0", "0 \\le x < 2\\pi"))
        assertEquals("RESULT: x=2", last("x^2 - 5x + 6 = 0", "0 < x < 2.5"))
        assertEquals("RESULT: -5\\le x<-2, 2<x\\le5", last("x^2 > 4", "-5 \\le x \\le 5"))
    }

    @Test fun inequalitiesWithASine() {
        assertEquals("PERIODIC: \\frac{\\pi}{6}+2\\pi k<x<\\frac{5\\pi}{6}+2\\pi k", last("\\sin x > \\frac{1}{2}"))
        assertEquals("PERIODIC: \\frac{\\pi}{2}+2\\pi k\\le x\\le\\frac{3\\pi}{2}+2\\pi k", last("\\cos x \\le 0"))
        // A tangent begins again where it is not defined.
        assertEquals("PERIODIC: \\frac{\\pi}{4}+\\pi k\\le x<\\frac{\\pi}{2}+\\pi k", last("\\tan x \\ge 1"))
        assertEquals("PERIODIC: x=\\frac{\\pi}{2}+2\\pi k", last("\\sin x \\ge 1"))
        assertEquals("ALWAYS: x\\in\\mathbb{R}", last("\\sin x < 2"))
        assertEquals("NO_SOLUTION: x\\in\\emptyset", last("\\sin x > 2"))
        assertEquals("IN_RANGE: 0\\le x<\\frac{\\pi}{4}, \\frac{\\pi}{2}<x\\le\\pi", last("\\tan x < 1", "0 \\le x \\le \\pi"))
        assertNull(solve("\\sin x > x"))
    }

    @Test fun rangesAreChecked() {
        val equation = "\\sin x = \\frac{1}{2}"
        val range = "0 \\le x \\le 2\\pi"
        assertEquals(listOf("START", "START", "RIGHT"), checked(equation, range, "x = \\frac{\\pi}{6}, x = \\frac{5\\pi}{6}"))
        assertEquals(listOf("START", "START", "RIGHT"), checked(range, equation, "x = \\frac{\\pi}{6}, x = \\frac{5\\pi}{6}"))
        assertEquals("LOST x\\approx2.618", checked(equation, range, "x = \\frac{\\pi}{6}").last())
        assertEquals("EXTRA x\\approx6.8068", checked(equation, range, "x = \\frac{\\pi}{6}, x = \\frac{5\\pi}{6}, x = \\frac{13\\pi}{6}").last())
        assertEquals("WRONG", checked(equation, range, "x = \\frac{\\pi}{3}, x = \\frac{2\\pi}{3}").last())
        assertEquals("RIGHT", checked("\\sin x > \\frac{1}{2}", "\\frac{\\pi}{6} + 2k\\pi < x < \\frac{5\\pi}{6} + 2k\\pi").last())
        assertEquals("WRONG", checked("\\sin x > \\frac{1}{2}", "\\frac{\\pi}{6} + 2k\\pi < x < \\frac{2\\pi}{3} + 2k\\pi").last())
        assertEquals("WRONG", checked("\\sin x > \\frac{1}{2}", "\\frac{\\pi}{6} + 2k\\pi \\le x \\le \\frac{5\\pi}{6} + 2k\\pi").last())
        assertEquals("WRONG", checked("\\sin x > \\frac{1}{2}", "\\frac{\\pi}{6} + k\\pi < x < \\frac{5\\pi}{6} + k\\pi").last())
    }

    @Test fun inDegreesToo() {
        fun last(vararg latex: String) = ReadWorking(MathReading(latex.joinToString(" \\\\ ")), degrees).help().solution()!!.last().let { "${it.step}: ${MathPrinter.latex(it.line)}" }
        fun check(vararg latex: String) = ReadWorking(MathReading(latex.joinToString(" \\\\ ")), degrees).checks.last().verdict
        assertEquals("IN_RANGE: x=30^{\\circ}, x=150^{\\circ}", last("\\sin x = \\frac{1}{2}", "0^{\\circ} \\le x \\le 360^{\\circ}"))
        assertEquals("PERIODIC: 30^{\\circ}+360^{\\circ}k<x<150^{\\circ}+360^{\\circ}k", last("\\sin x > \\frac{1}{2}"))
        assertEquals(Verdict.RIGHT, check("\\sin x = \\frac{1}{2}", "0^{\\circ} \\le x \\le 360^{\\circ}", "x = 30^{\\circ}, x = 150^{\\circ}"))
        assertEquals(Verdict.LOST, check("\\sin x = \\frac{1}{2}", "0^{\\circ} \\le x \\le 360^{\\circ}", "x = 30^{\\circ}"))
        assertEquals(Verdict.RIGHT, check("\\sin x > \\frac{1}{2}", "30^{\\circ} + k \\cdot 360^{\\circ} < x < 150^{\\circ} + k \\cdot 360^{\\circ}"))
    }

    @Test fun threeUnknownsWithACurve() {
        fun points(vararg latex: String) = solve(*latex)!!.takeLastWhile { it.step == Step.RESULT }.map { MathPrinter.latex(it.line) }.filter { "x=" in it && "y=" in it && "z=" in it }
        assertEquals(listOf("x=2, y=1, z=3", "x=3, y=2, z=1"), points("x + y + z = 6", "x - y = 1", "x^2 + y^2 + z^2 = 14"))
        assertEquals(listOf("x=1, y=2, z=3", "x=2, y=1, z=3"), points("x + y + z = 6", "x + y - z = 0", "xy = 2"))
        assertEquals(Step.NO_SOLUTION, solve("x^2 + y^2 + z^2 = 1", "x + y + z = 9", "x = y")!!.last().step)
        // A whole curve of them.
        assertNull(solve("x + y + z = 1", "2x + 2y + 2z = 2", "x^2 + y^2 = 1"))
        assertNull(solve("x + y + z = 6", "x^2 + y^2 = 5"))
    }

    @Test fun eachLineOfASystemWithACurveIsChecked() {
        val system = arrayOf("x^2 + y^2 = 25", "x + y = 7")
        assertEquals(listOf("START", "START", "RIGHT", "RIGHT", "RIGHT", "RIGHT", "RIGHT"), checked(*system, "y = 7 - x", "x^2 + (7 - x)^2 = 25", "x^2 - 7x + 12 = 0", "x = 3, y = 4", "x = 4, y = 3"))
        assertEquals("LOST x=4 y=3", checked(*system, "x = 3, y = 4").last())
        assertEquals("WRONG", checked(*system, "y = 7 + x").last())
        assertEquals("WRONG", checked(*system, "y = 7 - x", "x^2 - 7x + 10 = 0").last())
        assertEquals("WRONG", checked(*system, "x = 3, y = 3").last())
        // Gone wrong once, and right from there on.
        assertEquals(listOf("WRONG", "RIGHT"), checked(*system, "x^2 - 7x + 10 = 0", "x = 2, x = 5").takeLast(2))
    }

    /** Held against the numbers themselves, and every line of it against the checker. */
    @Test fun whateverComesOutIsSoAndStandsUpToTheChecker() {
        val random = Random(8)
        val values = listOf("0" to 0.0, "1" to 1.0, "-1" to -1.0, "\\frac{1}{2}" to 0.5, "-\\frac{\\sqrt{3}}{2}" to -kotlin.math.sqrt(3.0) / 2, "\\frac{\\sqrt{2}}{2}" to kotlin.math.sqrt(0.5), "0.3" to 0.3)
        val signs = listOf<Pair<String, (Double, Double) -> Boolean>>("<" to { a, b -> a < b }, ">" to { a, b -> a > b }, "\\le" to { a, b -> a <= b }, "\\ge" to { a, b -> a >= b })
        val waves = listOf<Pair<String, (Double) -> Double>>("\\sin" to ::sin, "\\cos" to ::cos, "\\tan" to ::tan)
        var many = 0
        repeat(80) { round ->
            val (wave, function) = waves.random(random)
            val (value, size) = values.random(random)
            val (sign, isSo) = signs.random(random)
            val times = random.nextInt(1, 4)
            val by = random.nextInt(1, 4)
            val inequality = "$by$wave(${if (times == 1) "" else "$times"}x) $sign ${if (by == 1) value else "$by \\cdot ${if (value.startsWith("-")) "($value)" else value}"}"
            val isRange = round % 2 == 0
            val lines = if (isRange) listOf(inequality, "-\\pi < x \\le \\pi") else listOf(inequality)
            val steps = solve(*lines.toTypedArray()) ?: error("$lines")
            many++
            val end = steps.last { it.step != Step.ABOUT }
            val says = when (end.step) { Step.NO_SOLUTION, Step.ALWAYS -> null; else -> Statement.of(end.line) }
            for (i in 0 until 60) {
                val x = -PI + 0.01 + i * 0.1037
                if (kotlin.math.abs(function(times * x) - size) < 1e-6) continue
                val isFound = when { end.step == Step.NO_SOLUTION -> false; says == null -> true; isRange -> says.holds(mapOf("x" to Measured(x, 1e-15)))
                    else -> (says as? Statement.AnyOf)?.of.orEmpty().ifEmpty { listOf(says) }.any { part -> (-4..4).any { k -> part.holds(mapOf("x" to Measured(x, 1e-15), "k" to Measured(k.toDouble(), 0.0))) } } }
                assertEquals(isSo(function(times * x), size), isFound, "$lines at $x: ${MathPrinter.latex(end.line)}")
            }
            // Where nothing solves it there is nothing to compare.
            for ((step, check) in verdicts(steps)) assertTrue(check.verdict in fine || end.step == Step.NO_SOLUTION && check.verdict == Verdict.UNCLEAR, "$lines: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        assertEquals(80, many)
    }
}
