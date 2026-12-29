package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** All roots of a complex number, where z may be in the plane, and e, ln and sin of it. */
class ComplexPlaneTest {
    private fun parsed(line: String) = MathParser().parse(line).orNull() ?: error(line)
    private fun checked(vararg lines: String) = WorkingChecker().check(lines.map(::parsed)).drop(1).map { it.verdict }
    private fun help(vararg lines: String) = lines.map(::parsed).let { WorkingHelp(it, WorkingChecker().check(it)) }
    private fun last(vararg lines: String) = help(*lines).solution()?.last()?.let { "${it.step} ${MathPrinter.latex(it.line)}" }
    private val right = Verdict.RIGHT
    private val wrong = Verdict.WRONG

    @Test fun allRoots() {
        assertEquals("RESULT z_{1}=\\sqrt{3}+i, z_{2}=-\\sqrt{3}+i, z_{3}=-2i", last("z^3 = 8i"))
        assertEquals("RESULT z_{1}=2, z_{2}=-1+\\sqrt{3}i, z_{3}=-1-\\sqrt{3}i", last("z^3 - 8 = 0"))
        assertEquals("ABOUT z_{1}\\approx1.8174+0.5503i, z_{2}\\approx-1.8174-0.5503i", last("z^2 = 3 + 2i"))
        assertEquals("RESULT z_{1}=1, z_{2}=2i, z_{3}=-2i", last("z^3 - z^2 + 4z - 4 = 0"))
        assertEquals("RESULT x=2", last("x^3 = 8"))
        assertEquals(listOf(right, right, right, right), checked("z^3 = 8i", "z_k = 2(\\cos(30° + k \\cdot 120°) + i\\sin(30° + k \\cdot 120°))", "z_1 = \\sqrt{3} + i", "z_2 = -\\sqrt 3 + i", "z_3 = -2i"))
        assertEquals(listOf(wrong), checked("z^3 = 8i", "z_k = 2(\\cos(90° + k \\cdot 120°) + i\\sin(30° + k \\cdot 120°))"))
        assertEquals(listOf(Verdict.LOST), checked("z^3 = 8i", "z_1 = \\sqrt{3} + i, z_2 = -\\sqrt{3} + i"))
    }

    @Test fun setsOfPoints() {
        assertEquals("CIRCLE S=[1; 1], r=2", last("|z - 1 - i| = 2"))
        assertEquals("CIRCLE S=[-\\frac{1}{3}; -\\frac{4}{3}], r=\\frac{2\\sqrt{2}}{3}", last("|z - 1| = 2|z + i|"))
        assertEquals("DISC S=[0; 0], r=3", last("|z| < 3"))
        assertEquals("OUTSIDE_CIRCLE S=[0; -2], r=1", last("|z + 2i| \\ge 1"))
        assertEquals("RING 1^{2}<x^{2}+(y-1)^{2}<3^{2}", last("1 < |z - i| < 3"))
        assertEquals("HALF_PLANE y>-x", last("|z - 1| < |z + i|"))
        assertEquals("STRAIGHT_LINE x=2", last("z + \\bar z = 4"))
        assertEquals("HALF_PLANE x\\le3", last("Im(iz + 2) \\le 3"))
        // An ellipse is not known.
        assertEquals(null, last("|z - i| + |z + i| = 4"))
    }

    @Test fun setsAreChecked() {
        assertEquals(listOf(right, right, wrong), checked("|z - 1| = 2", "(x-1)^2 + y^2 = 4", "S = [1; 0], r = 2", "x^2 + y^2 = 4"))
        assertEquals(listOf(right, wrong), checked("|z - 1| < |z + i|", "y > -x", "y < -x"))
        assertEquals(listOf(right, wrong), checked("1 < |z| < 2", "1 < x^2 + y^2 < 4", "1 < x^2 + y^2 < 2"))
        // With nothing complex near it, a z is like any other letter.
        assertEquals(listOf(right), checked("|z - 1| = 2", "z = 3, z = -1"))
    }

    @Test fun functions() {
        assertEquals("RESULT =\\frac{1}{2}+\\frac{\\sqrt{3}}{2}i", last("e^{i\\pi/3}"))
        assertEquals("RESULT =8i", last("(2(\\cos 30° + i\\sin 30°))^3"))
        assertEquals("ABOUT \\approx3.1416i", last("\\ln(-1)"))
        assertEquals("ABOUT \\approx3.1658+1.9596i", last("\\sin(1 + 2i)"))
        assertEquals("RESULT z=\\ln2+i(\\pi+2k\\pi)", last("e^z = -2"))
        assertEquals("RESULT =\\frac{1}{2}+\\frac{3}{2}i", last("f(z) = z^2 + \\frac{1}{z}", "f(1 + i)"))
        assertEquals(listOf(right, wrong), checked("f(z) = z^2", "f(1+i) = 2i", "f(1 + i) = 2"))
        assertEquals(listOf(right, wrong), checked("e^z = i", "z = \\frac{i\\pi}{2} + 2k\\pi i", "z = i\\pi + 2k\\pi i"))
        assertEquals(listOf(right, wrong), checked("z = 2 + i", "Re z = 2", "Im z = 3"))
    }

    /** Every line that is shown is one the checker calls right. */
    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(4)
        fun n(to: Int = 6) = random.nextInt(-to, to + 1)
        fun up(to: Int) = random.nextInt(1, to + 1)
        fun number() = "(${n()} + (${n()})i)"
        fun sign() = listOf("=", "<", ">", "\\le", "\\ge").random(random)
        val kinds = listOf(
            { "z^${2 + up(4)} = ${up(9)} + (${n()})i" }, { "z^${2 + up(3)} = ${listOf("8i", "-8i", "-16", "27", "1", "-1", "i", "16 + 16i").random(random)}" }, { "(z - ${n()})(z^2 + ${n(3)}z + ${4 + up(5)}) = 0" },
            { "|z - ${number()}| ${sign()} ${up(5)}" }, { "|z - ${number()}| ${sign()} |z + ${number()}|" }, { "|z - ${number()}| ${sign()} ${1 + up(2)}|z + ${number()}|" }, { "Re(${number()}z + ${n()}) ${sign()} ${n()}" },
            { "${up(2)} < |z - ${number()}| \\le ${2 + up(4)}" }, { "${up(4)}e^{${n(2)} + \\frac{i${up(7)}\\pi}{${listOf(2, 3, 4, 5, 6).random(random)}}}" }, { "\\ln(${n()} + ${up(5)}i)" }, { "\\cos(${n(3)} + ${up(3)}i)" }, { "e^z = ${n()} + ${up(6)}i" },
        )
        var solved = 0
        for (kind in kinds) repeat(12) {
            val latex = kind()
            val steps = help(latex).solution() ?: return@repeat
            solved++
            val checks = WorkingChecker().check(steps.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() })
            for ((step, check) in steps.zip(checks)) assertTrue(check.verdict == right || check.verdict == Verdict.START && step.step in setOf(Step.GIVEN, Step.ARGUMENT), "$latex: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        assertTrue(solved > 115, "$solved")
    }
}
