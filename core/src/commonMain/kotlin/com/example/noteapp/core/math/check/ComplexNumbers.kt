package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.*

/** `re + im i` */
internal class Complex(val re: Double, val im: Double) {
    operator fun plus(o: Complex) = Complex(re + o.re, im + o.im)
    operator fun minus(o: Complex) = Complex(re - o.re, im - o.im)
    /** [square] is what `i * i` is: -1, but for somebody who thinks it is 1. */
    fun times(o: Complex, square: Int = -1) = Complex(re * o.re + square * im * o.im, re * o.im + im * o.re)
    operator fun div(o: Complex): Complex { val size = o.re * o.re + o.im * o.im; return Complex((re * o.re + im * o.im) / size, (im * o.re - re * o.im) / size) }
    val size: Double get() = hypot(re, im)
    val angle: Double get() = atan2(im, re)
    val isThere: Boolean get() = re.isFinite() && im.isFinite()
    val isReal: Boolean get() = abs(im) <= 1e-12 * max(1.0, abs(re))
    fun exp() = exp(re).let { Complex(it * cos(im), it * sin(im)) }

    /** With whole numbers or simple fractions, or a root of one, where it is that. */
    fun written(): MathExpr? {
        fun part(of: Double, letter: MathExpr?): Pair<Int, MathExpr>? = if (abs(of) < 1e-9) null else {
            val exact = (1L..60L).firstNotNullOfOrNull { under -> (of * under).let { over -> over.roundToLong().takeIf { abs(over - it) < 1e-9 * under * max(1.0, abs(of)) && abs(it) < 1_000_000 }?.let { Rational.of(it, under) } } } ?: return null
            exact.sign to Polynomial.times(if (exact.sign < 0) -exact else exact, letter)
        }
        if (!isThere) return null
        val (a, b) = part(re, null) to part(im, ComplexMeaning.I)
        if (a == null && abs(re) >= 1e-9 || b == null && abs(im) >= 1e-9) return null
        return Polynomial.sum(listOfNotNull(a, b))
    }

    companion object {
        val ZERO = Complex(0.0, 0.0)
        val ONE = Complex(1.0, 0.0)
    }
}

/** From what is written to a complex number, with one for each letter. Throws [Unclear] rather than guess. */
internal class ComplexMeaning(private val isUnitKnown: Boolean, private val square: Int = -1) {
    fun of(expr: MathExpr, at: Map<String, Complex>): Complex = when (expr) {
        is MathExpr.Number -> Complex(expr.digits.toDouble(), 0.0)
        is MathExpr.Symbol -> when (expr.name) {
            "i" -> Complex(0.0, 1.0)
            "pi" -> Complex(PI, 0.0)
            "e" -> Complex(E, 0.0)
            else -> at[MathPrinter.latex(expr)] ?: throw Unclear()
        }
        is MathExpr.Subscript -> at[MathPrinter.latex(expr)] ?: throw Unclear()
        is MathExpr.Accent -> if (expr.kind == MathExpr.Accent.Kind.BAR || expr.kind == MathExpr.Accent.Kind.OVERLINE) of(expr.body, at).let { Complex(it.re, -it.im) } else throw Unclear()
        is MathExpr.Group -> of(expr.body, at).let { inside ->
            if (expr.open != expr.close) throw Unclear()
            when (expr.open) { Bracket.ROUND, Bracket.SQUARE, Bracket.CURLY -> inside; Bracket.BAR -> Complex(inside.size, 0.0); else -> throw Unclear() }
        }
        is MathExpr.Fraction -> of(expr.over, at) / of(expr.under, at)
        is MathExpr.Root -> {
            val degree = expr.degree?.let { (it as? MathExpr.Number)?.digits?.toIntOrNull()?.takeIf { n -> n in 2..20 } ?: throw Unclear() } ?: 2
            root(of(expr.body, at), degree)
        }
        is MathExpr.Power -> power(of(expr.base, at), of(expr.exponent, at), expr.base == MathExpr.Symbol("e"))
        is Postfix -> when (expr.sign) {
            Postfix.Sign.DEGREE -> of(expr.body, at).let { Complex(it.re * PI / 180, it.im * PI / 180) }
            else -> throw Unclear()
        }
        is Sum -> expr.terms.fold(Complex.ZERO) { all, term -> of(term.body, at).let { when (term.sign) { null, Sum.Sign.PLUS -> all + it; Sum.Sign.MINUS -> all - it; else -> throw Unclear() } } }
        is MathExpr.Product -> product(expr, at)
        is MathExpr.FunctionCall -> function(expr, at)
        else -> throw Unclear()
    }

    private fun root(of: Complex, degree: Int): Complex = if (of.isReal && (of.re >= 0 || degree % 2 == 1)) Complex(of.re.sign * abs(of.re).pow(1.0 / degree), 0.0) else of.size.pow(1.0 / degree).let { Complex(it * cos(of.angle / degree), it * sin(of.angle / degree)) }

    private fun power(base: Complex, up: Complex, isExponential: Boolean): Complex {
        if (isExponential) return up.exp()
        if (!up.isReal) return if (base.isReal && base.re > 0) ln(base.re).let { Complex(up.re * it, up.im * it).exp() } else throw Unclear()
        val whole = up.re.roundToInt()
        if (abs(up.re - whole) < 1e-12 && abs(whole) <= 200) {
            val all = (1..abs(whole)).fold(Complex.ONE) { all, _ -> all.times(base, square) }
            return if (whole < 0) Complex.ONE / all else all
        }
        return if (base.isReal && base.re > 0) Complex(base.re.pow(up.re), 0.0) else throw Unclear()
    }

    private fun product(expr: MathExpr.Product, at: Map<String, Complex>): Complex {
        var all: Complex? = null
        var divided = false
        var i = 0
        while (i < expr.factors.size) {
            val (times, body) = expr.factors[i]
            val next = expr.factors.getOrNull(i + 1)?.takeIf { it.times == Times.NOTHING }?.body
            val divides = times == Times.DIVIDED || times == Times.COLON || times == Times.SLASH
            val value = if (body is MathExpr.Symbol && (body.name == "Re" || body.name == "Im")) {
                i++
                of(next ?: throw Unclear(), at).let { Complex(if (body.name == "Re") it.re else it.im, 0.0) }
            } else {
                if (times == Times.NOTHING && divided || divides && next != null || body is MathExpr.Number && times == Times.NOTHING && i > 0) throw Unclear()
                of(body, at)
            }
            all = all?.let { if (divides) it / value else it.times(value, square) } ?: value
            divided = divided || divides
            i++
        }
        return all!!
    }

    private fun function(expr: MathExpr.FunctionCall, at: Map<String, Complex>): Complex {
        val argument = expr.argument ?: throw Unclear()
        val x = of(argument, at)
        if (expr.lower != null) throw Unclear()
        val isAngled = expr.name in setOf("sin", "cos", "tan", "tg", "cot", "cotg")
        // Of 30 degrees to most who write it, and not to the rest.
        if (isAngled && !isUnitKnown && x.isReal && x.re != 0.0 && !argument.has { it is MathExpr.Symbol || it is MathExpr.Subscript || it is Postfix }) throw Unclear()
        fun real(of: Double) = if (x.isReal) Complex(of, 0.0) else throw Unclear()
        val value = when (expr.name) {
            "exp" -> x.exp()
            "arg" -> Complex(x.angle, 0.0)
            "sin" -> Complex(sin(x.re) * cosh(x.im), cos(x.re) * sinh(x.im)); "cos" -> Complex(cos(x.re) * cosh(x.im), -sin(x.re) * sinh(x.im))
            "sinh" -> Complex(sinh(x.re) * cos(x.im), cosh(x.re) * sin(x.im)); "cosh" -> Complex(cosh(x.re) * cos(x.im), sinh(x.re) * sin(x.im))
            "tan", "tg" -> real(tan(x.re)); "cot", "cotg" -> real(1 / tan(x.re))
            "arctan", "arctg" -> real(atan(x.re)); "arcsin" -> real(asin(x.re)); "arccos" -> real(acos(x.re)); "ln" -> if (x.size == 0.0) throw Unclear() else Complex(ln(x.size), x.angle)
            else -> throw Unclear()
        }
        return expr.power?.let { power(value, of(it, at), false) } ?: value
    }

    companion object {
        val I = MathExpr.Symbol("i")

        /** Whether `i` stands for the number whose square is -1: not in `i = 5 A`, not where it counts through a sum, not below a letter. */
        fun isAbout(lines: List<MathExpr>): Boolean = lines.none(::namesI) && (lines.any(::uses) || ComplexSets.isAbout(lines)) && lines.none { StatisticsMeaning.repeated(it) != null }
        private fun namesI(line: MathExpr): Boolean = line is MathExpr.Relation && (line.first == I || line.first is MathExpr.Product && (line.first as MathExpr.Product).factors.let { it[0].body == I && it[1].body is MathExpr.Group }) || line is MathExpr.Listing && line.items.any(::namesI)
        private fun uses(expr: MathExpr): Boolean = expr == I || expr !is MathExpr.Subscript && expr !is MathExpr.Large && expr !is MathExpr.Matrix && expr !is MathExpr.Integral && expr !is MathExpr.Differential && expr.parts.any(::uses)

        /** `a +- b` is two. */
        fun choices(expr: MathExpr): List<MathExpr> {
            if (!expr.has { it is Sum && it.terms.any(::isDouble) }) return listOf(expr)
            fun with(isPlus: Boolean, of: MathExpr): MathExpr = of.rebuilt { with(isPlus, it) }.let { made ->
                if (made !is Sum || made.terms.none(::isDouble)) made else made.terms.map { term -> if (isDouble(term)) Sum.Term(if ((term.sign == Sum.Sign.PLUS_MINUS) == isPlus) Sum.Sign.PLUS else Sum.Sign.MINUS, term.body) else term }.let { terms ->
                    if (terms.size == 1 && terms[0].sign == Sum.Sign.PLUS) terms[0].body else Sum(terms)
                }
            }
            return listOf(with(true, expr), with(false, expr))
        }
        private fun isDouble(term: Sum.Term) = term.sign == Sum.Sign.PLUS_MINUS || term.sign == Sum.Sign.MINUS_PLUS
    }
}

/** Goes through a working with complex numbers. A letter that was given a number has it from there on. */
internal class ComplexWorking(isUnitKnown: Boolean) {
    private val functions = ComplexFunctions()
    /** Where z may be, as it was given. */
    private var points: ComplexSets.Points? = null
    private val meaning = ComplexMeaning(isUnitKnown)
    /** For somebody who takes `i^2` for 1. */
    private val mistaken = ComplexMeaning(isUnitKnown, square = 1)

    private class Known(val value: Complex, val isGiven: Boolean)
    private class Equation(val at: Int, val name: String, val left: MathExpr, val right: MathExpr, /** From the one without the letter up. Null where it is no polynomial. */ val polynomial: List<Complex>?) {
        val roots: List<Complex>? = polynomial?.let(::rootsOf)
        /** Those written one by one so far. */
        val found = ArrayList<Complex>()
    }

    private val known = HashMap<String, Known>()
    private var equation: Equation? = null
    private var thread: Triple<Int, MathExpr, Map<String, Complex>>? = null

    private fun key(of: MathExpr?): String? = when (of) { is MathExpr.Symbol -> if (of.name in setOf("i", "e", "pi", "infty", "Re", "Im")) null else MathPrinter.latex(of); is MathExpr.Subscript -> MathPrinter.latex(of); else -> null }
    private fun letters(of: MathExpr): Set<String> = key(of)?.let(::setOf) ?: if (of is MathExpr.Subscript) emptySet() else of.parts.flatMapTo(LinkedHashSet(), ::letters)
    private fun unknown(of: MathExpr) = letters(of) - known.keys

    /** Real numbers for real letters, which is what `x + iy` means. */
    private fun samples(names: Set<String>): List<Map<String, Complex>> {
        val fixed = known.mapValues { it.value.value }
        return if (names.isEmpty()) listOf(fixed) else (0 until 4).map { round -> fixed + names.withIndex().associate { (i, name) ->
            name to Complex(TRIED[(round * 3 + i) % TRIED.size], if (name[0] in "zwu") TRIED[(round * 5 + i + 2) % TRIED.size] else 0.0)
        } }
    }

    fun next(at: Int, whole: MathExpr): LineCheck {
        if (functions.define(whole)) return LineCheck(Verdict.START)
        val line = functions.put(whole)
        points?.let { points -> points.checked(line, meaning)?.let { return LineCheck(if (it) Verdict.RIGHT else Verdict.WRONG, above = points.at) } }
        // Of a z that was given a number it only says something.
        if ("z" !in known) ComplexSets.of(line, at, meaning)?.let { points = it; thread = null; return LineCheck(Verdict.START) }
        return one(at, line)
    }

    private fun one(at: Int, line: MathExpr): LineCheck = when {
        line is MathExpr.Relation -> relation(at, line)
        line is MathExpr.Listing && line.items.all { it is MathExpr.Relation } -> several(at, line.items.map { it as MathExpr.Relation })
        line is MathExpr.Listing -> throw Unclear()
        else -> {
            val before = thread
            val names = unknown(line)
            samples(names).forEach { meaning.of(line, it) }
            thread = Triple(at, line, emptyMap())
            if (before == null || unknown(before.second) != names) LineCheck(Verdict.START) else claim(before.second, line, before.second, null)?.at(before.first) ?: LineCheck(Verdict.RIGHT, above = before.first)
        }
    }

    private fun LineCheck.at(above: Int) = LineCheck(verdict, slip, part, above, partAbove, solutions, instead)

    /** `z_1 = 1 + i, z_2 = 1 - i`, or numbers for several letters. */
    private fun several(at: Int, all: List<MathExpr.Relation>): LineCheck {
        val now = equation
        if (now == null || all.any { base(it.first) != now.name }) return all.map { relation(at, it) }.let { checks -> checks.firstOrNull { it.verdict != Verdict.RIGHT && it.verdict != Verdict.START } ?: checks.last() }
        return solutions(now, all.flatMap { values(it, now.name) ?: throw Unclear() }, isWhole = true)
    }

    private fun base(of: MathExpr?): String? = if (of is MathExpr.Subscript) key(of.base) else key(of)

    /** What a line says [name] is, `+-` being two. Null when it says something else. */
    private fun values(line: MathExpr.Relation, name: String): List<Pair<MathExpr, Complex>>? {
        if (base(line.first) != name || line.links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) return null
        val last = line.links.last().body
        if (unknown(last).isNotEmpty()) return null
        return ComplexMeaning.choices(last).map { it to meaning.of(it, samples(emptySet())[0]) }
    }

    private fun relation(at: Int, line: MathExpr.Relation): LineCheck {
        if (line.links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) throw Unclear()
        val before = thread
        thread = null
        val first = line.first
        if (first == null) {
            val from = before ?: throw Unclear()
            thread = Triple(at, line.links.last().body, emptyMap())
            return (chain(from.second, line) ?: LineCheck(Verdict.RIGHT)).at(from.first)
        }
        val now = equation
        if (now != null && base(first) == now.name) values(line, now.name)?.let { found ->
            // One side after the other has to be the same: `z = (-2 +- sqrt(-16)) / 2 = -1 +- 2i`.
            val sides = line.links.map { ComplexMeaning.choices(it.body) }
            for ((i, pair) in sides.zipWithNext().withIndex()) {
                val (a, b) = pair
                if (a.size != b.size) throw Unclear()
                val straight = a.indices.firstNotNullOfOrNull { claim(a[it], b[it], line.links[i].body, null) }
                if (straight != null && (a.size == 1 || claim(a[0], b[1], null, null) != null || claim(a[1], b[0], null, null) != null)) return if (a.size == 1) shown(straight, line, i + 1) else LineCheck(Verdict.WRONG, straight.slip, line.links[i + 1].body)
            }
            return solutions(now, found, isWhole = first !is MathExpr.Subscript || found.size > 1)
        }
        if (now != null && base(first) == now.name) counted(now, line)?.let { return it }
        val key = key(first)
        val sides = listOf(first) + line.links.map { it.body }
        val names = sides.flatMapTo(LinkedHashSet(), ::unknown)
        if (sides.any { ComplexMeaning.choices(it).size > 1 }) throw Unclear()
        if (key != null && names.all { it == key || it !in letters(first) } && key !in line.links.flatMap { letters(it.body) }) return named(at, key, line, names - key)
        if (names.isEmpty() || line.links.size > 1) {
            thread = Triple(at, line.links.last().body, emptyMap())
            return chain(first, MathExpr.Relation(null, line.links))?.let { shown(it, line, null) } ?: LineCheck(Verdict.RIGHT)
        }
        if (claim(first, line.links[0].body, null, null) == null) return LineCheck(Verdict.RIGHT)
        return equation(at, line, names.singleOrNull() ?: throw Unclear())
    }

    /** `z_k = 2 (cos(30° + k 120°) + i sin(30° + k 120°))`, `z = ln 2 + 2k pi i`: so for each whole k. */
    private fun counted(now: Equation, line: MathExpr.Relation): LineCheck? {
        val body = line.links.singleOrNull()?.body ?: return null
        val letter = unknown(body).singleOrNull()?.takeIf { it in setOf("k", "n", "m") } ?: return null
        val fixed = samples(emptySet())[0]
        val values = (0 until (now.roots?.size ?: 4)).map { k -> meaning.of(body, fixed + (letter to Complex(k.toDouble(), 0.0))) }
        fun isOne(value: Complex) = now.roots?.any { isNear(it, value, 1.42 * slack(body, null) * max(1.0, value.size)) } ?: (fixed + (now.name to value)).let { at -> (meaning.of(now.left, at) - meaning.of(now.right, at)).size <= 1e-7 * max(1.0, meaning.of(now.left, at).size) + 20 * slack(body, line.links[0].sign.takeIf { it == Sign.ABOUT }) }
        if (!values.all(::isOne)) return LineCheck(Verdict.WRONG, part = body, above = now.at)
        val isAll = now.roots?.all { root -> values.any { isNear(it, root, 1.42 * slack(body, null) * max(1.0, root.size)) } } != false
        return LineCheck(if (isAll) Verdict.RIGHT else Verdict.LOST, above = now.at)
    }

    /** `w = z^2 = -3 + 4i` */
    private fun named(at: Int, key: String, line: MathExpr.Relation, names: Set<String>): LineCheck {
        val body = line.links[0].body
        val old = known[key]
        val isPlain = names.isEmpty() && line.links.size == 1 && isPlain(body)
        if (old != null && !(isPlain && old.isGiven)) {
            if (names.isNotEmpty()) throw Unclear()
            return claim(line.first!!, body, null, null)?.let { shown(it, line, 0) } ?: chain(body, MathExpr.Relation(null, line.links.drop(1).ifEmpty { listOf(Link(Sign.EQUAL, body)) }))?.let { shown(it, line, null) } ?: LineCheck(Verdict.RIGHT)
        }
        discriminant(key, line, names)?.let { return it }
        if (isPlain) known.entries.filter { !it.value.isGiven }.map { it.key }.forEach(known::remove)
        val bad = if (line.links.size > 1) chain(body, MathExpr.Relation(null, line.links.drop(1))) else null
        samples(names).forEach { meaning.of(body, it) }
        if (names.isEmpty()) {
            known[key] = Known(meaning.of(line.links.last().body, samples(emptySet())[0]), isPlain)
            thread = Triple(at, line.links.last().body, emptyMap())
        }
        return bad?.let { shown(it, line, null) } ?: LineCheck(if (line.links.size > 1) Verdict.RIGHT else Verdict.START)
    }

    /** `3 - 4i` */
    private fun isPlain(of: MathExpr): Boolean = !of.has { it !is MathExpr.Number && it != ComplexMeaning.I && it !is Sum && it !is MathExpr.Product && it !is MathExpr.Fraction }

    private fun discriminant(key: String, line: MathExpr.Relation, names: Set<String>): LineCheck? {
        val by = equation?.polynomial?.takeIf { it.size == 3 } ?: return null
        if (key != "D" && key != "\\Delta" || names.isNotEmpty()) return null
        chain(line.links[0].body, MathExpr.Relation(null, line.links.drop(1).ifEmpty { listOf(line.links[0]) }))?.let { return shown(it, line, null) }
        val real = meaning.of(line.links.last().body, samples(emptySet())[0])
        val right = by[1].times(by[1]) - Complex(4.0, 0.0).times(by[2]).times(by[0])
        if (listOf(1.0, 0.25).none { (Complex(right.re * it, right.im * it) - real).size < 1e-6 * max(1.0, right.size) }) return LineCheck(Verdict.WRONG, Slip.DISCRIMINANT, line.links[0].body, equation!!.at)
        known[key] = Known(real, false)
        return LineCheck(Verdict.RIGHT, above = equation!!.at)
    }

    /** One side after the other, beginning with [from]. Null when all is well. */
    private fun chain(from: MathExpr, line: MathExpr.Relation): LineCheck? {
        var last = from
        for ((i, link) in line.links.withIndex()) {
            // Rounded once on the way, it may still be as it was at the beginning.
            claim(last, link.body, last, link.sign)?.let { bad -> if (last === from || claim(from, link.body, null, link.sign) != null) return if (line.first == null && bad.instead != null) LineCheck(bad.verdict, bad.slip, bad.part, null, bad.partAbove, instead = MathExpr.Relation(null, line.links.take(i) + Link(link.sign, bad.instead))) else bad }
            last = link.body
        }
        return null
    }

    /** The whole [line] as it should be, in the place of the side that was wrong. */
    private fun shown(bad: LineCheck, line: MathExpr.Relation, at: Int?): LineCheck {
        val side = at ?: line.links.indexOfFirst { it.body === bad.part }.takeIf { it >= 0 }
        val good = (bad.instead as? MathExpr.Relation)?.takeIf { it.first == null }?.links?.last()?.body ?: bad.instead?.takeIf { it !is MathExpr.Relation }
        return LineCheck(bad.verdict, bad.slip, bad.part, bad.above, bad.partAbove, instead = if (side == null || good == null) null else MathExpr.Relation(line.first, line.links.take(side) + Link(line.links[side].sign, good)))
    }

    /** Null when [b] is what [a] is. [source] is where in the lines [a] stands, when a slip can be shown there. */
    private fun claim(a: MathExpr, b: MathExpr, source: MathExpr?, sign: Sign?): LineCheck? {
        val at = samples(unknown(a) + unknown(b))
        val isAngle = a is MathExpr.FunctionCall && a.name == "arg"
        val slack = slack(b, sign) + if (a.has { it is MathExpr.FunctionCall || it is MathExpr.Power && it.exponent.has { up -> up == ComplexMeaning.I } }) slack(a, null) else 0.0
        fun isSame(x: MathExpr, y: MathExpr, by: ComplexMeaning = meaning) = try {
            at.all { val (p, q) = by.of(x, it) to meaning.of(y, it); p.isThere && q.isThere && ((p - q).size <= slack * max(1.0, p.size) + 1e-9 * max(1.0, max(p.size, q.size)) || isAngle && abs(abs(p.re - q.re) - 2 * PI) <= slack + 1e-9) }
        } catch (_: Unclear) { false }
        val (p, q) = meaning.of(a, at[0]) to meaning.of(b, at[0])
        if (!p.isThere || !q.isThere) throw Unclear()
        if (isSame(a, b)) return null
        val good = if (at.size == 1 && unknown(a).isEmpty()) p.written() else null
        if (isSame(a, b, mistaken)) return LineCheck(Verdict.WRONG, Slip.I_SQUARED, b, instead = good)
        val slip = Slips.find(a, b, { isSame(a, it) }, { isSame(it, b) }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part ?: b, partAbove = slip?.source?.takeIf { source != null }, instead = slip?.instead ?: good)
    }

    /** As far as it may be off for having been rounded. */
    private fun slack(of: MathExpr, sign: Sign?): Double {
        var places = -1
        of.has { if (it is MathExpr.Number && '.' in it.digits) places = max(places, it.digits.substringAfter('.').length); false }
        return if (places > 0) 0.55 * 10.0.pow(-places) else if (sign == Sign.ABOUT) 0.55 else if (of.has { it is Postfix }) 0.01 else 0.0
    }

    // ------------------------------------------------------------------ equations

    private fun equation(at: Int, line: MathExpr.Relation, name: String): LineCheck {
        val next = Equation(at, name, line.first!!, line.links[0].body, polynomial(line, name))
        val before = equation?.takeIf { it.name == name }
        equation = next
        val (old, new) = (before ?: return LineCheck(Verdict.START)).roots to next.roots
        if (old == null || new == null) throw Unclear()
        val lost = old.filter { root -> new.none { isNear(it, root, 0.0) } }
        val more = new.filter { root -> old.none { isNear(it, root, 0.0) } }
        return when {
            lost.isEmpty() && more.isEmpty() -> LineCheck(Verdict.RIGHT, above = before.at)
            more.isEmpty() && new.isNotEmpty() -> LineCheck(Verdict.LOST, above = before.at, solutions = lost.mapNotNull { solution(name, it) })
            lost.isEmpty() && old.isNotEmpty() -> LineCheck(Verdict.EXTRA, above = before.at, solutions = more.mapNotNull { solution(name, it) })
            else -> wrong(before, line, next)
        }
    }

    private fun wrong(before: Equation, line: MathExpr.Relation, next: Equation): LineCheck {
        fun same(a: List<Complex>?, b: List<Complex>?) = a != null && b != null && a.size == b.size && a.all { x -> b.any { isNear(it, x, 0.0) } }
        fun roots(of: MathExpr) = try { (of as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.first != null }?.let { polynomial(it, before.name) }?.let(::rootsOf) } catch (_: Unclear) { null }
        val above = MathExpr.Relation(before.left, listOf(Link(Sign.EQUAL, before.right)))
        val slip = Slips.find(above, line, { same(roots(it), before.roots) }, { same(roots(it), next.roots) }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part, before.at, slip?.source, instead = slip?.instead)
    }

    private fun solution(name: String, value: Complex): MathExpr? = value.written()?.let { MathExpr.Relation(MathSolver.name(name), listOf(Link(Sign.EQUAL, it))) }

    private fun isNear(a: Complex, b: Complex, slack: Double) = (a - b).size <= max(slack, 1e-5 * max(1.0, max(a.size, b.size)))

    private fun solutions(now: Equation, written: List<Pair<MathExpr, Complex>>, isWhole: Boolean): LineCheck {
        val roots = now.roots
        for ((expr, value) in written) {
            val isOne = if (roots != null) roots.any { isNear(it, value, 1.42 * slack(expr, null) * max(1.0, value.size)) } else {
                val at = samples(emptySet())[0] + (now.name to value)
                (meaning.of(now.left, at) - meaning.of(now.right, at)).size <= 1e-6 * max(1.0, meaning.of(now.left, at).size) + 20 * slack(expr, null)
            }
            if (!isOne) return LineCheck(Verdict.WRONG, if (roots.orEmpty().any { isNear(it, Complex(-value.re, -value.im), 0.0) || isNear(it, Complex(value.re, -value.im), 0.0) || isNear(it, Complex(-value.re, value.im), 0.0) }) Slip.SIGN else null, expr.takeIf { it.tokens != null }, now.at)
        }
        now.found += written.map { it.second }
        // One of them, with the others still to come.
        if (roots == null || !isWhole) return LineCheck(Verdict.RIGHT, above = now.at)
        val lost = roots.filter { root -> now.found.none { isNear(it, root, 0.01 * max(1.0, root.size)) } }
        return if (lost.isEmpty()) LineCheck(Verdict.RIGHT, above = now.at) else LineCheck(Verdict.LOST, above = now.at, solutions = lost.mapNotNull { solution(now.name, it) })
    }

    /** What `left - right` is as a polynomial of [name], got from its values around a circle. */
    private fun polynomial(line: MathExpr.Relation, name: String): List<Complex>? {
        // Neither the length nor the mirror image of a letter is one.
        fun isOdd(of: MathExpr): Boolean = name in letters(of) && (of is MathExpr.Accent || of is MathExpr.FunctionCall || of is MathExpr.Root || of is MathExpr.Group && of.open == Bracket.BAR || of is MathExpr.Product && of.factors.any { it.body is MathExpr.Symbol && ((it.body as MathExpr.Symbol).name == "Re" || (it.body as MathExpr.Symbol).name == "Im") })
        if (listOf(line.first!!, line.links[0].body).any { it.has(::isOdd) }) return null
        val fixed = samples(emptySet())[0]
        fun value(x: Complex) = (fixed + (name to x)).let { meaning.of(line.first, it) - meaning.of(line.links[0].body, it) }
        val values = (0 until POINTS).map { k -> value(Complex(0.0, 2 * PI * k / POINTS).exp()) }
        if (values.any { !it.isThere }) return null
        val all = (0 until POINTS).map { power -> values.foldIndexed(Complex.ZERO) { k, sum, it -> sum + it.times(Complex(0.0, -2 * PI * k * power / POINTS).exp()) }.let { Complex(it.re / POINTS, it.im / POINTS) } }
        val most = all.maxOf { it.size }
        val coefficients = all.map { if (it.size < 1e-11 * max(1.0, most)) Complex.ZERO else it }.dropLastWhile { it.size == 0.0 }
        val other = Complex(1.37, -0.71)
        val again = coefficients.foldRight(Complex.ZERO) { it, sum -> sum.times(other) + it }
        return coefficients.takeIf { it.size in 2..HIGHEST + 1 && (again - value(other)).size < 1e-7 * max(1.0, again.size) }
    }

    internal companion object {
        private const val POINTS = 17
        private const val HIGHEST = 8
        private val TRIED = listOf(0.73, 1.91, -1.27, 2.61, -0.47, 1.33, -2.17, 0.59, 3.07)

        /** All at once, each getting out of the way of the others. */
        fun rootsOf(polynomial: List<Complex>): List<Complex> {
            val degree = polynomial.size - 1
            val plain = polynomial.map { it / polynomial.last() }
            fun at(x: Complex) = plain.foldRight(Complex.ZERO) { it, sum -> sum.times(x) + it }
            val far = 1 + plain.dropLast(1).maxOf { it.size }
            val roots = (0 until degree).map { Complex(ln(far) / 2, 0.4 + 2 * PI * it / degree).exp() }.toMutableList()
            repeat(500) { for (i in roots.indices) { val rest = roots.foldIndexed(Complex.ONE) { j, all, it -> if (i == j) all else all.times(roots[i] - it) }; if (rest.size > 0) roots[i] = roots[i] - at(roots[i]) / rest } }
            // The same one twice is one solution.
            val different = ArrayList<MutableList<Complex>>()
            for (root in roots) (different.firstOrNull { (it[0] - root).size < 1e-4 * max(1.0, root.size) } ?: ArrayList<Complex>().also { different += it }) += root
            return different.map { same -> same.fold(Complex.ZERO, Complex::plus).let { Complex(it.re / same.size, it.im / same.size) } }
        }
    }
}
