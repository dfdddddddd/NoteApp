package com.example.noteapp.core.math.reading

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.math.MathEvaluation
import com.example.noteapp.core.math.MathSampleSet
import com.example.noteapp.core.recognition.InkStroke
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The drawings with the training's own answers, `symbols-check.json`. */
internal class SymbolCheck(text: String) {
    class Drawing(val label: String, val strokes: List<InkStroke>, val points: List<Pair<DoubleArray, DoubleArray>>, val chances: List<Float>)

    private val root = Json.parseToJsonElement(text).jsonObject
    val labels: List<String> = root.getValue("labels").jsonArray.map { it.jsonPrimitive.content }
    val drawings: List<Drawing> = root.getValue("checks").jsonArray.map { it.jsonObject }.map { check ->
        Drawing(
            check.getValue("label").jsonPrimitive.content,
            check.getValue("strokes").jsonArray.mapIndexed { s, stroke ->
                val points = stroke.jsonArray.map { it.jsonArray }
                InkStroke("$s", FloatArray(points.size) { points[it][0].jsonPrimitive.float }, FloatArray(points.size) { points[it][1].jsonPrimitive.float }, LongArray(points.size))
            },
            check.getValue("strokes").jsonArray.map { stroke ->
                val points = stroke.jsonArray.map { it.jsonArray }
                DoubleArray(points.size) { points[it][0].jsonPrimitive.double } to DoubleArray(points.size) { points[it][1].jsonPrimitive.double }
            },
            check.getValue("chances").jsonArray.map { it.jsonPrimitive.float },
        )
    }

    /**
     * The largest difference between a chance that [model] gives and the one the training gave. From points as precise
     * as the training's: where a line's length is a whole number of pieces, the last digit decides whether it is
     * cut into one more, and such a drawing would differ although both compute the same.
     */
    fun difference(model: SymbolModel): Float {
        check(labels == model.labels) { "The check and the network are not of the same training." }
        return drawings.maxOf { drawing ->
            check(drawing.chances.size == labels.size) { "A drawing has ${drawing.chances.size} chances." }
            model.chances(SymbolFeatures.ofPoints(drawing.points)).withIndex().maxOf { (i, chance) -> abs(chance - drawing.chances[i]) }
        }
    }
}

/**
 * Tries out a trained network: `./gradlew :core:mathReport -Pmodel=... [-Pcheck=...] [-Psamples=...]`, with
 * `symbols.safetensors`, `symbols-check.json` and the samples somebody wrote in the app.
 */
fun main(args: Array<String>) {
    val (model, check, samples) = args.map { path -> path.takeIf { it.isNotEmpty() }?.let(::File) }
    checkNotNull(model) { "Say which network: -Pmodel=/path/to/symbols.safetensors" }
    println(mathReport(model.readBytes(), check?.readText(), samples?.readText()))
}

internal fun mathReport(model: ByteArray, check: String?, samples: String?): String = buildString {
    val symbols = SymbolModel.read(model)
    appendLine("${symbols.labels.size} labels. ${symbols.attribution}")
    if (check != null) {
        val drawings = SymbolCheck(check)
        val difference = drawings.difference(symbols)
        appendLine(if (difference < 0.0001f) "The app computes what the training computed (differs by $difference)." else "THE APP COMPUTES SOMETHING ELSE than the training: differs by $difference. Do not use it.")
        val right = drawings.drawings.count { symbols.classify(it.strokes)[0].label == it.label }
        appendLine("$right of its ${drawings.drawings.size} drawings are recognised.")
    }
    if (samples != null) {
        val set = NoteJson.decodeFromString(MathSampleSet.serializer(), samples).samples
        val score = runBlocking {
            // The first are slow until the machine has warmed up.
            for (sample in set.take(5)) InkMathRecognizer(symbols).read(sample.ink())
            MathEvaluation.run(InkMathRecognizer(symbols), set) { System.nanoTime() / 1_000_000 }
        }
        appendLine()
        append(score.report())
    }
}
