package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.format.StrokePoints

/**
 * Applies a [StrokeTransform] to a stroke's samples, leaving every other channel alone.
 *
 * An extension here rather than a method on the transform because [StrokeTransform] is a document
 * value and lives in `doc`, which must not know about the file format. The transform itself is
 * pure arithmetic; this is the one operation that needs to know what a stroke is.
 */
fun StrokeTransform.apply(points: StrokePoints): StrokePoints {
    if (isIdentity) return points
    val count = points.size
    val xs = FloatArray(count)
    val ys = FloatArray(count)
    for (index in 0 until count) {
        val x = points.x[index]
        val y = points.y[index]
        xs[index] = mapX(x, y)
        ys[index] = mapY(x, y)
    }
    return StrokePoints(
        x = xs,
        y = ys,
        pressure = points.pressure,
        tilt = points.tilt,
        orientation = points.orientation,
        timeOffsetsMillis = points.timeOffsetsMillis,
        startTimeMillis = points.startTimeMillis,
    )
}
