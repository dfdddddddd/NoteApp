package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.exp
import kotlin.math.max
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * The trained network, run by our own code: five small convolutions and two dense layers need no library, and
 * this is the same on every platform. Its input, layers and file are described in
 * `tools/maths-model/TRAINING_PROMPT.md`.
 *
 * Holds nothing that changes, so several threads may use one.
 */
class SymbolModel private constructor(
    val labels: List<String>,
    /** Who made the drawings it learned from. Their licences ask for this to be shown. */
    val attribution: String,
    private val temperature: Float,
    private val convolutions: List<Weights>,
    private val dense: List<Weights>,
) : SymbolClassifier {

    /** [shape] is outputs, inputs, and for a convolution its height and width, always 3. */
    private class Weights(val shape: List<Int>, val weight: FloatArray, val bias: FloatArray) {
        val outputs get() = shape[0]
        val inputs get() = shape[1]
    }

    override fun classify(strokes: List<InkStroke>): List<SymbolGuess> =
        chances(strokes).mapIndexed { i, chance -> SymbolGuess(labels[i], chance) }.sortedByDescending { it.chance }

    /** In the order of [labels]; together they are 1. */
    fun chances(strokes: List<InkStroke>): FloatArray = chances(SymbolFeatures.of(strokes))

    internal fun chances(features: SymbolFeatures): FloatArray {
        var size = SymbolFeatures.SIZE
        var x = features.picture
        for ((i, layer) in convolutions.withIndex()) {
            x = convolve(x, size, layer)
            if (i in POOLED) { x = pool(x, size, layer.outputs); size /= 2 }
        }
        x = connect(x + features.extra, dense[0])
        for (i in x.indices) x[i] = max(0f, x[i])
        x = connect(x, dense[1])
        val highest = x.max()
        var sum = 0f
        for (i in x.indices) { x[i] = exp((x[i] - highest) / temperature); sum += x[i] }
        for (i in x.indices) x[i] /= sum
        return x
    }

    /** 3 by 3, with nothing beyond the edge, and nothing below 0 let through. */
    private fun convolve(input: FloatArray, size: Int, layer: Weights): FloatArray {
        val wide = size + 2
        val padded = FloatArray(layer.inputs * wide * wide)
        for (c in 0 until layer.inputs) for (row in 0 until size) {
            input.copyInto(padded, (c * wide + row + 1) * wide + 1, (c * size + row) * size, (c * size + row + 1) * size)
        }
        val out = FloatArray(layer.outputs * size * size)
        val w = layer.weight
        for (o in 0 until layer.outputs) {
            val start = o * size * size
            for (c in 0 until layer.inputs) {
                val k = (o * layer.inputs + c) * 9
                val (a, b, d) = Triple(w[k], w[k + 1], w[k + 2])
                val (e, f, g) = Triple(w[k + 3], w[k + 4], w[k + 5])
                val (h, i, j) = Triple(w[k + 6], w[k + 7], w[k + 8])
                for (row in 0 until size) {
                    val above = (c * wide + row) * wide
                    val here = above + wide
                    val below = here + wide
                    val to = start + row * size
                    for (x in 0 until size) {
                        out[to + x] += a * padded[above + x] + b * padded[above + x + 1] + d * padded[above + x + 2] +
                            e * padded[here + x] + f * padded[here + x + 1] + g * padded[here + x + 2] +
                            h * padded[below + x] + i * padded[below + x + 1] + j * padded[below + x + 2]
                    }
                }
            }
            for (at in start until start + size * size) out[at] = max(0f, out[at] + layer.bias[o])
        }
        return out
    }

    private fun pool(input: FloatArray, size: Int, channels: Int): FloatArray {
        val half = size / 2
        val out = FloatArray(channels * half * half)
        for (c in 0 until channels) for (row in 0 until half) for (column in 0 until half) {
            val at = (c * size + row * 2) * size + column * 2
            out[(c * half + row) * half + column] = maxOf(input[at], input[at + 1], max(input[at + size], input[at + size + 1]))
        }
        return out
    }

    private fun connect(input: FloatArray, layer: Weights) = FloatArray(layer.outputs) { o ->
        var sum = layer.bias[o]
        val row = o * layer.inputs
        for (i in input.indices) sum += input[i] * layer.weight[row + i]
        sum
    }

    companion object {
        /** After which convolutions the picture gets half as large. */
        private val POOLED = setOf(0, 2, 4)
        private const val LARGEST_HEADER = 1_000_000L

        /** From a safetensors file. An [IllegalArgumentException] says what is wrong with one that cannot be used. */
        fun read(file: ByteArray): SymbolModel {
            fun byte(at: Int) = file[at].toInt() and 0xff
            require(file.size > 8) { "not a safetensors file" }
            val length = (0 until 8).fold(0L) { sum, i -> sum or (byte(i).toLong() shl (8 * i)) }
            require(length in 2..LARGEST_HEADER && 8 + length <= file.size) { "not a safetensors file" }
            val data = 8 + length.toInt()
            val header = try {
                Json.parseToJsonElement(file.decodeToString(8, data)).jsonObject
            } catch (e: Exception) { throw IllegalArgumentException("its header cannot be read", e) }

            val about = header["__metadata__"] as? JsonObject
            fun said(name: String) = requireNotNull((about?.get(name))?.jsonPrimitive?.content) { "it does not say its $name" }
            require(said("format") == "noteapp-maths-symbols") { "it is for something else" }
            require(said("version") == "1") { "version ${said("version")} is not known" }
            val labels = Json.parseToJsonElement(said("labels")).jsonArray.map { it.jsonPrimitive.content }
            require(labels.toSet().size == labels.size && SymbolClassifier.JUNK in labels) { "its labels are wrong" }
            val temperature = said("temperature").toFloatOrNull()
            require(temperature != null && temperature > 0 && temperature.isFinite()) { "its temperature is wrong" }

            fun tensor(name: String): Pair<List<Int>, FloatArray> {
                val entry = requireNotNull(header[name] as? JsonObject) { "$name is missing" }
                val shape = entry.getValue("shape").jsonArray.map { it.jsonPrimitive.int }
                val (from, to) = entry.getValue("data_offsets").jsonArray.map { it.jsonPrimitive.long }
                val count = shape.fold(1L) { product, n -> product * n }
                require(entry.getValue("dtype").jsonPrimitive.content == "F32") { "$name is not F32" }
                require(shape.all { it > 0 } && from >= 0 && to - from == count * 4 && data + to <= file.size) { "$name has the wrong size" }
                val at = data + from.toInt()
                val values = FloatArray(count.toInt()) { i ->
                    val b = at + i * 4
                    Float.fromBits(byte(b) or (byte(b + 1) shl 8) or (byte(b + 2) shl 16) or (byte(b + 3) shl 24))
                }
                require(values.all { it.isFinite() }) { "$name has values that are not numbers" }
                return shape to values
            }
            fun layer(name: String, inputs: Int, outputs: Int? = null): Weights {
                val (shape, weight) = tensor("$name.weight")
                val (biases, bias) = tensor("$name.bias")
                require(shape.size == (if (name.startsWith("conv")) 4 else 2) && shape[1] == inputs && shape.drop(2).all { it == 3 }) { "$name has the shape $shape" }
                require(biases == listOf(shape[0]) && (outputs == null || shape[0] == outputs)) { "$name has ${shape[0]} outputs" }
                return Weights(shape, weight, bias)
            }
            var channels = SymbolFeatures.CHANNELS
            val convolutions = (1..5).map { layer("conv$it", channels).also { made -> channels = made.outputs } }
            val left = SymbolFeatures.SIZE shr POOLED.size
            val first = layer("dense1", channels * left * left + SymbolFeatures.EXTRA)
            return SymbolModel(labels, said("attribution"), temperature, convolutions, listOf(first, layer("dense2", first.outputs, labels.size)))
        }
    }
}
