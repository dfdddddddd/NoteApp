package com.example.noteapp.core.recognition

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathSigns
import com.example.noteapp.core.math.MathText
import com.example.noteapp.core.math.check.has
import com.example.noteapp.core.math.reading.InkLines
import kotlin.math.max
import kotlin.math.min

/** Reads handwritten maths for the search. */
interface EquationReader {
    /** Changes when the same strokes would be read differently: what a person has put right in them. */
    fun stampOf(strokeIds: List<String>): String

    /** The same for a whole note. */
    val stamp: String

    suspend fun read(ink: List<InkStroke>): MathReading?
}

/**
 * Finds the equations among a page's handwriting. Reading maths takes far longer than reading words, so it is only done where what
 * was read as words does not look like any: there are signs of maths in it, or beside it something no word could be made of.
 */
internal object EquationFinder {
    /**
     * The lines of writing that may be equations, each with all that belongs to it above and below.
     *
     * @param readings what each of [groups] was read as, the likeliest first, and nothing where nothing was
     */
    fun find(groups: List<StrokeGroup>, readings: List<List<String>>): List<StrokeGroup> {
        val kinds = readings.map(::kindOf)
        val left = groups.indices.filterTo(LinkedHashSet()) { kinds[it] != Kind.WORDS }
        val lines = ArrayList<StrokeGroup>()
        while (true) {
            val start = left.firstOrNull { kinds[it] == Kind.MATHS } ?: break
            left -= start
            val region = arrayListOf(start)
            var at = 0
            while (at < region.size) {
                val here = groups[region[at++]].bounds
                val beside = left.filter { isBeside(here, groups[it].bounds) }
                region += beside; left -= beside.toSet()
            }
            // In the order they were written in, which is how lines of working are told apart.
            val order = region.flatMapTo(HashSet()) { groups[it].strokeIds }
            val ink = groups.flatMap { it.strokes }.filter { it.id in order && it.x.isNotEmpty() }
            for (line in InkLines.split(ink)) lines += StrokeGroup(line, line.map { it.bounds }.reduce { a, b -> a.union(b) })
        }
        return lines
    }

    /** What an equation says, as somebody would type it. Empty when it is none. */
    fun textOf(reading: MathReading?): String {
        val said = MathParser().parseLines(reading?.latex ?: return "").mapNotNull { it.orNull() }
        return said.filter { !it.has { part -> part is MathExpr.Missing } && isWorthFinding(it) }.joinToString(" ") { MathText.of(it) }
    }

    /** A number or a letter by itself is no equation. */
    private fun isWorthFinding(expr: MathExpr): Boolean = expr.has { it is MathExpr.Relation || it is MathExpr.Sum || it is MathExpr.Fraction || it is MathExpr.Power || it is MathExpr.Root || it is MathExpr.Integral || it is MathExpr.Large || it is MathExpr.FunctionCall || it is MathExpr.Matrix }

    private enum class Kind { WORDS, UNCLEAR, MATHS }

    private fun kindOf(readings: List<String>): Kind {
        val best = readings.firstOrNull()?.trim().orEmpty()
        if (best.isEmpty()) return Kind.UNCLEAR
        val words = LETTERS.findAll(best).map { it.value.lowercase() }.filter { it !in MathSigns.FUNCTIONS && it !in OTHER_FUNCTIONS }.toList()
        val inWords = words.filter { it.length >= 3 }.sumOf { it.length }
        val signs = best.count { it in SIGNS }
        // "speed = way / time" is maths too, but one that the words already find.
        if (inWords > 3 * (signs + best.count(Char::isDigit)) || words.count { it.length >= 4 } >= 2 || words.count { it.length >= 3 } >= 3) return Kind.WORDS
        val isSaid = readings.any { reading -> reading.any { it in SIGNS } || LETTERS.findAll(reading).any { it.value.lowercase() in MathSigns.FUNCTIONS } }
        return if (isSaid) Kind.MATHS else Kind.UNCLEAR
    }

    /** Whether one goes on in the other: above it, below it or to the side, no further off than the writing is high. */
    private fun isBeside(a: RectPt, b: RectPt): Boolean {
        val size = max(min(max(a.height, a.width * 0.2f), max(b.height, b.width * 0.2f)), StrokeGrouper.MIN_SCALE_POINTS)
        val across = max(a.left, b.left) - min(a.right, b.right)
        val down = max(a.top, b.top) - min(a.bottom, b.bottom)
        return across < size && down < size
    }

    private val LETTERS = Regex("[\\u0041-\\u005A\\u0061-\\u007A\\u00C0-\\u024F]+")
    private const val SIGNS = "=+<>≤≥≠≈^√∫∑/×÷·*±²³"
    private val OTHER_FUNCTIONS = setOf("lim", "mod")
}
