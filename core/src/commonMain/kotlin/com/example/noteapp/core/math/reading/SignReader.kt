package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathSigns
import com.example.noteapp.core.math.ReadSign
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** A sign of LaTeX with what is known of where it came from. */
internal class ReadToken(val text: String, val sign: ReadSign)

/**
 * Makes an equation of signs and their places. Whatever takes others in is found first, from the
 * outside in: matrices, fractions, roots, sums with limits, accents. What is left is a row, read
 * from left to right, where each sign is on the line or above or below the one before it.
 *
 * It never fails: where nothing fits, signs simply follow each other.
 */
internal class SignReader {

    fun read(signs: List<WrittenSign>): List<ReadToken> = if (signs.isEmpty()) emptyList() else Level(bars(signs)).read()

    /** A | that bends a little looks like a bracket, but has another | to go with it and no bracket. */
    private fun bars(signs: List<WrittenSign>): List<WrittenSign> {
        fun lone(label: String, other: String) = signs.count { it.label == label } > signs.count { it.label == other }
        if (signs.count { it.label == "|" } % 2 == 0) return signs
        val bar = signs.first { it.label == "|" }
        val odd = signs.filter { it.said == null && (it.label == ")" && lone(")", "(") || it.label == "(" && lone("(", ")")) && it.box.height in bar.box.height * 0.6f..bar.box.height * 1.6f && it.box.width < it.box.height * 0.2f }
        return if (odd.size != 1) signs else signs.map { if (it === odd[0]) it.with(listOf(SymbolGuess("|", 0.7f)) + it.guesses.filter { guess -> guess.label != "|" }.map { guess -> SymbolGuess(guess.label, guess.chance * 0.3f) }) else it }
    }

    /**
     * A piece of a row. [axis] is where the middle of a minus sign beside it would be and [size] how
     * large the writing is there, 0.7 of it being a capital.
     */
    private class Piece(
        val box: Box, val axis: Float, val size: Float, val tokens: List<ReadToken>,
        /** The sign, when it is only one. */
        val sign: WrittenSign? = null,
        val takesScripts: Boolean = true,
        /** Its index and exponent stand beside a tall thing, and are not as high up as beside a letter. */
        val isTall: Boolean = false,
        val isFunction: Boolean = false,
        /** What it has already, above and below: an integral may have one limit under it and the other beside it. */
        val hasAbove: Boolean = false,
        val hasBelow: Boolean = false,
    )

    private inner class Level(signs: List<WrittenSign>, expected: Float? = null) {
        private val all = signs
        /** The middle of the row at the last sign that shows it. A comma or a dot does not. */
        private var middle: Float? = null

        /** Where the row turned out to have its middle: that of the first sign on the line. */
        private var axis = signs.map { it.box }.together().y

        private val left = signs.toMutableList()
        private val made = ArrayList<Piece>()
        private val size = sizeOf(signs, expected)

        fun read(): List<ReadToken> {
            matrices()
            fractionsAndRoots()
            limits()
            functions()
            accents()
            return row(made + left.map(::piece))
        }

        private fun inside(signs: Collection<WrittenSign>, expected: Float = size): List<ReadToken> = insideAt(signs, expected).first

        /** Also with the middle of the row that was found. */
        private fun insideAt(signs: Collection<WrittenSign>, expected: Float = size): Pair<List<ReadToken>, Float?> {
            left -= signs.toSet()
            if (signs.isEmpty()) return emptyList<ReadToken>() to null
            val level = Level(signs.sortedBy { it.box.left }, expected)
            return level.read() to level.axis
        }

        private fun piece(sign: WrittenSign): Piece {
            val label = sign.label
            val measure = SignShape.of(label)
            if (measure == null) {
                val tall = label in SignShape.BRACKETS || label in SignShape.BIG
                return Piece(sign.box, sign.box.y, size, emptyList(), sign, label !in SignShape.WITHOUT_SCRIPTS, isTall = tall && sign.box.height > size)
            }
            val capital = isCapital(sign)
            val own = sign.box.height / (if (capital) SignShape.CAPITAL else measure.height)
            // People do not write every letter to measure.
            val near = own.coerceIn(size * 0.55f, size * 1.4f)
            val line = sign.box.bottom - (if (capital) 0f else measure.below) * near
            return Piece(sign.box, line - SignShape.AXIS * near, near, emptyList(), sign, label !in SignShape.WITHOUT_SCRIPTS)
        }

        /** Whether a sign that looks the same small and large is the large one. */
        private fun isCapital(sign: WrittenSign): Boolean = if (sign.said != null) sign.label in SignShape.EITHER_CASE && sign.said == sign.label.uppercase() else when (sign.label) {
            !in SignShape.EITHER_CASE -> false
            // As high as the small one, and only the small one hangs below the line.
            "p" -> !hangs(sign)
            // A capital X is rare, and people write their x large.
            "x" -> sign.box.height > size * 1.6f
            else -> sign.box.height > size * 0.59f
        }

        private fun hangs(sign: WrittenSign): Boolean {
            val beside = all.filter { it !== sign && (it.label in SignShape.WITHOUT_SCRIPTS && it.label !in NO_LINE || it.label != "p" && it.box.height > size * 0.4f && SignShape.of(it.label) != null) }
                .filter { it.box.bottom > sign.box.top && it.box.top < sign.box.bottom }.minByOrNull { abs(it.box.x - sign.box.x) } ?: return true
            val measure = SignShape.of(beside.label)
            val line = if (measure == null) beside.box.y + SignShape.AXIS * size else beside.box.bottom - measure.below * size
            return sign.box.bottom > line + size * 0.1f
        }

        // ------------------------------------------------------------------- what takes others in

        /** Rows between tall brackets, or after a tall brace that never closes. */
        private fun matrices() {
            while (true) {
                val open = left.filter { it.label in SignShape.OPENING && it.box.height > size * 0.95f }.sortedBy { it.box.left }.firstNotNullOfOrNull { open ->
                    val after = left.filter { it.box.left >= open.box.x && it !== open && it.box.y in open.box.top..open.box.bottom }
                    val close = after.filter { it.label == SignShape.OPENING[open.label] && it.box.height in open.box.height * 0.7f..open.box.height * 1.4f }.minByOrNull { it.box.left }
                    if (close == null && open.label != "\\{") return@firstNotNullOfOrNull null
                    val inner = if (close == null) after else after.filter { it !== close && it.box.x < close.box.x }
                    val rows = rows(if (close == null) inner else inner.filter { !isParting(it, open) }, min(1f, open.box.height / size / 1.5f))
                    // Low ones have to be clearly in two rows, or a letter with its index in brackets would be.
                    val apart = open.box.height > size * 1.35f || rows.zipWithNext().all { (a, b) -> a.maxOf { it.box.bottom } < b.minOf { it.box.top } }
                    if (rows.size < 2 || !apart) null else Triple(open, close, rows)
                } ?: return
                val (first, close, rows) = open
                val tokens = ArrayList<ReadToken>()
                val box = (rows.flatten().map { it.box } + listOfNotNull(first, close).map { it.box }).together()
                val outer = ReadSign(listOfNotNull(first, close).minOf { it.guesses[0].chance }, strokeIds = first.strokeIds + close?.strokeIds.orEmpty())
                // `(1 2 | 3)`: the sides of some equations.
                val bar = if (close == null) null else left.filter { it !== first && it !== close && it.box.x in first.box.x..close.box.x && isParting(it, first) }.singleOrNull()
                val columns = if (close == null) rows.map { listOf(it) } else columns(rows)
                left -= listOfNotNull(first, close, bar).toSet()
                if (bar == null && first.label == "(" && rows.size == 2 && columns.all { it.size == 1 }) {
                    // A vector of two numbers looks the same, and nothing here can tell.
                    tokens += ReadToken("\\binom", outer)
                    for (row in columns) tokens += braced(inside(row[0]))
                } else {
                    val kind = when { close == null -> "cases"; first.label == "(" -> "pmatrix"; first.label == "[" -> "bmatrix"; first.label == "|" -> "vmatrix"; else -> "Bmatrix" }
                    tokens += ReadToken("\\begin{$kind}", outer)
                    for ((r, row) in columns.withIndex()) {
                        if (r > 0) tokens += unseen("\\\\")
                        for ((c, cell) in row.withIndex()) { if (c > 0) tokens += unseen("&"); tokens += inside(cell)
                            if (bar != null && row.getOrNull(c + 1)?.let { next -> cell.maxOf { it.box.right } < bar.box.x + size * 0.1f && next.minOf { it.box.left } > bar.box.x - size * 0.1f } == true) tokens += listOf(unseen("&"), if (r == 0) ReadToken("|", ReadSign(bar.guesses[0].chance, strokeIds = bar.strokeIds)) else unseen("|"))
                        }
                    }
                    tokens += ReadToken("\\end{$kind}", outer)
                }
                made += Piece(box, box.y, size, tokens, isTall = true)
            }
        }

        /** A line down through all rows of a table, not a bar in one of them. */
        private fun isParting(sign: WrittenSign, open: WrittenSign) = open.label != "|" && sign.label in BAR_LIKE && sign.box.height > open.box.height * 0.65f && sign.box.height > size * 1.35f && sign.box.width < sign.box.height * 0.2f

        /** In lines one below the other, or all in one. */
        private fun rows(signs: List<WrittenSign>, scale: Float): List<List<WrittenSign>> {
            // A fraction or a sum with its limits is high as well, and is one thing.
            val bars = signs.filter { bar -> bar.label == "-" && fraction(bar, signs) != null }
            fun whole(sign: WrittenSign) = bars.filter { sign.box.x in it.box.left..it.box.right && abs(sign.box.y - it.box.y) < size * 1.4f }.maxByOrNull { it.box.width } ?: sign
            val plain = signs.filter { whole(it) === it && (it.box.height > size * scale * 0.35f || it.label == "-" || it.label == "=") && it.label !in SignShape.BIG }.sortedBy { it.box.y }
            if (plain.isEmpty()) return listOf(signs)
            val lines = arrayListOf(arrayListOf(plain[0]))
            for (sign in plain.drop(1)) {
                val middle = lines.last().map { it.box.y }.average().toFloat()
                if (sign.box.y - middle > size * scale * 0.62f) lines += arrayListOf(sign) else lines.last() += sign
            }
            val middles = lines.map { line -> line.map { it.box.y }.average().toFloat() }
            val rows = List(lines.size) { ArrayList<WrittenSign>() }
            for (sign in signs) rows[middles.indices.minBy { abs(middles[it] - whole(sign).box.y) }] += sign
            return rows
        }

        /** Each row cut where all of them have a gap. Not cut at all when the rows do not come out alike. */
        private fun columns(rows: List<List<WrittenSign>>): List<List<List<WrittenSign>>> {
            val all = rows.flatten().sortedBy { it.box.left }
            val cuts = ArrayList<Float>()
            var end = all[0].box.right
            for (sign in all) {
                if (sign.box.left - end > size * 0.35f) cuts += (sign.box.left + end) / 2
                end = max(end, sign.box.right)
            }
            val cut = rows.map { row -> row.groupBy { sign -> cuts.count { it < sign.box.x } } }
            return if (cut.all { it.size == cuts.size + 1 }) cut.map { row -> row.entries.sortedBy { it.key }.map { it.value } } else rows.map { listOf(it) }
        }

        /** What is above and below [bar], or null when it is only a minus. */
        private fun fraction(bar: WrittenSign, signs: List<WrittenSign>): Pair<List<WrittenSign>, List<WrittenSign>>? {
            val reach = size * 0.12f
            val within = signs.filter { it !== bar && it.box.x > bar.box.left - reach && it.box.x < bar.box.right + reach }
            val above = within.filter { it.box.y < bar.box.y }
            val below = within.filter { it.box.y > bar.box.y }
            if (above.isEmpty() || below.isEmpty()) return null
            val (top, bottom) = above.maxOf { it.box.bottom } to below.minOf { it.box.top }
            if (bar.box.y - top > size * 0.55f || bottom - bar.box.y > size * 0.55f) return null
            return open(above, signs, bar) to open(below, signs, bar)
        }

        /** With the bracket that closes what one of [part] opens, when the bar was drawn too short for it. */
        private fun open(part: List<WrittenSign>, signs: List<WrittenSign>, bar: WrittenSign): List<WrittenSign> {
            val found = part.toMutableList()
            // Also what goes on beyond the end of a short bar without coming up to the middle of the row.
            while (true) {
                val end = found.maxOf { it.box.right }
                val below = part[0].box.y > bar.box.y
                val roof = found.filter { it.label == "\\sqrt" }.map { it.box }
                val under = signs.filter { it !in found && it !== bar && roof.any { root -> it.box.x in root.left..root.right && it.box.y in root.top..root.bottom } }
                if (under.isNotEmpty()) { found += under; continue }
                found += signs.firstOrNull { it !in found && it !== bar && SignShape.of(it.label) != null && it.box.left > end - size * 0.15f && it.box.left < max(end + size * 0.4f, bar.box.right + size * 0.15f) && it.box.x > bar.box.right && it.box.left < end + size * 0.7f && (if (below) it.box.top > bar.box.y else it.box.bottom < bar.box.y) } ?: break
            }
            while (found.count { it.label == "(" } > found.count { it.label == ")" }) {
                val end = found.maxOf { it.box.right }
                val next = signs.filter { it !in found && it !== bar && it.box.left > end - size * 0.2f && it.box.left < end + size * 0.5f && (it.box.y > bar.box.y) == (part[0].box.y > bar.box.y) && abs(it.box.y - bar.box.y) > size * 0.25f }.minByOrNull { it.box.left } ?: return part
                found += next
                if (next.label == ")") signs.firstOrNull { it.label == "!" && it !in found && it.box.left in next.box.x..next.box.right + size * 0.4f && it.box.top < next.box.bottom && it.box.bottom > next.box.top }?.let { found += it }
            }
            return found
        }

        private fun fractionsAndRoots() {
            for (sign in left.filter { it.label == "-" || it.label == "\\sqrt" }.sortedByDescending { it.box.width }) {
                if (sign !in left) continue
                val box = sign.box
                if (sign.said == "-") continue
                if (sign.label == "-") {
                    val (above, below) = fraction(sign, left) ?: continue
                    left -= sign
                    val whole = (above + below + sign).map { it.box }.together()
                    // The two are written alike, often smaller than the rest: beside an m, a V is seen to be one.
                    val inner = sizeOf(above + below, size)
                    made += Piece(whole, box.y, size, listOf(seen("\\frac", sign)) + braced(inside(above, inner)) + braced(inside(below, inner)), isTall = true)
                } else {
                    left -= sign
                    // The hook takes up about half the size of the writing.
                    val hook = minOf(size * 0.45f, box.width * 0.4f)
                    // Or as long as somebody made it, to have room for the degree above it.
                    fun isOnHook(it: Box) = sign.hook != null && it.x in box.left..sign.hook && it.height < size && it.bottom < box.y + box.height * 0.2f
                    val degree = left.filter { isOnHook(it.box) || it.box.height < size * 0.6f && it.box.x > box.left - size * 0.45f && it.box.x < box.left + hook && it.box.bottom < box.y + size * 0.1f }
                    val under = left.filter { it !in degree && it.box.x > box.left + hook * 0.6f && it.box.x < box.right + size * 0.08f && it.box.y > box.top - size * 0.05f && it.box.y < box.bottom + size * 0.2f }
                    val whole = (under + degree + sign).map { it.box }.together()
                    val tokens = arrayListOf(seen("\\sqrt", sign))
                    if (degree.isNotEmpty()) tokens += listOf(unseen("[")) + inside(degree, size * SCRIPT) + unseen("]")
                    val (body, middle) = insideAt(under)
                    tokens += braced(body)
                    made += Piece(whole, middle ?: box.y, size, tokens)
                }
            }
        }

        /** Above and below a sum, a product or an integral, and below a limit. */
        private fun limits() {
            for (big in left.filter { it.label == "\\Sigma" || it.label == "\\Pi" || it.label == "\\int" || it.label == "\\oint" }) {
                if (big !in left) continue
                // An s in one long stroke looks like an integral.
                if (big.label == "\\int" && big.said == null && NAMES.any { it[0] == 's' && spelled(it, big) != null }) continue
                if (big.said == "\\Sigma" || big.said == "\\Pi") continue
                val over = beside(big.box, above = true)
                val under = beside(big.box, above = false)
                val isLarge = big.box.height > size * 1.1f || over.isNotEmpty() || under.isNotEmpty() || big.said != null
                val name = when (big.label) { "\\Sigma" -> if (isLarge) "\\sum" else continue; "\\Pi" -> if (isLarge) "\\prod" else continue; else -> big.label }
                left -= big
                val tokens = arrayListOf(seen(name, big))
                if (under.isNotEmpty()) tokens += listOf(unseen("_")) + braced(inside(under, size * SCRIPT))
                if (over.isNotEmpty()) {
                    left -= over.toSet()
                    tokens += listOf(unseen("^")) + braced(inside(over.singleOrNull()?.let { listOf(orTwo(it)) } ?: over, size * SCRIPT))
                }
                made += Piece(big.box, big.box.y, size, tokens, takesScripts = over.isEmpty() || under.isEmpty(), isTall = true, hasAbove = over.isNotEmpty(), hasBelow = under.isNotEmpty())
            }
            for (l in left.filter { chance(it, 'l') > 0.02f }.sortedBy { it.box.left }) {
                val letters = spelled("lim", l) ?: continue
                left -= letters.toSet()
                val box = letters.map { it.box }.together()
                val under = beside(box, above = false)
                val tokens = arrayListOf(named("\\lim", letters))
                if (under.isNotEmpty()) tokens += listOf(unseen("_")) + braced(inside(under, size * SCRIPT))
                made += Piece(box, box.bottom - SignShape.AXIS * size, size, tokens, takesScripts = under.isEmpty(), isFunction = true)
            }
        }

        /** The row of small signs right above or below [box], and what continues it to either side. */
        private fun beside(box: Box, above: Boolean): List<WrittenSign> {
            val there = left.filter { sign ->
                val far = if (above) box.top - sign.box.bottom else sign.box.top - box.bottom
                val beyond = if (above) sign.box.y < box.top else sign.box.y > box.bottom
                beyond && far < size * 0.6f && sign.box.height < size * 0.85f
            }.sortedBy { it.box.left }
            val middle = there.filter { it.box.right > box.left && it.box.left < box.right }
            if (middle.isEmpty()) return emptyList()
            var reach = middle.map { it.box }.together()
            val found = middle.toMutableSet()
            while (true) {
                // There is more room around an equals sign or an arrow than between letters.
                fun room(a: WrittenSign, b: WrittenSign) = size * if (a.label in SignShape.WITHOUT_SCRIPTS || b.label in SignShape.WITHOUT_SCRIPTS) 0.65f else 0.3f
                val (first, last) = found.minBy { it.box.left } to found.maxBy { it.box.right }
                val next = there.firstOrNull { it !in found && it.box.left < reach.right + room(it, last) && it.box.right > reach.left - room(it, first) } ?: break
                found += next
                reach += next.box
            }
            return found.sortedBy { it.box.left }
        }

        private fun functions() {
            for (first in left.sortedBy { it.box.left }) {
                if (first !in left) continue
                val (name, letters) = NAMES.firstNotNullOfOrNull { name -> spelled(name, first)?.let { name to it } } ?: continue
                left -= letters.toSet()
                val box = letters.map { it.box }.together()
                val pieces = letters.map(::piece)
                val text = if (name in MathSigns.LATEX_FUNCTIONS) "\\$name" else "\\mathrm{$name}"
                made += Piece(box, pieces.map { it.axis }.sorted()[(pieces.size - 1) / 2], pieces.maxOf { it.size }, listOf(named(text, letters)), isFunction = true)
            }
        }

        /** The signs from [first] on that spell [name], close together on one line. */
        private fun spelled(name: String, first: WrittenSign): List<WrittenSign>? {
            val found = arrayListOf(first)
            for ((i, letter) in name.withIndex()) {
                if (i > 0) {
                    val last = found.last()
                    val next = left.filter { it !in found && it.box.x > last.box.x && it.box.left < last.box.right + size * 0.45f && it.box.top < last.box.bottom && it.box.bottom > last.box.top && it.box.height > size * 0.25f }
                    found += next.minByOrNull { it.box.left } ?: return null
                }
                if (chance(found.last(), letter) < 0.02f) return null
            }
            // An index is no part of a name.
            val lines = found.mapIndexed { i, sign -> piece(sign.asIf(if (name[i] == 'o') "0" else name[i].toString())) }.map { it.axis + SignShape.AXIS * it.size }
            if (lines.max() - lines.min() > size * (if (name.length > 2) 0.38f else 0.15f)) return null
            // The name of a function is likelier than three strange signs in a row that look like it.
            val share = found.withIndex().map { (i, sign) -> chance(sign, name[i]) / sign.guesses[0].chance }
            return found.takeIf { share.count { it >= 1f } * 2 >= name.length || name.length > 2 && share.sumOf { ln(min(it, 1f)).toDouble() } / name.length > ln(0.15) }
        }

        private fun chance(sign: WrittenSign, letter: Char): Float = when (letter) {
            'o' -> sign.chanceOf("0")
            'l' -> max(sign.chanceOf("l"), maxOf(sign.chanceOf("1"), sign.chanceOf("|"), sign.chanceOf("I"), sign.chanceOf("/")) * 0.5f)
            else -> sign.chanceOf(letter.toString())
        }

        private fun accents() {
            for (mark in left.filter { it.label in ACCENTS && it.said == null }.sortedByDescending { it.box.width }) {
                if (mark !in left || mark.box.height > size * 0.5f) continue
                val under = left.filter { it !== mark && SignShape.of(it.label) != null && it.box.y > mark.box.y && it.box.top - mark.box.bottom < size * 0.4f && it.box.top > mark.box.y - size * 0.12f && it.box.sharesWidth(mark.box) > 0.55f }
                    .sortedBy { it.box.left }
                if (under.isEmpty()) continue
                val lowest = under.maxOf { it.box.bottom }
                if (under.any { it.box.bottom < lowest - size * 0.35f }) continue
                val whole = under.map { it.box }.together()
                if (mark.box.width < whole.width * 0.5f && mark.label != "\\cdot" && mark.label != "\\Lambda") continue
                val name = ACCENTS.getValue(mark.label).let { if (under.size > 1) LONG[it] ?: it else it }
                left -= mark
                val at = piece(under[0])
                left -= under.toSet()
                // Vectors are called u, v and w and hardly ever U, V and W.
                val body = if (name == "\\vec" && under.size == 1 && under[0].said == null && under[0].label in VECTORS)
                    token(under[0], null, null).let { listOf(ReadToken(under[0].label, ReadSign(it.sign.sure, (listOf(under[0].label.uppercase()) + it.sign.alternatives).distinct() - under[0].label, it.sign.strokeIds))) }
                else if (under.size == 1) listOf(token(under[0], null, null)) else Level(under, size).read()
                made += Piece(whole + mark.box, at.axis, at.size, listOf(seen(name, mark)) + braced(body))
            }
        }

        // ------------------------------------------------------------------------------ the row

        private fun row(pieces: List<Piece>): List<ReadToken> {
            val out = ArrayList<ReadToken>()
            val waiting = pieces.sortedBy { it.box.left + it.box.width * 0.2f }.toMutableList()
            var before: Piece? = null
            while (waiting.isNotEmpty()) {
                var base = waiting.removeAt(0)
                if (before == null) axis = base.axis
                if (before != null && before.sign?.label !in NO_LINE) middle = before.axis
                val (above, below) = ArrayList<Piece>() to ArrayList<Piece>()
                if (base.takesScripts) while (waiting.isNotEmpty()) {
                    val next = waiting[0]
                    val last = (above + below).maxByOrNull { it.box.right }
                    if (last != null && next.box.left - max(last.box.right, base.box.right) > size * 1.2f) break
                    when (place(next, base, above, below)) {
                        1 -> if (base.hasAbove) break else above += next
                        -1 -> if (base.hasBelow) break else below += next
                        else -> break
                    }
                    waiting.removeAt(0)
                }
                // A minus that nothing follows up there is one of the row: 5x - 3, with the x a little low.
                for (script in listOf(above, below)) if (script.singleOrNull()?.sign?.label in SIGNS && waiting.isNotEmpty() && waiting[0].sign?.label !in SignShape.WITHOUT_SCRIPTS + SignShape.BRACKETS) waiting.add(0, script.removeAt(0))
                // Who writes a prime writes it after an f far more often than after an F.
                if (above.isNotEmpty() && above.all { it.sign?.label in PRIMES } && base.sign?.label == "F" && base.sign.said == null && base.sign.chanceOf("f") > 0.03f) base = piece(base.sign.with(base.sign.guesses.sortedByDescending { it.label == "f" }))
                out += tokens(base, before, waiting.firstOrNull().takeIf { above.isEmpty() && below.isEmpty() })
                if (below.isNotEmpty()) out += listOf(unseen("_")) + braced(script(below))
                val primes = above.takeWhile { it.sign != null && it.sign.label in PRIMES }
                if (primes.isNotEmpty() && primes.size == above.size) for (prime in primes) out += seen("'", prime.sign!!)
                else if (above.isNotEmpty()) {
                    val only = above.singleOrNull()?.sign
                    if (only != null) above[0] = piece(orTwo(only))
                    val degree = only != null && only.label == "0" && only.box.height < size * 0.36f && base.sign?.label?.singleOrNull()?.isDigit() == true
                    out += listOf(unseen("^")) + braced(if (degree) listOf(seen("\\circ", only!!)) else script(above))
                }
                before = base
            }
            return dots(out)
        }

        /** Of all that stands above something by itself, a 2 is by far the likeliest. */
        private fun orTwo(sign: WrittenSign) =
            if (sign.said == null && sign.label in LIKE_TWO && sign.chanceOf("2") * 6 > sign.guesses[0].chance) sign.with(sign.guesses.sortedByDescending { it.label == "2" }) else sign

        /** An index or exponent is written smaller, so it is measured anew. */
        private fun script(pieces: List<Piece>): List<ReadToken> {
            if (pieces.all { it.sign != null }) return Level(pieces.map { it.sign!! }, size * SCRIPT).read()
            return row(pieces)
        }

        private fun isLog(piece: Piece) = piece.isFunction && piece.tokens.singleOrNull()?.text == "\\log"

        /** 1 above the line of [base], -1 below it, 0 on it. */
        private fun place(next: Piece, base: Piece, above: List<Piece>, below: List<Piece>): Int {
            // Nothing is raised to the power of an equals sign.
            if (above.isEmpty() && (below.isEmpty() || next.box.y < base.box.bottom) && (next.sign?.label in SignShape.RELATIONS || next.sign?.label == "\\pm")) return 0
            val s = base.size
            val box = next.box
            if (base.isTall) {
                val within = if (base.sign?.label in SignShape.BIG || base.sign == null) 0.3f else 0.28f
                if (box.height > base.box.height * 0.75f) return 0
                if (box.y < base.box.top + base.box.height * within && box.bottom < base.axis) return 1
                if (box.y > base.box.bottom - base.box.height * within && box.top > base.axis - s * 0.1f) return -1
                return 0
            }
            val label = next.sign?.label
            val line = base.axis + SignShape.AXIS * s
            if (label == "," || label == "\\cdot" || label == ";" || label == ":") {
                // It hangs below the line by itself, so only what is well below is part of an index.
                val low = below.lastOrNull()?.box
                if (low != null && box.top > line - s * 0.12f && box.y > low.y) return -1
                return 0
            }
            if (label != null && SignShape.of(label) == null) {
                val far = if (label in SignShape.BRACKETS) 0.32f else if (label in PRIMES) 0.12f else 0.24f
                val off = box.y - base.axis
                if (box.height > s * 1.1f) return 0
                // In the middle of the row, even if the letter before it is not.
                if (abs(box.y - axis) < s * 0.12f) return 0
                return if (off < -far * s) 1 else if (off > far * s) -1 else 0
            }
            if (next.sign == null && !next.isFunction) {
                val off = next.axis - base.axis
                return if (off < -0.24f * s && box.bottom < line) 1 else if (off > 0.24f * s && box.top > base.axis - s * 0.25f) -1 else 0
            }
            val stands = next.axis + SignShape.AXIS * next.size
            val isSmall = next.size < s * 0.85f
            // A number has no index: what hangs a little after one is only written lower.
            val isNumber = base.sign?.label?.singleOrNull()?.isDigit() == true
            // The base of a logarithm, small but not low.
            if (isLog(base) && above.isEmpty() && box.top > base.box.top + s * 0.1f && (if (below.isEmpty()) next.size < s * 0.6f else box.height < below.last().box.height * 1.6f && box.left < below.last().box.right + s * 0.2f)) return -1
            // What does not stand out at the top is a sign that was written a little higher, and no exponent.
            val standsOut = box.top < base.box.top - s * 0.04f || box.bottom < base.box.y - s * 0.08f
            if (base.sign?.label == "d" && label in VARIABLES) return 0
            return when {
                standsOut && stands < line - s * (if (isSmall) 0.2f else 0.3f) -> 1
                !isNumber && stands > line + s * (if (isSmall) 0.09f else 0.22f) && box.top > line - s * 0.52f -> -1
                else -> 0
            }
        }

        private fun tokens(piece: Piece, before: Piece?, after: Piece?): List<ReadToken> = piece.sign?.let { listOf(token(it, before, after)) } ?: piece.tokens

        /** The sign by its meaning: from what it looks like, how large it is and what is beside it. */
        private fun token(sign: WrittenSign, before: Piece?, after: Piece?): ReadToken {
            if (sign.said != null && sign.said !in STRUCTURES) return ReadToken(sign.said, ReadSign(1f, strokeIds = sign.strokeIds))
            val meant = meanings(sign, sign.label, before, after)
            val others = meant.drop(1) + sign.guesses.drop(1).takeWhile { it.chance >= 0.02f }.filter { it.label != SymbolClassifier.JUNK }.map { meanings(sign, it.label, before, after)[0] }
            return ReadToken(meant[0], ReadSign(sign.guesses[0].chance, others.distinct().filter { it != meant[0] }.take(MOST_OTHERS), sign.strokeIds))
        }

        private fun meanings(sign: WrittenSign, label: String, before: Piece?, after: Piece?): List<String> {
            fun isDigit(piece: Piece?) = piece?.sign?.label?.singleOrNull()?.isDigit() == true
            fun isArrow(piece: Piece?) = piece?.tokens?.firstOrNull()?.text == "\\vec"
            val tall = if (label == sign.label && label in SignShape.EITHER_CASE) isCapital(sign) else sign.box.height > size * 0.6f
            return when (label) {
                "x" -> if (isDigit(before) && isDigit(after) || isArrow(before) && isArrow(after)) listOf("\\times", "x") else if (tall) listOf("X", "x") else listOf("x", "\\times", "X")
                "c", "k", "p", "s", "u", "v", "w", "z" -> {
                    val letters = if (tall && label != "k") listOf(label.uppercase(), label) else listOf(label, label.uppercase())
                    letters + when (label) { "u" -> listOf("\\cup"); "v" -> listOf("\\nu", "\\lor"); "k" -> listOf("\\kappa"); else -> emptyList() }
                }
                "0" -> listOf("0", "o", "O")
                "\\cdot" -> {
                    val low = middle.let { it != null && sign.box.y > it + size * 0.13f }
                    if (low) listOf(".", "\\cdot") else listOf("\\cdot", ".")
                }
                "\\epsilon" -> {
                    val next = after?.sign?.label
                    if (before != null && next != null && (next in SignShape.OPENING || next.startsWith("\\mathbb"))) listOf("\\in", "\\varepsilon") else listOf("\\varepsilon", "\\in")
                }
                "\\phi" -> listOf("\\varphi", "\\Phi")
                "\\theta" -> listOf("\\theta", "\\Theta")
                "\\psi" -> listOf("\\psi", "\\Psi")
                "\\Lambda" -> if (tall) listOf("\\Lambda", "\\land") else listOf("\\land", "\\Lambda")
                "\\neg" -> listOf("\\neg")
                // The network does not know an L, and takes one for this. It is by far the likelier.
                "\\angle" -> listOf("L", "\\angle")
                else -> listOf(label)
            }
        }

        /** Three dots in a row are one sign. */
        private fun dots(tokens: List<ReadToken>): List<ReadToken> {
            val out = ArrayList<ReadToken>()
            var i = 0
            while (i < tokens.size) {
                val three = tokens.subList(i, minOf(i + 3, tokens.size))
                if (three.size == 3 && three.all { it.text == "." || it.text == "\\cdot" }) {
                    out += ReadToken(if (three[0].text == ".") "\\dots" else "\\cdots", ReadSign(three.minOf { it.sign.sure }, strokeIds = three.flatMap { it.sign.strokeIds }))
                    i += 3
                } else out += tokens[i++]
            }
            return out
        }
    }

    companion object {
        private const val MOST_OTHERS = 4
        /** What is nothing by itself: where the rest does not fit, it is only what it looks like. */
        private val STRUCTURES = setOf("\\frac", "\\sum", "\\prod")
        private val LIKE_TWO = setOf("r", "z", "\\sim", "\\Omega", "\\eta", "\\partial", "\\cap")
        private val VECTORS = setOf("u", "v", "w")
        private val VARIABLES = setOf("x", "y", "z", "t", "u", "v", "s", "r")
        private val PRIMES = setOf("/", ",")
        private val ACCENTS = mapOf("-" to "\\bar", "\\to" to "\\vec", "\\Lambda" to "\\hat", "\\sim" to "\\tilde", "\\cdot" to "\\dot")
        private val LONG = mapOf("\\bar" to "\\overline", "\\vec" to "\\overrightarrow")

        /** The longest first, or arcsin would be read as arc and sine. */
        private val NAMES = (MathSigns.LATEX_FUNCTIONS + listOf("tg", "cotg", "arctg", "arccotg") - setOf("deg", "arg", "dim", "ker")).sortedByDescending { it.length }

        private fun unseen(text: String) = ReadToken(text, ReadSign(1f))
        private fun seen(text: String, sign: WrittenSign) = ReadToken(text, ReadSign(sign.guesses[0].chance, strokeIds = sign.strokeIds))
        private fun named(text: String, letters: List<WrittenSign>) = ReadToken(text, ReadSign(letters.minOf { it.guesses[0].chance }, strokeIds = letters.flatMap { it.strokeIds }))
        private fun braced(tokens: List<ReadToken>) = listOf(unseen("{")) + tokens + unseen("}")

        private val SIGNS = setOf("-", "+", "\\pm")
        /** What a long line may be read as. */
        private val BAR_LIKE = setOf("|", "1", "l", "I")
        private val NO_LINE = setOf(",", ";", "\\cdot", "(", "[", "\\{")
        private const val SCRIPT = 0.68f

        /**
         * How large the writing is: the size that explains the most signs, each as a small letter, a
         * capital where it looks the same, or an index or exponent. [expected] settles it for a few signs that
         * are a part of something: a single v does not say whether it is a V.
         */
        fun sizeOf(signs: List<WrittenSign>, expected: Float?): Float {
            // Of each sign: the sizes it may stand for, and how unlikely that is by itself.
            val readings = signs.mapNotNull { sign ->
                val height = max(sign.box.height, 0.001f)
                val measure = SignShape.of(sign.label) ?: return@mapNotNull null
                val own = arrayListOf(height / measure.height to 0f)
                if (sign.label in SignShape.EITHER_CASE && sign.label != "p") own += height / SignShape.CAPITAL to (if (sign.label == "x") 0.5f else 0.25f)
                own + own.map { (size, cost) -> size / SCRIPT to cost + 0.15f }
            }
            if (readings.isEmpty()) return expected ?: signs.maxOf { max(it.box.height, it.box.width * 0.6f) } / SignShape.CAPITAL * 0.8f
            fun surprise(size: Float) = if (expected == null) 0f else min(abs(ln(size / expected)), 0.8f) * 0.9f
            return readings.flatten().minBy { (size, _) -> surprise(size) + readings.sumOf { own -> own.minOf { (it, cost) -> min(abs(ln(it / size)) + cost, 0.8f) }.toDouble() } }.first
        }
    }
}
