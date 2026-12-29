package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import kotlin.math.abs

/** What became of the solutions from one line to the next. */
internal sealed class Outcome {
    data object Same : Outcome()
    /** The same, only rounded. */
    data object Rounded : Outcome()
    /** Nothing new, but these are no longer among them. */
    class Lost(val unknown: String, val points: List<Measured>) : Outcome()
    /** All are still there, and these besides. */
    class Extra(val unknown: String, val points: List<Measured>) : Outcome()
    data object Different : Outcome()
    /** Of several letters: the same as long as they are positive, as with a root taken. */
    data object WherePositive : Outcome()
    /** What was so for every number is now so for some only. */
    data object NotAlways : Outcome()
    data object Unknown : Outcome()
}

/** Whether two expressions are the same number whatever the letters are. */
internal enum class Equality { ALWAYS, WHERE_POSITIVE, NOT, UNKNOWN }

internal object Comparison {
    private val TRIED = listOf(0.37, 1.71, 2.93, 4.57, 0.83, 6.19, 1.13, -0.83, -2.19, -1.37, -0.31, -4.73)
    /** For the letters that are not solved for. No two add up to or divide into anything simple. */
    private val FIXED = listOf(Rational.of(7, 3), Rational.of(13, 5), Rational.of(17, 7), Rational.of(29, 11), Rational.of(31, 13), Rational.of(37, 17), Rational.of(5, 19), Rational.of(3, 23))

    fun equality(a: Calc, b: Calc): Equality {
        if (a.vars.size <= 1 && b.vars.size <= 1 && (a.vars + b.vars).size <= 1) exactly(a, b)?.let { return it }
        val vars = (a.vars + b.vars).toList()
        val whole = a.wholes() + b.wholes()
        var (same, positive) = 0 to 0
        var isOff = false
        val rounds = if (vars.isEmpty()) 1 else 36
        for (round in 0 until rounds) {
            val isPositive = round < 12
            val known = vars.withIndex().associate { (i, name) ->
                if (name in whole) return@associate name to Measured(1.0 + (round * (i + 1) + i * 5) % 9, 0.0)
                val value = TRIED[(round * (i + 1) + i * 5) % (if (isPositive) 7 else 12)]
                name to Measured(value * (1 + round * 0.0171), 1e-16)
            }
            val (x, y) = try { a.at(known) to b.at(known) } catch (_: OutOfReach) { continue }
            if (!x.isThere || !y.isThere) continue
            if (x isAt y) { same++; if (isPositive) positive++ } else if (isPositive || vars.isEmpty()) return Equality.NOT else isOff = true
        }
        return when {
            isOff -> if (positive >= 4) Equality.WHERE_POSITIVE else Equality.NOT
            same >= minOf(rounds, 4) -> Equality.ALWAYS
            else -> Equality.UNKNOWN
        }
    }

    /** Letters that a sum goes up to stand for whole numbers. */
    private fun Calc.wholes(): Set<String> = (if (this is Calc.Series) from.vars + to.vars else emptySet()) + parts.flatMap { it.wholes() }

    private fun exactly(a: Calc, b: Calc): Equality? {
        val unknown = (a.vars + b.vars).singleOrNull()
        val (x, y) = (a.quotient(unknown) ?: return null) to (b.quotient(unknown) ?: return null)
        return try { if ((x.over * y.under - y.over * x.under).isZero) Equality.ALWAYS else Equality.NOT } catch (_: TooLarge) { null }
    }

    /** What [new] makes of the solutions of [old]. */
    fun of(old: Statement, new: Statement): Outcome {
        val vars = (old.vars + new.vars).toList()
        if (vars.isEmpty()) return if (old.isSo() == new.isSo()) Outcome.Same else Outcome.Different
        // What holds for every number has no solutions to compare.
        if (old.isIdentity() && old.vars == new.vars && new is Statement.Compare && new.isEquation) when (equality(new.first!!, new.links[0].second)) {
            Equality.ALWAYS -> return Outcome.Same
            Equality.UNKNOWN -> return Outcome.Unknown
            else -> return if (vars.size == 1 && new.difference.quotient(vars[0]) != null) Outcome.Different else Outcome.NotAlways
        }
        if (vars.size == 1) return forOne(vars[0], old, new, emptyMap()).let { if (it != Outcome.Same && it != Outcome.Unknown && isRoundedRange(vars[0], old, new)) Outcome.Rounded else it }
        val unknown = (new.vars intersect old.vars).firstOrNull { name -> (new as? Statement.Compare)?.first.let { it is Calc.Var && it.name == name } }
            ?: (old.vars intersect new.vars).firstOrNull() ?: return Outcome.Unknown
        val found = (0 until 3).map { round ->
            val known = (vars - unknown).withIndex().associate { (i, name) -> name to FIXED[(round * 3 + i) % FIXED.size].let { if ((round + i) % 3 == 2) -it else it } }
            forOne(unknown, old, new, known, isOneOfMany = true)
        }.filter { it != Outcome.Unknown }
        if (found.isEmpty()) return if (areProportional(old, new)) Outcome.Same else Outcome.Unknown
        return when {
            found.all { it == Outcome.Same } -> Outcome.Same
            // Another letter's value has been put in, or two lines together.
            old.vars != new.vars -> Outcome.Unknown
            found.all { it == Outcome.Same || it is Outcome.Lost && it.points.all { point -> point.value < 0 } } -> Outcome.WherePositive
            found.any { it is Outcome.Lost || it is Outcome.Extra } -> Outcome.Unknown
            else -> Outcome.Different
        }
    }

    private fun Statement.isIdentity() = this is Statement.Compare && isEquation && vars.isNotEmpty() && first!!.vars == links[0].second.vars && equality(first, links[0].second) == Equality.ALWAYS

    private fun Statement.isSo() = try { holds(emptyMap()) } catch (_: OutOfReach) { throw Unclear() }

    /** The points where one of them holds and the ones in between, and what holds there. */
    private fun forOne(unknown: String, old: Statement, new: Statement, known: Map<String, Rational>, isOneOfMany: Boolean = false): Outcome {
        if (known.isEmpty()) byValues(unknown, old, new)?.let { return it }
        val (before, after) = old.turns(unknown, known) to new.turns(unknown, known)
        val rest = known.mapValues { (_, it) -> Measured(it.toDouble(), abs(it.toDouble()) * 1e-16) }
        var (holds, isBetween) = false to false
        var (isAlways, isSometimes) = true to false
        val lost = ArrayList<Measured>()
        val extra = ArrayList<Measured>()
        val points = merged(before.points + after.points)
        fun look(x: Measured, between: Boolean) {
            val (a, b) = try { old.holds(rest + (unknown to x), unknown) to new.holds(rest + (unknown to x), unknown) } catch (_: OutOfReach) { return }
            if (a || b) holds = true
            if (a != b && between) isBetween = true
            if (!a) isAlways = false
            if (b && between) isSometimes = true
            if (a && !b) lost += x
            if (b && !a) extra += x
        }
        for (x in points) look(x, between = false)
        for (x in between(points)) look(Measured(x, abs(x) * 1e-16), between = true)
        // Far out it cannot be told whether `cos x` only comes near to 1.
        if (!isBetween && (lost + extra).let { all -> all.isNotEmpty() && all.all { abs(it.value) > 20 } } && !(before.isAll && after.isAll) && areProportional(old, new)) return Outcome.Same
        // Nor whether it is quite as low as -1 there.
        val isWaving = Periodic.hasWave(old) && (Periodic.hasWave(new) || old is Statement.Compare && !old.isEquation)
        if (!isBetween && isWaving && (lost + extra).let { all -> all.isNotEmpty() && all.all { abs(it.value) > 20 } }) return Outcome.Same
        return when {
            !holds -> if (before.isAll && after.isAll && !isOneOfMany || areProportional(old, new)) Outcome.Same else Outcome.Unknown
            lost.isEmpty() && extra.isEmpty() -> Outcome.Same
            isBetween && isAlways && isSometimes -> Outcome.NotAlways
            isBetween || lost.isNotEmpty() && extra.isNotEmpty() -> Outcome.Different
            extra.isEmpty() -> Outcome.Lost(unknown, lost)
            // From nothing at all to something is a slip, unless what is undefined has been left out of account.
            before.isAll && lost.isEmpty() && points.none { holdsAt(old, unknown, it, rest) } && !old.hasEdges() -> Outcome.Different
            else -> Outcome.Extra(unknown, extra)
        }
    }

    /** `x > 0.08` for `x > ln 8 - 2`: the same stretches, with their ends as good as they are written. */
    private fun isRoundedRange(unknown: String, old: Statement, new: Statement): Boolean {
        val parts = when (new) { is Statement.AnyOf -> new.of; is Statement.AllOf -> new.of; else -> listOf(new) }.map { it as? Statement.Compare ?: return false }
        if (parts.any { it.sides.count { side -> side.vars.isNotEmpty() } != 1 || it.sides.none { side -> side is Calc.Var } }) return false
        if (parts.all { it.isEquation }) return false
        val written = parts.flatMap { it.sides.zip(it.places.takeLast(it.sides.size)) }.filter { (side, _) -> side.vars.isEmpty() }.map { (side, place) -> side.at(emptyMap()) to place }
        if (written.none { (_, place) -> place != null && place < 1 }) return false
        fun shape(of: Statement, points: List<Measured>): Pair<List<Measured>, List<Boolean>> {
            val all = merged(points)
            if (all.isEmpty()) return all to listOf(holdsAt(of, unknown, Measured(0.37, 1e-16), emptyMap()))
            val inner = listOf(all.first().value - 1.37) + all.zipWithNext { a, b -> (a.value + b.value) / 2 } + (all.last().value + 1.37)
            // Where a number is too large to be told, nothing changes.
            fun at(x: Measured) = try { of.holds(mapOf(unknown to x), unknown) } catch (_: OutOfReach) { null }
            val found = inner.map { at(Measured(it, abs(it) * 1e-16)) }
            val inside = found.indices.map { i -> found[i] ?: found.take(i).lastOrNull { it != null } ?: found.drop(i).firstOrNull { it != null } ?: false }
            val at = all.mapIndexed { i, x -> at(x)?.takeIf { found[i] != null && found[i + 1] != null } ?: inside[i] }
            // Only those where something changes.
            val kept = all.indices.filter { inside[it] != at[it] || at[it] != inside[it + 1] }
            return kept.map { all[it] } to kept.flatMap { listOf(inside[it], at[it], inside[it + 1]) }
        }
        val (a, b) = shape(old, old.turns(unknown).points) to shape(new, written.map { it.first })
        return a.first.isNotEmpty() && a.second == b.second && a.first.size == b.first.size && a.first.zip(b.first).all { (real, says) ->
            real isAt says || abs(real.value - says.value) <= (written.firstOrNull { it.first isAt says }?.second?.takeIf { it < 1 } ?: return false) * 0.500001
        }
    }

    private fun holdsAt(statement: Statement, unknown: String, x: Measured, rest: Map<String, Measured>) = try { statement.holds(rest + (unknown to x), unknown) } catch (_: OutOfReach) { false }

    /** Whether [condition] leaves out no number that [of] says something about, `x > 0` for a logarithm, or none that it [holds] for. */
    fun isCondition(condition: Statement, of: Statement, holds: Boolean = false): Boolean {
        val unknown = (of.vars + condition.vars).singleOrNull() ?: return false
        val points = merged(of.turns(unknown).points + condition.turns(unknown).points)
        var isThere = false
        for (x in points + between(points).map { Measured(it, abs(it) * 1e-16) }) {
            val known = mapOf(unknown to x)
            val (isMeant, isIn) = try { (if (holds) of.holds(known) else of.isDefined(known)) to condition.holds(known) } catch (_: OutOfReach) { continue }
            if (isMeant) isThere = true
            if (isMeant && !isIn) return false
        }
        return isThere
    }

    private fun Calc.isDefined(known: Map<String, Measured>) = at(known).let { it.isThere && it.off <= 1e-4 * (1 + abs(it.value)) }
    private fun Statement.isDefined(known: Map<String, Measured>): Boolean = when (this) {
        is Statement.Compare -> sides.all { it.isDefined(known) }
        is Statement.Value -> of.isDefined(known)
        is Statement.AnyOf -> of.any { it.isDefined(known) }
        is Statement.AllOf -> of.all { it.isDefined(known) }
        else -> true
    }

    /** Whether there are numbers it says nothing about, as those a fraction or a root is not defined for. */
    private fun Statement.hasEdges(): Boolean = when (this) {
        is Statement.Compare -> sides.any { it.hasEdges() }
        is Statement.AnyOf -> of.any { it.hasEdges() }
        is Statement.AllOf -> of.any { it.hasEdges() }
        else -> false
    }
    private fun Calc.hasEdges(): Boolean = this is Calc.Div && b.vars.isNotEmpty() || this is Calc.Root && a.vars.isNotEmpty() || this is Calc.Fn && a.vars.isNotEmpty() || this is Calc.Pow && b.number()?.let { it.isWhole && it.sign > 0 } != true || parts.any { it.hasEdges() }

    /** One for each, the most exact. */
    private fun merged(points: List<Measured>): List<Measured> {
        val kept = ArrayList<Measured>()
        for (point in points.sortedBy { it.off }) if (kept.none { it isAt point }) kept += point
        return kept.sortedBy { it.value }
    }

    private fun between(points: List<Measured>): List<Double> {
        if (points.isEmpty()) return listOf(0.37)
        // Between two that are one, only found twice, there is nothing.
        // Not half way: between two roots of a sine there is a third one that was not found.
        val inner = points.zipWithNext().filter { (a, b) -> b.value - a.value > 1e-6 * (1 + abs(a.value)) }.map { (a, b) -> a.value + (b.value - a.value) * 0.4142 }
        return listOf(points.first().value - 1.37) + inner + (points.last().value + 1.37)
    }

    /** "x is 1.41" says no more than its digits do, and is right when a solution rounds to it. */
    private fun byValues(unknown: String, old: Statement, new: Statement): Outcome? {
        val written = new.values()?.takeIf { all -> all.any { it.second.second != null } } ?: return null
        val turns = old.turns(unknown)
        val right = turns.points.filter { holdsAt(old, unknown, it, emptyMap()) }.let(::merged)
        if (right.isEmpty()) return null
        val isAbout = generateSequence(listOf(new)) { all -> all.flatMap { if (it is Statement.AnyOf) it.of else emptyList() }.takeIf { it.isNotEmpty() } }.flatten()
            .any { it is Statement.Compare && it.links.any { (sign, _) -> sign == Sign.ABOUT } }
        fun fits(solution: Measured, value: Pair<Measured, Double?>) = solution isAt value.first || value.second?.let { abs(solution.value - value.first.value) <= it * (if (isAbout) 1.0001 else 0.500001) } == true
        val wrong = written.filter { (_, value) -> right.none { fits(it, value) } && !isNearRoot(old, unknown, value, isAbout) }
        val left = right.filter { solution -> written.none { (_, value) -> fits(solution, value) } }
        return when {
            wrong.isNotEmpty() && left.isEmpty() -> Outcome.Extra(unknown, wrong.map { it.second.first })
            wrong.isNotEmpty() -> Outcome.Different
            left.isNotEmpty() -> Outcome.Lost(unknown, left)
            written.all { (_, value) -> right.any { it isAt value.first } } -> Outcome.Same
            else -> Outcome.Rounded
        }
    }

    /** Far out only some numbers are tried, and a solution may have been missed that somebody has found. */
    private fun isNearRoot(of: Statement, unknown: String, value: Pair<Measured, Double?>, isAbout: Boolean): Boolean {
        val side = (of as? Statement.Compare)?.takeIf { it.isEquation }?.difference ?: return false
        val off = (value.second ?: return false) * (if (isAbout) 1.0001 else 0.500001)
        fun at(x: Double) = try { side.at(mapOf(unknown to Measured(x, abs(x) * 1e-16))).value } catch (_: OutOfReach) { Double.NaN }
        val (a, b) = at(value.first.value - off) to at(value.first.value + off)
        // Where it is not defined it changes its sign as well, but there it grows.
        return a * b < 0 && abs(a) < abs(at(value.first.value - 4 * off)) && abs(b) < abs(at(value.first.value + 4 * off))
    }

    /** One equation is the other times a number. */
    private fun areProportional(old: Statement, new: Statement): Boolean {
        val (a, b) = ((old as? Statement.Compare)?.takeIf { it.isEquation } ?: return false).difference to ((new as? Statement.Compare)?.takeIf { it.isEquation } ?: return false).difference
        val vars = (a.vars + b.vars).toList()
        val ratios = (0 until 24).mapNotNull { round ->
            val known = vars.withIndex().associate { (i, name) -> name to Measured(TRIED[(round * (i + 1) + i * 5) % 12] * (1 + round * 0.0171), 1e-16) }
            try { Calc.Div(a, b).at(known).takeIf { it.isThere } } catch (_: OutOfReach) { null }
        }
        return ratios.size >= 5 && ratios[0].value != 0.0 && ratios.all { it isAt ratios[0] }
    }

    /** [x] as one writes it, and whether that is all of it. */
    fun written(x: Measured): Pair<MathExpr, Boolean> {
        val exact = nice(x) ?: return decimal(x) to false
        return Polynomial.sum(listOf(exact.sign to exact.written())) to true
    }

    /** [x] rounded to a few places. */
    fun decimal(x: Measured): MathExpr = Polynomial.sum(listOf((if (x.value < 0) -1 else 1) to rounded(abs(x.value))))

    /** The fraction with a small number under it that [x] is, if it is one. */
    fun nice(x: Measured): Rational? {
        if (abs(x.value) > 1e9 || x.off > 1e-5) return null
        for (under in 1L..200L) {
            val over = kotlin.math.round(x.value * under)
            if (abs(over / under - x.value) <= 8 * x.off + 1e-12 * abs(x.value)) return Rational.of(over.toLong(), under)
        }
        return null
    }

    private fun rounded(size: Double): MathExpr {
        val digits = if (size >= 1000) 1 else if (size >= 0.01) 4 else 8
        var scale = 1L
        repeat(digits) { scale *= 10 }
        if (size > 1e12) return MathExpr.Number(kotlin.math.round(size).toLong().toString())
        return Rational.of(kotlin.math.round(size * scale).toLong(), scale).written(decimals = true).let { if (it is MathExpr.Number) it else MathExpr.Number("${size.toLong()}") }
    }
}
