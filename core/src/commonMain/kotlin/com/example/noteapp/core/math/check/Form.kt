package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import kotlin.math.E
import kotlin.math.PI
import kotlin.math.abs

/** What a [Form] is put together from. Two are the same when their [key]s are. */
internal sealed class Atom(val key: String) {
    class Letter(val name: String) : Atom(name)
    object Pi : Atom("π")
    /** `sin u`, and `|u|` as `abs`. */
    class Of(val name: String, val of: Form) : Atom("$name(${of.key})")
    /** `2^u`, and `e^u` where there is no [base]. */
    class Raised(val base: Form?, val up: Form) : Atom("(${base?.key ?: "e"})^(${up.key})")
    /** Something in brackets, or a number under a root. */
    class Whole(val of: Form) : Atom("[${of.key}]")

    override fun equals(other: Any?) = other is Atom && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = key

    fun has(x: String): Boolean = when (this) { is Letter -> name == x; Pi -> false; is Of -> of.has(x); is Raised -> up.has(x) || base?.has(x) == true; is Whole -> of.has(x) }
}

/** A number times powers of [of]. */
internal class Term(val by: Rational, val of: Map<Atom, Rational>) {
    val key: String by lazy { of.entries.map { (atom, up) -> "${atom.key}^$up" }.sorted().joinToString("*") }
    fun has(x: String) = of.keys.any { it.has(x) }
    fun form() = Form.of(listOf(this))
}

/**
 * A sum of products in which what is the same looks the same, so that it can be put together, derived and integrated.
 * It knows no more than what is needed to write a result down as one would by hand: that it is right, the checker sees to.
 */
internal class Form private constructor(val terms: List<Term>) {
    val key: String by lazy { terms.map { "${it.by}*${it.key}" }.sorted().joinToString("+") }
    val isZero get() = terms.isEmpty()
    fun has(x: String) = terms.any { it.has(x) }
    override fun equals(other: Any?) = other is Form && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = key

    /** Its value, when there is nothing in it but a fraction. */
    val number: Rational? get() = if (isZero) Rational.ZERO else terms.singleOrNull()?.takeIf { it.of.isEmpty() }?.by

    operator fun plus(other: Form) = of(terms + other.terms)
    operator fun unaryMinus() = this * Rational.of(-1)
    operator fun minus(other: Form) = this + -other
    operator fun times(by: Rational) = of(terms.map { Term(it.by * by, it.of) })
    operator fun times(other: Form): Form {
        if (terms.size * other.terms.size > MOST) throw Unclear()
        return sum(terms.flatMap { a -> other.terms.map { b -> product(a, b) } })
    }
    operator fun div(other: Form): Form {
        // Straight away, so that a bracket meets the same one before it is multiplied out.
        val under = other.terms.singleOrNull() ?: return this * other.power(Rational.of(-1))
        val turned = Term(under.by.inverse(), under.of.mapValues { -it.value })
        return sum(terms.map { product(it, turned) })
    }

    fun power(up: Rational): Form {
        if (up.isZero) return if (isZero) throw Unclear() else ONE
        if (up == Rational.ONE) return this
        if (isZero) return if (up.sign > 0) this else throw OutOfReach()
        val term = terms.singleOrNull()
        if (term == null) {
            if (up.isWhole) parted().let { (above, below) -> if (below != ONE) return above.power(up) * below.power(-up) }
            // `1 / (2x - 4)` is half of `1 / (x - 2)`.
            val content = if (up.isWhole) terms.map { it.by }.reduce { a, b -> Rational.of(Rational.common(a.over, b.over), a.under / Rational.common(a.under, b.under) * b.under) }.let { size -> if (terms[0].by.sign < 0) -size else size } else Rational.ONE
            return of(listOf(Term(raised(content, up).number!!, mapOf(Atom.Whole(this * content.inverse()) to up))))
        }
        // The root of -x: it is there where x is negative.
        if (term.by.sign < 0 && !up.isWhole && term.of.isNotEmpty()) return raised(-term.by, up) * of(listOf(Term(Rational.ONE, mapOf(Atom.Whole(this * (-term.by).inverse()) to up))))
        var all = raised(term.by, up)
        for ((atom, power) in term.of) {
            val now = power * up
            all *= when {
                atom is Atom.Raised -> raised(atom.base, atom.up * now)
                // The root of a square is not negative.
                power.isWhole && power.over % 2 == 0L && up.under % 2 == 0L && !(now.isWhole && now.over % 2 == 0L) && atom !is Atom.Pi -> function("abs", atom.form()).power(now)
                else -> single(atom, now)
            }
        }
        return all
    }

    fun slope(x: String): Form = sum(terms.flatMap { term ->
        term.of.entries.filter { it.key.has(x) }.map { (atom, up) -> Term(term.by * up, term.of - atom).form() * single(atom, up - Rational.ONE) * slope(atom, x) }
    })

    private fun slope(atom: Atom, x: String): Form = when (atom) {
        is Atom.Letter -> ONE
        Atom.Pi -> ZERO
        is Atom.Whole -> atom.of.slope(x)
        is Atom.Raised -> {
            val itself = atom.form()
            val inBase = atom.base?.takeIf { it.has(x) }
            itself * atom.up.slope(x) * (atom.base?.let { function("ln", it) } ?: ONE) + if (inBase == null) ZERO else itself * atom.up * inBase.slope(x) / inBase
        }
        is Atom.Of -> {
            val u = atom.of
            fun one(name: String, up: Int = 1) = function(name, u).power(Rational.of(up.toLong()))
            fun under(of: Form) = of.power(Rational.of(-1, 2))
            u.slope(x) * when (atom.name) {
                "sin" -> one("cos")
                "cos" -> -one("sin")
                "tan", "tg" -> one("cos", -2)
                "cot", "cotg" -> -one("sin", -2)
                "sinh" -> one("cosh")
                "cosh" -> one("sinh")
                "tanh" -> one("cosh", -2)
                "coth" -> -one("sinh", -2)
                "ln" -> u.power(Rational.of(-1))
                "abs" -> u / one("abs")
                "arcsin" -> under(ONE - u * u)
                "arccos" -> -under(ONE - u * u)
                "arctan", "arctg" -> (ONE + u * u).power(Rational.of(-1))
                "arccot", "arccotg" -> -(ONE + u * u).power(Rational.of(-1))
                else -> throw Unclear()
            }
        }
    }

    /** With [what] in the place of the letter [x]. */
    fun with(x: String, what: Form): Form = changed { atom -> if (atom is Atom.Letter && atom.name == x) what else null }

    /** With other things for some atoms. Null from [change] looks further inside. */
    fun changed(change: (Atom) -> Form?): Form = sum(terms.map { term ->
        term.of.entries.fold(number(term.by)) { all, (atom, up) ->
            all * (change(atom) ?: when (atom) {
                is Atom.Letter, Atom.Pi -> atom.form()
                is Atom.Of -> function(atom.name, atom.of.changed(change))
                is Atom.Raised -> raised(atom.base?.changed(change), atom.up.changed(change))
                is Atom.Whole -> atom.of.changed(change)
            }).power(up)
        }
    })

    /** Brackets with a small whole power multiplied out. */
    fun expanded(): Form = sum(terms.map { term ->
        term.of.entries.fold(number(term.by)) { all, (atom, up) ->
            if (atom is Atom.Whole && up.isWhole && up.over in 2..8) (1..up.over).fold(all) { made, _ -> made * atom.of } else all * single(atom, up)
        }
    })

    /** As a polynomial of [x], if it is one. */
    fun polynomial(x: String): Polynomial? {
        val all = expanded()
        val coefficients = HashMap<Int, Rational>()
        for (term in all.terms) {
            if (term.of.keys.any { it !is Atom.Letter || it.name != x }) return null
            val up = term.of.values.singleOrNull() ?: Rational.ZERO
            if (!up.isWhole || up.over !in 0..60) return null
            coefficients[up.over.toInt()] = term.by
        }
        return Polynomial(List((coefficients.keys.maxOrNull() ?: -1) + 1) { coefficients[it] ?: Rational.ZERO })
    }

    /** What stands above and what below the line, once it is all one fraction. */
    fun parted(): Pair<Form, Form> {
        val under = LinkedHashMap<Atom, Rational>()
        for (term in terms) for ((atom, up) in term.of) if (up.sign < 0 && atom !is Atom.Raised) under[atom] = minOf(under[atom] ?: up, up)
        val below = of(listOf(Term(Rational.ONE, under.mapValues { -it.value })))
        return sum(terms.map { it.form() * below }) to below
    }

    // -------------------------------------------------------------------------- writing

    fun written(): MathExpr {
        if (isZero) return MathExpr.Number("0")
        // What all of them are divided by goes under all of them.
        val shared = terms.first().of.keys.filter { atom -> atom !is Atom.Raised && terms.size > 1 && terms.all { atom in it.of } && terms.any { it.of.getValue(atom).sign < 0 } && (atom is Atom.Whole || terms.all { it.of.getValue(atom).sign < 0 }) }
        if (shared.isNotEmpty()) {
            val below = shared.associateWith { atom -> terms.minOf { it.of.getValue(atom) } }
            val above = sum(terms.map { term -> below.entries.fold(Term(term.by, term.of - below.keys).form()) { all, (atom, up) -> all * single(atom, term.of.getValue(atom) - up) } })
            if (above.terms.size == 1) return above.terms[0].let { left -> below.entries.fold(left.form()) { all, (atom, up) -> all * single(atom, up) } }.written()
            // A number under the terms goes down as well.
            val under = above.terms.fold(1L) { all, it -> Rational.product(all / Rational.common(all, it.by.under), it.by.under) }
            val down = of(listOf(Term(Rational.of(under), below.mapValues { -it.value })))
            return if (down.terms[0].of.values.any { it.sign < 0 }) MathExpr.Product(listOf(Factor(Times.NOTHING, below.entries.fold(ONE) { all, (atom, up) -> all * single(atom, up) }.written()), Factor(Times.NOTHING, bracketed(above.written()))))
            else MathExpr.Fraction((above * Rational.of(under)).written(), down.written())
        }
        val isPlain = terms.all { term -> term.of.keys.all { it is Atom.Letter } }
        val ordered = if (isPlain) terms.sortedByDescending { it.of.values.fold(Rational.ZERO, Rational::plus).toDouble() } else terms.withIndex().sortedBy { (i, it) -> if (it.of.isEmpty()) terms.size else i }.map { it.value }
        // `1 - x` rather than `-x + 1`, but `-x^2 + 1`.
        val first = if (ordered[0].by.sign < 0 && ordered.size == 2 && ordered[1].by.sign > 0) ordered.reversed() else ordered
        return Polynomial.sum(first.map { it.by.sign to written(it) })
    }

    private fun written(term: Term): MathExpr {
        val size = if (term.by.sign < 0) -term.by else term.by
        val ups = term.of.entries.sortedBy { (atom, _) -> rank(atom) }
        fun product(number: Long, of: List<MathExpr>): MathExpr {
            val all = (if (number == 1L && of.isNotEmpty()) emptyList() else listOf(MathExpr.Number("$number"))) + of
            if (all.size == 1) return if (of.size == 1 && of[0] is MathExpr.Group && (of[0] as MathExpr.Group).open == Bracket.ROUND) (of[0] as MathExpr.Group).body else all[0]
            // `2 2^x` would be read as something else.
            return MathExpr.Product(all.mapIndexed { i, it -> Factor(if (i > 0 && beginsWithNumber(it)) Times.DOT else Times.NOTHING, it) })
        }
        val over = product(size.over, ups.filter { it.value.sign > 0 }.map { written(it.key, it.value) })
        val below = ups.filter { it.value.sign < 0 }
        return if (below.isEmpty() && size.under == 1L) over else MathExpr.Fraction(over, product(size.under, below.map { written(it.key, -it.value) }))
    }

    private fun beginsWithNumber(expr: MathExpr): Boolean = expr is MathExpr.Number || expr is MathExpr.Power && beginsWithNumber(expr.base)

    private fun written(atom: Atom, up: Rational): MathExpr {
        if (atom is Atom.Of && atom.name != "abs") {
            val u = atom.of.written()
            val argument = if (isShort(u)) u else MathExpr.Group(Bracket.ROUND, u, Bracket.ROUND)
            if (up.isWhole) return MathExpr.FunctionCall(atom.name, argument, power = if (up == Rational.ONE) null else MathExpr.Number("${up.over}"))
            return raised(MathExpr.FunctionCall(atom.name, argument), up)
        }
        return raised(when (atom) {
            is Atom.Letter -> MathSolver.name(atom.name)
            Atom.Pi -> MathExpr.Symbol("pi")
            is Atom.Of -> MathExpr.Group(Bracket.BAR, atom.of.written(), Bracket.BAR)
            is Atom.Whole -> atom.of.written()
            is Atom.Raised -> {
                val base = atom.base?.written() ?: MathExpr.Symbol("e")
                return if (atom.up == ONE && up == Rational.ONE) base else MathExpr.Power(bracketed(base), (atom.up * up).written())
            }
        }, up)
    }

    private fun raised(base: MathExpr, up: Rational): MathExpr = when {
        up == Rational.ONE -> bracketed(base)
        up.over == 1L -> MathExpr.Root(base, if (up.under == 2L) null else MathExpr.Number("${up.under}"))
        else -> MathExpr.Power(if (base is MathExpr.FunctionCall) MathExpr.Group(Bracket.ROUND, base, Bracket.ROUND) else bracketed(base), up.written())
    }

    /** The function goes on as far as this, and needs no brackets to show it. */
    private fun isShort(expr: MathExpr): Boolean = when (expr) {
        is MathExpr.Number, is MathExpr.Symbol, is MathExpr.Fraction, is MathExpr.Root -> true
        is MathExpr.Subscript -> true
        is MathExpr.Group -> true
        is MathExpr.Power -> isShort(expr.base)
        is MathExpr.Product -> expr.factors.all { (it.body is MathExpr.Number || it.body is MathExpr.Symbol || it.body is MathExpr.Power && isShort(it.body)) && it.times == Times.NOTHING }
        else -> false
    }

    companion object {
        private const val MOST = 400
        val ZERO = Form(emptyList())
        val ONE = number(Rational.ONE)
        val PI_ = Atom.Pi.form()

        fun number(of: Rational): Form = if (of.isZero) ZERO else Form(listOf(Term(of, emptyMap())))
        fun number(of: Int): Form = number(Rational.of(of.toLong()))
        fun letter(name: String): Form = Atom.Letter(name).form()
        fun Atom.form() = Form(listOf(Term(Rational.ONE, mapOf(this to Rational.ONE))))
        fun sum(of: List<Form>) = of(of.flatMap { it.terms })

        /** Puts together what belongs together. */
        fun of(terms: List<Term>): Form {
            val all = LinkedHashMap<String, Term>()
            for (term in terms) all[term.key] = all[term.key]?.let { Term(it.by + term.by, it.of) } ?: term
            val left = all.values.filter { !it.by.isZero }.toMutableList()
            // sin^2 u + cos^2 u
            for (i in left.indices.reversed()) {
                val term = left.getOrNull(i) ?: continue
                val sine = term.of.entries.firstOrNull { (atom, up) -> atom is Atom.Of && atom.name == "sin" && up.isWhole && up.over >= 2 } ?: continue
                val rest = lowered(term, sine.key)
                val other = Atom.Of("cos", (sine.key as Atom.Of).of)
                val at = left.indexOfFirst { it !== term && it.by == term.by && (it.of[other]?.over ?: 0) >= 2 && lowered(it, other).key == rest.key }
                if (at >= 0) { left[at] = rest; left.removeAt(i); return of(left) }
            }
            return if (left.isEmpty()) ZERO else Form(left)
        }

        private fun lowered(term: Term, atom: Atom) = Term(term.by, (term.of + (atom to term.of.getValue(atom) - Rational.of(2))).filterValues { !it.isZero })

        private fun product(a: Term, b: Term): Form {
            val ups = LinkedHashMap(a.of)
            var more = ONE
            for ((atom, up) in b.of) {
                val same = if (atom is Atom.Raised) ups.keys.firstOrNull { it is Atom.Raised && it.base == atom.base } else null
                if (same != null) { val other = ups.remove(same)!!; more *= raised((atom as Atom.Raised).base, (same as Atom.Raised).up * other + atom.up * up) } else if (atom is Atom.Raised && up != Rational.ONE) more *= raised(atom.base, atom.up * up) else ups[atom] = (ups[atom] ?: Rational.ZERO) + up
            }
            // A bracket that is there once is multiplied out, a root of a number that is there twice is a number.
            var all = Form(listOf(Term(a.by * b.by, ups.filterValues { !it.isZero }.filter { (atom, up) -> !isDue(atom, up) })))
            for ((atom, up) in ups) if (!up.isZero && isDue(atom, up)) all *= (atom as Atom.Whole).of.let { if (up == Rational.ONE) it else it.power(up) }
            return if (more == ONE) all else all * more
        }

        private fun isDue(atom: Atom, up: Rational) = atom is Atom.Whole && (up == Rational.ONE || atom.of.number != null && !(up.sign > 0 && up < Rational.ONE))

        private fun single(atom: Atom, up: Rational): Form = when {
            up.isZero -> ONE
            atom is Atom.Raised -> raised(atom.base, atom.up * up)
            isDue(atom, up) -> (atom as Atom.Whole).of.power(up)
            else -> Form(listOf(Term(Rational.ONE, mapOf(atom to up))))
        }

        /** A fraction to a power: `8^(1/2) = 2 sqrt 2`. */
        private fun raised(base: Rational, up: Rational): Form {
            if (up.isWhole) return if (abs(up.over) > 200) throw TooLarge() else number(if (up.over >= 0) base.power(up.over.toInt()) else base.inverse().power(-up.over.toInt()))
            if (base == Rational.ONE) return ONE
            if (up.under > 20) throw Unclear()
            val degree = up.under.toInt()
            if (base.sign < 0) return if (degree % 2 == 0) throw OutOfReach() else raised(-base, up) * Rational.of(if (up.over % 2 == 0L) 1 else -1)
            // As a whole number and a power between 0 and 1: `2^(-1/2) = 2^(1/2) / 2`.
            val whole = floor(up)
            val part = up - Rational.of(whole)
            var inside = Rational.product(base.over, Rational.of(base.under).power(degree - 1).over)
            var outside = 1L
            var i = 2L
            while (i < 1000) { val size = Rational.of(i).power(degree).over; if (size > inside) break; if (inside % size == 0L) { inside /= size; outside *= i } else i++ }
            val root = Rational.of(outside, base.under).let { if (part.over == 1L) number(it) else number(it.power(part.over.toInt())) }
            val left = if (inside == 1L) ONE else Rational.of(inside).power(part.over.toInt()).let { size -> if (part.over == 1L) Form(listOf(Term(Rational.ONE, mapOf(Atom.Whole(number(size)) to part)))) else Form(listOf(Term(Rational.ONE, mapOf(Atom.Whole(number(Rational.of(inside))) to part)))) }
            return raised(base, Rational.of(whole)) * root * left
        }

        private fun floor(of: Rational) = if (of.over >= 0) of.over / of.under else -((-of.over + of.under - 1) / of.under)

        fun raised(base: Form?, up: Form): Form {
            if (up.isZero) return ONE
            if (base != null) up.number?.let { return base.power(it) }
            if (base == ONE) return ONE
            // e^(ln u)
            if (base == null) up.terms.singleOrNull()?.takeIf { it.of.size == 1 }?.let { term -> (term.of.keys.single() as? Atom.Of)?.takeIf { it.name == "ln" && term.of.values.single() == Rational.ONE }?.let { return it.of.power(term.by) } }
            return Form(listOf(Term(Rational.ONE, mapOf(Atom.Raised(base, up) to Rational.ONE))))
        }

        /** With the values everyone knows: `sin(pi/6) = 1/2`. */
        fun function(name: String, u: Form): Form {
            val number = u.number
            fun itself(of: Form) = Atom.Of(name, of).form()
            val isTurned = u.terms.isNotEmpty() && u.terms.all { it.by.sign < 0 }
            when (name) {
                "abs" -> return if (number != null) number(if (number.sign < 0) -number else number) else if (isTurned) itself(-u) else if (isPositive(u)) u else itself(u)
                "ln" -> {
                    if (number != null) return if (number.sign <= 0) throw OutOfReach() else if (number == Rational.ONE) ZERO else if (number < Rational.ONE) -function("ln", number(number.inverse())) else itself(u)
                    val raised = u.terms.singleOrNull()?.takeIf { it.by == Rational.ONE && it.of.size == 1 }?.of?.entries?.single()
                    if (raised != null && raised.key.let { it is Atom.Raised && it.base == null }) return (raised.key as Atom.Raised).up * raised.value
                    // ln(sqrt 2 / 2)
                    u.terms.singleOrNull()?.takeIf { term -> term.by.sign > 0 && term.of.keys.all { it is Atom.Whole && it.of.number != null } }?.let { term ->
                        return term.of.entries.fold(function("ln", number(term.by))) { all, (atom, up) -> all + function("ln", (atom as Atom.Whole).of) * up }
                    }
                    return itself(u)
                }
                "sin", "cos", "tan", "tg", "cot", "cotg" -> {
                    turn(u)?.let { turn -> atTurn(name, turn)?.let { return it } }
                    return if (!isTurned) itself(u) else if (name == "cos") itself(-u) else -itself(-u)
                }
                "arctan", "arctg", "arcsin", "sinh", "tanh" -> {
                    if (u.isZero) return ZERO
                    if (isTurned) return -function(name, -u)
                    if (name.startsWith("arc")) for (twelfth in 1..(if (name == "arcsin") 6 else 5)) if (atTurn(if (name == "arcsin") "sin" else "tan", Rational.of(twelfth.toLong(), 12)) == u) return PI_ * Rational.of(twelfth.toLong(), 12)
                }
                "arccos" -> return PI_ * Rational.of(1, 2) - function("arcsin", u).also { if (it == Atom.Of("arcsin", u).form()) return itself(u) }
                "cosh" -> return if (u.isZero) ONE else itself(if (isTurned) -u else u)
            }
            return itself(u)
        }

        /** Whatever its letters are. */
        private fun isPositive(of: Form): Boolean = of.terms.all { term -> term.by.sign > 0 && term.of.all { (atom, up) -> up.isWhole && up.over % 2 == 0L || when (atom) { is Atom.Raised -> atom.base == null || isPositive(atom.base); Atom.Pi -> true; is Atom.Of -> atom.name == "abs"; is Atom.Whole -> isPositive(atom.of); else -> false } } }

        /** As a part of pi. */
        private fun turn(u: Form): Rational? = if (u.isZero) Rational.ZERO else u.terms.singleOrNull()?.takeIf { it.of.size == 1 && it.of[Atom.Pi] == Rational.ONE }?.by

        private fun atTurn(name: String, turn: Rational): Form? {
            val twelfths = (turn * Rational.of(12)).takeIf { it.isWhole }?.over ?: return null
            fun sine(at: Long): Form? = when (val i = ((at % 24) + 24) % 24) {
                in 13L..23L -> sine(i - 12)?.unaryMinus()
                in 7L..12L -> sine(12 - i)
                0L -> ZERO
                2L -> number(Rational.of(1, 2))
                3L -> number(2).power(Rational.of(1, 2)) * Rational.of(1, 2)
                4L -> number(3).power(Rational.of(1, 2)) * Rational.of(1, 2)
                6L -> ONE
                else -> null
            }
            val (sine, cosine) = (sine(twelfths) ?: return null) to (sine(twelfths + 6) ?: return null)
            return when (name) { "sin" -> sine; "cos" -> cosine; "tan", "tg" -> if (cosine.isZero) throw OutOfReach() else sine / cosine; else -> if (sine.isZero) throw OutOfReach() else cosine / sine }
        }

        fun of(calc: Calc): Form = when (calc) {
            is Calc.Num -> number(calc.value)
            is Calc.Var -> if (calc.call != null) throw Unclear() else letter(calc.name)
            is Calc.Fixed -> when (calc.value) { PI -> PI_; E -> raised(null, ONE); PI / 180 -> PI_ * Rational.of(1, 180); else -> throw Unclear() }
            is Calc.Add -> sum(calc.terms.map(::of))
            is Calc.Mul -> of(calc.a) * of(calc.b)
            is Calc.Div -> {
                val (a, b) = (calc.a to calc.b)
                // log_2 x
                if (a is Calc.Fn && b is Calc.Fn && a.name == "ln") of(a) / (if (b.name == "ln") of(b) else function("ln", of(b.a))) else of(a) / of(b)
            }
            is Calc.Pow -> raised(of(calc.a).let { if (it.key == E_KEY) null else it }, of(calc.b))
            is Calc.Root -> of(calc.a).power(Rational.of(1, calc.degree.toLong()))
            is Calc.Fn -> function(calc.name ?: throw Unclear(), of(calc.a))
            is Calc.Derived -> of(calc.of).slope(calc.by)
            else -> throw Unclear()
        }
        private val E_KEY by lazy { raised(null, ONE).key }

        private fun rank(atom: Atom) = when (atom) { Atom.Pi -> 0; is Atom.Letter -> 1; is Atom.Raised -> if (atom.up.number != null) 1 else 3; is Atom.Whole -> if (atom.of.number != null) 0 else 2; is Atom.Of -> if (atom.name == "abs") 2 else 4 }
        fun bracketed(expr: MathExpr): MathExpr = when (expr) {
            is MathExpr.Sum, is MathExpr.Fraction, is MathExpr.Product -> MathExpr.Group(Bracket.ROUND, expr, Bracket.ROUND)
            is MathExpr.Power, is MathExpr.Root -> expr
            else -> expr
        }
    }
}
