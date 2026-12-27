package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathReading
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What is commonly written at school, right and wrong, each with what is to be said of every line: s for where
 * something begins, r right, W wrong, l a solution lost, e one that came in, p for positive numbers only, n not
 * always the same, u the app cannot tell. Each was gone through by hand. A right line that is called wrong is the
 * worst thing that can happen here.
 */
class CommonWorkingsTest {
    @Test fun eachLineIsJudgedAsATeacherWould() {
        val letters = mapOf(Verdict.START to 's', Verdict.RIGHT to 'r', Verdict.WRONG to 'W', Verdict.LOST to 'l', Verdict.EXTRA to 'e', Verdict.WHERE_POSITIVE to 'p', Verdict.NOT_ALWAYS to 'n', Verdict.UNCLEAR to 'u', Verdict.UNREAD to 'x')
        val expected = WORKINGS.trim()
        assertEquals(expected, expected.lines().joinToString("\n") { line ->
            val latex = line.substringAfter(" :: ")
            ReadWorking(MathReading(latex)).checks.map { letters.getValue(it.verdict) }.joinToString("") + " :: " + latex
        })
    }

    private companion object {
        const val WORKINGS = """
srrrss :: 2x + 3 = 11 | - 3 \\ 2x = 8 / : 2 \\ x = 4 \\ L = 2 \cdot 4 + 3 = 11 \\ P = 11 \\ L = P
srr :: |x - 2| = 3 \\ x - 2 = 3, x - 2 = -3 \\ x_1 = 5, x_2 = -1
srr :: 2x + 3 = 11 / - 3 \\ 2x = 8 / : 2 \\ x = 4
srrrr :: \frac{x+1}{2} - \frac{x-1}{3} = 1 | \cdot 6 \\ 3(x+1) - 2(x-1) = 6 \\ 3x + 3 - 2x + 2 = 6 \\ x + 5 = 6 \\ x = 1
srWrr :: \frac{x+1}{2} - \frac{x-1}{3} = 1 \\ 3(x+1) - 2(x-1) = 6 \\ 3x + 3 - 2x - 2 = 6 \\ x + 1 = 6 \\ x = 5
srrrr :: x^2 + 6x + 5 = 0 \\ (x+3)^2 - 9 + 5 = 0 \\ (x+3)^2 = 4 \\ x + 3 = \pm 2 \\ x_1 = -1, x_2 = -5
srlr :: x^2 + 6x + 5 = 0 \\ (x+3)^2 = 4 \\ x + 3 = 2 \\ x = -1
srrrrr :: 2x^2 - 4x - 6 = 0 | : 2 \\ x^2 - 2x - 3 = 0 \\ D = 4 + 12 = 16 \\ x_{1,2} = \frac{2 \pm 4}{2} \\ x_1 = 3 \\ x_2 = -1
sssrsrr :: 2x^2 - 4x - 6 = 0 \\ a = 2, b = -4, c = -6 \\ D = b^2 - 4ac \\ D = 16 + 48 = 64 \\ \sqrt{D} = 8 \\ x_1 = \frac{4 + 8}{4} = 3 \\ x_2 = \frac{4-8}{4} = -1
srrr :: 3^{x+1} = 81 \\ 3^{x+1} = 3^4 \\ x + 1 = 4 \\ x = 3
srrr :: \log_2(x+1) = 3 \\ x + 1 = 2^3 \\ x + 1 = 8 \\ x = 7
sWr :: \log_2(x+1) = 3 \\ x + 1 = 3^2 \\ x = 8
r :: \sin 2x = 2 \sin x \cos x
srW :: \sin 2x \\ = 2 \sin x \cos x \\ = 2 \sin x
r :: \frac{a^2 - b^2}{a - b} = \frac{(a-b)(a+b)}{a-b} = a + b
n :: \frac{a^2 - b^2}{a - b} = a - b
r :: \sqrt{12} + \sqrt{27} = 2\sqrt{3} + 3\sqrt{3} = 5\sqrt{3}
W :: \sqrt{12} + \sqrt{27} = \sqrt{39}
srr :: S = \frac{a + c}{2} v \\ 2S = (a + c) v \\ v = \frac{2S}{a + c}
sW :: S = \frac{a + c}{2} v \\ v = \frac{S}{2(a + c)}
sp :: E = \frac{1}{2} m v^2 \\ v = \sqrt{\frac{2E}{m}}
ssrrrrrr :: x + 2y = 7 \\ 3x - y = 7 \\ y = 3x - 7 \\ x + 2(3x - 7) = 7 \\ 7x - 14 = 7 \\ 7x = 21 \\ x = 3 \\ y = 2
ssrrWr :: x + 2y = 7 \\ 3x - y = 7 \\ y = 3x - 7 \\ x + 2(3x - 7) = 7 \\ 7x - 7 = 7 \\ 7x = 14
srrr :: 2x - 5 > 4x + 1 \\ -2x > 6 \\ x < -3 \\ x \in (-\infty; -3)
srW :: 2x - 5 > 4x + 1 \\ -2x > 6 \\ x > -3
srr :: \frac{x - 1}{x + 2} \geq 0 \\ x \neq -2 \\ x \in (-\infty; -2) \cup \langle 1; \infty)
sr :: x^2 = 9 \\ x = 3 \lor x = -3
r :: x^2 = 9 \Rightarrow x = \pm 3
r :: 2x + 3 = 11 \Rightarrow 2x = 8 \Rightarrow x = 4
r :: \frac{3}{4} : \frac{2}{5} = \frac{3}{4} \cdot \frac{5}{2} = \frac{15}{8}
W :: \frac{3}{4} : \frac{2}{5} = \frac{6}{20}
r :: 5 - 2 \cdot (3 - 7) = 5 - 2 \cdot (-4) = 5 + 8 = 13
W :: 5 - 2 \cdot (3 - 7) = 3 \cdot (-4) = -12
r :: (2a - 3b)^2 = 4a^2 - 12ab + 9b^2
n :: (2a - 3b)^2 = 4a^2 - 6ab + 9b^2
W :: (2a - 3b)^2 = 4a^2 - 9b^2
n :: x^3 \cdot x^4 = x^{12}
n :: (x^2)^3 = x^5
W :: 2^3 \cdot 2^4 = 4^7
srrl :: \sqrt{x^2 + 16} = 5 \\ x^2 + 16 = 25 \\ x^2 = 9 \\ x = 3
srrrr :: \frac{2}{x} = \frac{4}{x + 3} \\ 2(x + 3) = 4x \\ 2x + 6 = 4x \\ 6 = 2x \\ x = 3
sl :: x(x - 3) = 0 \\ x = 3
sW :: x(x - 3) = 4 \\ x = 4, x - 3 = 4
srr :: 0.25x + 1.5 = 2 \\ 0.25x = 0.5 \\ x = 2
ssrrr :: e^{2x} - 3e^x + 2 = 0 \\ y^2 - 3y + 2 = 0 \\ y_1 = 1, y_2 = 2 \\ e^x = 1, e^x = 2 \\ x = 0, x = \ln 2
rn :: \cos^2 x = 1 - \sin^2 x \\ \cos x = \sqrt{1 - \sin^2 x}
sr :: x = 2 + 3 = 5 \\ x = 5
s :: F = m a = 2 \cdot 3 = 6
sur :: s = v t \\ s = 60 \cdot 2.5 \\ s = 150
sW :: s = v t \\ s = 60 \cdot 2.5 = 140
r :: 100\% = 1
sW :: \frac{x}{3} = 4 \\ x = \frac{4}{3}
sr :: -x = 5 \\ x = -5
sW :: 4x = 2 \\ x = 2
sWr :: x - 5 = 3 \\ x = 3 - 5 \\ x = -2
sW :: \frac{1}{x} + \frac{1}{2} = \frac{3}{4} \\ x + 2 = \frac{4}{3}
srrr :: \log x < 1 \\ x > 0 \\ x < 10 \\ x \in (0; 10)
srrrre :: \log(x - 1) + \log(x + 2) = 1 \\ x - 1 > 0 \land x + 2 > 0 \\ (x-1)(x+2) = 10 \\ x^2 + x - 12 = 0 \\ x_1 = 3 \\ x_2 = -4
srrrrr :: \sqrt{x + 1} = x - 1 \\ x \geq 1 \\ x + 1 = x^2 - 2x + 1 \\ 0 = x^2 - 3x \\ x(x - 3) = 0 \\ x = 3
sl :: \sin x = \frac{1}{2} \\ x = 30^{\circ}
sr :: \tan x = 1 \\ x = \frac{\pi}{4} + k\pi
sssrr :: x^4 - 5x^2 + 4 = 0 \\ t = x^2 \\ t^2 - 5t + 4 = 0 \\ t_1 = 1, t_2 = 4 \\ x = \pm 1, x = \pm 2
srrr :: |2x + 1| < 5 \\ -5 < 2x + 1 < 5 \\ -6 < 2x < 4 \\ -3 < x < 2
srr :: |2x + 1| > 5 \\ 2x + 1 > 5 \lor 2x + 1 < -5 \\ x > 2 \lor x < -3
r :: \frac{x^2 - 9}{x - 3} = x + 3
srrr :: \frac{x^2 - 9}{x - 3} \\ x \neq 3 \\ = \frac{(x-3)(x+3)}{x-3} \\ = x + 3
srrrr :: 2^{x+1} + 2^x = 24 \\ 2 \cdot 2^x + 2^x = 24 \\ 3 \cdot 2^x = 24 \\ 2^x = 8 \\ x = 3
sW :: 2^{x+1} + 2^x = 24 \\ 2^{2x+1} = 24
srrr :: \frac{3}{4}x - \frac{1}{2} = \frac{x}{3} + 2 \\ 9x - 6 = 4x + 24 \\ 5x = 30 \\ x = 6
sWrr :: \frac{3}{4}x - \frac{1}{2} = \frac{x}{3} + 2 \\ 9x - 6 = 4x + 2 \\ 5x = 8 \\ x = 1.6
sss :: v = 72 \\ t = 2 \\ s = v t = 72 \cdot 2 = 144
r :: (x-1)^2 - (x+1)^2 = x^2 - 2x + 1 - x^2 - 2x - 1 = -4x
W :: (x-1)^2 - (x+1)^2 = x^2 - 2x + 1 - x^2 + 2x + 1 = 2
srr :: x^2 - 6x + 9 = 0 \\ (x - 3)^2 = 0 \\ x = 3
srrr :: x^2 - 7x + 12 = 0 \\ x_{1,2} = \frac{7 \pm \sqrt{49 - 48}}{2} \\ x_1 = 4 \\ x_2 = 3
sWrr :: x^2 - 7x + 12 = 0 \\ x_{1,2} = \frac{-7 \pm \sqrt{49 - 48}}{2} \\ x_1 = -3 \\ x_2 = -4
srr :: x^2 + 4x = 5 \\ x = \frac{-4 \pm \sqrt{16 + 20}}{2} = \frac{-4 \pm 6}{2} \\ x_1 = 1, x_2 = -5
sWr :: \frac{5}{x-1} = 2 \\ 5 = 2x - 1 \\ 2x = 6
r :: 12 : 3 \cdot 2 = 8
r :: \frac{1}{3} = 0.33
r :: \pi = 3.14
spu :: a^2 + b^2 = c^2 \\ c = \sqrt{a^2 + b^2} \\ c = \sqrt{9 + 16} = 5
sW :: a^2 + b^2 = c^2 \\ c = a + b
r :: \sqrt{50} = 5\sqrt{2} \approx 7.07
r :: \frac{x}{x+1} + \frac{1}{x+1} = \frac{x+1}{x+1} = 1
se :: x = 5 \\ x^2 = 25
srr :: 3x = 9 \\ 3x = 9 \\ x = 3
sW :: 2(x+1) - 3(x-2) = 5 \\ 2x + 2 - 3x - 6 = 5
srrrW :: 2(x+1) - 3(x-2) = 5 \\ 2x + 2 - 3x + 6 = 5 \\ -x + 8 = 5 \\ -x = -3 \\ x = -3
ssrr :: y = 2x + 1 \\ x = 3 - y \\ y = 2(3 - y) + 1 \\ 3y = 7
"""
    }
}
