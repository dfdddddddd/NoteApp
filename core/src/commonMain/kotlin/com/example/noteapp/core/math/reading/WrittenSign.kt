package com.example.noteapp.core.math.reading

import kotlin.math.max
import kotlin.math.min

/** Where something is. y goes down. */
internal data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    operator fun plus(other: Box) = Box(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))

    /** How much of the narrower one's width the two have in common, from 0 to 1. */
    fun sharesWidth(other: Box): Float = (min(right, other.right) - max(left, other.left)) / max(min(width, other.width), 0.001f)
}

internal fun Iterable<Box>.together(): Box = reduce(Box::plus)

/** A sign that was found: its strokes, its place, and what it may be. */
internal class WrittenSign(
    val strokeIds: List<String>, val box: Box, val guesses: List<SymbolGuess>,
    /** What a person said it is. */
    val said: String? = null,
    /** Of a root: where its hook is lowest and the root itself begins. */
    val hook: Float? = null,
) {
    fun with(guesses: List<SymbolGuess>) = WrittenSign(strokeIds, box, guesses, said, hook)

    val label: String get() = guesses.first().label

    /** The same strokes measured as another sign. */
    fun asIf(label: String) = if (label == this.label) this else with(listOf(SymbolGuess(label, chanceOf(label))))
    fun chanceOf(label: String): Float = guesses.firstOrNull { it.label == label }?.chance ?: 0f
}

/**
 * How large signs are and where they stand, in units of the size of the writing: a capital is 0.7 high.
 * Only for signs that stand on the line; the others are in the middle of it.
 */
internal object SignShape {
    /** How far above the line the middle of a minus sign is. */
    const val AXIS = 0.27f
    const val CAPITAL = 0.7f
    const val SMALL = 0.48f

    class Measure(val height: Float, val below: Float = 0f)

    private val TALL = Measure(CAPITAL)
    private val SHORT = Measure(SMALL)
    private val HANGING = Measure(0.7f, 0.22f)

    private val MEASURES: Map<String, Measure> = buildMap {
        for (it in "0123456789ABDEFGHIJMNQRTYbdhklti") put(it.toString(), TALL)
        for (it in listOf("\\Gamma", "\\Delta", "\\Lambda", "\\Xi", "\\Pi", "\\Sigma", "\\Omega", "\\nabla", "\\partial", "\\delta", "\\theta", "\\lambda", "\\hbar", "\\%", "!", "\\forall", "\\exists", "\\emptyset")) put(it, TALL)
        for (it in listOf("\\mathbb{R}", "\\mathbb{N}", "\\mathbb{Z}", "\\mathbb{Q}", "\\mathbb{C}", "\\perp", "\\angle")) put(it, TALL)
        for (it in listOf("a", "c", "e", "m", "n", "r", "s", "u", "v", "w", "x", "z", "\\alpha", "\\epsilon", "\\pi", "\\sigma", "\\tau", "\\omega", "\\infty")) put(it, SHORT)
        for (it in listOf("g", "p", "q", "y", "\\gamma", "\\mu", "\\eta", "\\rho")) put(it, HANGING)
        for (it in listOf("j", "f", "\\beta", "\\zeta", "\\xi", "\\phi", "\\psi")) put(it, Measure(0.9f, 0.2f))
    }

    /** One class for the small and the capital letter, as they look the same. */
    val EITHER_CASE: Set<String> = setOf("c", "k", "p", "s", "u", "v", "w", "x", "z")

    /** Null for what is not a letter or a digit, or has no fixed place. */
    fun of(label: String): Measure? = MEASURES[label]

    val BIG: Set<String> = setOf("\\Sigma", "\\Pi", "\\int", "\\oint")
    val OPENING: Map<String, String> = mapOf("(" to ")", "[" to "]", "\\{" to "\\}", "|" to "|")
    val BRACKETS: Set<String> = OPENING.keys + OPENING.values
    val RELATIONS: Set<String> = setOf(
        "=", "<", ">", "\\le", "\\ge", "\\ne", "\\approx", "\\sim", "\\equiv", "\\cong", "\\propto", "\\to", "\\mapsto", "\\Rightarrow", "\\Leftrightarrow",
        "\\notin", "\\subset", "\\subseteq",
    )
    /** Nothing is raised to a power or gets an index after one of these. */
    val WITHOUT_SCRIPTS: Set<String> = RELATIONS + setOf("+", "-", "\\pm", "\\mp", "\\div", "*", "/", ":", ";", ",", "\\cdot", "(", "[", "\\{", "\\cap", "\\setminus", "\\forall", "\\exists", "\\neg")
}
