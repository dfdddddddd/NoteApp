package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathEvaluation
import com.example.noteapp.core.math.MathSample
import com.example.noteapp.core.recognition.InkStroke
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The network the app has, and equations put together from signs that people drew: one drawing of each, from the part
 * of the data that it did not learn from. It is no person's writing of an equation, but nearer to one than lines
 * made by a program, and shows what the network's own mistakes do to a whole reading.
 */
internal object RealInk {
    val model: SymbolModel by lazy { SymbolModel.read(File("../androidApp/src/androidMain/assets/maths/symbols.safetensors").readBytes()) }
    val check: SymbolCheck by lazy { SymbolCheck(checkNotNull(javaClass.getResource("/maths/symbols-check.json")).readText()) }
    private val drawings by lazy { check.drawings.associateBy { it.label } }

    /** Signs that are as wide as they have to be. */
    private val STRETCHED = setOf("-", "\\sqrt", "\\to", "=")

    fun ink(latex: String, random: Random): List<InkStroke> = LaidOut.marks(latex).flatMapIndexed { m, mark ->
        val drawing = drawings.getValue(mark.label)
        val from = drawing.strokes.map { it.box }.together()
        val to = mark.box
        fun some(by: Float) = (random.nextFloat() * 2 - 1) * by
        val high = if (mark.label == "-") min(from.height / from.width * to.width, 5f) else to.height
        val tall = high / max(from.height, 0.01f) * (1 + some(0.08f))
        val wide = if (mark.label in STRETCHED) to.width / from.width else min(tall, max(to.width * 1.25f + 2f, if (mark.label in SignShape.BRACKETS) to.height * 0.25f else 0f) / max(from.width, 0.01f))
        val lean = some(0.1f)
        // A tall bracket bends away from what is in it.
        val out = max(0f, from.width * wide - to.width) / 2 * when (mark.label) { "(", "[", "\\{" -> -1; ")", "]", "\\}" -> 1; else -> 0 }
        val (dx, dy) = some(1.5f) to some(1.5f)
        drawing.strokes.mapIndexed { s, stroke ->
            InkStroke(
                "$m-$s",
                FloatArray(stroke.x.size) { to.x + out + dx + (stroke.x[it] - from.x) * wide - (stroke.y[it] - from.y) * tall * lean * (if (mark.label in STRETCHED) 0f else 1f) },
                FloatArray(stroke.y.size) { to.y + dy + (stroke.y[it] - from.y) * tall },
                LongArray(stroke.x.size),
            )
        }
    }

    suspend fun score(latex: List<String>, times: Int, recognizer: InkMathRecognizer = InkMathRecognizer(model), seed: Int = 3): com.example.noteapp.core.math.MathScore {
        val random = Random(seed)
        return com.example.noteapp.core.math.MathScore(latex.flatMap { text ->
            List(times) {
                val ink = ink(text, random)
                val start = System.nanoTime()
                val read = recognizer.read(ink)
                MathEvaluation.score(MathSample("", text, emptyList()), listOfNotNull(read?.latex) + read?.others.orEmpty(), (System.nanoTime() - start) / 1_000_000)
            }
        })
    }
}
