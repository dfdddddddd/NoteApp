package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals

/** Physics: numbers with their units, and the laws between them. */
class QuantitiesTest {
    private fun lines(vararg lines: String): List<MathExpr> = lines.map { line -> MathParser().parse(line).orNull() ?: error("cannot read $line") }

    /** Each line as `v = 10 m/s :: RIGHT`, with the slip and where it is. */
    private fun told(vararg lines: String) {
        val (written, wanted) = lines.map { it.substringBefore(" :: ") to it.substringAfter(" :: ") }.unzip()
        val read = lines(*written.toTypedArray())
        val checks = WorkingChecker().check(read).map { check ->
            listOfNotNull(check.verdict.name, check.slip?.name, check.part?.let { "at " + MathPrinter.latex(it) }, check.instead?.let { "not " + MathPrinter.latex(it) }).joinToString(" ")
        }
        assertEquals(wanted.joinToString("\n"), checks.joinToString("\n"), lines.joinToString(" | "))
    }

    @Test fun aLawAndItsNumbers() {
        told("s = 100 m :: START", "t = 9.8 s :: START", "v = \\frac{s}{t} :: START", "v = 10.2 m/s :: RIGHT")
        told("s = 100 m :: START", "t = 9.8 s :: START", "v = \\frac{s}{t} = \\frac{100 m}{9.8 s} = 10.2 m/s :: RIGHT")
        told("s = 100 m, t = 9.8 s :: START", "v = \\frac{s}{t} = \\frac{100}{9.8} = 10.2 m/s :: RIGHT")
        told("m = 5 kg :: START", "a = 2 m/s^2 :: START", "F = m a = 5 kg \\cdot 2 m/s^2 = 10 N :: RIGHT")
        told("U = 230 V :: START", "R = 46 \\Omega :: START", "I = \\frac{U}{R} :: START", "I = 5 A :: RIGHT", "P = U I = 1150 W :: RIGHT")
        told("m = 2 kg :: START", "v = 3 m/s :: START", "E_k = \\frac{1}{2} m v^2 = \\frac{1}{2} \\cdot 2 kg \\cdot (3 m/s)^2 = 9 J :: RIGHT")
    }

    @Test fun whatDoesNotFit() {
        told("s = 100 m :: START", "t = 9.8 s :: START", "v = \\frac{s}{t} = 10.5 m/s :: WRONG NUMBER at 10.5m/s not v=\\frac{s}{t}=10.2m/s")
        told("s = 100 m :: START", "t = 10 s :: START", "v = \\frac{s}{t} = 10 m :: WRONG KINDS at 10m")
        told("s = 100 m :: START", "t = 10 s :: START", "v = \\frac{s}{t} = 10 :: WRONG NO_UNIT at 10 not v=\\frac{s}{t}=10\\text{m/s}")
        told("s = 100 m :: START", "t = 10 s :: START", "x = s + t :: WRONG KINDS at s+t")
        told("v = 10 m/s :: START", "s = 5 m + 3 s :: WRONG KINDS at 5m+3s")
        told("s = 2 km :: START", "t = 100 s :: START", "v = \\frac{s}{t} :: START", "v = 0.02 m/s :: WRONG CONVERSION at 0.02m/s not v=20m/s")
        told("v = 10 m/s :: START", "t = 5 s :: START", "s = v t^2 = 250 m :: WRONG KINDS at 250m")
        told("F = 10 N :: START", "m = 5 kg :: START", "F = m a :: START", "a = 50 m/s^2 :: WRONG NUMBER at 50m/s^{2} not a=2m/s^{2}")
        told("F = 10 N :: START", "m = 5 kg :: START", "F = m a :: START", "a = 2 m/s^2 :: RIGHT")
    }

    @Test fun oneUnitForAnother() {
        told("v = 72 km/h = 20 m/s :: RIGHT")
        told("72 km/h = 20 m/s :: RIGHT")
        told("72 km/h = 259.2 m/s :: WRONG CONVERSION at 259.2m/s not 72k m/h=20m/s")
        told("s = 0.5 km :: START", "s = 500 m :: RIGHT")
        told("s = 0.5 km :: START", "s = 50 m :: WRONG CONVERSION at 50m not s=500m")
        told("t = 1.5 h = 90 min = 5400 s :: RIGHT")
        told("E = 1 kWh :: START", "E = 3.6 MJ :: RIGHT")
        told("p = 1013 hPa = 101300 Pa :: RIGHT")
        told("V = 2 l = 0.002 m^3 :: RIGHT")
        told("M = 5 N \\cdot m :: START", "l = 0.5 m :: START", "F = \\frac{M}{l} = 10 N :: RIGHT")
        told("c = 4180 J/(kg K) :: START", "m = 2 kg :: START", "\\Delta T = 10 K :: START", "Q = m c \\Delta T = 83600 J = 83.6 kJ :: RIGHT")
        told("\\lambda = 500 nm = 5 \\cdot 10^{-7} m :: RIGHT")
    }

    @Test fun lawsWrittenAnotherWay() {
        told("v = \\frac{s}{t} :: START", "s = v t :: RIGHT", "t = \\frac{s}{v} :: RIGHT", "v = 10 m/s :: START", "s = 50 m :: START", "t = 5 s :: RIGHT")
        told("v = \\frac{s}{t} :: START", "t = \\frac{v}{s} :: WRONG UPSIDE_DOWN at \\frac{v}{s}", "v = 10 m/s :: START")
        told("m g h = \\frac{1}{2} m v^2 :: START", "g h = \\frac{1}{2} v^2 :: RIGHT", "v = \\sqrt{2 g h} :: RIGHT", "h = 5 m :: START", "v = 9.9 m/s :: RIGHT")
        told("m = 5 kg :: START", "F = m g :: START", "F = 50 N :: RIGHT")
        told("m = 5 kg :: START", "F = m g = 5 kg \\cdot 10 m/s^2 = 50 N :: RIGHT")
        told("s = \\frac{1}{2} a t^2 :: START", "t = \\sqrt{\\frac{2 s}{a}} :: RIGHT", "a = 2 m/s^2 :: START", "s = 100 m :: START", "t = 10 s :: RIGHT")
    }

    @Test fun theNextExerciseHasOtherNumbers() {
        told("v = \\frac{s}{t} :: START", "s = 100 m :: START", "t = 10 s :: START", "v = 10 m/s :: RIGHT", "s = 60 m :: START", "t = 20 s :: START", "v = 3 m/s :: RIGHT", "v = 4 m/s :: WRONG NUMBER at 4m/s not v=3m/s")
    }

    @Test fun whatIsNotMeasuredIsLeftAlone() {
        for (lines in listOf(listOf("y = 2 m"), listOf("2 m = 10", "m = 5"), listOf("y = 2 m s", "s = 3"), listOf("x = 5 a", "a = 2"), listOf("f(x) = 3 x"), listOf("2 k g = 6"), listOf("A = \\pi r^2")))
            assertEquals(false, QuantityMeaning.isAbout(lines(*lines.toTypedArray())), "$lines")
        for (lines in listOf(listOf("m = 5 kg"), listOf("v = 10 \\frac{m}{s}"), listOf("s = 5 m"), listOf("t = 5 \\min"), listOf("x = 5 \\text{m/s}"), listOf("72 km/h"), listOf("T = 20^\\circ C"), listOf("s = 3 \\cdot 10^5 km")))
            assertEquals(true, QuantityMeaning.isAbout(lines(*lines.toTypedArray())), "$lines")
        told("s = 5 m :: START", "2x + 3 = 11 :: START", "2x = 8 :: RIGHT", "x = 3 :: WRONG NUMBER at 3 not x=4")
    }

    @Test fun numbersAreWrittenAsPeopleWriteThem() {
        for ((number, wanted) in listOf(10.204 to "10.2", 20.0 to "20", 0.00512345 to "0.005123", 123456.0 to "123500", 1234567.0 to "1.235\\cdot10^{6}", 6.02e-5 to "6.02\\cdot10^{-5}", 0.0 to "0", 9.99996 to "10", -2.5 to "(-2.5)"))
            assertEquals(wanted, MathPrinter.latex(Quantities.number(number).first), "$number")
    }

    private fun solved(vararg lines: String, steps: String) =
        assertEquals(steps.trimIndent(), QuantitySolver.solve(lines(*lines))?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line)}" }, lines.joinToString(" | "))

    @Test fun solutions() {
        solved("s = 100 m", "t = 9.8 s", "v = \\frac{s}{t}", steps = """
            GIVEN v=\frac{s}{t}
            PUT_IN_NUMBERS v=\frac{100\text{m}}{9.8\text{s}}
            RESULT v\approx10.2\text{m/s}""")
        solved("v = 72 km/h", "s = 1 km", "v = \\frac{s}{t}", steps = """
            GIVEN v=\frac{s}{t}
            IN_BASE_UNITS v=72k m/h=20\text{m/s}, s=1k m=1000\text{m}
            REARRANGE t=\frac{s}{v}
            PUT_IN_NUMBERS t=\frac{1000\text{m}}{20\text{m/s}}
            RESULT t=50\text{s}""")
        solved("v_0 = 5 m/s", "v = 25 m/s", "a = 4 m/s^2", "v = v_0 + a t", steps = """
            GIVEN v=v_{0}+a t
            REARRANGE t=\frac{v-v_{0}}{a}
            PUT_IN_NUMBERS t=\frac{25\text{m/s}-5\text{m/s}}{4\text{m/s²}}
            RESULT t=5\text{s}""")
        solved("h = 5 m", "v^2 = 2 g h", steps = """
            GIVEN v^{2}=2g h
            REARRANGE v=\sqrt{2g h}
            PUT_IN_NUMBERS v=\sqrt{2\cdot9.81\text{m/s²}\cdot5\text{m}}
            RESULT v\approx9.905\text{m/s}""")
        solved("m = 4180 g", "c = 4180 J/(kg K)", "Q = 10 kJ", "Q = m c \\Delta T", steps = """
            GIVEN Q=m c\Delta T
            IN_BASE_UNITS Q=10k J=10000\text{J}, m=4180g=4.18\text{kg}
            REARRANGE \Delta T=\frac{Q}{m c}
            PUT_IN_NUMBERS \Delta T=\frac{10000\text{J}}{4.18\text{kg}\cdot4180\text{J/(kg·K)}}
            RESULT \Delta T\approx0.5723\text{K}""")
        // One law after the other.
        solved("U = 230 V", "R = 46 \\Omega", "I = \\frac{U}{R}", "P = U I", steps = """
            GIVEN I=\frac{U}{R}
            PUT_IN_NUMBERS I=\frac{230\text{V}}{46\text{Ω}}
            RESULT I=5\text{A}
            LAW P=U I
            PUT_IN_NUMBERS P=230\text{V}\cdot5\text{A}
            RESULT P=1150\text{W}""")
        solved("72 km/h", steps = "GIVEN 72k m/h\nIN_BASE_UNITS =20\\text{m/s}")
        solved("5 kg \\cdot 200 cm/s^2", steps = "GIVEN 5k g\\cdot200c m/s^{2}\nRESULT =10\\text{N}")
        for (missing in listOf(listOf("s = 100 m", "v = \\frac{s}{t}"), listOf("s = 100 m"), /* no angle has a cosine of 1.5 */ listOf("F = 5 N", "s = 2 m", "W = 15 J", "W = F s \\cos \\alpha"), listOf("s = 100 m", "t = 5 s"))) assertEquals(null, QuantitySolver.solve(lines(*missing.toTypedArray())), "$missing")
    }

    /** What the app writes is what it would call right. */
    @Test fun everyStepIsRightByTheChecker() {
        val laws = listOf("v = \\frac{s}{t}", "s = v t", "F = m a", "a = \\frac{F}{m}", "E_k = \\frac{1}{2} m v^2", "s = \\frac{1}{2} a t^2", "v = \\sqrt{2 a s}", "p = \\frac{F}{S}", "P = \\frac{U^2}{R}", "U = R I", "\\rho = \\frac{m}{V}", "F = k x", "W = F s \\cos \\alpha", "T = 2 \\pi \\sqrt{\\frac{l}{g}}")
        val given = mapOf("v" to "36 km/h", "s" to "2.5 km", "t" to "2 min", "F" to "3 kN", "m" to "750 g", "a" to "1.5 m/s^2", "E_k" to "2 kJ", "S" to "20 cm^2", "p" to "2 MPa", "U" to "230 V", "R" to "1.2 k \\Omega", "I" to "300 mA",
            "P" to "2 kW", "\\rho" to "2700 kg/m^3", "V" to "3 l", "k" to "50 N/m", "x" to "5 cm", "W" to "9 kJ", "l" to "80 cm", "T" to "2 s", "\\alpha" to "30^\\circ", "g" to "9.81 m/s^2")
        var solved = 0
        for (law in laws) {
            val letters = given.keys.filter { key -> Regex("(?<![\\\\a-zA-Z_])" + Regex.escape(key) + "(?![a-zA-Z_])").containsMatchIn(law) }
            for (asked in letters - "g" - "\\alpha") {
                val known = letters.filter { it != asked }.map { "$it = ${given[it]}" }
                val problem = lines(*known.toTypedArray(), law)
                val steps = QuantitySolver.solve(problem) ?: error("$known $law for $asked")
                val written = steps.filter { it.step == Step.REARRANGE || it.step == Step.PUT_IN_NUMBERS || it.step == Step.RESULT }.map { it.line }
                val checks = WorkingChecker().check(problem + written).drop(problem.size)
                assertEquals(List(written.size) { Verdict.RIGHT }, checks.map { it.verdict }, "$known $law\n" + steps.joinToString("\n") { it.step.name + " " + MathPrinter.latex(it.line) })
                solved++
            }
        }
        assertEquals(41, solved)
    }

    @Test fun helpGoesOnWhereTheWorkingStops() {
        fun help(vararg lines: String) = lines(*lines).let { WorkingHelp(it, WorkingChecker().check(it)) }
        val given = arrayOf("s = 100 m", "v = 5 m/s", "v = \\frac{s}{t}")
        assertEquals(Step.REARRANGE, help(*given).hint()?.step)
        assertEquals(Step.PUT_IN_NUMBERS, help(*given, "t = \\frac{s}{v}").hint()?.step)
        assertEquals(false, help(*given, "t = \\frac{s}{v}").isDone)
        assertEquals(true, help(*given, "t = 20 s").isDone)
        assertEquals(null, help(*given, "t = 20 s").hint())
        assertEquals(false, help(*given, "t = 25 s").isDone)
        // The whole way is there before, after, and beside a mistake.
        for (more in listOf(emptyList(), listOf("t = 20 s"), listOf("t = 25 s"), listOf("t = \\frac{s}{v} = \\frac{100 m}{5 m/s} = 20 s")))
            assertEquals("t=20\\text{s}", help(*given, *more.toTypedArray()).solution()?.last()?.let { MathPrinter.latex(it.line) }, "$more")
        assertEquals("v\\approx10.2\\text{m/s}", help("s = 100 m, t = 9.8 s", "v = \\frac{s}{t} = \\frac{100 m}{9.8 s} = 10.2 m/s").solution()?.last()?.let { MathPrinter.latex(it.line) })
    }

    @Test fun aRoundedResultIsRight() {
        fun last(vararg text: String) = WorkingChecker().check(lines(*text)).last().verdict
        val given = arrayOf("s = 100 m", "t = 7 s", "v = \\frac{s}{t}")
        for (right in listOf("14 m/s", "14.3 m/s", "14.29 m/s", "51 km/h")) assertEquals(Verdict.RIGHT, last(*given, "v = $right"), right)
        for (wrong in listOf("15 m/s", "14.1 m/s", "52 km/h")) assertEquals(Verdict.WRONG, last(*given, "v = $wrong"), wrong)
    }

    @Test fun aCommaIsADecimalOne() {
        fun read(text: String) = ReadWorking(com.example.noteapp.core.math.MathReading(text)).exprs.map { MathPrinter.latex(it!!) }
        assertEquals(listOf("s=1.5k m"), read("s = 1,5 km"))
        assertEquals(listOf("v=\\frac{100m}{9.8s}=10.2m/s"), read("v = \\frac{100 m}{9,8 s} = 10,2 m/s"))
        assertEquals(listOf("s=100m, t=9.8s"), read("s = 100 m, t = 9.8 s"))
        assertEquals("72k m/h", Unfinished.finished(lines("72 km/h").map { MathExpr.Relation(it, listOf(MathExpr.Relation.Link(MathExpr.Relation.Sign.EQUAL, MathExpr.Missing()))) }).single().let { MathPrinter.latex(it!!) })
    }
}
