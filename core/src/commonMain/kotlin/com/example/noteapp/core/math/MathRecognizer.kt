package com.example.noteapp.core.math

import com.example.noteapp.core.recognition.InkStroke

/** What a recogniser made of one sign: how sure it is from 0 to 1, what else it may be, and the strokes it was read from. */
class ReadSign(val sure: Float, val alternatives: List<String> = emptyList(), val strokeIds: List<String> = emptyList()) {
    /** Worth a second look by whoever wrote it. */
    val isDoubtful: Boolean get() = sure < DOUBTFUL

    companion object { const val DOUBTFUL: Float = 0.9f }
}

/**
 * What a recogniser read. The doubt is part of it: somebody must never be told of a mistake that is
 * the recogniser's.
 *
 * @param signs one for each of [MathLexer.tokens] of [latex], or nothing from one that does not say.
 * @param others other readings of the whole, the likelier first.
 */
class MathReading(val latex: String, val signs: List<ReadSign> = emptyList(), val others: List<String> = emptyList()) {
    val tokens: List<MathToken> = MathLexer.tokens(latex)
    val expr: MathParse = MathParser().parse(tokens)

    init { require(signs.isEmpty() || signs.size == tokens.size) { "${signs.size} signs for ${tokens.size}" } }

    /** The strokes that [part] of [expr] was read from. */
    fun strokesOf(part: MathExpr): Set<String> = signsOf(part).flatMapTo(LinkedHashSet()) { it.strokeIds }

    /** How sure the least sure sign in [part] is, or null when nothing is known. */
    fun surenessOf(part: MathExpr): Float? = signsOf(part).minOfOrNull { it.sure }

    private fun signsOf(part: MathExpr) = if (signs.isEmpty()) emptyList() else part.tokens?.map { signs[it] }.orEmpty()
}

/**
 * Reads handwritten maths: on the tablet, on the person's own computer or at a service. Everything
 * else is the same whichever it is, and can be tried without any.
 */
interface MathRecognizer {
    /** Reads one line, or several with `\\` between them. Null when it can make nothing of it; throws only for a fault. */
    suspend fun read(ink: List<InkStroke>): MathReading?
}
