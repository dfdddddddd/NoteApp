package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Physics without a formula written down, degrees Celsius, angles that are looked for, and letters that cancel. */
class FormulasTest {
    private fun lines(vararg lines: String): List<MathExpr> = lines.map { line -> MathParser().parse(line).orNull() ?: error("cannot read $line") }

    /** Each line as `T = 293 K :: RIGHT`. */
    private fun told(vararg lines: String) {
        val (written, wanted) = lines.map { it.substringBefore(" :: ") to it.substringAfter(" :: ") }.unzip()
        val checks = WorkingChecker().check(lines(*written.toTypedArray())).map { listOfNotNull(it.verdict.name, it.slip?.name).joinToString(" ") }
        assertEquals(wanted.joinToString("\n"), checks.joinToString("\n"), lines.joinToString(" | "))
    }

    private fun solved(vararg lines: String, steps: String) =
        assertEquals(steps.trimIndent(), QuantitySolver.solve(lines(*lines))?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line)}" }, lines.joinToString(" | "))

    @Test fun howWarmAndHowMuchWarmer() {
        told("T = 20^\\circ C = 293 K :: RIGHT")
        told("T = 20^\\circ C = 253 K :: WRONG NUMBER")
        told("T = 20^\\circ C = 294 K :: WRONG NUMBER")
        told("T = -5^\\circ C = 268 K :: RIGHT")
        told("T = 268 K = -5^\\circ C :: RIGHT")
        told("T = 20 + 273 = 293 K :: START", "T = 300 K :: WRONG NUMBER")
        told("T = 20^\\circ C + 273 K = 293 K :: RIGHT")
        told("t = 20^\\circ C :: START", "T = t + 273 :: START", "T = 293 K :: RIGHT")
        told("\\Delta T = 80^\\circ C - 20^\\circ C = 60^\\circ C = 60 K :: RIGHT")
        told("\\Delta T = 60^\\circ C = 333 K :: WRONG NUMBER")
        told("T_1 = 20^\\circ C :: START", "T_2 = 80^\\circ C :: START", "\\Delta T = T_2 - T_1 = 60^\\circ C :: RIGHT", "T_2 - T_1 = 60 K :: RIGHT")
        told("T_1 = 20^\\circ C :: START", "T_2 = T_1 + 5^\\circ C = 25^\\circ C :: RIGHT", "T_2 = 26^\\circ C :: WRONG NUMBER")
        told("T = \\frac{2 kg \\cdot 80^\\circ C + 3 kg \\cdot 20^\\circ C}{5 kg} = 44^\\circ C :: RIGHT")
        told("T = \\frac{2 kg \\cdot 80^\\circ C + 3 kg \\cdot 20^\\circ C}{5 kg} = 50^\\circ C :: WRONG NUMBER")
        told("T = \\frac{80^\\circ C + 20^\\circ C}{2} = 50^\\circ C :: RIGHT")
    }

    @Test fun aGasNeedsKelvins() {
        val given = arrayOf("n = 2 mol :: START", "T = 20^\\circ C :: START", "V = 0.01 m^3 :: START", "p V = n R T :: START")
        told(*given, "p = 487 kPa :: RIGHT")
        told(*given, "p = 33256 Pa :: WRONG CELSIUS")
        told("V_1 = 2 l :: START", "T_1 = 20^\\circ C :: START", "V_2 = 4 l :: START", "T_2 = T_1 \\frac{V_2}{V_1} = 40^\\circ C :: WRONG NUMBER")
        told("V_1 = 2 l :: START", "T_1 = 20^\\circ C :: START", "V_2 = 4 l :: START", "T_2 = T_1 \\frac{V_2}{V_1} = 586 K = 313^\\circ C :: RIGHT")
        told("m = 2 kg, c = 4180 J/(kg K) :: START", "\\Delta T = 60^\\circ C :: START", "Q = m c \\Delta T = 2 kg \\cdot 4180 J/(kg K) \\cdot 60^\\circ C = 501600 J :: RIGHT")
    }

    @Test fun anAngleThatIsLookedFor() {
        val given = arrayOf("F = 5 N :: START", "s = 2 m :: START", "W = 5 J :: START", "W = F s \\cos \\alpha :: START")
        told(*given, "\\cos \\alpha = \\frac{W}{F s} = 0.5 :: RIGHT", "\\alpha = 60^\\circ :: RIGHT")
        told(*given, "\\cos \\alpha = 0.5 :: RIGHT", "\\alpha = 55^\\circ :: WRONG NUMBER")
        // What follows from a mistake is no second one.
        told(*given, "\\cos \\alpha = 0.6 :: WRONG NUMBER", "\\alpha = 53^\\circ :: RIGHT")
        // Both have that sine.
        for (angle in listOf("30", "150")) told("F_1 = 5 N :: START", "F = 10 N :: START", "F_1 = F \\sin \\alpha :: START", "\\alpha = $angle^\\circ :: RIGHT")
        solved("F = 5 N", "s = 2 m", "W = 5 J", "W = F s \\cos \\alpha", steps = """
            GIVEN W=F s\cos\alpha
            REARRANGE \cos\alpha=\frac{W}{F s}
            PUT_IN_NUMBERS \cos\alpha=\frac{5\text{J}}{5\text{N}\cdot2\text{m}}=0.5
            RESULT \alpha=60^{\circ}""")
        // No angle has a cosine of 2.
        assertNull(QuantitySolver.solve(lines("F = 5 N", "s = 2 m", "W = 20 J", "W = F s \\cos \\alpha")))
    }

    @Test fun aLetterThatCancels() {
        told("h = 5 m :: START", "m g h = \\frac{1}{2} m v^2 :: START", "v = 9.9 m/s :: RIGHT")
        told("h = 5 m :: START", "m g h = \\frac{1}{2} m v^2 :: START", "v = 12 m/s :: WRONG NUMBER")
        told("v = 20 m/s :: START", "m \\frac{v^2}{r} = f m g :: START", "\\frac{v^2}{r} = f g :: RIGHT")
        solved("h = 5 m", "m g h = \\frac{1}{2} m v^2", steps = """
            GIVEN m g h=\frac{1}{2}m v^{2}
            CANCEL_LETTER g h=\frac{v^{2}}{2}
            REARRANGE v=\sqrt{2g h}
            PUT_IN_NUMBERS v=\sqrt{2\cdot9.81\text{m/s²}\cdot5\text{m}}
            RESULT v\approx9.905\text{m/s}""")
        // Here it does not.
        assertNull(QuantitySolver.solve(lines("h = 5 m", "m g h = \\frac{1}{2} k v^2")))
    }

    @Test fun theFormulaIsFoundFromWhatIsAsked() {
        solved("s = 100 m", "t = 10 s", "v = ?", steps = """
            KNOWN_FORMULA v=\frac{s}{t}
            PUT_IN_NUMBERS v=\frac{100\text{m}}{10\text{s}}
            RESULT v=10\text{m/s}""")
        solved("n = 2 mol", "T = 20^\\circ C", "V = 10 l", "p =", steps = """
            KNOWN_FORMULA p V=n R T
            IN_BASE_UNITS V=10l=0.01\text{m³}, T=20^{\circ}C=293.15\text{K}
            REARRANGE p=\frac{n R T}{V}
            PUT_IN_NUMBERS p=\frac{2\text{mol}\cdot8.314\text{J/(mol·K)}\cdot293.15\text{K}}{0.01\text{m³}}
            RESULT p\approx487400\text{Pa}""")
        // Two of them, one after the other.
        solved("m = 5 kg", "s = 10 m", "t = 2 s", "E_k = ?", steps = """
            KNOWN_FORMULA v=\frac{s}{t}
            PUT_IN_NUMBERS v=\frac{10\text{m}}{2\text{s}}
            RESULT v=5\text{m/s}
            KNOWN_FORMULA E_{k}=\frac{1}{2}m v^{2}
            PUT_IN_NUMBERS E_{k}=\frac{1}{2}\cdot5\text{kg}\cdot(5\text{m/s})^{2}
            RESULT E_{k}=62.5\text{J}""")
        // One that is written, and one that is not.
        solved("R_1 = 10 \\Omega", "R_2 = 20 \\Omega", "R = R_1 + R_2", "U = 60 V", "I = ?", steps = """
            GIVEN R=R_{1}+R_{2}
            PUT_IN_NUMBERS R=10\text{Ω}+20\text{Ω}
            RESULT R=30\text{Ω}
            KNOWN_FORMULA I=\frac{U}{R}
            PUT_IN_NUMBERS I=\frac{60\text{V}}{30\text{Ω}}
            RESULT I=2\text{A}""")
        for (nothing in listOf(listOf("s = 100 m", "t = 10 s", "E_k = ?"), listOf("s = 100 m", "v = ?"), listOf("s = 100 m", "t = 10 s"))) assertNull(QuantitySolver.solve(lines(*nothing.toTypedArray())), "$nothing")
    }

    /** What is asked, what is given, and the result. Every line on the way is one that the checker calls right. */
    @Test fun everyFormulaLeadsToItsResult() {
        val wrong = ArrayList<String>()
        for ((asked, given, wanted) in PROBLEMS.trimIndent().lines().map { it.split(" | ") }) {
            val problem = lines(*given.split(", ").toTypedArray(), "$asked = ?")
            val steps = QuantitySolver.solve(problem)
            val result = steps?.last()?.line?.let(MathPrinter::latex)
            val checks = steps?.let { all -> WorkingChecker().check(problem.dropLast(1) + all.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() }).drop(problem.size - 1) }
            val bad = checks?.zip(steps)?.firstOrNull { (check, step) -> check.verdict != Verdict.RIGHT && !(check.verdict == Verdict.START && step.step in setOf(Step.KNOWN_FORMULA, Step.REARRANGE, Step.PUT_IN_NUMBERS)) }
            if (result?.substringAfter('=')?.substringAfter("\\approx") != wanted || bad != null) wrong += "$asked | $given | $result ${bad?.let { (check, step) -> "${check.verdict} at ${step.step}" }.orEmpty()}"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun twoFormulasThatDisagreeAreNoAnswer() {
        // The speed at the end, or the one on average: nobody has said.
        assertNull(QuantitySolver.solve(lines("F = 10 N", "m = 2 kg", "P = 100 W", "t = 3 s", "E = 8 J", "v = ?")))
    }

    @Test fun aFormulaThatGoesOtherwise() {
        told("E_k = m v^2 :: WRONG FORMULA", "m = 2 kg :: START")
        told("E_k = \\frac{1}{2} m v^2 :: START", "m = 2 kg :: START")
        told("m = 2 kg :: START", "s = a t^2 :: WRONG FORMULA")
        told("m = 2 kg :: START", "s = v t + a t^2 :: START")
        assertEquals("E_{k}=\\frac{1}{2}m v^{2}", WorkingChecker().check(lines("m = 2 kg", "E_k = m v^2")).last().instead?.let { MathPrinter.latex(it) })
    }

    @Test fun aResultForWhatWasAsked() {
        told("m = 2 kg :: START", "v = 3 m/s :: START", "E_k = ? :: UNCLEAR", "E_k = 9 J :: RIGHT")
        // Another formula may have been meant, so it is not called wrong.
        told("m = 2 kg :: START", "v = 3 m/s :: START", "E_k = ? :: UNCLEAR", "E_k = 18 J :: START")
    }

    @Test fun helpInANote() {
        fun help(text: String, angles: Angles = Angles()) = ReadWorking(MathReading(text), angles).help()
        assertEquals(Step.KNOWN_FORMULA, help("s = 100 m \\\\ t = 10 s \\\\ v =").solution()?.first()?.step)
        assertEquals("v=\\frac{s}{t}", help("s = 100 m \\\\ t = 10 s \\\\ v =").hint()?.let { MathPrinter.latex(it.line) })
        assertEquals(true, help("s = 100 m \\\\ t = 10 s \\\\ v = \\\\ v = 10 m/s").isDone)
        assertEquals("\\alpha=60^{\\circ}", help("F = 5 N \\\\ s = 2 m \\\\ W = 5 J \\\\ W = F s \\cos \\alpha").solution()?.last()?.let { MathPrinter.latex(it.line) })
    }

    private companion object {
        const val PROBLEMS = """
            v | s = 36 km, t = 2 h | 5\text{m/s}
            s | v = 72 km/h, t = 5 min | 6000\text{m}
            t | s = 100 m, v = 5 m/s | 20\text{s}
            v | a = 2 m/s^2, t = 4 s | 8\text{m/s}
            s | a = 2 m/s^2, t = 5 s | 25\text{m}
            v | a = 2 m/s^2, s = 25 m | 10\text{m/s}
            v | v_0 = 5 m/s, a = 2 m/s^2, t = 3 s | 11\text{m/s}
            s | v_0 = 5 m/s, a = 2 m/s^2, t = 3 s | 24\text{m}
            a | \Delta v = 20 m/s, t = 4 s | 5\text{m/s²}
            h | t = 2 s | 19.62\text{m}
            t | h = 20 m | 2.019\text{s}
            v | h = 20 m | 19.81\text{m/s}
            v | r = 2 m, T = 4 s | 3.142\text{m/s}
            f | T = 0.02 s | 50\text{1/s}
            \omega | f = 50 Hz | 314.2\text{1/s}
            a_d | v = 10 m/s, r = 20 m | 5\text{m/s²}
            F_d | m = 2 kg, v = 10 m/s, r = 20 m | 10\text{N}
            F | m = 5 kg, a = 2 m/s^2 | 10\text{N}
            a | F = 10 N, m = 5 kg | 2\text{m/s²}
            F_G | m = 5 kg | 49.05\text{N}
            p | m = 2 kg, v = 3 m/s | 6\text{kg·m/s}
            F_t | \mu = 0.3, F_n = 100 N | 30\text{N}
            W | F = 10 N, s = 5 m | 50\text{J}
            W | F = 10 N, s = 5 m, \alpha = 60^\circ | 25\text{J}
            P | W = 100 J, t = 5 s | 20\text{W}
            P | F = 100 N, v = 5 m/s | 500\text{W}
            v | E_k = 100 J, m = 2 kg | 10\text{m/s}
            E_p | m = 2 kg, h = 10 m | 196.2\text{J}
            h | E_p = 196.2 J, m = 2 kg | 10\text{m}
            T | l = 1 m | 2.006\text{s}
            T | m = 1 kg, k = 100 N/m | 0.6283\text{s}
            \rho | m = 2 kg, V = 1 l | 2000\text{kg/m³}
            m | \rho = 1000 kg/m^3, V = 2 l | 2\text{kg}
            p | F = 100 N, S = 20 cm^2 | 50000\text{Pa}
            p | h = 10 m, \rho = 1000 kg/m^3 | 98100\text{Pa}
            F_{vz} | V = 2 l, \rho = 1000 kg/m^3 | 19.62\text{N}
            v_2 | S_1 = 10 cm^2, v_1 = 2 m/s, S_2 = 5 cm^2 | 4\text{m/s}
            Q | m = 2 kg, c = 4180 J/(kg K), \Delta T = 10 K | 83600\text{J}
            Q | m = 2 kg, c = 4180 J/(kg K), T_1 = 20^\circ C, T_2 = 80^\circ C | 501600\text{J}
            T_2 | V_1 = 1 l, T_1 = 300 K, V_2 = 2 l | 600\text{K}
            p_2 | p_1 = 100 kPa, V_1 = 2 l, V_2 = 1 l | 200000\text{Pa}
            p_2 | p_1 = 100 kPa, T_1 = 300 K, T_2 = 360 K | 120000\text{Pa}
            n | m = 36 g, M = 18 g/mol | 2\text{mol}
            I | U = 230 V, R = 46 \Omega | 5\text{A}
            R | U = 12 V, I = 2 A | 6\text{Ω}
            P | U = 230 V, I = 2 A | 460\text{W}
            P | R = 10 \Omega, I = 2 A | 40\text{W}
            W | U = 230 V, I = 2 A, t = 1 min | 27600\text{J}
            Q | I = 2 A, t = 10 s | 20\text{C}
            C | Q = 1 mC, U = 10 V | 1\cdot10^{-4}\text{F}
            F | B = 0.5 T, I = 2 A, l = 1 m | 1\text{N}
            \lambda | v = 340 m/s, f = 170 Hz | 2\text{m}
            \lambda | f = 100 MHz | 2.998\text{m}
            E | f = 5 \cdot 10^{14} Hz | 3.313\cdot10^{-19}\text{J}
            E | m = 1 g | 8.988\cdot10^{13}\text{J}
            \beta | n_1 = 1, n_2 = 1.5, \alpha = 30^\circ, v = 1 m/s | 19.47^{\circ}
            b | f = 10 cm, a = 30 cm | 0.15\text{m}
            P | m = 100 kg, h = 10 m, t = 5 s | 1962\text{W}
            W | U = 12 V, R = 6 \Omega, t = 10 s | 240\text{J}
        """
    }
}
