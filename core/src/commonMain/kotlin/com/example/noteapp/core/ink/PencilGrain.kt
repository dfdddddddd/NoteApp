package com.example.noteapp.core.ink

import kotlin.math.roundToInt

/**
 * One pass of a pencil line. Graphite catches on the paper's tooth: under the point nearly all of it,
 * towards the edges only the highest of it. So a line is three outlines, each narrower and more
 * thickly covered than the last.
 *
 * All three are cut from the *same* paper, see [PencilGrain]: a speck that is there in the sparse
 * pass is there in the dense one too, and so the edges look worn away rather than sprayed on.
 */
enum class GrainLayer(
    /** How wide the pass is against the pen's own width. */
    val width: Float,
    /** How much of the paper it covers, 0..1. */
    val coverage: Float,
    /** How gradual the edge of a speck is. */
    val softness: Float,
) {
    EDGE(1.2f, 0.34f, 0.45f),
    BODY(0.96f, 0.66f, 0.45f),
    CORE(0.68f, 0.97f, 0.35f);

    /** [stroke] as wide as this pass. */
    fun of(stroke: RenderStroke): RenderStroke =
        RenderStroke(stroke.x, stroke.y, FloatArray(stroke.size) { stroke.widthPoints[it] * width }, stroke.alpha)
}

/**
 * The tooth of the paper, as a tile repeated over the page.
 *
 * It lies still in page points. A stroke therefore keeps its grain while the page is panned and
 * zoomed, and two slices of the stroke under the pen carry on each other's grain without a seam.
 */
object PencilGrain {
    /** Texels to a side. The tile repeats after `SIZE * TEXEL_POINTS`, which no line is wide enough to show. */
    const val SIZE: Int = 256
    const val TEXEL_POINTS: Float = 0.17f

    /** How high the paper stands at each texel, ranked: a share `c` of all texels is at least `1 - c`. */
    private val tooth: FloatArray by lazy {
        val fine = noise(0x51AFD7ED)
        val coarse = noise(0x2C1B3C6D)
        val ranks = listOf(ranked(fine) to 0.45f, ranked(blurred(fine, 1)) to 0.7f, ranked(blurred(blurred(coarse, 2), 2)) to 0.2f)
        ranked(FloatArray(SIZE * SIZE) { at -> ranks.fold(0f) { sum, (values, weight) -> sum + values[at] * weight } })
    }

    /** Works the paper out ahead of the first line on it. */
    fun prepare() { tooth }

    /** The tile for [layer]: 0..255 to a texel, row by row. */
    fun alphas(layer: GrainLayer): ByteArray = ByteArray(SIZE * SIZE) { at ->
        val covered = (tooth[at] - (1f - layer.coverage)) / layer.softness + 0.5f
        (covered.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
    }

    private fun noise(seed: Int): FloatArray {
        var state = seed
        return FloatArray(SIZE * SIZE) {
            state += 0x6D2B79F5
            var mixed = state
            mixed = (mixed xor (mixed ushr 15)) * (mixed or 1)
            mixed = mixed xor (mixed + (mixed xor (mixed ushr 7)) * (mixed or 61))
            ((mixed xor (mixed ushr 14)) ushr 8) / 16_777_216f
        }
    }

    /** Each value averaged with its neighbours, going round the edges so that the tile has no seam. */
    private fun blurred(values: FloatArray, radius: Int): FloatArray {
        fun pass(from: FloatArray, step: (Int, Int) -> Int) = FloatArray(from.size) { at ->
            var sum = 0f
            for (offset in -radius..radius) sum += from[step(at, offset)]
            sum / (2 * radius + 1)
        }
        val across = pass(values) { at, by -> at / SIZE * SIZE + (at % SIZE + by + SIZE) % SIZE }
        return pass(across) { at, by -> (at + by * SIZE + values.size) % values.size }
    }

    private fun ranked(values: FloatArray): FloatArray {
        val out = FloatArray(values.size)
        // Value and place in one number, for sorting boxed ones holds a slow device up. None of the values is below zero.
        val order = LongArray(values.size) { at -> (values[at].toRawBits().toLong() shl 32) or at.toLong() }
        order.sort()
        for (rank in order.indices) out[order[rank].toInt()] = rank.toFloat() / values.size
        return out
    }
}
