package com.example.noteapp.core.ink

import kotlin.math.abs

/**
 * Splits a stroke into runs of similar opacity.
 *
 * A filled path has one opacity, but a pencil's opacity varies along the stroke - that is what
 * makes graphite look like graphite rather than like thin ink. So a stroke whose opacity varies is
 * drawn as several fills, each at its own opacity.
 *
 * The *ranges* are computed here, in shared code, and each platform builds its own path objects
 * from them. That division matters: the banding rule is a visual decision that must be identical
 * everywhere, while a path is a platform object that cannot be. Before this was extracted, the
 * Compose renderer owned the rule and a second renderer would have had to reimplement it.
 */
object AlphaBands {

    /** Runs whose opacity differs by less than this are merged. */
    const val DEFAULT_TOLERANCE: Float = 0.08f

    /**
     * An inclusive sample range to be filled at one opacity.
     *
     * Consecutive bands overlap by one sample, so the fills meet without a visible seam.
     */
    data class Band(val from: Int, val to: Int, val alpha: Float)

    /**
     * Bands covering the whole stroke. A stroke with uniform opacity yields exactly one.
     */
    fun bandsFor(stroke: RenderStroke, tolerance: Float = DEFAULT_TOLERANCE): List<Band> {
        if (stroke.isEmpty) return emptyList()
        val alpha = stroke.alpha
            ?: return listOf(Band(0, stroke.size - 1, 1f))
        if (stroke.size == 1) return listOf(Band(0, 0, alpha[0]))

        val bands = mutableListOf<Band>()
        var start = 0
        for (index in 1 until stroke.size) {
            val lastSample = index == stroke.size - 1
            val breaks = abs(alpha[index] - alpha[start]) > tolerance
            if (!breaks && !lastSample) continue

            val end = if (lastSample && !breaks) index else index
            bands += Band(start, end, (alpha[start] + alpha[end]) * 0.5f)
            if (lastSample) {
                // The break fell on the final sample, so there is nothing after it to band.
                if (breaks && end < stroke.size - 1) {
                    bands += Band(end, stroke.size - 1, alpha[stroke.size - 1])
                }
                start = stroke.size
                break
            }
            // Overlap by one sample so the next fill starts where this one ended.
            start = end
        }
        if (start < stroke.size - 1) {
            bands += Band(start, stroke.size - 1, alpha[stroke.size - 1])
        }
        return bands
    }
}

/**
 * Inclusive slice of a render stroke.
 *
 * Shared so that both renderers slice identically; a one-sample difference at a band boundary
 * would show as a seam.
 */
fun RenderStroke.slice(from: Int, to: Int): RenderStroke {
    if (isEmpty) return RenderStroke.EMPTY
    val start = from.coerceIn(0, size - 1)
    val end = to.coerceIn(start, size - 1)
    val count = end - start + 1
    return RenderStroke(
        x = FloatArray(count) { x[start + it] },
        y = FloatArray(count) { y[start + it] },
        widthPoints = FloatArray(count) { widthPoints[start + it] },
        alpha = alpha?.let { source -> FloatArray(count) { source[start + it] } },
    )
}
