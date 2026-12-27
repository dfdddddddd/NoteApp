package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NumericsTest {
    private fun calc(latex: String) = Meaning.reading(isRadian = true).of(MathParser().parse(latex).orNull() ?: error(latex))
    private fun value(of: Calc, known: Map<String, Measured> = emptyMap()): Measured? = try { of.at(known).takeIf { !it.value.isNaN() } } catch (_: Unclear) { null } catch (_: OutOfReach) { null }

    /** After each what it is. `?` alone has no value, or none this can tell; behind one it may say that it cannot tell. What it never may is be wrong. */
    @Test fun limitsAreasAndSums() {
        for (line in KNOWN.trim().lines()) {
            val (latex, known) = line.split(" :: ")
            val right = known.trimEnd('?').let { if (it == "inf") Double.POSITIVE_INFINITY else if (it == "-inf") Double.NEGATIVE_INFINITY else it.toDoubleOrNull() }
            val value = value(calc(latex))
            if (value == null) assertTrue(known.endsWith("?"), "$latex: nothing")
            else assertTrue(right != null && (value.value == right || value isAt Measured(right, 1e-16)), "$latex is $known and not ${value.value} +- ${value.off}")
        }
    }

    /** Slopes by the rules against slopes by very small steps, for whatever can be put together. */
    @Test fun slopesAreThoseOfTheCurve() {
        val random = Random(7)
        val functions = listOf("sin", "cos", "tan", "cot", "sec", "csc", "sinh", "cosh", "tanh", "coth", "exp", "arcsin", "arccos", "arctan", "ln", "log", "operatorname{tg}", "operatorname{cotg}", "operatorname{arctg}", "operatorname{arccotg}", "operatorname{argsinh}", "operatorname{argcosh}", "operatorname{argtanh}")
        fun some(deep: Int): String = if (deep == 0) listOf("x", "x", "2", "3x", "(x+1)", "e").random(random) else when (random.nextInt(8)) {
            0 -> "(${some(deep - 1)} + ${some(deep - 1)})"
            1 -> "(${some(deep - 1)} - ${some(deep - 1)})"
            2, 3 -> "${some(deep - 1)} \\cdot ${some(deep - 1)}"
            4 -> "\\frac{${some(deep - 1)}}{${some(deep - 1)}}"
            5 -> "\\sqrt{${some(deep - 1)}}"
            6 -> "(${some(deep - 1)})^{${some(deep - 1)}}"
            else -> "\\${functions.random(random)}(${some(deep - 1)})"
        }
        val each = functions.map { "\\$it(\\frac{x}{2})" } + listOf("|x-1|", "\\sqrt[3]{x}", "\\sqrt[4]{x+1}", "\\int_0^x t^2 dt", "\\int_x^{x^2} \\sin(t x) dt", "\\sum_{k=1}^{4} x^k", "\\log_2 x", "x^{x}", "2^{x^2}")
        var compared = 0
        for (latex in each + List(600) { some(3) }) {
            val curve = calc(latex)
            val slope = try { curve.derivative("x") } catch (_: Unclear) { continue }
            for (x in listOf(0.37, 0.81, 2.3)) {
                val step = 1e-3
                val near = listOf(-2, -1, 1, 2).map { value(curve, mapOf("x" to Measured(x + it * step, 1e-16)))?.value }
                val (a, b, c, d) = near.map { it ?: Double.NaN }
                val byRule = value(slope, mapOf("x" to Measured(x, 1e-16)))?.value ?: continue
                val bySteps = (a - 8 * b + 8 * c - d) / (12 * step)
                // Where it bends too much for steps to tell.
                val rough = (d - a) / (4 * step)
                if (!bySteps.isFinite() || abs(rough - bySteps) > 1e-3 * (1 + abs(bySteps)) || near.maxOf { abs(it!!) } > 1e6) continue
                compared++
                assertTrue(abs(byRule - bySteps) <= 1e-4 * max(1.0, abs(bySteps)), "$latex at $x: $byRule and not $bySteps")
            }
        }
        assertTrue(compared > 500, "$compared")
        for (latex in each) assertTrue(value(calc(latex).derivative("x"), mapOf("x" to Measured(if ("argcosh" in latex) 2.3 else 0.81, 1e-16))) != null, latex)
    }

    /** A letter that only counts through is not the one of the same name outside. */
    @Test fun boundLettersStayInside() {
        val area = calc("x + \\int_0^x x^2 dx")
        assertEquals(setOf("x"), area.vars)
        assertEquals(3.0 + 9.0, value(area.replaced { if (it.name == "x") Calc.Num(Rational.of(3)) else null })!!.value, 1e-12)
        assertEquals(emptySet(), calc("\\int_0^1 x^2 dx").vars)
        assertEquals(setOf("n"), calc("\\sum_{k=1}^{n} k").vars)
        assertEquals(setOf("a"), calc("\\lim_{x \\to a} x^2").vars)
    }

    @Test fun exactly() {
        for ((latex, value) in listOf("\\int_0^2 (3x^2 - x) dx" to Rational.of(6), "\\lim_{x \\to 2} \\frac{x^2-4}{x-2}" to Rational.of(4), "\\sum_{k=1}^{100} k^2" to Rational.of(338350), "\\prod_{k=1}^{4} k" to Rational.of(24), "\\left[x^2 + x\\right]_1^3" to Rational.of(10), "(x^3)' - 3x^2" to Rational.ZERO))
            assertEquals(value.toDouble(), (calc(latex).quotient("x") ?: error(latex)).let { (it.over[0] / it.under[0]).toDouble() }, latex)
    }

    private companion object {
        const val KNOWN = """
\lim_{x \to 0^{+}} x \ln x :: 0
\lim_{x \to \infty} \frac{(\ln x)^2}{x} :: 0
\lim_{x \to \infty} \frac{\ln x}{\sqrt{x}} :: 0
\lim_{x \to \infty} \ln(\ln x) :: ?
\lim_{x \to \infty} \frac{1}{\ln x} :: ?
\lim_{x \to 0} \sin \frac{1}{x} :: ?
\lim_{x \to 0} x \sin \frac{1}{x} :: 0?
\lim_{x \to \infty} \sin x :: ?
\lim_{x \to \infty} \frac{\sin x}{x} :: 0?
\lim_{x \to \infty} (\sqrt{x^2+x} - x) :: 0.5
\lim_{x \to -\infty} (\sqrt{x^2+x} + x) :: -0.5
\lim_{x \to \infty} (\sqrt{x+1} - \sqrt{x}) :: 0
\lim_{x \to 0} \frac{e^x - 1 - x}{x^2} :: 0.5
\lim_{x \to 0} \frac{x - \sin x}{x^3} :: 0.16666666666666666
\lim_{x \to 0} \frac{\tan x - x}{x^3} :: 0.3333333333333333
\lim_{x \to 0} \frac{\tan x - \sin x}{x^3} :: 0.5
\lim_{x \to 1} \frac{\ln x}{x-1} :: 1
\lim_{x \to 1} \frac{x^3-1}{x-1} :: 3
\lim_{x \to 0} \frac{|x|}{x} :: ?
\lim_{x \to 0^{-}} \frac{|x|}{x} :: -1
\lim_{x \to 0} \frac{1}{x^2} :: inf
\lim_{x \to 2^{+}} \frac{x}{2-x} :: -inf
\lim_{x \to \infty} x^{1/x} :: 1
\lim_{x \to 0^{+}} x^x :: 1
\lim_{x \to 0} (1+x)^{1/x} :: 2.718281828459045
\lim_{x \to 0} (\cos x)^{1/x^2} :: 0.6065306597126334
\lim_{x \to \infty} \left(\frac{x+3}{x-1}\right)^x :: 54.598150033144236
\lim_{x \to \infty} \arctan x :: 1.5707963267948966
\lim_{x \to \infty} e^x :: inf
\lim_{x \to -\infty} e^x :: 0
\lim_{x \to \infty} \frac{e^x}{x^{10}} :: inf
\lim_{x \to \infty} \frac{x^{10}}{e^x} :: 0
\lim_{x \to \infty} (x^3 - 5x^2) :: inf
\lim_{x \to \infty} (5x^2 - x^3) :: -inf
\lim_{x \to 0} \sqrt{x} :: 0
\lim_{x \to \infty} \ln x :: inf
\lim_{n \to \infty} \frac{n!}{n^n} :: 0
\lim_{n \to \infty} (-1)^n :: ?
\lim_{x \to \infty} (x + \sin x) :: inf
\lim_{x \to 0} \frac{1}{x} :: ?
\lim_{x \to 0} \frac{\sin x}{x^2} :: ?
\lim_{x \to 0} \frac{\sqrt{1+x} - 1}{x} :: 0.5
\lim_{x \to 4} \frac{\sqrt{x} - 2}{x - 4} :: 0.25
\lim_{x \to 0} \left(\frac{1}{\sin x} - \frac{1}{x}\right) :: 0
\lim_{x \to \pi} \frac{\sin x}{x - \pi} :: -1
\lim_{x \to 0} \frac{5^x - 3^x}{x} :: 0.5108256237659907
\int_0^1 \ln x dx :: -1
\int_0^1 \sqrt{x} dx :: 0.6666666666666666
\int_0^4 |x-1| dx :: 5
\int_0^{\infty} e^{-x} dx :: 1
\int_0^{\infty} x^2 e^{-x} dx :: 2
\int_0^{\infty} \frac{1}{1+x^2} dx :: 1.5707963267948966
\int_1^{\infty} \frac{1}{\sqrt{x}} dx :: inf
\int_0^{\infty} \sin x dx :: ?
\int_0^{\infty} \frac{\sin x}{x} dx :: 1.5707963267948966?
\int_0^1 \frac{1}{x} dx :: ?
\int_0^2 \frac{1}{(x-1)^2} dx :: ?
\int_0^{2\pi} \sin^2 x dx :: 3.141592653589793
\int_0^{100} \sin x dx :: 0.13768112771231632
\int_1^e \frac{\ln x}{x} dx :: 0.5
\int_0^3 \frac{x}{x-1} dx :: ?
\int_{-1}^{1} \sqrt{1-x^2} dx :: 1.5707963267948966
\int_0^{\pi} \tan x dx :: ?
\int_2^{\infty} \frac{1}{x \ln x} dx :: inf?
\int_2^{\infty} \frac{1}{x \ln^2 x} dx :: 1.4426950408889634?
\int_0^1 \frac{1}{\sqrt{1-x^2}} dx :: 1.5707963267948966
\sum_{k=1}^{\infty} \frac{1}{k(k+1)} :: 1
\sum_{k=1}^{\infty} \frac{(-1)^{k+1}}{k} :: 0.6931471805599453
\sum_{k=1}^{\infty} (-1)^k :: ?
\sum_{k=1}^{\infty} k :: inf
\sum_{k=1}^{\infty} \frac{1}{\sqrt{k}} :: inf
\sum_{k=0}^{\infty} k! :: inf
\sum_{k=2}^{\infty} \frac{1}{k \ln k} :: ?
\sum_{k=1}^{\infty} \frac{k}{2^k} :: 2
\sum_{k=0}^{\infty} \frac{1}{k!} :: 2.718281828459045
\sum_{k=0}^{\infty} \frac{2^k}{k!} :: 7.38905609893065
\sum_{k=1}^{\infty} \frac{\ln k}{k^2} :: 0.9375482543158437
\sum_{k=1}^{\infty} 2^k :: inf
\lim_{x \to \infty} \sin(\pi x) :: ?
\lim_{n \to \infty} \sin(\pi n) :: 0?
\lim_{n \to \infty} \frac{(-1)^n}{n} :: 0?
\lim_{n \to \infty} \frac{n}{n+1} (-1)^n :: ?
\lim_{n \to \infty} \sqrt[n]{n} :: 1
\lim_{n \to \infty} \sqrt[n]{2} :: 1
\lim_{n \to \infty} \frac{3^n + 2^n}{3^{n+1}} :: 0.3333333333333333
\lim_{n \to \infty} \frac{n^2 + 3n}{2n^2 - 1} :: 0.5
\lim_{n \to \infty} \frac{1000n}{n^2+1} :: 0
\lim_{x \to \infty} \frac{x}{x + 1000000} :: 1
\lim_{x \to 0} x^2 \ln|x| :: 0
\lim_{x \to 0} \frac{e^{2x} - 1}{\ln(1+3x)} :: 0.6666666666666666
\lim_{x \to 0^{+}} \sqrt{x} \ln x :: 0
\lim_{x \to 0^{+}} \frac{1}{\ln x} :: ?
\lim_{x \to 0^{+}} e^{-1/x} :: 0
\lim_{x \to 0^{-}} e^{-1/x} :: inf
\lim_{x \to 0} \frac{x^2 \sin(1/x)}{\sin x} :: 0?
\lim_{x \to \infty} \frac{x + \sin x}{x} :: 1?
\lim_{x \to 1} \frac{x^{100} - 1}{x - 1} :: 100
\int_0^1 x^{-0.9} dx :: 10
\int_0^1 \frac{\ln x}{\sqrt{x}} dx :: -4
\int_0^{10} e^{-100x^2} dx :: 0.08862269254527581
\int_0^1 \sin(50x) dx :: 0.0007006794301578
\int_{-3}^{5} \frac{1}{x^2+0.01} dx :: 30.882743237383956
\sum_{k=1}^{\infty} \frac{(-1)^k}{\sqrt{k}} :: -0.6048986434216305?
\sum_{k=1}^{\infty} \frac{1}{k^3} :: 1.2020569031595942
\sum_{k=1}^{\infty} \frac{1}{k^{1.1}} :: 10.584448464950803
\prod_{k=1}^{5} k :: 120
"""
    }
}
