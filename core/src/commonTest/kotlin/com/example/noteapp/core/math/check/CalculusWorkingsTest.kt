package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathReading
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * As [CommonWorkingsTest], for slopes, integrals, limits and sums: c for an integral without its constant, and after
 * the letters what went wrong, where that can be told. Each was gone through by hand.
 */
class CalculusWorkingsTest {
    @Test fun eachLineIsJudgedAsATeacherWould() {
        val letters = mapOf(Verdict.START to 's', Verdict.RIGHT to 'r', Verdict.WRONG to 'W', Verdict.LOST to 'l', Verdict.EXTRA to 'e', Verdict.WHERE_POSITIVE to 'p', Verdict.NOT_ALWAYS to 'n', Verdict.NO_CONSTANT to 'c', Verdict.UNCLEAR to 'u', Verdict.UNREAD to 'x')
        for (lines in listOf(SLOPES, INTEGRALS, LIMITS)) assertEquals(lines.trim(), lines.trim().lines().joinToString("\n") { line ->
            val latex = line.substringAfter(" :: ")
            val checks = ReadWorking(MathReading(latex)).checks
            checks.joinToString("") { letters.getValue(it.verdict).toString() } + checks.mapNotNull { it.slip }.joinToString("") { " $it" } + " :: " + latex
        })
    }

    private companion object {
        const val SLOPES = """
r :: (x^3)' = 3x^2
W POWER_RULE :: (x^3)' = 3x^3
W POWER_RULE :: (x^3)' = x^2
r :: (x^2 \sin x)' = 2x \sin x + x^2 \cos x
W PRODUCT_RULE :: (x^2 \sin x)' = 2x \cos x
r :: \left(\frac{x}{x+1}\right)' = \frac{(x+1) - x}{(x+1)^2} = \frac{1}{(x+1)^2}
W QUOTIENT_RULE :: \left(\frac{x}{x+1}\right)' = \frac{x - (x+1)}{(x+1)^2}
W CHAIN_RULE :: (\sin 2x)' = \cos 2x
r :: (\sin 2x)' = 2 \cos 2x
W SIGN :: (\cos x)' = \sin x
r :: (e^{x^2})' = 2x e^{x^2}
W CHAIN_RULE :: (e^{x^2})' = e^{x^2}
r :: (\ln(3x+1))' = \frac{3}{3x+1}
r :: (\sqrt{x^2+1})' = \frac{x}{\sqrt{x^2+1}}
r :: (2^x)' = 2^x \ln 2
W POWER_RULE :: (2^x)' = x 2^{x-1}
r :: (5)' = 0
r :: (3x)' = 3
sr :: \frac{d}{dx}(x^4 - 2x) \\ = 4x^3 - 2
srr :: \frac{d}{dx} x^2 \sin x \\ = 2x \sin x + x^2 \cos x \\ = x(2 \sin x + x \cos x)
srr :: y = x^3 - 3x \\ y' = 3x^2 - 3 \\ y'' = 6x
sWr SIGN :: y = x^3 - 3x \\ y' = 3x^2 + 3 \\ y'' = 6x
srrrrrr :: f(x) = x^3 - 3x \\ f'(x) = 3x^2 - 3 \\ 3x^2 - 3 = 0 \\ x^2 = 1 \\ x = \pm 1 \\ f(1) = 1 - 3 = -2 \\ f(-1) = -1 + 3 = 2
srsrl :: f(x) = x^3 - 3x \\ f'(x) = 3x^2 - 3 \\ f'(x) = 0 \\ x^2 = 1 \\ x = 1
srr :: f(x) = x^3 - 3x \\ f(2) = 8 - 6 = 2 \\ f'(2) = 9
sW NUMBER :: f(x) = x^3 - 3x \\ f(2) = 8 - 6 = 3
srr :: y = \sin x \\ \frac{dy}{dx} = \cos x \\ \frac{d^2 y}{dx^2} = -\sin x
sW SIGN :: y = \sin x \\ \frac{dy}{dx} = -\cos x
srr :: s(t) = 5t^2 \\ v(t) = s'(t) = 10t \\ v(2) = 20
sr :: s = 5t^2 + 2t \\ v = \frac{ds}{dt} = 10t + 2
s :: y' = 2y
sr :: y' = 2x \\ y = x^2 + C
r :: (x \ln x)' = \ln x + 1
r :: (\sin^2 x)' = 2 \sin x \cos x = \sin 2x
r :: (\operatorname{tg} x)' = \frac{1}{\cos^2 x}
r :: (\arctan x)' = \frac{1}{1 + x^2}
W CHAIN_RULE :: ((2x+1)^5)' = 5(2x+1)^4
r :: ((2x+1)^5)' = 10(2x+1)^4
srsrrr :: f(x) = \frac{x^2}{x-1} \\ f'(x) = \frac{2x(x-1) - x^2}{(x-1)^2} = \frac{x^2 - 2x}{(x-1)^2} \\ f'(x) = 0 \\ x^2 - 2x = 0 \\ x(x-2) = 0 \\ x_1 = 0, x_2 = 2
srr :: f(x) = x^2 e^x \\ f'(x) = 2x e^x + x^2 e^x = x e^x (2 + x) \\ f''(x) = 2e^x + 2x e^x + 2x e^x + x^2 e^x = e^x (x^2 + 4x + 2)
srW :: f(x) = x^2 e^x \\ f'(x) = 2x e^x + x^2 e^x \\ f''(x) = e^x (x^2 + 4x + 3)
s :: f: y = x^2
sr :: y = x^2 \\ y'(3) = 6
srrsr :: f(x) = x^2 \\ f'(x) = 2x \\ f'(3) = 6 \\ y - 9 = 6(x - 3) \\ y = 6x - 9
srrrr :: f(x) = x^2 - 4x \\ f'(x) = 2x - 4 \\ 2x - 4 = 0 \\ x = 2 \\ f(2) = 4 - 8 = -4
srr :: f(x) = x^2 - 4x \\ f'(x) = 2x - 4 = 0 \\ x = 2
srsr :: f(x) = x^2 - 4x \\ f'(x) = 2x - 4 \\ f'(x) > 0 \\ x > 2
srr :: s(t) = \frac{1}{2} g t^2 \\ v(t) = s'(t) = g t \\ a(t) = v'(t) = g
ss :: v = \frac{ds}{dt} \\ a = \frac{dv}{dt}
s :: y'' + y = 0
srr :: \frac{dy}{dx} = 2x \\ dy = 2x dx \\ y = x^2 + C
r :: \frac{d}{dx} (3x^2 + 5) = 6x
u :: \frac{d}{dx} 3x^2 + 5 = 6x
r :: \frac{d}{dx} \left[x^3\right] = 3x^2
rr :: (x^2 + 3x)' = 2x + 3 \\ (\sin x)' = \cos x
u :: (u v)' = u' v + u v'
u :: (f(x) g(x))' = f'(x) g(x) + f(x) g'(x)
u :: (f(g(x)))' = f'(g(x)) g'(x)
r :: (x^n)' = n x^{n-1}
r :: (a x^2 + b x + c)' = 2 a x + b
s :: \frac{\partial f}{\partial x} = 2x
sr :: f'(x) = \frac{1}{x} \\ f(x) = \ln x + C
sr :: F(x) = x^3 \\ F'(x) = 3x^2
r :: (\sqrt{x})' = \frac{1}{2\sqrt{x}}
r :: (\frac{1}{x})' = -\frac{1}{x^2}
W SIGN :: (\frac{1}{x})' = \frac{1}{x^2}
r :: (\ln(x^2))' = \frac{1}{x^2} \cdot 2x = \frac{2}{x}
r :: (\ln|x|)' = \frac{1}{x}
r :: (x^x)' = x^x (\ln x + 1)
r :: (\sin x \cos x)' = \cos^2 x - \sin^2 x = \cos 2x
r :: (\cos^3 x)' = 3\cos^2 x \cdot (-\sin x)
W CHAIN_RULE :: (\cos^3 x)' = 3\cos^2 x
W SIGN :: (\cos^3 x)' = 3\cos^2 x \sin x
sr :: y' = 2y \\ y = C e^{2x}
sW :: y' = 2y \\ y = C e^{x}
sr :: f'(x) = 2x \\ f(x) = x^2 + C
sW :: f'(x) = 2x \\ f(x) = 2x^2 + C
r :: (\sin^2 x + \cos^2 x)' = 2\sin x \cos x - 2 \cos x \sin x = 0
W :: (x^2)' = 2
srr :: f(x) = x^3 \\ f'(x) = 3x^2 = 12 \\ x^2 = 4
"""
        const val INTEGRALS = """
r :: \int x^2 dx = \frac{x^3}{3} + C
c :: \int x^2 dx = \frac{x^3}{3}
W CONSTANT_FACTOR :: \int x^2 dx = x^3 + C
W DERIVED_INSTEAD :: \int x^2 dx = 2x + C
W SIGN :: \int x e^x dx = x e^x + e^x + C
srr :: \int x e^x dx \\ v = \int e^x dx = e^x \\ = x e^x - \int e^x dx
W SIGN :: \int_0^1 x e^x dx = \left[x e^x + e^x\right]_0^1
W DERIVED_INSTEAD :: \int_0^1 x^2 dx = \left[2x\right]_0^1
W SIGN :: \int \sin x dx = \cos x + C
W CONSTANT_FACTOR :: \int \cos 2x dx = \sin 2x + C
r :: \int \cos 2x dx = \frac{1}{2} \sin 2x + C
r :: \int \frac{1}{x} dx = \ln |x| + C
r :: \int \frac{dx}{x} = \ln x + c
srr :: \int (3x^2 + 2x) dx \\ = \int 3x^2 dx + \int 2x dx \\ = x^3 + x^2 + C
srrr :: \int (3x^2 + 2x) dx \\ = 3 \int x^2 dx + 2 \int x dx \\ = 3 \frac{x^3}{3} + 2 \frac{x^2}{2} + C \\ = x^3 + x^2 + C
r :: \int x e^x dx = x e^x - \int e^x dx = x e^x - e^x + C
W SIGN :: \int x e^x dx = x e^x + \int e^x dx = x e^x + e^x + C
ssrrr :: \int x e^x dx \\ u = x, v' = e^x \\ u' = 1, v = e^x \\ = x e^x - \int e^x dx \\ = x e^x - e^x + C = e^x (x - 1) + C
ssrr :: \int 2x \cos x^2 dx \\ t = x^2 \\ dt = 2x dx \\ = \int \cos t dt = \sin t + C = \sin x^2 + C
ssWr :: \int 2x \cos x^2 dx \\ t = x^2 \\ dt = x dx \\ = \int \cos t dt
rs :: \int 2x \cos x^2 dx = \int \cos t dt = \sin t + C \\ t = x^2
ssrrr :: \int x e^{x^2} dx \\ t = x^2 \\ dt = 2x dx \\ x dx = \frac{dt}{2} \\ \int \frac{e^t}{2} dt = \frac{e^t}{2} + C = \frac{e^{x^2}}{2} + C
ssrr :: \int x e^{x^2} dx \\ t = x^2 \\ dt = 2x dx \\ \int e^t dt = e^t + C
r :: \int_0^1 x^2 dx = \left[\frac{x^3}{3}\right]_0^1 = \frac{1}{3} - 0 = \frac{1}{3}
W CONSTANT_FACTOR :: \int_0^1 x^2 dx = \left[x^3\right]_0^1 = 1
W BOUNDS :: \int_1^2 2x dx = \left[x^2\right]_1^2 = 1 - 4 = -3
W BOUNDS :: \int_1^2 2x dx = \left[x^2\right]_1^2 = 4
r :: \int_0^{\pi} \sin x dx = \left[-\cos x\right]_0^{\pi} = -\cos \pi + \cos 0 = 1 + 1 = 2
W SIGN :: \int_0^{\pi} \sin x dx = \left[\cos x\right]_0^{\pi}
ssrr :: \int_0^1 2x e^{x^2} dx \\ t = x^2 \\ dt = 2x dx \\ = \int_0^1 e^t dt = \left[e^t\right]_0^1 = e - 1
ssW :: \int_0^2 2x e^{x^2} dx \\ t = x^2 \\ = \int_0^2 e^t dt = e^2 - 1
r :: \int_1^{\infty} \frac{1}{x^2} dx = 1
r :: \int_{-\infty}^{\infty} e^{-x^2} dx = \sqrt{\pi}
r :: \int_0^1 \frac{1}{\sqrt{x}} dx = 2
r :: \int_1^{\infty} \frac{1}{x} dx = \infty
u :: \int_{-1}^{1} \frac{1}{x} dx = 0
r :: A = \int_0^2 x^2 dx = \left[\frac{x^3}{3}\right]_0^2 = \frac{8}{3}
srl :: \int_0^a 2x dx = 9 \\ a^2 = 9 \\ a = 3
ss :: \int x^2 dx \\ \int \sin x dx
rr :: \int x^2 dx = \frac{x^3}{3} + C \\ \int \sin x dx = -\cos x + C
r :: \int \frac{x}{x^2+1} dx = \frac{1}{2} \ln(x^2+1) + C
W CONSTANT_FACTOR :: \int \frac{x}{x^2+1} dx = \ln(x^2+1) + C
r :: \int \ln x dx = x \ln x - x + C
r :: \int \tan x dx = -\ln |\cos x| + C
r :: \int e^{-x} dx = -e^{-x} + C
W SIGN :: \int e^{-x} dx = e^{-x} + C
rsr :: F(x) = \int (2x + 1) dx = x^2 + x + C \\ F(0) = 3 \\ C = 3
r :: \int e^x \sin x dx = e^x \sin x - \int e^x \cos x dx
srr :: S = \int_0^3 (x^2 + 1) dx \\ S = \left[\frac{x^3}{3} + x\right]_0^3 \\ S = 9 + 3 = 12
srW NUMBER :: S = \int_0^3 (x^2 + 1) dx \\ S = \left[\frac{x^3}{3} + x\right]_0^3 \\ S = 9 + 3 = 13
r :: V = \pi \int_0^2 x^4 dx = \pi \left[\frac{x^5}{5}\right]_0^2 = \frac{32\pi}{5}
ssrur :: \int \frac{1}{x^2 - 1} dx \\ \frac{1}{x^2-1} = \frac{A}{x-1} + \frac{B}{x+1} \\ 1 = A(x+1) + B(x-1) \\ A = \frac{1}{2}, B = -\frac{1}{2} \\ = \frac{1}{2} \ln|x-1| - \frac{1}{2} \ln|x+1| + C
r :: \int \frac{1}{x^2 - 1} dx = \frac{1}{2} \int \left(\frac{1}{x-1} - \frac{1}{x+1}\right) dx = \frac{1}{2} \ln\left|\frac{x-1}{x+1}\right| + C
r :: \int \sin^2 x dx = \int \frac{1 - \cos 2x}{2} dx = \frac{x}{2} - \frac{\sin 2x}{4} + C
r :: \int \sin x \cos x dx = \frac{\sin^2 x}{2} + C
r :: \int \sin x \cos x dx = -\frac{\cos 2x}{4} + C
r :: \int \sqrt{x} dx = \int x^{\frac{1}{2}} dx = \frac{2}{3} x^{\frac{3}{2}} + C
r :: \int \frac{1}{\sqrt{1-x^2}} dx = \arcsin x + C
ssrrr :: \int \sqrt{1-x^2} dx \\ x = \sin t \\ dx = \cos t dt \\ = \int \cos^2 t dt \\ = \frac{t}{2} + \frac{\sin 2t}{4} + C
ssrrr :: \int e^{3x} dx \\ u = 3x \\ du = 3 dx \\ dx = \frac{du}{3} \\ = \frac{1}{3} \int e^u du = \frac{1}{3} e^u + C = \frac{1}{3} e^{3x} + C
srr :: \int e^{3x} dx \\ u = 3x, du = 3dx \\ = \frac{1}{3} \int e^u du = \frac{1}{3} e^u + C = \frac{1}{3} e^{3x} + C
u :: \int \frac{x}{x^2+1} dx = \left| t = x^2 + 1 \right| = \frac{1}{2} \int \frac{dt}{t}
ssrrr :: \int x \cos x dx \\ u = x, dv = \cos x dx \\ du = dx, v = \sin x \\ = x \sin x - \int \sin x dx \\ = x \sin x + \cos x + C
W SIGN :: \int x \cos x dx = x \sin x - \int \sin x dx = x \sin x - \cos x + C
W CONSTANT_FACTOR :: \int (2x + 3)^4 dx = \frac{(2x+3)^5}{5} + C
r :: \int (2x + 3)^4 dx = \frac{(2x+3)^5}{10} + C
r :: \int 5 dx = 5x + C
r :: \int dx = x + C
r :: \int a x dx = \frac{a x^2}{2} + C
r :: \int_a^b x dx = \frac{b^2 - a^2}{2}
r :: \int_0^t 2x dx = t^2
r :: \int_0^1 (x^2 + 1) dx = \int_0^1 x^2 dx + \int_0^1 1 dx = \frac{1}{3} + 1 = \frac{4}{3}
r :: \int_0^1 x e^x dx = \left[x e^x\right]_0^1 - \int_0^1 e^x dx = e - (e - 1) = 1
W SIGN :: \int_0^1 x e^x dx = \left[x e^x\right]_0^1 - \int_0^1 e^x dx = e - (e + 1) = -1
r :: \int_0^1 e^{2x} dx \approx 3.19
W :: \int_0^1 e^{2x} dx \approx 3.29
r :: \int_0^1 e^{x^2} dx = 1.4627
s :: \int_0^2 f(x) dx = 3
u :: \int f'(x) dx = f(x) + C
r :: \int_1^2 \frac{1}{x} dx = \ln 2 - \ln 1 = \ln 2 \doteq 0.693
sr :: v(t) = 3t^2 \\ s = \int_0^2 v(t) dt = \int_0^2 3t^2 dt = \left[t^3\right]_0^2 = 8
srrr :: \frac{dy}{dx} = x y \\ \frac{dy}{y} = x dx \\ \int \frac{dy}{y} = \int x dx \\ \ln|y| = \frac{x^2}{2} + C
r :: P = \int_0^{2\pi} \frac{1}{2} r^2 d\varphi = \pi r^2
r :: \int \cos^2 x \sin x dx = -\frac{\cos^3 x}{3} + C
r :: \int \frac{1}{x \ln x} dx = \ln|\ln x| + C
c :: \int \frac{\cos x}{\sin x} dx = \ln |\sin x|
u :: \int x^{-1} dx = \frac{x^0}{0} + C
W DERIVED_INSTEAD :: \int x^3 dx = 3x^2 + C
rs :: \int 3x^2 dx = x^3 + C \\ x = 2
rr :: S = \int_0^1 x dx = \frac{1}{2} \\ S = \int_0^2 x dx = 2
ssrrr :: \int x \ln x dx \\ u = \ln x, dv = x dx \\ du = \frac{1}{x} dx, v = \frac{x^2}{2} \\ = \frac{x^2}{2} \ln x - \int \frac{x}{2} dx \\ = \frac{x^2}{2} \ln x - \frac{x^2}{4} + C
ssWW CONSTANT_FACTOR :: \int x \ln x dx \\ u = \ln x, dv = x dx \\ du = \frac{1}{x} dx, v = x^2 \\ = x^2 \ln x - \int x dx
sssrrr :: \int x \ln x dx \\ u = \ln x \\ v' = x \\ u' = \frac{1}{x} \\ v = \frac{x^2}{2} \\ = \frac{x^2}{2} \ln x - \int \frac{x}{2} dx
u :: \int \sqrt{1 - \sin^2 x} dx = \int \cos x dx
ssrr :: \int x^2 \sin x dx \\ u = x^2, dv = \sin x dx \\ du = 2x dx, v = -\cos x \\ = -x^2 \cos x + \int 2x \cos x dx
ssrr :: \int \sin^3 x dx \\ t = \cos x \\ dt = -\sin x dx \\ = -\int (1 - t^2) dt = \frac{t^3}{3} - t + C
ssW :: \int \sin^3 x dx \\ t = \cos x \\ dt = \sin x dx
"""
        const val LIMITS = """
r :: \lim_{x \to 0} \frac{\sin x}{x} = 1
r :: \lim_{x \to 0} \frac{\sin 3x}{x} = \lim_{x \to 0} \frac{3 \cos 3x}{1} = 3
W NUMBER :: \lim_{x \to 0} \frac{\sin 3x}{x} = 1
r :: \lim_{x \to 2} \frac{x^2 - 4}{x - 2} = \lim_{x \to 2} \frac{(x-2)(x+2)}{x-2} = \lim_{x \to 2} (x+2) = 4
srr :: \lim_{x \to 2} \frac{x^2 - 4}{x - 2} \\ = \lim_{x \to 2} (x+2) \\ = 4
r :: \lim_{n \to \infty} \left(1 + \frac{1}{n}\right)^n = e
r :: \lim_{x \to \infty} \frac{2x^2 + 1}{x^2 - 3} = 2
r :: \lim_{x \to \infty} \frac{2x^2 + 1}{x - 3} = \infty
r :: \lim_{x \to 0^{+}} \ln x = -\infty
r :: \lim_{x \to 0^{+}} \frac{1}{x} = \infty
W :: \lim_{x \to 0^{-}} \frac{1}{x} = \infty
u :: \lim_{x \to 0} \frac{1}{x} = \infty
r :: \lim_{x \to \infty} \frac{\ln x}{x} = 0
r :: \lim_{x \to \infty} x e^{-x} = 0
r :: \lim_{x \to 0} \frac{1 - \cos x}{x^2} = \frac{1}{2}
r :: \lim_{x \to 2} x^2 + 1 = 5
r :: \lim_{h \to 0} \frac{(x+h)^2 - x^2}{h} = 2x
sr :: f(x) = x^2 \\ f'(x) = \lim_{h \to 0} \frac{f(x+h) - f(x)}{h} = \lim_{h \to 0} \frac{(x+h)^2 - x^2}{h} = \lim_{h \to 0} (2x + h) = 2x
r :: \sum_{k=1}^{n} k = \frac{n(n+1)}{2}
W SIGN :: \sum_{k=1}^{n} k = \frac{n(n-1)}{2}
r :: \sum_{k=1}^{10} k = 55
r :: \sum_{k=1}^{\infty} \frac{1}{2^k} = 1
r :: \sum_{k=1}^{\infty} \frac{1}{k^2} = \frac{\pi^2}{6}
r :: \sum_{k=0}^{\infty} \frac{1}{k!} = e
r :: \sum_{k=1}^{\infty} \frac{1}{k} = \infty
u :: \lim_{x \to 3} \frac{x^2 - 9}{x - 3} = \frac{0}{0}
r :: \lim_{x \to 3} \frac{x^2 - 9}{x - 3} = \lim_{x \to 3} (x + 3) = 6
r :: \lim_{x \to 3} \frac{x^2 - 9}{x - 3} = \lim_{x \to 3} \frac{(x-3)(x+3)}{x-3} = \lim_{x \to 3} x + 3 = 6
r :: \lim_{x \to 0} \frac{1 - \cos x}{x^2} = \lim_{x \to 0} \frac{\sin x}{2x} = \frac{1}{2}
W :: \lim_{x \to 0} \frac{1 - \cos x}{x^2} = \lim_{x \to 0} \frac{\sin x}{x} = 1
r :: \lim_{n \to \infty} \frac{3n^2 + n}{n^2 + 1} = \lim_{n \to \infty} \frac{3 + \frac{1}{n}}{1 + \frac{1}{n^2}} = 3
r :: \lim_{n \to \infty} \sqrt[n]{n} = 1
r :: \lim_{x \to a} \frac{x^2 - a^2}{x - a} = 2a
r :: \lim_{h \to 0} \frac{\sin(x+h) - \sin x}{h} = \cos x
r :: \sum_{i=1}^{4} i^2 = 1 + 4 + 9 + 16 = 30
W NUMBER :: \sum_{i=1}^{4} i^2 = 1 + 4 + 9 + 16 = 29
r :: \sum_{n=0}^{\infty} q^n = \frac{1}{1-q}
r :: \sum_{n=0}^{\infty} x^n = \frac{1}{1-x}
r :: \sum_{n=0}^{\infty} \frac{x^n}{n!} = e^x
r :: \sum_{k=0}^{n} 2^k = 2^{n+1} - 1
r :: \sum_{k=1}^{3} (2k + 1) = 3 + 5 + 7 = 15
"""
    }
}
