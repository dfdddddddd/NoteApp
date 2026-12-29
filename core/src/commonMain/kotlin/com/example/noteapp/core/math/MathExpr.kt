package com.example.noteapp.core.math

/**
 * A piece of maths as it was written: not characters, but what stands over, under and beside what.
 *
 * It keeps what is on the paper and works nothing out. `2 + 3` stays a sum of two terms, and brackets
 * that were written are there as [Group]. [MathPrinter] writes any of these as LaTeX, and [MathParser]
 * reads that back as the same thing.
 */
sealed class MathExpr {
    /**
     * Which of the tokens it was read from are this part's, or null when it was not read from any.
     * No part of what the expression *is*: two that were read from different places are equal.
     */
    var tokens: IntRange? = null
        internal set

    /** Digits, with a point when there is a fraction, whichever sign was written for it. */
    data class Number(val digits: String) : MathExpr() {
        init { require(NUMBER.matches(digits)) { "not a number: $digits" } }
    }

    /** A letter, or a sign that stands for something, by its LaTeX name without the backslash: `theta`, `infty`. */
    data class Symbol(val name: String, val style: Style = Style.PLAIN) : MathExpr() {
        enum class Style(val command: String?) { PLAIN(null), BOLD("mathbf"), BLACKBOARD("mathbb"), SCRIPT("mathcal"), FRAKTUR("mathfrak") }
        init { require(name.length == 1 && name[0].isLetter() || name in MathSigns.SYMBOLS) { "not a symbol: $name" } }
    }

    /** Upright words: a unit, or "if" in a definition by cases. */
    data class Word(val text: String) : MathExpr() {
        init { require(text.isNotBlank() && text == text.trim() && text.none { it in "{}\\" }) { "not a word: $text" } }
    }

    /** A place where something is missing or could not be read. */
    class Missing : MathExpr() {
        override fun equals(other: Any?) = other is Missing
        override fun hashCode() = 7
        override fun toString() = "Missing"
    }

    data class Fraction(val over: MathExpr, val under: MathExpr) : MathExpr()
    data class Root(val body: MathExpr, val degree: MathExpr? = null) : MathExpr()
    data class Power(val base: MathExpr, val exponent: MathExpr) : MathExpr()
    data class Subscript(val base: MathExpr, val index: MathExpr) : MathExpr()

    data class Postfix(val body: MathExpr, val sign: Sign) : MathExpr() {
        enum class Sign { FACTORIAL, PERCENT, DEGREE, PRIME, /** `0^+`: coming from what is greater. */ FROM_ABOVE, FROM_BELOW }
    }

    /** A sign over or under something: a vector's arrow, a mean's bar. */
    data class Accent(val kind: Kind, val body: MathExpr) : MathExpr() {
        enum class Kind(val command: String) {
            HAT("hat"), VECTOR("vec"), BAR("bar"), DOT("dot"), TWO_DOTS("ddot"), TILDE("tilde"),
            OVERLINE("overline"), UNDERLINE("underline"), LONG_ARROW("overrightarrow"),
        }
    }

    /** Brackets that were written. The two need not match: `[0; 1)`. */
    data class Group(val open: Bracket, val body: MathExpr, val close: Bracket) : MathExpr()

    enum class Bracket { NONE, ROUND, SQUARE, CURLY, ANGLE, BAR, DOUBLE_BAR, FLOOR, CEILING }

    /** Terms with the signs between them. Only the first may be without one. */
    data class Sum(val terms: List<Term>) : MathExpr() {
        data class Term(val sign: Sign?, val body: MathExpr)
        enum class Sign(val latex: String) {
            PLUS("+"), MINUS("-"), PLUS_MINUS("\\pm"), MINUS_PLUS("\\mp"),
            UNION("\\cup"), INTERSECTION("\\cap"), WITHOUT("\\setminus"), AND("\\land"), OR("\\lor");

            val canLead: Boolean get() = ordinal <= MINUS_PLUS.ordinal
        }
        init {
            require(terms.size > 1 || terms.single().sign != null) { "one term is not a sum" }
            require(terms.drop(1).all { it.sign != null } && terms[0].sign?.canLead != false) { "a sign is missing" }
        }
    }

    /** Factors, and what was written between each and the one before. The first has [Times.NOTHING]. */
    data class Product(val factors: List<Factor>) : MathExpr() {
        data class Factor(val times: Times, val body: MathExpr)
        enum class Times(val latex: String) { NOTHING(""), DOT("\\cdot"), CROSS("\\times"), STAR("*"), DIVIDED("\\div"), COLON(":"), SLASH("/") }
        init { require(factors.size > 1 && factors[0].times == Times.NOTHING) { "not a product" } }
    }

    /** `sin x`, `log_2 8`, `cos^2 x`. Of a letter with brackets, as in `f(x)`, only the reader knows: that is a product. */
    data class FunctionCall(val name: String, val argument: MathExpr?, val lower: MathExpr? = null, val power: MathExpr? = null) : MathExpr() {
        init { require(name in MathSigns.FUNCTIONS) { "not a function: $name" } }
    }

    /** Everything to the right of a large sign, up to the next plus or minus, belongs to it. */
    data class Large(val sign: Sign, val lower: MathExpr?, val upper: MathExpr?, val body: MathExpr?) : MathExpr() {
        enum class Sign(val command: String) { SUM("sum"), PRODUCT("prod"), LIMIT("lim"), UNION("bigcup"), INTERSECTION("bigcap") }
    }

    /** [variable] is null when no `dx` closes it, as in the integral of `dx / x`. */
    data class Integral(val sign: Sign, val lower: MathExpr?, val upper: MathExpr?, val body: MathExpr?, val variable: Differential?, /** The `dy` after the `dx` of an integral with several signs. */ val more: List<Differential> = emptyList()) : MathExpr() {
        enum class Sign(val command: String, val count: Int = 1) { ONE("int"), TWO("iint", 2), THREE("iiint", 3), CLOSED("oint") }
        init { require(variable == null || variable.of != null && variable.order == null) { "an integral ends in dx" } }
    }

    /** `dx`; `d^2 y` with an [order]; in `d/dx` the upper one is [of] nothing. */
    data class Differential(val of: MathExpr?, val order: MathExpr? = null, val partial: Boolean = false) : MathExpr()

    data class Binomial(val over: MathExpr, val under: MathExpr) : MathExpr()

    data class Matrix(val rows: List<List<MathExpr>>, val kind: Kind = Kind.ROUND, /** So many columns stand before the bar that parts both sides of some equations. */ val bar: Int? = null) : MathExpr() {
        enum class Kind(val environment: String) {
            PLAIN("matrix"), ROUND("pmatrix"), SQUARE("bmatrix"), CURLY("Bmatrix"), BAR("vmatrix"), DOUBLE_BAR("Vmatrix"),
            /** A brace on the left only: a system of equations, or a definition by cases. */
            CASES("cases"),
        }
        init { require(rows.isNotEmpty() && rows[0].isNotEmpty() && rows.all { it.size == rows[0].size } && (bar == null || bar in 1 until rows[0].size)) { "not a rectangle" } }
    }

    /** `x = 1`, `a < b <= c`. [first] is null in a line that goes on from the one above: `= 7`. */
    data class Relation(val first: MathExpr?, val links: List<Link>) : MathExpr() {
        data class Link(val sign: Sign, val body: MathExpr)
        enum class Sign(val latex: String) {
            EQUAL("="), NOT_EQUAL("\\ne"), LESS("<"), GREATER(">"), AT_MOST("\\le"), AT_LEAST("\\ge"),
            ABOUT("\\approx"), SIMILAR("\\sim"), IDENTICAL("\\equiv"), CONGRUENT("\\cong"), PROPORTIONAL("\\propto"),
            TO("\\to"), MAPS_TO("\\mapsto"), IN("\\in"), NOT_IN("\\notin"), SUBSET("\\subset"), SUBSET_OR_EQUAL("\\subseteq"),
            PERPENDICULAR("\\perp"), PARALLEL("\\parallel"), DIVIDES("\\mid"),
            FOLLOWS("\\Rightarrow"), EQUIVALENT("\\Leftrightarrow");

            /** Between whole statements rather than between values. */
            val joinsStatements: Boolean get() = this == FOLLOWS || this == EQUIVALENT
        }
        val joinsStatements: Boolean get() = links[0].sign.joinsStatements
        init { require(links.isNotEmpty() && links.all { it.sign.joinsStatements == links[0].sign.joinsStatements }) { "not a relation" } }
    }

    /** Several things with commas or semicolons between them: coordinates, two solutions. */
    data class Listing(val items: List<MathExpr>, val semicolons: Boolean = false) : MathExpr() {
        init { require(items.size > 1) { "one thing is not a list" } }
    }

    /** What this is directly made of, in the order it is written. */
    val parts: List<MathExpr>
        get() = when (this) {
            is Number, is Symbol, is Word, is Missing -> emptyList()
            is Fraction -> listOf(over, under)
            is Root -> listOfNotNull(degree, body)
            is Power -> listOf(base, exponent)
            is Subscript -> listOf(base, index)
            is Postfix -> listOf(body)
            is Accent -> listOf(body)
            is Group -> listOf(body)
            is Sum -> terms.map { it.body }
            is Product -> factors.map { it.body }
            is FunctionCall -> listOfNotNull(lower, power, argument)
            is Large -> listOfNotNull(lower, upper, body)
            is Integral -> listOfNotNull(lower, upper, body, variable) + more
            is Differential -> listOfNotNull(order, of)
            is Binomial -> listOf(over, under)
            is Matrix -> rows.flatten()
            is Relation -> listOfNotNull(first) + links.map { it.body }
            is Listing -> items
        }

    private companion object {
        val NUMBER = Regex("[0-9]+(\\.[0-9]+)?|\\.[0-9]+")
    }
}

/** The names LaTeX has for what can be written, as far as this app knows them. */
object MathSigns {
    val GREEK: Set<String> = ("alpha beta gamma delta epsilon varepsilon zeta eta theta vartheta iota kappa lambda mu nu xi pi varpi rho " +
        "varrho sigma varsigma tau upsilon phi varphi chi psi omega Gamma Delta Theta Lambda Xi Pi Sigma Upsilon Phi Psi Omega").split(' ').toSet()
    val SYMBOLS: Set<String> = GREEK + "infty emptyset hbar ell nabla forall exists dots cdots vdots ddots angle triangle neg Re Im".split(' ')

    /** Those LaTeX has a command for. */
    val LATEX_FUNCTIONS: Set<String> = ("sin cos tan cot sec csc sinh cosh tanh coth arcsin arccos arctan log ln lg exp det dim ker gcd " +
        "max min sup inf arg deg").split(' ').toSet()

    /** And how they are written elsewhere, Czech among them. */
    val FUNCTIONS: Set<String> = LATEX_FUNCTIONS + "tg cotg arctg arccotg sgn rank tr div grad rot argsinh argcosh argtanh".split(' ')
}
