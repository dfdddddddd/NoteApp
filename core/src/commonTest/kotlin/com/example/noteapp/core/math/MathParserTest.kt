package com.example.noteapp.core.math

import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Differential
import com.example.noteapp.core.math.MathExpr.Fraction
import com.example.noteapp.core.math.MathExpr.FunctionCall
import com.example.noteapp.core.math.MathExpr.Group
import com.example.noteapp.core.math.MathExpr.Integral
import com.example.noteapp.core.math.MathExpr.Large
import com.example.noteapp.core.math.MathExpr.Listing
import com.example.noteapp.core.math.MathExpr.Matrix
import com.example.noteapp.core.math.MathExpr.Missing
import com.example.noteapp.core.math.MathExpr.Number
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Power
import com.example.noteapp.core.math.MathExpr.Product
import com.example.noteapp.core.math.MathExpr.Relation
import com.example.noteapp.core.math.MathExpr.Root
import com.example.noteapp.core.math.MathExpr.Subscript
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathExpr.Symbol
import com.example.noteapp.core.math.MathExpr.Word
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private fun n(digits: String) = Number(digits)
private fun s(name: String) = Symbol(name)
private val x = Symbol("x")
private val y = Symbol("y")
private fun times(vararg parts: MathExpr) = Product(parts.map { Product.Factor(Product.Times.NOTHING, it) })
private fun plus(vararg parts: MathExpr) = Sum(parts.mapIndexed { i, it -> Sum.Term(if (i == 0) null else Sum.Sign.PLUS, it) })
private fun minus(part: MathExpr) = Sum(listOf(Sum.Term(Sum.Sign.MINUS, part)))
private fun equal(a: MathExpr?, vararg b: MathExpr) = Relation(a, b.map { Relation.Link(Relation.Sign.EQUAL, it) })
private fun d(of: String) = Differential(Symbol(of))

class MathParserTest {
    private val parser = MathParser()
    private fun read(latex: String): MathExpr = parser.parse(latex).let { assertIs<MathParse.Good>(it, "$latex: $it").expr }
    private fun check(expected: MathExpr, vararg latex: String) = latex.forEach { assertEquals(expected, read(it), it) }
    private fun problem(latex: String) = assertIs<MathParse.Bad>(parser.parse(latex), latex)

    @Test
    fun aDotBeforeADifferentialMakesItPartOfTheProduct() {
        for (latex in listOf("\\oint\\vec{E}\\cdot\\mathrm{d}\\vec{S}", "\\oint\\vec{E}\\cdot d\\vec{S}")) {
            val integral = (MathParser().parse(latex) as MathParse.Good).expr as MathExpr.Integral
            val product = integral.body as MathExpr.Product
            assertEquals(null, integral.variable)
            assertEquals(MathExpr.Differential(MathExpr.Accent(MathExpr.Accent.Kind.VECTOR, MathExpr.Symbol("S"))), product.factors[1].body, latex)
        }
        val both = (MathParser().parse("\\int a\\cdot db\\,dx") as MathParse.Good).expr as MathExpr.Integral
        assertEquals(MathExpr.Differential(MathExpr.Symbol("x")), both.variable)
        assertEquals(MathExpr.Differential(MathExpr.Symbol("b")), (both.body as MathExpr.Product).factors[1].body)
    }

    @Test
    fun anEquationHasTwoSides() {
        check(equal(plus(times(n("3"), x), n("5")), n("20")), "3x+5=20", "3 x + 5 = 2 0", "3\\,x+5 = 20")
        check(equal(n("7"), x, y), "7=x=y")
        check(equal(null, n("7")), "=7")
        check(equal(x, Missing()), "x=")
        check(Relation(s("a"), listOf(Relation.Link(Relation.Sign.LESS, s("b")), Relation.Link(Relation.Sign.AT_MOST, s("c")))), "a<b\\leq c", "a \\lt b ≤ c")
    }

    @Test
    fun aStepThatFollowsJoinsTwoWholeEquations() {
        val follows = Relation(equal(x, n("1")), listOf(Relation.Link(Relation.Sign.FOLLOWS, equal(y, n("2")))))
        check(follows, "x=1\\Rightarrow y=2", "x = 1 \\implies y = 2")
        assertEquals(null, assertIs<Relation>(read("\\Rightarrow x=2")).first)
    }

    @Test
    fun signsBelongToWhatFollowsThem() {
        check(minus(x), "-x", "−x")
        check(Sum(listOf(Sum.Term(Sum.Sign.PLUS_MINUS, n("3")))), "\\pm 3")
        check(plus(x, minus(n("2"))), "x+-2")
        check(Product(listOf(Product.Factor(Product.Times.NOTHING, n("2")), Product.Factor(Product.Times.DOT, minus(n("3"))))), "2\\cdot-3")
    }

    @Test
    fun raisedAndLoweredAreNotMixedUp() {
        check(Power(x, n("2")), "x^2", "x^{2}", "x²")
        check(times(Power(x, n("2")), n("3")), "x^23")
        check(Power(Subscript(x, n("1")), n("2")), "x_1^2", "x^2_1", "x_{1}^{2}")
        check(Power(Power(x, n("2")), n("3")), "{x^2}^3")
        check(Power(s("e"), minus(times(x, y))), "e^{-xy}")
        check(times(n("2"), Power(x, n("2"))), "2x^2")
    }

    @Test
    fun aDegreeIsNoPower() {
        check(Postfix(n("30"), Postfix.Sign.DEGREE), "30^\\circ", "30^{\\circ}", "30°")
        check(Postfix(Postfix(s("f"), Postfix.Sign.PRIME), Postfix.Sign.PRIME), "f''", "f^{\\prime\\prime}")
        check(Postfix(s("n"), Postfix.Sign.FACTORIAL), "n!")
        check(Postfix(n("20"), Postfix.Sign.PERCENT), "20\\%")
    }

    @Test
    fun fractionsAndRootsHoldWholeExpressions() {
        check(Fraction(plus(x, n("1")), n("2")), "\\frac{x+1}{2}", "\\dfrac{x+1}2")
        check(Fraction(n("1"), n("2")), "\\frac12")
        check(Fraction(n("1"), plus(n("1"), Fraction(n("1"), x))), "\\frac{1}{1+\\frac{1}{x}}")
        check(Root(plus(x, n("1"))), "\\sqrt{x+1}")
        check(Root(n("8"), n("3")), "\\sqrt[3]{8}", "\\sqrt[3]8")
    }

    @Test
    fun aFunctionTakesWhatIsWrittenAfterIt() {
        check(FunctionCall("sin", times(n("2"), x)), "\\sin 2x", "sin 2x")
        check(times(FunctionCall("sin", Group(Bracket.ROUND, x, Bracket.ROUND)), y), "\\sin(x)y")
        check(times(FunctionCall("sin", x), FunctionCall("cos", y)), "\\sin x\\cos y")
        check(FunctionCall("log", n("8"), lower = n("2")), "\\log_2 8")
        check(FunctionCall("cos", x, power = n("2")), "\\cos^2 x")
        check(FunctionCall("tg", x), "\\operatorname{tg}x", "\\mathrm{tg}\\,x")
        check(plus(FunctionCall("ln", x), n("1")), "\\ln x+1")
        // A letter is not a function until somebody says so.
        check(times(s("f"), Group(Bracket.ROUND, x, Bracket.ROUND)), "f(x)")
    }

    @Test
    fun anIntegralEndsWithItsVariable() {
        val sum = plus(Power(x, n("2")), n("1"))
        check(Integral(Integral.Sign.ONE, n("0"), n("1"), sum, d("x")), "\\int_0^1 x^2+1\\,dx", "\\int_{0}^{1}x^{2}+1\\,\\mathrm{d}x")
        check(plus(Integral(Integral.Sign.ONE, null, null, x, d("x")), n("1")), "\\int x dx+1")
        check(Integral(Integral.Sign.ONE, null, null, null, d("x")), "\\int dx")
        check(plus(Integral(Integral.Sign.ONE, null, null, Fraction(d("x"), x), null), s("C")), "\\int\\frac{dx}{x}+C")
        val inner = Integral(Integral.Sign.ONE, null, null, times(x, y), d("x"))
        check(Integral(Integral.Sign.ONE, null, null, inner, d("y")), "\\int\\int xy\\,dx\\,dy")
        check(Integral(Integral.Sign.ONE, null, null, FunctionCall("sin", x), d("x")), "\\int\\sin x\\,dx")
        // As many ds as there are signs, and the one after that is of the integral outside.
        val double = Integral(Integral.Sign.TWO, null, null, x, d("x"), listOf(d("y")))
        check(double, "\\iint x\\,dx\\,dy")
        check(Integral(Integral.Sign.ONE, null, null, double, d("z")), "\\int\\iint x\\,dx\\,dy\\,dz")
    }

    @Test
    fun aDerivativeIsMadeOfDifferentials() {
        check(Fraction(d("y"), d("x")), "\\frac{dy}{dx}", "\\frac{\\mathrm{d}y}{\\mathrm{d}x}")
        check(times(Fraction(Differential(null), d("x")), Power(x, n("2"))), "\\frac{d}{dx}x^2")
        check(Fraction(Differential(y, order = n("2")), Power(d("x"), n("2"))), "\\frac{d^2y}{dx^2}")
        check(Fraction(Differential(s("f"), partial = true), Differential(x, partial = true)), "\\frac{\\partial f}{\\partial x}")
        // Elsewhere a d is a letter: a distance.
        check(times(n("2"), s("d"), x), "2dx")
        check(Fraction(s("d"), n("2")), "\\frac{d}{2}")
        check(Fraction(times(s("d"), x), plus(s("d"), n("1"))), "\\frac{dx}{d+1}")
    }

    @Test
    fun largeSignsTakeAProduct() {
        val below = equal(s("n"), n("1"))
        check(plus(Large(Large.Sign.SUM, below, s("infty"), times(n("2"), s("n"))), n("1")), "\\sum_{n=1}^\\infty 2n+1", "∑_{n=1}^{∞}2n+1")
        val to = Relation(x, listOf(Relation.Link(Relation.Sign.TO, n("0"))))
        check(Large(Large.Sign.LIMIT, to, null, Fraction(FunctionCall("sin", x), x)), "\\lim_{x\\to 0}\\frac{\\sin x}{x}")
        fun from(sign: MathExpr.Postfix.Sign) = Large(Large.Sign.LIMIT, Relation(x, listOf(Relation.Link(Relation.Sign.TO, MathExpr.Postfix(MathExpr.Number("0"), sign)))), null, x)
        check(from(MathExpr.Postfix.Sign.FROM_ABOVE), "\\lim_{x\\to 0^{+}}x", "\\lim_{x\\to 0^+}x")
        check(from(MathExpr.Postfix.Sign.FROM_BELOW), "\\lim_{x\\to 0^{-}}x", "\\lim_{x\\to 0^-}x")
        assertEquals(MathPrinter.latex(read("2^{-1}")), "2^{-1}")
        assertTrue(MathParser().parse("2^-1") !is MathParse.Good)
    }

    @Test
    fun bracketsAndBars() {
        check(Group(Bracket.ROUND, plus(x, n("1")), Bracket.ROUND), "(x+1)", "\\left(x+1\\right)", "\\bigl( x+1 \\bigr)")
        check(Group(Bracket.BAR, minus(n("3")), Bracket.BAR), "|-3|", "\\left|-3\\right|", "\\lvert -3 \\rvert")
        check(times(Group(Bracket.BAR, x, Bracket.BAR), Group(Bracket.BAR, y, Bracket.BAR)), "|x||y|")
        val inner = Group(Bracket.BAR, x, Bracket.BAR)
        check(Group(Bracket.BAR, Sum(listOf(Sum.Term(null, inner), Sum.Term(Sum.Sign.MINUS, n("1")))), Bracket.BAR), "||x|-1|", "\\left||x|-1\\right|")
        check(Group(Bracket.SQUARE, Listing(listOf(n("0"), n("1")), semicolons = true), Bracket.ROUND), "[0;1)")
        check(Group(Bracket.NONE, x, Bracket.BAR), "\\left.x\\right|")
        check(Group(Bracket.ANGLE, Listing(listOf(x, y)), Bracket.ANGLE), "\\langle x,y\\rangle", "\\left<x,y\\right>")
    }

    @Test
    fun aCommaIsReadAsThePersonWritesIt() {
        check(Listing(listOf(n("2"), n("5"))), "2,5")
        check(n("2.5"), "2.5", "2{,}5")
        assertEquals(MathParse.Good(n("2.5")), MathParser(decimalComma = true).parse("2,5"))
        assertEquals(MathParse.Good(Listing(listOf(n("1.5"), n("2")), semicolons = true)), MathParser(decimalComma = true).parse("1,5;2"))
        check(Listing(listOf(equal(x, n("1")), equal(y, n("2")))), "x=1,y=2")
    }

    @Test
    fun matricesAndSystems() {
        val rows = listOf(listOf(s("a"), s("b")), listOf(s("c"), n("0")))
        check(Matrix(rows), "\\begin{pmatrix}a&b\\\\c&0\\end{pmatrix}", "\\left(\\begin{array}{cc}a&b\\\\c&0\\\\\\end{array}\\right)")
        check(Matrix(rows, Matrix.Kind.BAR), "\\begin{vmatrix}a&b\\\\c&0\\end{vmatrix}", "\\left|\\begin{matrix}a&b\\\\c&0\\end{matrix}\\right|")
        check(Matrix(rows, bar = 1), "\\left(\\begin{array}{c|c}a&b\\\\c&0\\end{array}\\right)", "\\begin{pmatrix}a&|&b\\\\c&|&0\\end{pmatrix}")
        val system = Matrix(listOf(listOf(equal(plus(x, y), n("3"))), listOf(equal(x, n("1")))), Matrix.Kind.CASES)
        check(system, "\\begin{cases}x+y=3\\\\x=1\\end{cases}", "\\left\\{\\begin{array}{l}x+y=3\\\\x=1\\end{array}\\right.")
        check(Matrix(listOf(listOf(n("1"), n("2")), listOf(n("3"), Missing()))), "\\begin{pmatrix}1&2\\\\3\\end{pmatrix}")
    }

    @Test
    fun workingIsReadLineByLine() {
        val expected = listOf(equal(plus(x, n("1")), n("3")), equal(x, n("2")))
        for (text in listOf("x+1=3\\\\x=2", "\\begin{aligned}x+1&=3\\\\x&=2\\end{aligned}", "\\begin{align*}x+1&=3\\\\x&=2\\\\\\end{align*}")) {
            assertEquals(expected, parser.parseLines(text).map { it.orNull() }, text)
        }
        assertEquals(1, parser.parseLines("\\begin{pmatrix}1\\\\2\\end{pmatrix}").size)
    }

    @Test
    fun otherSignsAndWords() {
        check(times(n("5"), Word("cm")), "5\\,\\mathrm{cm}", "5\\text{ cm}")
        check(s("alpha"), "\\alpha", "α")
        check(Symbol("R", Symbol.Style.BLACKBOARD), "\\mathbb{R}", "\\mathbb R")
        check(MathExpr.Accent(MathExpr.Accent.Kind.VECTOR, s("v")), "\\vec{v}", "\\vec v")
        check(MathExpr.Binomial(s("n"), s("k")), "\\binom{n}{k}")
    }

    @Test
    fun whatIsWrongIsSaidWithWhereItIs() {
        assertEquals(MathParse.Bad(MathParse.Problem.NOTHING, 0), problem(" "))
        assertEquals(MathParse.Bad(MathParse.Problem.NOT_CLOSED, 3), problem("(x+"))
        assertEquals(MathParse.Bad(MathParse.Problem.UNEXPECTED, 1), problem("x)"))
        assertEquals(MathParse.Bad(MathParse.Problem.TWO_SCRIPTS, 3), problem("x^2^3"))
        assertEquals(MathParse.Bad(MathParse.Problem.UNKNOWN_SIGN, 2), problem("x+\\nonsense"))
        assertEquals(MathParse.Bad(MathParse.Problem.UNKNOWN_SIGN, 1), problem("x\\nonsense"))
    }

    @Test
    fun nothingItIsGivenMakesItThrowOrHang() {
        for (piece in listOf("(", "{", "\\sqrt", "x!", "x^", "\\int ", "\\int x+", "\\frac{", "-", "|", "\\sin", "\\sum ", "d", "\\frac{d", "\\partial ", "\\begin{matrix}", "=", ",", "\\hat", "\\left(", "x_1^2!")) {
            for (count in listOf(1, 3, 100, 1_500)) {
                val result = parser.parse(piece.repeat(count))
                (result as? MathParse.Good)?.let { MathPrinter.latex(it.expr) }
                parser.parse("\\int x" + piece.repeat(count) + "dx")
            }
        }
        assertEquals(MathParse.Problem.TOO_LONG, problem("x+".repeat(5_000)).problem)
        // Signs in no order at all.
        val signs = listOf("x", "2", "+", "-", "=", "(", ")", "{", "}", "^", "_", "\\frac", "\\sqrt", "[", "]", "|", "\\int", "d", "\\sum", "\\sin", ",", "!", "\\left", "\\right", ".", "<", "&", "\\\\", "\\begin{pmatrix}", "\\end{pmatrix}", "\\mathrm{d}", "\\", "\\text{")
        val random = Random(5)
        repeat(20_000) {
            val text = List(random.nextInt(1, 14)) { signs[random.nextInt(signs.size)] }.joinToString(if (it % 2 == 0) " " else "")
            val read = parser.parse(text).orNull() ?: return@repeat
            assertEquals(read, read(MathPrinter.latex(read)), "$text became ${MathPrinter.latex(read)}")
        }
    }

    /** Which signs a part was read from is how a mistake is shown on the handwriting. */
    @Test
    fun eachPartKnowsWhereItWasRead() {
        val sum = assertIs<Sum>(read("2x^2+\\frac{1}{y}"))
        assertEquals(0..11, sum.tokens)
        assertEquals(0..3, sum.terms[0].body.tokens)
        assertEquals(1..3, assertIs<Product>(sum.terms[0].body).factors[1].body.tokens)
        val fraction = assertIs<Fraction>(sum.terms[1].body)
        assertEquals(5..11, fraction.tokens)
        assertEquals(10..10, fraction.under.tokens)
        fun all(e: MathExpr): List<MathExpr> = listOf(e) + e.parts.flatMap(::all)
        assertTrue(all(sum).all { it.tokens != null })
    }

    // --------------------------------------------------------------- written and read again

    private class Made(private val random: Random) {
        private fun <T> any(list: List<T>) = list[random.nextInt(list.size)]
        private fun <T> maybe(make: () -> T): T? = if (random.nextInt(2) == 0) make() else null

        fun expr(depth: Int): MathExpr {
            if (depth <= 0) return when (random.nextInt(9)) {
                0, 1 -> n(any(listOf("0", "7", "12", "3.5", ".5")))
                2 -> s("d")
                3 -> any(listOf(s("alpha"), s("infty"), Symbol("R", Symbol.Style.BLACKBOARD)))
                4 -> any(listOf(Word("cm"), Missing()))
                else -> s(any(listOf("x", "y", "s", "i", "n")))
            }
            fun e() = expr(depth - 1 - random.nextInt(2))
            return when (random.nextInt(19)) {
                0 -> Fraction(e(), e())
                1 -> Root(e(), maybe(::e))
                2, 3 -> Power(e(), e())
                4 -> Subscript(e(), e())
                5 -> Postfix(e(), any(Postfix.Sign.entries))
                6 -> MathExpr.Accent(any(MathExpr.Accent.Kind.entries), e())
                7 -> Group(any(Bracket.entries), e(), any(Bracket.entries)).let { if (it.body is Matrix) it.copy(body = x) else it }
                8, 9 -> Sum(List(random.nextInt(1, 4)) { Sum.Term(if (it == 0) any(listOf(Sum.Sign.MINUS, Sum.Sign.PLUS_MINUS)) else any(Sum.Sign.entries), e()) })
                    .let { sum -> if (sum.terms.size > 1 && random.nextBoolean()) Sum(listOf(sum.terms[0].copy(sign = null)) + sum.terms.drop(1)) else sum }
                10, 11, 12 -> Product(List(random.nextInt(2, 4)) { Product.Factor(if (it == 0 || random.nextInt(3) > 0) Product.Times.NOTHING else any(Product.Times.entries), e()) })
                13 -> FunctionCall(any(listOf("sin", "log", "tg")), maybe(::e), maybe(::e), maybe(::e))
                14 -> Large(any(Large.Sign.entries), maybe(::e), maybe(::e), maybe(::e))
                15 -> Integral(any(Integral.Sign.entries), maybe(::e), maybe(::e), maybe(::e), maybe { Differential(e()) })
                16 -> Differential(maybe(::e), maybe(::e), random.nextBoolean())
                17 -> any(listOf(
                    Matrix(List(2) { List(2) { e() } }, any(Matrix.Kind.entries), any(listOf(null, 1))), MathExpr.Binomial(e(), e()),
                    Listing(List(2) { e() }, random.nextBoolean()),
                ))
                else -> {
                    val statements = random.nextInt(3) == 0
                    Relation(maybe(::e), List(random.nextInt(1, 3)) { Relation.Link(any(Relation.Sign.entries.filter { it.joinsStatements == statements }), e()) })
                }
            }
        }
    }

    @Test
    fun whateverIsWrittenIsReadBackAsTheSame() {
        val made = Made(Random(11))
        val wrong = List(60_000) { made.expr(1 + it % 5) }.filter { parser.parse(MathPrinter.latex(it)) != MathParse.Good(it) }
        // The shortest says most.
        wrong.sortedBy { MathPrinter.latex(it).length }.take(4).joinToString("\n") { "${MathPrinter.latex(it)}\n  was $it\n  now ${parser.parse(MathPrinter.latex(it))}" }
            .let { assertTrue(wrong.isEmpty(), "${wrong.size} of them:\n$it") }
    }
}
