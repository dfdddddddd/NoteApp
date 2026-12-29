package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times

/** What kind of thing is measured: how often metres, kilograms, seconds, amperes, kelvins, moles and candelas are in it. */
internal data class Dimension(private val ups: List<Rational>) {
    operator fun times(other: Dimension) = Dimension(ups.zip(other.ups) { a, b -> a + b })
    operator fun div(other: Dimension) = Dimension(ups.zip(other.ups) { a, b -> a - b })
    fun power(by: Rational) = Dimension(ups.map { it * by })
    val isNone: Boolean get() = ups.all { it.isZero }

    companion object {
        val NONE = Dimension(List(7) { Rational.ZERO })
        fun of(vararg ups: Int) = Dimension(List(7) { Rational.of((ups.getOrNull(it) ?: 0).toLong()) })
    }
}

/** So much of a kind. */
internal class Quantity(val value: Measured, val kind: Dimension)

/** @param size in metres, kilograms and seconds. */
internal class PhysicalUnit(val name: String, val size: Double, val kind: Dimension)

internal object Units {
    val LENGTH = Dimension.of(1)
    val MASS = Dimension.of(0, 1)
    val TIME = Dimension.of(0, 0, 1)
    val CURRENT = Dimension.of(0, 0, 0, 1)
    val HEAT = Dimension.of(0, 0, 0, 0, 1)
    val AMOUNT = Dimension.of(0, 0, 0, 0, 0, 1)
    val SPEED = LENGTH / TIME
    val ACCELERATION = SPEED / TIME
    val FORCE = MASS * ACCELERATION
    val ENERGY = FORCE * LENGTH
    val POWER = ENERGY / TIME
    val AREA = LENGTH * LENGTH
    val VOLUME = AREA * LENGTH
    val PRESSURE = FORCE / AREA
    val CHARGE = CURRENT * TIME
    val VOLTAGE = POWER / CURRENT
    val RESISTANCE = VOLTAGE / CURRENT

    /** With thousands and thousandths of them where people use those. */
    private val NAMED: Map<String, PhysicalUnit> = buildMap {
        fun put(name: String, size: Double, kind: Dimension, prefixes: String = "") {
            put(name, PhysicalUnit(name, size, kind))
            for (prefix in prefixes) put("$prefix$name", PhysicalUnit("$prefix$name", size * PREFIXES.getValue(prefix), kind))
        }
        put("m", 1.0, LENGTH, "kdcmµn"); put("g", 1e-3, MASS, "kdmµ"); put("t", 1e3, MASS)
        put("s", 1.0, TIME, "mµn"); put("min", 60.0, TIME); put("h", 3600.0, TIME)
        put("A", 1.0, CURRENT, "kmµ"); put("K", 1.0, HEAT); put("mol", 1.0, AMOUNT, "km"); put("cd", 1.0, Dimension.of(0, 0, 0, 0, 0, 0, 1))
        put("N", 1.0, FORCE, "kMm"); put("J", 1.0, ENERGY, "kMGm"); put("W", 1.0, POWER, "kMGm"); put("Pa", 1.0, PRESSURE, "khMG")
        put("V", 1.0, VOLTAGE, "kMm"); put("Ω", 1.0, RESISTANCE, "kMm"); put("C", 1.0, CHARGE, "mµn"); put("Hz", 1.0, Dimension.NONE / TIME, "kMG")
        put("F", 1.0, CHARGE / VOLTAGE, "mµnp"); put("T", 1.0, FORCE / CURRENT / LENGTH, "mµ"); put("Wb", 1.0, VOLTAGE * TIME, "m"); put("H", 1.0, VOLTAGE * TIME / CURRENT, "mµ")
        put("l", 1e-3, VOLUME, "hdcm"); put("L", 1e-3, VOLUME, "m"); put("eV", 1.602176634e-19, ENERGY, "kMG"); put("bar", 1e5, PRESSURE)
    }
    private val PREFIXES get() = mapOf('G' to 1e9, 'M' to 1e6, 'k' to 1e3, 'h' to 1e2, 'd' to 1e-1, 'c' to 1e-2, 'm' to 1e-3, 'µ' to 1e-6, 'n' to 1e-9, 'p' to 1e-12)

    /** What a letter most often stands for. Many stand for several things. */
    private val CUSTOM: Map<String, List<Dimension>> = buildMap {
        for (it in listOf("s", "d", "l", "h", "r", "x", "y", "lambda")) put(it, listOf(LENGTH))
        put("t", listOf(TIME)); put("T", listOf(TIME, HEAT, FORCE / CURRENT / LENGTH)); put("tau", listOf(TIME)); put("m", listOf(MASS)); put("M", listOf(MASS, MASS / AMOUNT, ENERGY))
        put("v", listOf(SPEED)); put("u", listOf(SPEED)); put("c", listOf(SPEED, LENGTH, ENERGY / MASS / HEAT)); put("a", listOf(ACCELERATION, LENGTH)); put("g", listOf(ACCELERATION)); put("b", listOf(LENGTH))
        put("F", listOf(FORCE)); put("G", listOf(FORCE)); put("N", listOf(FORCE)); put("p", listOf(PRESSURE, MASS * SPEED)); put("W", listOf(ENERGY)); put("E", listOf(ENERGY, FORCE / CHARGE)); put("A", listOf(ENERGY, AREA)); put("Q", listOf(ENERGY, CHARGE))
        put("P", listOf(POWER)); put("U", listOf(VOLTAGE, ENERGY)); put("V", listOf(VOLUME, VOLTAGE)); put("I", listOf(CURRENT)); put("R", listOf(RESISTANCE, LENGTH)); put("q", listOf(CHARGE)); put("C", listOf(CHARGE / VOLTAGE))
        put("f", listOf(Dimension.NONE / TIME)); put("omega", listOf(Dimension.NONE / TIME)); put("nu", listOf(Dimension.NONE / TIME)); put("rho", listOf(MASS / VOLUME)); put("S", listOf(AREA)); put("k", listOf(FORCE / LENGTH)); put("n", listOf(AMOUNT, Dimension.NONE)); put("B", listOf(FORCE / CURRENT / LENGTH))
    }

    fun isCustom(letter: String, kind: Dimension): Boolean = kind in CUSTOM[letter].orEmpty()
    fun isKnownLetter(letter: String): Boolean = letter in CUSTOM

    fun customs(letter: String): List<Dimension> = CUSTOM[letter].orEmpty()

    /** Every kind that a letter may stand for. */
    val usual: Set<Dimension> by lazy { CUSTOM.values.flatten().toSet() + SHOWN.map { it.kind } + Dimension.NONE }

    /** In what a result is given, the first that fits. */
    private val SHOWN: List<PhysicalUnit> by lazy {
        listOf("m", "kg", "s", "A", "K", "mol", "N", "J", "W", "V", "Ω", "C", "Pa", "F", "T").map(NAMED::getValue) + listOf(
            PhysicalUnit("m/s", 1.0, SPEED), PhysicalUnit("m/s²", 1.0, ACCELERATION), PhysicalUnit("m²", 1.0, AREA), PhysicalUnit("m³", 1.0, VOLUME), PhysicalUnit("1/s", 1.0, Dimension.NONE / TIME),
            PhysicalUnit("kg/m³", 1.0, MASS / VOLUME), PhysicalUnit("N/m", 1.0, FORCE / LENGTH), PhysicalUnit("kg·m/s", 1.0, MASS * SPEED), PhysicalUnit("J/(kg·K)", 1.0, ENERGY / MASS / HEAT), PhysicalUnit("J/K", 1.0, ENERGY / HEAT),
            PhysicalUnit("N/C", 1.0, FORCE / CHARGE), PhysicalUnit("kg/mol", 1.0, MASS / AMOUNT), PhysicalUnit("kg·m²", 1.0, MASS * AREA), PhysicalUnit("J/kg", 1.0, ENERGY / MASS), PhysicalUnit("kg/s", 1.0, MASS / TIME), PhysicalUnit("m³/s", 1.0, VOLUME / TIME),
            PhysicalUnit("J/(mol·K)", 1.0, ENERGY / AMOUNT / HEAT), PhysicalUnit("N·m²/kg²", 1.0, FORCE * AREA / MASS / MASS), PhysicalUnit("N·m²/C²", 1.0, FORCE * AREA / CHARGE / CHARGE), PhysicalUnit("J·s", 1.0, ENERGY * TIME),
            PhysicalUnit("Ω·m", 1.0, RESISTANCE * LENGTH), PhysicalUnit("1/K", 1.0, Dimension.NONE / HEAT), PhysicalUnit("H", 1.0, VOLTAGE * TIME / CURRENT), PhysicalUnit("1/m", 1.0, Dimension.NONE / LENGTH),
        )
    }
    fun shown(kind: Dimension): PhysicalUnit? = if (kind.isNone) PhysicalUnit("", 1.0, kind) else SHOWN.firstOrNull { it.kind == kind }

    /** Such as nobody means letters of an equation by. */
    fun isPlain(name: String): Boolean = name in setOf("kg", "km", "kN", "kJ", "kW", "MJ", "MW", "kPa", "hPa", "MPa", "Pa", "Hz", "kHz", "MHz", "min", "mol", "kV", "mA", "µm", "eV", "Ω", "kΩ")

    /** Two that are written side by side with nothing in between. `g h` are none, but letters. */
    private val BESIDE = setOf("N" to "m", "kW" to "h", "W" to "h", "A" to "s", "A" to "h", "mA" to "h", "V" to "A", "N" to "s", "Pa" to "s", "V" to "s", "W" to "s", "J" to "s", "kg" to "m", "kg" to "K", "mol" to "K", "m" to "s", "m" to "K", "g" to "K")

    /** A unit that was read, and how many factors it takes up. */
    class Found(val unit: PhysicalUnit, val length: Int, val names: List<String>)

    private class Piece(val name: String, val up: Int)

    /** The unit that stands in [factors] from [at] on, right behind a number. */
    fun read(factors: List<Factor>, at: Int): Found? {
        var size = 1.0
        var kind = Dimension.NONE
        val names = ArrayList<String>()
        var isUnder = false
        var i = at
        var before: Piece? = null
        fun take(piece: Piece, under: Boolean): Boolean {
            val unit = NAMED[piece.name] ?: return false
            val up = if (under) -piece.up else piece.up
            repeat(kotlin.math.abs(up)) { if (up > 0) { size *= unit.size; kind *= unit.kind } else { size /= unit.size; kind /= unit.kind } }
            names += piece.name
            return true
        }
        while (i < factors.size) {
            val factor = factors[i]
            if (i == at && factor.times != Times.NOTHING) return null
            if (factor.times != Times.NOTHING && factor.times != Times.SLASH && factor.times != Times.DOT) break
            val body = factor.body
            val under = isUnder || factor.times == Times.SLASH
            if (body is MathExpr.Fraction && factor.times == Times.NOTHING && i == at) {
                val (over, below) = (pieces(body.over) ?: return null) to (pieces(body.under) ?: return null)
                if (!over.all { take(it, false) } || !below.all { take(it, true) }) return null
                isUnder = true; i++
                break
            }
            if (body is MathExpr.Word && factor.times == Times.NOTHING && i == at) {
                val (over, below) = body.text.split("/").let { (it.getOrNull(0) ?: return null) to it.getOrNull(1) }
                if (body.text.count { it == '/' } > 1 || !words(over).orEmpty().ifEmpty { if (over.trim() == "1") emptyList() else return null }.all { take(it, false) }) return null
                if (below != null && !(words(below)?.takeIf { it.isNotEmpty() } ?: return null).all { take(it, true) }) return null
                if (names.isEmpty()) return null
                isUnder = below != null; i++
                break
            }
            if (body is MathExpr.Group && factor.times == Times.SLASH) {
                if (!(pieces(body.body) ?: return null).all { take(it, true) }) return null
                isUnder = true; i++
                break
            }
            val (piece, length) = piece(factors, i) ?: if (factor.times == Times.NOTHING) return null else break
            if (factor.times == Times.NOTHING && before != null && (before.name to piece.name) !in BESIDE) return null
            // `5 kg · g`: the second is a letter.
            if (factor.times == Times.DOT && !isUnder && (before!!.name to piece.name) !in BESIDE) break
            if (!take(piece, under)) return null
            isUnder = under
            before = piece
            i += length
        }
        return if (names.isEmpty()) null else Found(PhysicalUnit(names.joinToString(" "), size, kind), i - at, names)
    }

    private fun pieces(of: MathExpr): List<Piece>? {
        val factors = (of as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, of))
        if (factors.size == 1 && of is MathExpr.Number && of.digits == "1") return emptyList()
        val found = ArrayList<Piece>()
        var i = 0
        while (i < factors.size) {
            if (factors[i].times != Times.NOTHING && factors[i].times != Times.DOT) return null
            val (piece, length) = piece(factors, i) ?: return null
            found += piece
            i += length
        }
        return found
    }

    /** The longest name of a unit that the letters from [at] on spell. */
    private fun piece(factors: List<Factor>, at: Int): Pair<Piece, Int>? {
        var name = ""
        var best: Pair<Piece, Int>? = null
        for (i in at until minOf(at + 4, factors.size)) {
            if (i > at && factors[i].times != Times.NOTHING) break
            val body = factors[i].body
            val (base, up) = if (body is MathExpr.Power) body.base to (whole(body.exponent) ?: break) else body to 1
            name += letter(base) ?: break
            if (name in NAMED) best = Piece(name, up) to i - at + 1
            if (body is MathExpr.Power) break
        }
        return best
    }

    private fun whole(of: MathExpr): Int? = when (of) {
        is MathExpr.Number -> of.digits.toIntOrNull()?.takeIf { it in 1..9 }
        is MathExpr.Sum -> of.terms.singleOrNull()?.takeIf { it.sign == MathExpr.Sum.Sign.MINUS }?.let { whole(it.body) }?.let { -it }
        else -> null
    }

    private fun letter(of: MathExpr): String? = when {
        of is MathExpr.Symbol && of.style == MathExpr.Symbol.Style.PLAIN -> when (of.name) { "Omega" -> "Ω"; "mu" -> "µ"; else -> of.name.takeIf { it.length == 1 } }
        of is MathExpr.FunctionCall && of.name == "min" && of.argument == null && of.lower == null && of.power == null -> "min"
        of is MathExpr.Word -> of.text.replace('μ', 'µ')
        else -> null
    }

    /** `kg·m²` */
    private fun words(text: String): List<Piece>? = text.trim().removePrefix("(").removeSuffix(")").split('·', ' ', '*').filter { it.isNotEmpty() }.map { word ->
        val name = word.trimEnd { it in "²³^-0123456789" }.replace('μ', 'µ')
        val up = word.substring(name.length).replace("²", "2").replace("³", "3").removePrefix("^").let { if (it.isEmpty()) 1 else it.toIntOrNull()?.takeIf { up -> up in -9..9 && up != 0 } ?: return null }
        if (name !in NAMED) return null
        Piece(name, up)
    }

    /** `20 °C`: as many kelvins as far as steps go, and 273.15 more where it says how warm something is. */
    fun isCelsius(factors: List<Factor>, at: Int): Boolean = (factors[at].body as? Postfix)?.let { it.sign == Postfix.Sign.DEGREE && it.body is MathExpr.Number } == true &&
        factors.getOrNull(at + 1)?.let { it.times == Times.NOTHING && (it.body as? MathExpr.Symbol)?.name == "C" } == true
    val KELVIN: PhysicalUnit get() = NAMED.getValue("K")
}
