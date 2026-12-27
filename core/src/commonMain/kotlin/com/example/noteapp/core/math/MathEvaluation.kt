package com.example.noteapp.core.math

import com.example.noteapp.core.common.NoteJson
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** How one sample was read. */
class SampleScore(
    val id: String,
    val expected: String,
    /** The best reading first. */
    val readings: List<String>,
    /** Signs that would have to be put right, out of [signs]. */
    val wrongSigns: Int,
    val signs: Int,
    val isRight: Boolean,
    /** Every fraction, power and root in its place, whatever the signs in them. */
    val isStructureRight: Boolean,
    val isInFirstThree: Boolean,
    val millis: Long,
)

class MathScore(val samples: List<SampleScore>) {
    private fun share(count: Int, of: Int) = if (of == 0) 0f else count.toFloat() / of
    val right: Float get() = share(samples.count { it.isRight }, samples.size)
    val structureRight: Float get() = share(samples.count { it.isStructureRight }, samples.size)
    val inFirstThree: Float get() = share(samples.count { it.isInFirstThree }, samples.size)

    /** Never below nothing, although more can be read than was written. */
    val signsRight: Float get() = 1 - share(samples.sumOf { minOf(it.wrongSigns, it.signs) }, samples.sumOf { it.signs })
    val middleMillis: Long get() = samples.map { it.millis }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
    val longestMillis: Long get() = samples.maxOfOrNull { it.millis } ?: 0

    /** For a person to read: the numbers for each level, and what was read wrong. */
    fun report(): String = buildString {
        fun percent(value: Float) = "${(value * 100).roundToInt()} %".padStart(6)
        fun line(name: String, score: MathScore) = appendLine("${name.padEnd(14)}${score.samples.size.toString().padStart(4)}${percent(score.right)}${percent(score.inFirstThree)}${percent(score.structureRight)}${percent(score.signsRight)}${score.middleMillis.toString().padStart(8)} ms")
        appendLine("                 n right  top3 shape signs    time")
        val levels = MathPrompts.ALL.associate { it.id to it.level }
        for (level in MathPrompt.Level.entries) samples.filter { levels[it.id] == level }.let { if (it.isNotEmpty()) line(level.name.lowercase(), MathScore(it)) }
        line("all", this@MathScore)
        for (sample in samples) if (!sample.isRight) appendLine("${sample.id}  ${sample.expected}\n     ${sample.readings.firstOrNull() ?: "nothing"}")
    }
}

/** What some program read, for one that does not run in the app: the readings of each sample, the best first. */
@Serializable
data class RecordedReadings(val readings: Map<String, Reading>) {
    @Serializable
    data class Reading(val latex: List<String>, val millis: Long = 0)
}

/** Compares recognisers by what they make of the same handwriting. */
object MathEvaluation {

    suspend fun run(recognizer: MathRecognizer, samples: List<MathSample>, now: () -> Long): MathScore = MathScore(
        samples.map { sample ->
            val start = now()
            val reading = recognizer.read(sample.ink())
            score(sample, listOfNotNull(reading?.latex) + reading?.others.orEmpty(), now() - start)
        },
    )

    /** From a [MathSampleSet] and [RecordedReadings], as they are in their files. A sample that is missing was not read. */
    fun report(samples: String, readings: String): String {
        val recorded = NoteJson.decodeFromString(RecordedReadings.serializer(), readings).readings
        return MathScore(
            NoteJson.decodeFromString(MathSampleSet.serializer(), samples).samples.map { sample ->
                recorded[sample.id].let { score(sample, it?.latex.orEmpty(), it?.millis ?: 0) }
            },
        ).report()
    }

    fun score(sample: MathSample, readings: List<String>, millis: Long): SampleScore {
        val wanted = Seen(sample.latex)
        val seen = readings.map(::Seen)
        val best = seen.firstOrNull()
        return SampleScore(
            sample.id, sample.latex, readings,
            wrongSigns = distance(wanted.signs, best?.signs.orEmpty()), signs = wanted.signs.size,
            isRight = best != null && best.text == wanted.text,
            isStructureRight = best?.shape != null && best.shape == wanted.shape,
            isInFirstThree = seen.take(3).any { it.text == wanted.text },
            millis = millis,
        )
    }

    /** A text by what can be seen of it on paper, however its LaTeX was put. */
    private class Seen(latex: String) {
        private val lines: List<Pair<List<MathToken>, MathExpr?>> = run {
            // Each line by itself: one that cannot be made out must not spoil the others.
            MathParser().split(latex).map { line -> lookalikes(line).let { it to MathParser().parse(it).orNull() } }
        }
        val text: String = lines.joinToString("\\\\") { (tokens, expr) -> expr?.let(MathPrinter::latex) ?: tokens.joinToString(" ") }
        val shape: String? = lines.map { (_, expr) -> expr?.let(::shapeOf) ?: return@map null }.let { if (it.isEmpty() || null in it) null else it.joinToString("\n") }
        // Braces are not seen, and what they do is counted with the sign before them.
        val signs: List<String> = MathLexer.tokens(text).map { it.text }.filter { it != "{" && it != "}" }

        /** An upright word looks like its letters, and nobody can say which of its two phis somebody writes. */
        private fun lookalikes(line: List<MathToken>): List<MathToken> = line.flatMap { token ->
            val word = token.text.takeIf { it.startsWith("\\text{") || it.startsWith("\\mathrm{") }?.substringAfter('{')?.dropLast(1)
            when {
                word == "d" -> listOf(MathToken("d", token.start, token.end))
                word != null && word !in MathSigns.FUNCTIONS -> word.filterNot { it.isWhitespace() }.map { MathToken(it.toString(), token.start, token.end) }
                else -> listOf(LOOKALIKES[token.text]?.let { MathToken(it, token.start, token.end) } ?: token)
            }
        }
    }

    private val LOOKALIKES = mapOf("\\phi" to "\\varphi", "\\epsilon" to "\\varepsilon", "\\vartheta" to "\\theta", "\\varrho" to "\\rho", "\\overline" to "\\bar", "\\overrightarrow" to "\\vec")

    private fun shapeOf(expr: MathExpr): String = when (expr) {
        is MathExpr.Number, is MathExpr.Symbol, is MathExpr.Word, is MathExpr.Missing -> "."
        else -> "${expr::class.simpleName}(${expr.parts.joinToString(",", transform = ::shapeOf)})"
    }

    /** How many have to be changed, put in or taken out to make [a] of [b]. */
    private fun distance(a: List<String>, b: List<String>): Int {
        var above = IntArray(b.size + 1) { it }
        for (i in a.indices) {
            val row = IntArray(b.size + 1)
            row[0] = i + 1
            for (j in b.indices) row[j + 1] = minOf(above[j + 1] + 1, row[j] + 1, above[j] + if (a[i] == b[j]) 0 else 1)
            above = row
        }
        return above[b.size]
    }
}
