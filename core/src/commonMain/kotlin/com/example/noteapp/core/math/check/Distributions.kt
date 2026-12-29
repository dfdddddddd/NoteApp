package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Accent
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** What one would look up in the tables at the back of a book. */
internal object Tables {
    private val GAMMA = listOf(676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7)
    private fun lnGamma(x: Double): Double {
        val at = x - 1
        val sum = GAMMA.foldIndexed(0.99999999999980993) { i, all, it -> all + it / (at + i + 1) }
        return 0.5 * ln(2 * PI) + (at + 0.5) * ln(at + 7.5) - (at + 7.5) + ln(sum)
    }

    /** The part of the gamma function that lies below [x]. */
    private fun gamma(a: Double, x: Double): Double {
        if (x <= 0) return 0.0
        val before = exp(-x + a * ln(x) - lnGamma(a))
        if (x < a + 1) {
            var (term, sum) = 1 / a to 1 / a
            var n = a
            repeat(500) { n++; term *= x / n; sum += term }
            return sum * before
        }
        var b = x + 1 - a
        var c = 1e300
        var d = 1 / b
        var all = d
        for (i in 1..500) { val an = -i * (i - a); b += 2; d = 1 / (an * d + b); c = b + an / c; all *= d * c }
        return 1 - before * all
    }

    /** The part of the beta function that lies below [x]. */
    private fun beta(a: Double, b: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        if (x > (a + 1) / (a + b + 2)) return 1 - beta(b, a, 1 - x)
        var c = 1.0
        var d = 1 / (1 - (a + b) * x / (a + 1))
        var all = d
        for (m in 1..300) {
            for (by in listOf(m * (b - m) * x / ((a + 2 * m - 1) * (a + 2 * m)), -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 2 * m + 1)))) { d = 1 / (1 + by * d); c = 1 + by / c; all *= d * c }
        }
        return exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * ln(x) + b * ln(1 - x)) * all / a
    }

    fun normal(z: Double): Double = gamma(0.5, z * z / 2).let { if (z < 0) (1 - it) / 2 else (1 + it) / 2 }
    fun student(t: Double, free: Double): Double = (beta(free / 2, 0.5, free / (free + t * t)) / 2).let { if (t < 0) it else 1 - it }
    fun chi(x: Double, free: Double): Double = gamma(free / 2, x / 2)

    fun normalAt(p: Double) = at(p, -40.0, 40.0, ::normal)
    fun studentAt(p: Double, free: Double) = at(p, -1e4, 1e4) { student(it, free) }
    fun chiAt(p: Double, free: Double) = at(p, 0.0, 1e4) { chi(it, free) }
    private fun at(p: Double, from: Double, to: Double, of: (Double) -> Double): Double {
        var (low, high) = from to to
        repeat(100) { val middle = (low + high) / 2; if (of(middle) < p) low = middle else high = middle }
        return (low + high) / 2
    }
}

/** What may be any number: `X ~ N(100, 15^2)`, with the variance behind the mean, `U(0, 10)` or `Exp(0.5)`. */
internal class Spread(val counted: String, val kind: Kind, val written: List<MathExpr>, private val numbers: List<Double>) {
    enum class Kind { NORMAL, UNIFORM, EXPONENTIAL }

    val mean = when (kind) { Kind.NORMAL -> numbers[0]; Kind.UNIFORM -> numbers.sum() / 2; Kind.EXPONENTIAL -> 1 / numbers[0] }
    val variance = when (kind) { Kind.NORMAL -> numbers[1]; Kind.UNIFORM -> (numbers[1] - numbers[0]).pow(2) / 12; Kind.EXPONENTIAL -> 1 / numbers[0].pow(2) }
    val deviation = sqrt(variance)
    val isStandard = kind == Kind.NORMAL && mean == 0.0 && variance == 1.0

    /** How likely it is to be less than [x]. */
    fun below(x: Double): Double = when (kind) {
        Kind.NORMAL -> Tables.normal((x - mean) / deviation)
        Kind.UNIFORM -> ((x - numbers[0]) / (numbers[1] - numbers[0])).coerceIn(0.0, 1.0)
        Kind.EXPONENTIAL -> if (x <= 0) 0.0 else 1 - exp(-numbers[0] * x)
    }
    fun at(p: Double): Double = when (kind) {
        Kind.NORMAL -> mean + deviation * Tables.normalAt(p)
        Kind.UNIFORM -> numbers[0] + p * (numbers[1] - numbers[0])
        Kind.EXPONENTIAL -> -ln(1 - p) / numbers[0]
    }

    /** `90 < X <= 110`: what it lies between, as it is written. */
    class Between(val name: String, val low: MathExpr?, val high: MathExpr?)

    companion object {
        private val MEANING = Meaning.reading(isRadian = true)
        fun worth(of: MathExpr): Double? = try { MEANING.of(of).takeIf { it.vars.isEmpty() }?.at(emptyMap())?.value?.takeIf { it.isFinite() } } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

        /** `X ~ Name(1, 2)` */
        fun named(line: MathExpr): Triple<String, String, List<MathExpr>>? {
            val relation = (line as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.links[0].sign == Sign.SIMILAR } ?: return null
            val counted = (relation.first as? MathExpr.Symbol)?.name?.uppercase() ?: return null
            val factors = (relation.links[0].body as? MathExpr.Product)?.factors ?: return null
            val inside = (factors.last().body as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND }?.body ?: return null
            val name = factors.dropLast(1).map { (it.body as? MathExpr.Symbol)?.name ?: return null }.joinToString("")
            return Triple(counted, name, (inside as? MathExpr.Listing)?.items ?: listOf(inside))
        }

        fun of(line: MathExpr): Spread? {
            val (counted, name, written) = named(line) ?: return null
            val numbers = written.map { worth(it) ?: return null }
            return when {
                name == "N" && numbers.size == 2 && numbers[1] > 0 -> Spread(counted, Kind.NORMAL, written, numbers)
                name in setOf("U", "R", "Ro") && numbers.size == 2 && numbers[0] < numbers[1] -> Spread(counted, Kind.UNIFORM, written, numbers)
                name in setOf("Exp", "E", "exp") && numbers.size == 1 && numbers[0] > 0 -> Spread(counted, Kind.EXPONENTIAL, written, numbers)
                else -> null
            }
        }

        /** What stands in the brackets of a P. */
        fun between(expr: MathExpr): Between? {
            val factors = (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[0].body == MathExpr.Symbol("P") && it[1].times == MathExpr.Product.Times.NOTHING } ?: return null
            val inside = ((factors[1].body as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND }?.body as? MathExpr.Relation)?.takeIf { it.first != null } ?: return null
            val sides = listOf(inside.first!!) + inside.links.map { it.body }
            val signs = inside.links.map { when (it.sign) { Sign.LESS, Sign.AT_MOST -> true; Sign.GREATER, Sign.AT_LEAST -> false; else -> return null } }
            fun name(of: MathExpr) = (of as? MathExpr.Symbol)?.name?.takeIf { it.length == 1 }?.uppercase()
            if (sides.size == 2) {
                // The one that is large is what is counted: `P(X < k)`.
                val at = sides.indexOfFirst { (it as? MathExpr.Symbol)?.name?.singleOrNull()?.let { one -> one in 'A'..'Z' } == true }.takeIf { it >= 0 } ?: sides.indexOfFirst { name(it) != null }.takeIf { it >= 0 } ?: return null
                val isBelow = signs[0] == (at == 0)
                return Between(name(sides[at])!!, sides[1 - at].takeIf { !isBelow }, sides[1 - at].takeIf { isBelow })
            }
            if (sides.size != 3 || signs[0] != signs[1]) return null
            return Between(name(sides[1]) ?: return null, if (signs[0]) sides[0] else sides[2], if (signs[0]) sides[2] else sides[0])
        }
    }
}

/** Two rows that belong together: numbers with how often or how likely they are, pairs of x and y, or what was seen with what was expected. */
internal class Table(val kind: Kind, val x: Data, val y: Data, val names: Pair<MathExpr, MathExpr>) {
    enum class Kind { OFTEN, LIKELY, PAIRS, EXPECTED }

    val n = x.values.size
    val across = x.values.zip(y.values).sumOf { (a, b) -> (a - x.mean) * (b - y.mean) }
    val slope = across / x.squares
    val start = y.mean - slope * x.mean
    val correlation = across / sqrt(x.squares * y.squares)
    val chi = x.values.zip(y.values).sumOf { (seen, expected) -> (seen - expected).pow(2) / expected }
    /** The numbers themselves, each as often as it is there. */
    val weighted: Data = if (kind == Kind.OFTEN || kind == Kind.LIKELY) Data(x.numbers, x.values, y.values, y.numbers) else x

    companion object {
        /** The names without `_i`, spaces and the edges of a sum. */
        fun plain(of: MathExpr): String = MathPrinter.latex(of).replace(" ", "").replace(Regex("_\\{?i\\}?(?!=)|_\\{i=1\\}|\\^\\{n\\}(?=[xy\\\\(])"), "").replace("\\left|", "|").replace("\\right|", "|")

        fun of(lines: List<MathExpr>): Table? {
            val (first, second) = (lines.getOrNull(0) ?: return null) to (lines.getOrNull(1) ?: return null)
            val (a, b) = (name(first) ?: return null) to (name(second) ?: return null)
            val (x, y) = (Data.of(first) ?: return null) to (Data.of(second) ?: return null)
            if (x.values.size != y.values.size) return null
            val kind = when (plain(a) to plain(b)) {
                "O" to "E" -> if (y.values.all { it > 0 }) Kind.EXPECTED else return null
                "x" to "y" -> if (x.squares > 0 && y.squares > 0) Kind.PAIRS else return null
                else -> when (plain(b)) {
                    "n", "f", "N", "\\nu" -> if (y.values.all { it >= 0 && it % 1 == 0.0 } && y.values.sum() > 0) Kind.OFTEN else return null
                    "p", "P" -> if (y.values.all { it in 0.0..1.0 }) Kind.LIKELY else return null
                    else -> return null
                }
            }
            return Table(kind, x, y, a to b)
        }
        private fun name(line: MathExpr) = ((line as? MathExpr.Listing)?.items?.firstOrNull() as? MathExpr.Relation)?.first
    }
}

/**
 * What names stand for that belong to a distribution, to two rows of numbers or to a test. Where there is more than one custom - dividing by n or by one
 * less, `y = ax + b` or `y = a + bx` - all of them are given, and the working decides.
 */
internal class Facts(lines: List<MathExpr>, private val worth: (MathExpr) -> Double?, private val known: (String) -> Double?) {
    val spread: Spread? = lines.firstNotNullOfOrNull(Spread::of)
    val table: Table? = Table.of(lines)
    /** `P(X < k) = 0.9`: what k is. */
    private val sought = HashMap<String, Double>()

    private val named: Map<String, List<Double>> = HashMap<String, List<Double>>().also { all ->
        val of = table
        if (of != null && of.kind == Table.Kind.PAIRS) {
            val (n, x, y) = Triple(of.n.toDouble(), of.x, of.y)
            fun both(squares: Double) = listOf(squares / n, squares / (n - 1))
            fun put(value: List<Double>, vararg names: String) = names.forEach { all[it] = value }
            fun put(value: Double, vararg names: String) = put(listOf(value), *names)
            val products = x.values.zip(y.values).sumOf { (a, b) -> a * b }
            put(y.mean, "\\bar{y}", "\\overline{y}")
            put(products / n, "\\bar{xy}", "\\overline{xy}")
            for ((name, row) in listOf("x" to x, "y" to y)) {
                val squares = row.values.sumOf { it * it }
                put(squares / n, "\\bar{$name^{2}}", "\\overline{$name^{2}}")
                put(both(row.squares).map(::sqrt), "s_{$name}", "\\sigma_{$name}")
                put(row.squares, "S_{$name$name}", "S_{$name}")
                put(row.values.sum(), "\\sum$name")
                put(squares, "\\sum$name^{2}")
            }
            put(products, "\\sumxy")
            put(of.across, "S_{xy}")
            put(both(of.across), "s_{xy}", "c_{xy}", "\\sigma_{xy}")
            put(of.correlation, "r", "r_{xy}", "\\rho", "R")
            put(of.correlation.pow(2), "R^{2}")
            put(listOf(of.slope, of.start), "a", "b")
            put(of.slope, "k", "m")
            put(of.start, "q")
            put(n, "n")
        }
        if (of != null && of.kind == Table.Kind.LIKELY) for (name in listOf("X", "x")) { all["E($name)"] = listOf(of.weighted.mean); for (one in listOf("D", "V")) all["$one($name)"] = listOf(of.weighted.variance) }
        if (of != null && of.kind == Table.Kind.EXPECTED) { all["\\chi^{2}"] = listOf(of.chi); all["n"] = listOf(of.x.values.sum()) }
        spread?.let { all["E(${it.counted})"] = listOf(it.mean); for (one in listOf("D", "V")) all["$one(${it.counted})"] = listOf(it.variance); all["\\sigma"] = listOf(it.deviation); all["\\mu"] = listOf(it.mean) }
    }

    fun of(expr: MathExpr): List<Double>? {
        if (expr is MathExpr.Number || expr is Sum || expr is MathExpr.Fraction) return null
        val name = Table.plain(expr)
        named[name]?.let { return it }
        sought[name]?.let { return listOf(it) }
        // `Phi(1.5)`
        if (expr is MathExpr.Product && expr.factors.size == 2 && expr.factors[0].body == MathExpr.Symbol("Phi")) return (expr.factors[1].body as? MathExpr.Group)?.let { worth(it.body) }?.let { listOf(Tables.normal(it)) }
        if (spread != null) Spread.between(expr)?.let { return chance(it)?.let(::listOf) }
        tables(expr)?.let { return listOf(it) }
        return when (name) { "t", "T" -> test(isStudent = true); "z", "Z", "u" -> test(isStudent = false); "p" -> if (known("\\mu_{0}") == null) null else chanceOfMore(); else -> null }?.let(::listOf)
    }

    private fun chance(of: Spread.Between): Double? {
        val spread = spread!!
        val isStandard = of.name in setOf("Z", "U") && of.name != spread.counted && spread.kind == Spread.Kind.NORMAL
        if (of.name != spread.counted && !isStandard) return null
        fun below(x: MathExpr): Double? = worth(x)?.let { if (isStandard) Tables.normal(it) else spread.below(it) }
        return (if (of.high == null) 1.0 else below(of.high) ?: return null) - (if (of.low == null) 0.0 else below(of.low) ?: return null)
    }

    /** Takes in `P(X < k) = 0.9`. */
    fun seek(line: MathExpr.Relation): Boolean {
        val spread = spread ?: return false
        val between = line.first?.let(Spread::between)?.takeIf { it.name == spread.counted && (it.low == null) != (it.high == null) } ?: return false
        val edge = (between.high ?: between.low!!) as? MathExpr.Symbol ?: return false
        val p = line.links.singleOrNull()?.body?.let(worth)?.takeIf { it > 0 && it < 1 } ?: return false
        if (worth(edge) != null) return false
        sought[Table.plain(edge)] = spread.at(if (between.high != null) p else 1 - p)
        return true
    }

    /** `t_{0.975}`, or `t_{0.975; 15}` with how many are free. */
    private fun tables(expr: MathExpr): Double? {
        val isChi = expr is MathExpr.Power && expr.exponent == MathExpr.Number("2") && (expr.base as? MathExpr.Subscript)?.base == MathExpr.Symbol("chi")
        val at = (if (isChi) (expr as MathExpr.Power).base else expr) as? MathExpr.Subscript ?: return null
        val name = (at.base as? MathExpr.Symbol)?.name?.takeIf { isChi || it in setOf("t", "z", "u") } ?: return null
        val index = (at.index as? MathExpr.Listing)?.items ?: listOf(at.index)
        val p = worth(index[0])?.takeIf { it > 0 && it < 1 } ?: return null
        val free = index.getOrNull(1)?.let { worth(it) ?: return null } ?: if (isChi) table?.takeIf { it.kind == Table.Kind.EXPECTED }?.let { it.n - 1.0 } else known("n")?.minus(1)
        return when { isChi -> Tables.chiAt(p, free ?: return null); name == "t" -> Tables.studentAt(p, free?.takeIf { it > 0 } ?: return null); else -> Tables.normalAt(p) }
    }

    val isOfStudent get() = known(SIGMA) == null
    private fun test(isStudent: Boolean): Double? {
        val (mean, zero) = (known(MEAN) ?: return null) to (known("\\mu_{0}") ?: return null)
        val (s, n) = (known(if (isStudent) S else SIGMA) ?: return null) to (known("n") ?: return null)
        return (mean - zero) / s * sqrt(n)
    }
    private fun chanceOfMore(): Double? = test(isOfStudent)?.let { 2 * if (isOfStudent) Tables.student(-abs(it), known("n")!! - 1) else Tables.normal(-abs(it)) }

    /** How far on each side of the mean the interval for `mu` goes, by the ways that are in use. */
    fun halves(): List<Double> {
        val (alpha, n) = (known("\\alpha")?.takeIf { it > 0 && it < 1 } ?: return emptyList()) to (known("n") ?: return emptyList())
        val s = known(if (isOfStudent) S else SIGMA) ?: return emptyList()
        return listOfNotNull(Tables.normalAt(1 - alpha / 2).takeIf { !isOfStudent || n > 30 }, if (isOfStudent && n > 1) Tables.studentAt(1 - alpha / 2, n - 1) else null).map { it * s / sqrt(n) }
    }

    companion object {
        val MEAN = MathPrinter.latex(StatisticsMeaning.MEAN)
        val S = MathPrinter.latex(StatisticsMeaning.DEVIATIONS[0])
        val SIGMA = MathPrinter.latex(StatisticsMeaning.DEVIATIONS[1])
        /** Where a table is used, whose edge is rounded to two places. */
        fun isLookedUp(expr: MathExpr): Boolean = expr.has { it == MathExpr.Symbol("Phi") || Spread.between(it) != null }
        fun isAbout(lines: List<MathExpr>) = lines.any { Spread.of(it) != null || it.has { one -> one is MathExpr.Product && one.factors.zipWithNext().any { (a, b) -> a.body == MathExpr.Symbol("Phi") && (b.body as? MathExpr.Group)?.let { inside -> Spread.worth(inside.body) } != null } } } || Table.of(lines) != null
    }
}
