package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathEvaluation
import com.example.noteapp.core.math.MathPrompt
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.core.math.MathSample
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SignReaderTest {
    private fun read(signs: List<WrittenSign>) = SignReader().read(signs).joinToString(" ") { it.text }
    private fun isRead(latex: String, signs: List<WrittenSign>) = MathEvaluation.score(MathSample("", latex, emptyList()), listOf(read(signs)), 0).isRight
    private val lines = MathPrompts.ALL.filter { it.level != MathPrompt.Level.WORKING }.map { it.latex }

    @Test
    fun everyPromptIsReadBackFromItsSigns() {
        val wrong = lines.filterNot { isRead(it, LaidOut.signs(it)) }.map { "$it\n   ${read(LaidOut.signs(it))}" }
        assertEquals(emptyList(), wrong, wrong.joinToString("\n", "\n"))
    }

    @Test
    fun signsALittleOutOfPlaceAreStillRead() {
        val random = Random(3)
        val wrong = ArrayList<String>()
        for (latex in lines) repeat(50) {
            val signs = LaidOut.signs(latex, 0.06f, random)
            if (!isRead(latex, signs)) wrong += "$latex\n   ${read(signs)}"
        }
        assertTrue(wrong.size <= 15, "${wrong.size}\n" + wrong.joinToString("\n"))
    }

    private fun sign(label: String, left: Float, top: Float, right: Float, bottom: Float) = WrittenSign(listOf("$label$left"), Box(left, top, right, bottom), listOf(SymbolGuess(label, .9f)))

    @Test
    fun anEqualsSignWrittenHighIsNoExponent() {
        assertEquals("x = 3", read(listOf(sign("x", 0f, -20f, 18f, 0f), sign("=", 26f, -28f, 44f, -20f), sign("3", 52f, -28f, 68f, 0f))))
    }

    @Test
    fun aLetterThatHangsALittleAfterANumberIsNoIndex() {
        val hanging = sign("n", 24f, -8f, 36f, 5f)
        assertEquals("3 n + 1", read(listOf(sign("3", 0f, -28f, 18f, 0f), hanging, sign("+", 50f, -22f, 70f, -2f), sign("1", 80f, -28f, 84f, 0f))))
        assertEquals("b _ { n } + 1", read(listOf(sign("b", 0f, -28f, 18f, 0f), hanging, sign("+", 50f, -22f, 70f, -2f), sign("1", 80f, -28f, 84f, 0f))))
    }

    @Test
    fun aLetterAndItsIndexAreNoFunctionName() {
        assertEquals("l _ { n } = 2", read(LaidOut.signs("l_n=2")))
        assertEquals("\\ln 2", read(LaidOut.signs("\\ln 2")))
    }

    @Test
    fun aLongBarAndDotsGetTheNamesTheyHaveInLatex() {
        assertEquals("\\overline { A B } = \\bar { x }", read(LaidOut.signs("\\overline{AB}=\\bar{x}")))
        assertEquals("1 , 2 , \\dots , n", read(LaidOut.signs("1,2,\\dots,n").flatMap(::threeDots)))
    }

    /** What is set as one sign is written as three. */
    private fun threeDots(sign: WrittenSign): List<WrittenSign> {
        if (sign.label != "\u2026") return listOf(sign)
        val box = sign.box
        return List(3) { i -> (box.left + box.width * (i + 0.3f) / 3).let { x -> sign("\\cdot", x, box.bottom - 3, x + 3, box.bottom) } }
    }

    /** By size and place alone: a V is as good a v. */
    @Test
    fun lettersThatLookAlikeAreToldApartByTheirSizeAndPlace() {
        for (latex in listOf("P=UI", "p=mv", "S=\\pi r^2", "s=vt", "a^2+b^2=c^2", "\\rho=\\frac{m}{V}", "V=abc", "3\\cdot 4", "3.4", "2\\times 3", "\\vec{a}\\times\\vec{b}", "2x\\cdot\\vec{a}", "2x", "x\\in\\mathbb{R}", "\\varepsilon=2", "90^{\\circ}", "a^0")) {
            assertTrue(isRead(latex, LaidOut.signs(latex)), "$latex: ${read(LaidOut.signs(latex))}")
        }
    }

    private fun sign(left: Int, top: Int, right: Int, bottom: Int, hook: Float?, vararg guesses: Pair<String, Float>) =
        WrittenSign(listOf("${guesses[0].first}$left"), Box(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()), guesses.map { SymbolGuess(it.first, it.second) }, hook = hook)

    /** A size of 100: the line is at 0, and a digit 70 high. */
    private fun at(label: String, left: Int, top: Int, right: Int, bottom: Int) = sign(left, top, right, bottom, null, label to 0.9f)

    private val x = at("x", 70, -48, 110, 0)

    @Test
    fun anIntegralHasOneLimitUnderItAndTheOtherBesideIt() {
        val integral = at("\\int", 0, -110, 50, 40)
        val under = at("0", 5, 48, 30, 90)
        assertEquals("\\int _ { 0 } ^ { 1 } x", read(listOf(integral, under, at("1", 52, -125, 65, -80), at("x", 90, -48, 130, 0))))
        assertEquals("\\int ^ { 1 } _ { 0 } x", read(listOf(integral, at("1", 10, -165, 25, -120), at("0", 42, 15, 65, 55), at("x", 90, -48, 130, 0))))
    }

    @Test
    fun theDegreeStandsOnTheHookHoweverLongThatIs() {
        val root = sign(0, -100, 260, 20, 100f, "\\sqrt" to 0.9f)
        assertEquals("\\sqrt [ 3 ] { 2 7 }", read(listOf(root, at("3", 40, -105, 75, -35), at("2", 130, -70, 170, 0), at("7", 180, -70, 220, 0))))
    }

    @Test
    fun aShortFractionBarHoldsWhatGoesOnBeyondItsEnd() {
        val bar = at("-", 0, -28, 90, -25)
        val one = at("1", 30, -110, 45, -45)
        assertEquals("\\frac { 1 } { n ^ { 2 } }", read(listOf(bar, one, at("n", 30, 2, 70, 50), at("2", 95, -18, 118, 15))))
        assertEquals("\\frac { 1 } { ( n ) ! }", read(listOf(bar, one, at("(", 5, -10, 20, 70), at("n", 40, 10, 75, 55), at(")", 98, -10, 112, 70), at("!", 122, -8, 126, 60))))
        assertEquals("\\frac { 1 } { n } x", read(listOf(bar, one, at("n", 30, 2, 70, 50), at("x", 105, -48, 145, 0))))
    }

    @Test
    fun aMinusBesideALowXIsNoExponent() {
        val low = at("x", 45, -20, 85, 28)
        assertEquals("5 x - 3", read(listOf(at("5", 0, -70, 35, 0), low, at("-", 95, -33, 125, -30), at("3", 140, -70, 175, 0))))
        assertEquals("x ^ { - 1 }", read(listOf(x, at("-", 115, -75, 135, -73), at("1", 140, -95, 150, -52))))
    }

    @Test
    fun aDigitWrittenHighIsNoExponentUnlessItStandsOut() {
        assertEquals("7 2", read(listOf(at("7", 0, -70, 45, 0), at("2", 60, -62, 90, -24))))
        assertEquals("7 ^ { 2 }", read(listOf(at("7", 0, -70, 45, 0), at("2", 60, -100, 85, -55))))
    }

    @Test
    fun theVariableAfterADIsNoIndex() {
        val d = at("d", 0, -70, 40, 0)
        assertEquals("d y", read(listOf(d, at("y", 45, -30, 80, 42))))
        assertEquals("d _ { 1 }", read(listOf(d, at("1", 48, -20, 58, 25))))
    }

    @Test
    fun aSmallNumberAfterALogarithmIsItsBase() {
        val log = listOf(at("l", 0, -70, 6, 0), at("0", 20, -48, 50, 0), at("g", 60, -48, 95, 22))
        assertEquals("\\log _ { 2 } 8", read(log + at("2", 105, -25, 125, 2) + at("8", 150, -70, 185, 0)))
        assertEquals("\\log 8", read(log + at("8", 125, -70, 160, 0)))
    }

    @Test
    fun twoSmallLettersInRowsBetweenBracketsAreABinomial() {
        val (open, close) = at("(", 0, -80, 18, 30) to at(")", 75, -80, 93, 30)
        val rest = listOf(at("=", 110, -35, 150, -20), at("2", 170, -70, 205, 0), at("4", 215, -70, 250, 0))
        assertEquals("\\binom { n } { k } = 2 4", read(listOf(open, close, at("n", 32, -72, 58, -44), at("k", 32, -30, 56, 18)) + rest))
        assertEquals("( a _ { n } ) = 2 4", read(listOf(open, close, at("a", 20, -66, 50, -18), at("n", 50, -22, 72, 34)) + rest))
        assertEquals("( x _ { 1 } ) = 2 4", read(listOf(open, close, at("x", 22, -48, 52, 0), at("1", 57, -18, 63, 22)) + rest))
    }

    @Test
    fun aLongLineBetweenTheColumnsPartsATable() {
        assertEquals("\\begin{pmatrix} 1 & 2 & | & 3 \\\\ 4 & 5 & | & 6 \\end{pmatrix}", read(LaidOut.signs("\\left(\\begin{array}{cc|c}1&2&3\\\\4&5&6\\end{array}\\right)")))
        assertTrue(read(LaidOut.signs("\\left[\\begin{array}{ccc|c}1&2&0&3\\\\4&5&7&6\\\\1&1&1&1\\end{array}\\right]")).startsWith("\\begin{bmatrix} 1 & 2 & 0 & | & 3"))
        assertEquals("\\begin{pmatrix} 1 & 1 \\\\ 4 & 1 \\end{pmatrix}", read(LaidOut.signs("\\begin{pmatrix}1&1\\\\4&1\\end{pmatrix}")))
    }

    @Test
    fun aBentLineWithAnotherToGoWithItIsNoBracket() {
        val (bent, bar) = at(")", 45, -80, 52, 5) to at("|", 125, -80, 128, 5)
        assertEquals("| x |", read(listOf(bent, x, bar)))
        assertEquals("( x )", read(listOf(at("(", 45, -80, 58, 5), x, at(")", 125, -80, 138, 5))))
    }

    @Test
    fun whatIsWrittenUsuallyDecidesWhatTheShapeLeavesOpen() {
        val f = sign(0, -90, 40, 10, null, "F" to 0.8f, "f" to 0.15f)
        assertEquals("f '", read(listOf(f, at("/", 50, -100, 54, -70))))
        assertEquals("F", read(listOf(f)))
        val wide = sign(115, -95, 150, -70, null, "r" to 0.4f, "2" to 0.1f)
        assertEquals("x ^ { 2 }", read(listOf(x, wide)))
        assertEquals("7 4 5 + \\vec { v }", read(listOf(at("7", -210, -70, -175, 0), at("4", -165, -70, -130, 0), at("5", -120, -70, -85, 0), at("+", -60, -45, -20, -5), at("v", 0, -80, 60, 0), at("\\to", 5, -110, 55, -95))))
    }
}
