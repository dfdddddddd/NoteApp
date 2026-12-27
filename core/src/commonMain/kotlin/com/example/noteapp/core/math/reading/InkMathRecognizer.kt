package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathRecognizer
import com.example.noteapp.core.math.ReadSign
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.recognition.InkStroke
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Reads maths on the device itself: ink into lines, strokes into signs, signs into an equation. Only
 * telling one sign from another is learned; all the rest is rules, so there is nothing to train them with
 * and a mistake of theirs can be found and put right.
 */
class InkMathRecognizer(classifier: SymbolClassifier) : MathRecognizer {
    private val finder = SignFinder(classifier)

    override suspend fun read(ink: List<InkStroke>): MathReading? = read(ink, emptyList())

    /** With what a person said of some of the strokes, which is as it is and moves the rest with it. */
    suspend fun read(ink: List<InkStroke>, corrections: List<SignCorrection>): MathReading? {
        val tokens = ArrayList<ReadToken>()
        for (line in InkLines.split(ink)) {
            val context = coroutineContext
            val signs = finder.find(line, corrections) { context.ensureActive() }.filter { it.guesses.isNotEmpty() }
            if (signs.isEmpty()) continue
            if (tokens.isNotEmpty()) tokens += ReadToken("\\\\", ReadSign(1f))
            tokens += UnitsInContext.read(ChancesInContext.read(SignReader().read(signs)))
        }
        if (tokens.isEmpty()) return null
        val ways = listOf(tokens) + instead(tokens)
        // A reading that is no equation is likely wrong where it was least sure.
        val best = if (isMaths(tokens)) tokens else ways.firstOrNull(::isMaths) ?: tokens
        // Some of ours, like the letter for the real numbers, are several signs of LaTeX.
        val signs = best.flatMap { token -> MathLexer.tokens(token.text).map { token.sign } }
        return MathReading(latex(best), signs, ways.filter { it !== best && isMaths(it) }.map(::latex).distinct().filter { it != latex(best) }.take(OTHERS))
    }

    /** With one doubtful sign as the next likely one, the most doubtful first. */
    private fun instead(tokens: List<ReadToken>): List<List<ReadToken>> =
        tokens.withIndex().filter { (_, it) -> it.sign.alternatives.isNotEmpty() }.sortedBy { (_, it) -> it.sign.sure }.take(TRIED).map { (i, token) ->
            tokens.toMutableList().also { it[i] = ReadToken(token.sign.alternatives[0], ReadSign(token.sign.sure, token.sign.alternatives.drop(1) + token.text, token.sign.strokeIds)) }
        }

    private fun isMaths(tokens: List<ReadToken>) = latex(tokens).let { text -> MathParser().parseLines(text).let { lines -> lines.isNotEmpty() && lines.all { it is MathParse.Good && !isUnfinished(it.orNull()) } } }

    /** 8 = > is likelier 8 = 3. */
    private fun isUnfinished(expr: MathExpr?): Boolean = expr is MathExpr.Relation && expr.parts.any { it is MathExpr.Missing }

    private fun latex(tokens: List<ReadToken>) = tokens.joinToString(" ") { it.text }

    private companion object {
        const val TRIED = 8
        const val OTHERS = 4
    }
}
