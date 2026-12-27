package com.example.noteapp.core.math

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** With letters that are all half as wide as the size, 0.7 of it high, and stand on the line. */
class MathLayoutTest {
    private val layout = MathLayout { text, size, _ -> GlyphSize(text.length * size / 2, size * 0.7f, 0f) }

    private fun picture(latex: String, size: Float = 100f) = layout.picture((MathParser().parse(latex) as MathParse.Good).expr, size)
    private fun MathPicture.text(text: String) = marks.filterIsInstance<MathPicture.Text>().single { it.text == text }
    private val MathPicture.lines get() = marks.filterIsInstance<MathPicture.Line>()

    @Test
    fun nothingIsDrawnOutsideOfItsSize() {
        val more = listOf("\\sqrt[3]{\\frac{1}{x^2}}", "\\hat{x}+\\dot{y}+\\ddot{z}+\\tilde{w}+\\underline{v}", "\\left\\{x\\right\\}+\\lfloor x\\rfloor+\\lceil y\\rceil+\\|z\\|", "x_1^2", "{\\frac{1}{2}}^{\\frac{3}{4}}", "\\sum_{\\frac{1}{2}}^{\\frac{1}{2}}x")
        for (latex in MathPrompts.ALL.map { it.latex } + more) {
            val picture = layout.picture(MathParser().parseLines(latex).map { (it as MathParse.Good).expr }, 40f)
            for (mark in picture.marks) {
                val (left, right) = if (mark is MathPicture.Text) mark.x to mark.x + mark.text.length * mark.size / 2 else (mark as MathPicture.Line).x.let { it.min() to it.max() }
                val (top, bottom) = if (mark is MathPicture.Text) mark.y - mark.size * 0.7f to mark.y else (mark as MathPicture.Line).y.let { it.min() to it.max() }
                val said = "$latex: ${(mark as? MathPicture.Text)?.text ?: "line"} $left..$right, $top..$bottom in ${picture.width}, -${picture.ascent}..${picture.descent}"
                assertTrue(left >= -0.01f && right <= picture.width + 0.01f, said)
                assertTrue(top >= -picture.ascent - 0.01f && bottom <= picture.descent + 0.01f, said)
            }
        }
    }

    @Test
    fun aFractionHasItsBarBetweenItsParts() {
        val picture = picture("\\frac{1}{234}")
        val bar = picture.lines.single()
        val (over, under) = picture.text("1") to picture.text("234")
        assertTrue(over.y < bar.y[0] && bar.y[0] < under.y - under.size * 0.7f)
        assertEquals(over.x + over.size / 4, under.x + under.size * 0.75f, 0.1f, "one above the middle of the other")
        assertTrue(bar.x[0] < under.x && bar.x[1] > under.x + under.size * 1.5f)
    }

    @Test
    fun theBarOfAFractionIsAtTheHeightOfAMinus() {
        val picture = picture("\\frac{1}{2}")
        assertEquals(-27f, picture.lines.single().y[0], 0.1f)
    }

    @Test
    fun scriptsAreSmallerAndUpOrDown() {
        val picture = picture("x_1^2")
        val (base, low, up) = Triple(picture.text("x"), picture.text("1"), picture.text("2"))
        assertTrue(up.y < base.y && low.y > base.y)
        assertTrue(up.size < base.size && low.size < base.size)
        assertEquals(low.x, up.x, "one above the other")
        assertTrue(up.y < low.y - low.size * 0.7f, "and not touching")
    }

    @Test
    fun tallScriptsKeepApart() {
        val picture = picture("x_{\\frac{1}{2}}^{\\frac{3}{4}}")
        val gap = (picture.text("1").y - picture.text("1").size * 0.7f) - picture.text("4").y
        assertTrue(gap >= 9.9f, "$gap")
    }

    @Test
    fun scriptsOfScriptsCanStillBeRead() {
        assertEquals(9f, picture("a^{b^{c^d}}", 16f).text("d").size)
    }

    @Test
    fun bracketsAreAsTallAsWhatIsInThem() {
        val low = picture("(x)").lines.first().let { it.y.max() - it.y.min() }
        val picture = picture("\\left(\\frac{1}{2}\\right)")
        val tall = picture.lines.first().let { it.y.max() - it.y.min() }
        assertTrue(tall > low * 1.4f)
        val texts = picture.marks.filterIsInstance<MathPicture.Text>()
        assertTrue(picture.lines.first().y.min() <= texts.minOf { it.y - it.size * 0.7f } && picture.lines.first().y.max() >= texts.maxOf { it.y })
    }

    @Test
    fun theLimitsOfASumAreAboveAndBelowAndThoseOfAnIntegralBeside() {
        val sum = picture("\\sum_1^2 x")
        assertTrue(sum.text("2").y < sum.text("∑").y - sum.text("∑").size * 0.7f && sum.text("1").y > sum.text("∑").y)
        assertTrue(sum.text("1").x < sum.text("∑").x + sum.text("∑").size / 2)
        val integral = picture("\\int_1^2 x\\,dx")
        assertTrue(integral.text("1").x >= integral.text("∫").x + integral.text("∫").size / 2)
    }

    @Test
    fun theColumnsOfAMatrixAreInLine() {
        val picture = picture("\\begin{pmatrix}1&2\\\\345&6\\end{pmatrix}")
        assertEquals(picture.text("2").x, picture.text("6").x, 0.1f)
        assertTrue(picture.text("1").x > picture.text("345").x, "in the middle of its column")
        assertTrue(picture.text("1").y < picture.text("345").y - 70f)
    }

    @Test
    fun linesOfWorkingStartAtTheSamePlace() {
        val picture = layout.picture(MathParser().parseLines("a=1\\\\b=2").map { (it as MathParse.Good).expr }, 100f)
        assertEquals(picture.text("a").x, picture.text("b").x)
        assertTrue(picture.text("b").y - 70f > picture.text("a").y)
    }

    @Test
    fun namesOfFunctionsStandUprightAndApart() {
        val picture = picture("\\sin x")
        assertEquals(GlyphStyle.UPRIGHT, picture.text("sin").style)
        assertEquals(GlyphStyle.LETTER, picture.text("x").style)
        assertTrue(picture.text("x").x > 150f + 10f)
    }

    @Test
    fun everySignHasSomethingToBeDrawnWith() {
        // Whatever the reader knows must not come out as the name of itself.
        val letters = MathSigns.GREEK + MathSigns.SYMBOLS
        for (name in letters) assertTrue(layout.picture(MathExpr.Symbol(name), 20f).marks.filterIsInstance<MathPicture.Text>().single().text.let { it != name || it.length <= 2 }, name)
        for (sign in MathExpr.Sum.Sign.entries) layout.picture(MathExpr.Sum(listOf(MathExpr.Sum.Term(null, MathExpr.Missing()), MathExpr.Sum.Term(sign, MathExpr.Missing()))), 20f)
        for (times in MathExpr.Product.Times.entries) layout.picture(MathExpr.Product(listOf(MathExpr.Product.Factor(MathExpr.Product.Times.NOTHING, MathExpr.Missing()), MathExpr.Product.Factor(times, MathExpr.Missing()))), 20f)
        for (sign in MathExpr.Relation.Sign.entries) layout.picture(MathExpr.Relation(null, listOf(MathExpr.Relation.Link(sign, MathExpr.Missing()))), 20f)
        for (sign in MathExpr.Large.Sign.entries) layout.picture(MathExpr.Large(sign, null, null, null), 20f)
        for (kind in MathExpr.Accent.Kind.entries) assertTrue(layout.picture(MathExpr.Accent(kind, MathExpr.Symbol("x")), 20f).lines.isNotEmpty())
        for (bracket in MathExpr.Bracket.entries) layout.picture(MathExpr.Group(bracket, MathExpr.Symbol("x"), bracket), 20f)
    }
}
