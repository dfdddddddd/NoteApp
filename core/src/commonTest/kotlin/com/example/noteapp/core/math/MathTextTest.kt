package com.example.noteapp.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MathTextTest {
    private fun text(latex: String) = MathText.of(assertNotNull(MathParser().parse(latex).orNull(), latex))

    @Test
    fun mathsIsWrittenTheWayItIsTyped() {
        for ((latex, expected) in listOf(
            "2x + 3 = 11" to "2x + 3 = 11",
            "\\frac{x + 1}{2} = \\sqrt{3}" to "(x + 1)/2 = sqrt(3)",
            "\\frac{1}{2x}" to "1/(2x)",
            "\\frac{1}{x^2}" to "1/x^2",
            "x^{2} - 5x + 6 = 0" to "x^2 - 5x + 6 = 0",
            "e^{x+2}" to "e^(x + 2)",
            "e^{-x}" to "e^(-x)",
            "(x+1)^2" to "(x + 1)^2",
            "2 \\cdot 3" to "2 · 3",
            "\\sin x + \\cos 2x" to "sin x + cos(2x)",
            "\\sin (x)" to "sin(x)",
            "2 \\sin x" to "2sin x",
            "x \\sin x" to "x sin x",
            "\\log_2 8 = 3" to "log_2 8 = 3",
            "\\int_0^1 x^2 \\, dx" to "∫_0^1 x^2 dx",
            "\\sum_{i=1}^{n} i" to "∑_(i = 1)^n i",
            "\\lim_{x \\to 0} x" to "lim_(x → 0) x",
            "x_1 = 2, x_2 = 3" to "x_1 = 2, x_2 = 3",
            "\\alpha \\le 90^{\\circ}" to "α ≤ 90°",
            "\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}" to "[1, 2; 3, 4]",
            "\\sqrt[3]{8}" to "root3(8)",
            "-(a - b)" to "-(a - b)",
            "n!" to "n!",
        )) assertEquals(expected, text(latex), latex)
    }

    @Test
    fun whatIsTypedIsFoundHoweverItIsTyped() {
        fun same(a: String, b: String) = assertEquals(MathText.key(a), MathText.key(b), "$a and $b")
        same("x^2 + 3x = 5", "X²+3x=5")
        same("2πr", "2 pi r")
        same("(x + 1)/2", "(x+1) : 2")
        same("a · b", "a*b")
        same("1.5", "1,5")
        same("x_1 = 2, x_2 = 3", "x_1=2,x_2=3")
        same("x^12", "x¹²")
        same("5 − 3", "5-3")
        same("α ≤ 90°", "alpha<=90°")
        same("√2", "sqrt(2)")
        assertTrue("1.2" !in MathText.key("1, 2"))
        assertTrue(MathText.isMaths("a=b") && MathText.isMaths("x²"))
        assertFalse(MathText.isMaths("second law, page 5"))
    }
}
