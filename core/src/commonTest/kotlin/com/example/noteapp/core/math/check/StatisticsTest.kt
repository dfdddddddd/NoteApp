package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals

class StatisticsTest {
    private fun lines(task: String) = task.split(";").map { MathParser().parse(it).orNull() ?: error("not read: $it") }
    private fun checks(task: String) = WorkingChecker().check(lines(task))
    private fun last(verdict: Verdict, task: String, slip: Slip? = null) = checks(task).last().let { assertEquals(verdict to slip, it.verdict to it.slip, task) }
    private fun right(task: String) = last(Verdict.RIGHT, task)
    private fun wrong(task: String, slip: Slip? = null) = last(Verdict.WRONG, task, slip)

    @Test fun likelihoods() {
        val three = "P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = 0.1;"
        assertEquals(listOf(Verdict.START, Verdict.START, Verdict.START, Verdict.RIGHT), checks(three + "P(A \\cup B) = P(A) + P(B) - P(A \\cap B) = 0.3 + 0.5 - 0.1 = 0.7").map { it.verdict })
        wrong(three + "P(A \\cup B) = P(A) + P(B) + P(A \\cap B) = 0.9", Slip.SIGN)
        wrong(three + "P(A \\cup B) = 0.8")
        right(three + "P(A|B) = \\frac{P(A \\cap B)}{P(B)} = \\frac{0.1}{0.5} = 0.2")
        wrong(three + "P(A|B) = \\frac{P(A \\cap B)}{P(A)}")
        right(three + "P(A' \\cap B') = 1 - 0.7 = 0.3")
        right(three + "P(A \\setminus B) = 0.2")
        right("P(A) = 0.3;P(\\overline{A}) = 1 - P(A) = 0.7")
        wrong("P(A) = 0.3;P(A') = 0.6")
        right("P(A) = 30 \\%;P(A') = 0.7")
        // Of whom depends on whom.
        right("P(B) = 0.01;P(A|B) = 0.9;P(A|\\overline{B}) = 0.05;P(A) = 0.0585;P(B|A) = 0.154")
        wrong("P(B) = 0.01;P(A|B) = 0.9;P(A|\\overline{B}) = 0.05;P(B|A) = 0.9")
        assertEquals(1, checks(three + "P(B') = 0.5").last().above)
        // Not decided by what is given: that neither depends on the other is for the writer to know.
        last(Verdict.START, "P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = P(A) P(B) = 0.15")
        right("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = P(A) P(B) = 0.15;P(A \\cup B) = 0.65")
        wrong("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = P(A) P(B) = 0.8")
        wrong("P(A) = 1.2", Slip.NO_CHANCE)
        wrong("P(A) = -0.1", Slip.NO_CHANCE)
    }

    @Test fun rulesWithNoNumbers() {
        right("P(A \\cup B) = P(A) + P(B) - P(A \\cap B)")
        right("P(A \\cap B) = P(A|B) P(B)")
        right("P(A) = P(A|B) P(B) + P(A|B') P(B')")
        last(Verdict.START, "P(A \\cup B) = P(A) + P(B)")
        last(Verdict.START, "P(A \\cap B) = P(A) P(B)")
        wrong("P(A') = P(A) - 1")
        wrong("P(A|B) = \\frac{P(A \\cap B)}{P(A)}")
    }

    @Test fun oftenInSoManyTries() {
        right("P(X = 2) = \\binom{5}{2} 0.3^2 0.7^3 = 0.3087")
        wrong("P(X = 2) = \\binom{5}{2} 0.3^2 0.7^3 = 0.38")
        right("X \\sim Bi(5, 0.3);P(X = 2) = \\binom{5}{2} \\cdot 0.3^2 \\cdot 0.7^3 = 0.309")
        right("X \\sim Bi(5, 0.3);P(X \\ge 1) = 1 - P(X = 0) = 1 - 0.7^5 = 0.832")
        right("X \\sim Bi(5, 0.3);P(1 \\le X \\le 2) = 0.669")
        wrong("X \\sim Bi(5, 0.3);P(X = 2) = \\binom{5}{2} \\cdot 0.3^3 \\cdot 0.7^2")
        wrong("X \\sim B(5, 0.3);P(X = 2) = 0.2")
        // A large x and a small one are written alike.
        right("X \\sim B(5, 0.3);P(x = 2) = 0.309")
        wrong("x \\sim B(5, 0.3);P(X = 2) = 0.2")
        right("P(x = 2) = \\binom{5}{2} 0.3^2 0.7^3 = 0.3087")
        right("X \\sim B(5, 0.3);E(X) = 5 \\cdot 0.3 = 1.5")
        right("X \\sim B(5, 0.3);D(X) = 1.05")
        right("\\binom{5}{2} = \\frac{5!}{2! \\cdot 3!} = 10")
        wrong("\\binom{5}{2} = 20", Slip.NUMBER)
        // Two vectors, it seems.
        last(Verdict.UNCLEAR, "\\binom{5}{2} + \\binom{1}{1} = \\binom{6}{3}")
        right("\\binom{5}{2} + \\binom{5}{3} = \\binom{6}{3}")
    }

    @Test fun rowsOfNumbers() {
        val row = "2, 4, 4, 6;"
        right(row + "\\bar{x} = \\frac{2 + 4 + 4 + 6}{4} = 4")
        wrong(row + "\\bar{x} = \\frac{2 + 4 + 6}{3} = 4.5")
        wrong(row + "\\bar{x} = 5")
        right(row + "s^2 = \\frac{4 + 0 + 0 + 4}{4} = 2;s = \\sqrt{2} = 1.41")
        // Whoever divides by one less goes on with that.
        right(row + "s^2 = \\frac{8}{3};s = 1.63")
        wrong(row + "s^2 = \\frac{8}{3};s = 1.41")
        wrong(row + "\\sigma^2 = 8")
        // A whole number is not a rounded one.
        wrong("4, 5, 4, 5;\\bar{x} = 5")
        right(row + "\\tilde{x} = 4")
        right(row + "\\hat{x} = 4")
        wrong("1, 9, 2;\\tilde{x} = 9")
        right("x = 1, 2, 9;\\sigma^2 = 12.67")
        right("\\bar{x} = \\frac{2 + 4 + 6}{3} = 4")
        wrong("\\bar{x} = \\frac{2 + 4 + 6}{3} = 5")
    }

    @Test fun whatIsNoneOfThis() {
        for (it in listOf("p(V) = \\frac{n R T}{V}", "P(t) = 5 t", "P(0) = 100", "y = \\sigma x", "s = 5 t", "x = 2, y = 3", "\\bar{z} = 3 - 4i")) assertEquals(false, StatisticsMeaning.isAbout(lines(it)), it)
    }

    private fun solution(task: String, steps: String?) = assertEquals(steps?.trimIndent(), StatisticsSolver.solve(lines(task))?.filter { it.step != Step.GIVEN }?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line)}" }, task)

    @Test fun solutions() {
        val sick = "P(B) = 0.01;P(A|B) = 0.9;P(A|\\overline{B}) = 0.05;"
        solution("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = 0.1;P(A \\cup B)", """
            EITHER P(A\cup B)=P(A)+P(B)-P(A\cap B)
            PUT_IN_VALUES P(A\cup B)=0.3+0.5-0.1=0.7""")
        solution("P(A) = 0.3;P(B) = 0.5;P(A \\cup B) = 0.7;P(\\overline{A} \\cap \\overline{B})", """
            OPPOSITE P(\overline{A}\cap\overline{B})=1-P(A\cup B)
            PUT_IN_VALUES P(\overline{A}\cap\overline{B})=1-0.7=0.3""")
        solution(sick + "P(B|A)", """
            BOTH P(B\cap A)=P(A\mid B)\cdot P(B)
            PUT_IN_VALUES P(B\cap A)=0.9\cdot0.01=0.009
            OPPOSITE P(\overline{B})=1-P(B)
            PUT_IN_VALUES P(\overline{B})=1-0.01=0.99
            EACH_CASE P(A)=P(A\mid B)\cdot P(B)+P(A\mid\overline{B})\cdot P(\overline{B})
            PUT_IN_VALUES P(A)=0.9\cdot0.01+0.05\cdot0.99=0.0585
            GIVEN_THAT P(B\mid A)=\frac{P(B\cap A)}{P(A)}
            PUT_IN_VALUES P(B\mid A)=\frac{0.009}{0.0585}\approx0.1538""")
        solution("P(A) = 0.3;P(B) = 0.5;P(A \\cap B)", null)
        solution("P(A) = \\frac{1}{3};P(A')", """
            OPPOSITE P(A')=1-P(A)
            PUT_IN_VALUES P(A')=1-\frac{1}{3}=\frac{2}{3}""")
        solution("X \\sim Bi(5, 0.3);P(X = 2)", """
            BINOMIAL P(X=2)=\binom{5}{2}\cdot0.3^{2}\cdot0.7^{3}
            RESULT P(X=2)=0.3087""")
        solution("X \\sim Bi(10, 0.5);P(X \\ge 1)", """
            OPPOSITE P(X\ge1)=1-P(X=0)
            BINOMIAL P(X\ge1)=1-0.5^{10}
            RESULT P(X\ge1)\approx0.999""")
        solution("X \\sim Bi(5, 0.3);D(X)", "VARIANCE D(X)=5\\cdot0.3\\cdot0.7=1.05")
        solution("2, 4, 4, 6", """
            MEAN \bar{x}=\frac{2+4+4+6}{4}=4
            MEDIAN \tilde{x}=4
            VARIANCE \sigma^{2}=\frac{(2-4)^{2}+(4-4)^{2}+(4-4)^{2}+(6-4)^{2}}{4}=2
            DEVIATION \sigma=\sqrt{2}\approx1.4142""")
        solution("1, 2, 6;s", """
            MEAN \bar{x}=\frac{1+2+6}{3}=3
            VARIANCE s^{2}=\frac{(1-3)^{2}+(2-3)^{2}+(6-3)^{2}}{2}=7
            DEVIATION s=\sqrt{7}\approx2.6458""")
        solution("5, 3, -1, 8;\\tilde{x}", "MEDIAN \\tilde{x}=4")
        solution("\\binom{5}{2}", """
            COUNT_WAYS \binom{5}{2}=\frac{5!}{2!\cdot3!}
            CANCEL \binom{5}{2}=\frac{5\cdot4}{2\cdot1}
            RESULT \binom{5}{2}=10""")
    }

    /** What the app writes is what it would call right. */
    @Test fun everyStepIsRightByTheChecker() {
        for (task in listOf("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = 0.1;P(A|B)", "P(A) = 0.3;P(B) = 0.5;P(A \\cup B) = 0.7;P(A|B)", "P(B) = 0.01;P(A|B) = 0.9;P(A|\\overline{B}) = 0.05;P(B|A)", "P(A \\cup B) = 0.8;P(A \\cap B) = 0.1;P(B) = 0.4;P(A)",
            "X \\sim Bi(5, 0.3);P(X = 2)", "X \\sim Bi(7, 0.25);P(X \\ge 2)", "X \\sim Bi(5, \\frac{1}{3});P(X < 2)", "X \\sim Bi(5, 0.3);E(X)", "2, 4, 4, 6", "1.5, 2.25, 4;s", "1, 2, 4;\\sigma", "\\binom{7}{3}")) {
            val steps = StatisticsSolver.solve(lines(task)) ?: error("not solved: $task")
            for ((step, check) in steps.zip(WorkingChecker().check(steps.map { it.line }))) assertEquals(if (step.step == Step.GIVEN) Verdict.START else Verdict.RIGHT, check.verdict, "$task: ${step.step} ${MathPrinter.latex(step.line)}")
        }
    }

    @Test fun helpGoesOnWhereTheWorkingStops() {
        fun help(task: String) = lines(task).let { WorkingHelp(it, WorkingChecker().check(it)) }
        assertEquals(Step.EITHER, help("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = 0.1;P(A \\cup B)").hint()?.step)
        assertEquals(Step.PUT_IN_VALUES, help("P(A) = 0.3;P(B) = 0.5;P(A \\cap B) = 0.1;P(A \\cup B) = P(A) + P(B) - P(A \\cap B)").hint()?.step)
        assertEquals(true, help("P(A) = 0.3;P(A') = 0.7").isDone)
        assertEquals(Step.COUNT_WAYS, help("\\binom{5}{2}").hint()?.step)
        assertEquals(Step.MEAN, help("2, 4, 9").hint()?.step)
    }
}
