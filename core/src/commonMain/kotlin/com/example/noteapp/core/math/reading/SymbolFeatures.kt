package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the network is shown of some strokes. The training makes the same with `features()` in
 * `tools/maths-model/TRAINING_PROMPT.md`: a change to one without the other makes every reading worse
 * without any error, so SymbolModelTest compares the two.
 */
internal class SymbolFeatures private constructor(
    /** How much ink runs at 0, 45, 90 and 135 degrees, and where strokes begin and end: channel, row, column. */
    val picture: FloatArray,
    val extra: FloatArray,
) {
    companion object {
        const val SIZE = 32
        const val CHANNELS = 5
        const val EXTRA = 3

        fun of(ink: List<InkStroke>): SymbolFeatures = ofPoints(
            ink.map { stroke -> DoubleArray(stroke.x.size) { stroke.x[it].toDouble() } to DoubleArray(stroke.y.size) { stroke.y[it].toDouble() } },
        )

        /** Strokes as their x and y, as precise as the training has them. */
        fun ofPoints(ink: List<Pair<DoubleArray, DoubleArray>>): SymbolFeatures {
            val strokes = ink.filter { it.first.isNotEmpty() }
            val picture = DoubleArray(CHANNELS * SIZE * SIZE)
            val extra = FloatArray(EXTRA)
            if (strokes.isEmpty()) return SymbolFeatures(FloatArray(picture.size), extra)
            val left = strokes.minOf { it.first.min() }
            val right = strokes.maxOf { it.first.max() }
            val top = strokes.minOf { it.second.min() }
            val bottom = strokes.maxOf { it.second.max() }
            val size = max(right - left, bottom - top)
            val scale = if (size > 0) 27.0 / size else 0.0
            val (middleX, middleY) = (left + right) / 2 to (top + bottom) / 2

            /** Spread over the four nearest cells. */
            fun splat(channel: Int, x: Double, y: Double, weight: Double) {
                val (column, row) = floor(x).toInt() to floor(y).toInt()
                val (fx, fy) = x - column to y - row
                val at = (channel * SIZE + row) * SIZE + column
                picture[at] += weight * (1 - fx) * (1 - fy)
                picture[at + 1] += weight * fx * (1 - fy)
                picture[at + SIZE] += weight * (1 - fx) * fy
                picture[at + SIZE + 1] += weight * fx * fy
            }

            var total = 0.0
            for ((xs, ys) in strokes) {
                fun x(i: Int) = 15.5 + (xs[i] - middleX) * scale
                fun y(i: Int) = 15.5 + (ys[i] - middleY) * scale
                val last = xs.lastIndex
                splat(4, x(0), y(0), 1.0)
                splat(4, x(last), y(last), 1.0)
                for (i in 0 until last) {
                    val (fromX, fromY) = x(i) to y(i)
                    val (dx, dy) = x(i + 1) - fromX to y(i + 1) - fromY
                    val length = sqrt(dx * dx + dy * dy)
                    if (length <= 1e-9) continue
                    total += length
                    val pieces = max(1, ceil(length / 0.5).toInt())
                    val turn = (atan2(dy, dx) / (PI / 4)).mod(4.0)
                    val first = floor(turn).toInt()
                    val part = turn - first
                    for (piece in 0 until pieces) {
                        val along = (piece + 0.5) / pieces
                        val (px, py) = fromX + dx * along to fromY + dy * along
                        splat(first % 4, px, py, length / pieces * (1 - part))
                        splat((first + 1) % 4, px, py, length / pieces * part)
                    }
                }
            }
            if (size > 0) {
                extra[0] = (((right - left) - (bottom - top)) / size).toFloat()
                extra[2] = min(1.0, total / 270.0).toFloat()
            }
            extra[1] = min(1.0, strokes.size / 5.0).toFloat()
            return SymbolFeatures(FloatArray(picture.size) { min(picture[it], 1.0).toFloat() }, extra)
        }
    }
}
