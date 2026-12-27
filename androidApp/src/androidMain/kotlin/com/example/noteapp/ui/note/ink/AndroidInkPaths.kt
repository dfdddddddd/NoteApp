package com.example.noteapp.ui.note.ink

import android.graphics.Path as AndroidPath
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.GrainLayer
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.RenderStroke
import com.example.noteapp.core.ink.StrokeOutline

/** A piece of a stroke for the low-latency renderer. See [InkBand]. */
class AndroidInkBand(
    val path: AndroidPath,
    val alpha: Float,
    val strokeWidthPoints: Float? = null,
    /** Which pass of a pencil line this is; null for a pen that leaves an even line. */
    val grain: GrainLayer? = null,
    /** For a cover tape, all of it but the border that is left while it is lifted. */
    val inside: AndroidPath? = null,
)

/** `android.graphics` paths, for the low-latency surface. */
class AndroidInkPathCache(
    maxFullEntries: Int = DEFAULT_MAX_FULL_ENTRIES,
    maxSimplifiedEntries: Int = DEFAULT_MAX_SIMPLIFIED_ENTRIES,
) : InkBandCache<AndroidInkBand>(maxFullEntries, maxSimplifiedEntries) {

    override fun build(
        points: StrokePoints,
        brush: BrushSpec,
        detail: LevelOfDetail.Detail,
        tolerancePoints: Float,
    ): List<AndroidInkBand> = buildBands(points, brush, detail, tolerancePoints)

    companion object {
        /** For ink that is still being worked on, at [scale] pixels to the point. */
        fun buildBandsInProgress(points: StrokePoints, brush: BrushSpec, scale: Float): List<AndroidInkBand> =
            buildBands(points, brush, LevelOfDetail.detailInProgress(points, brush, scale), LevelOfDetail.toleranceFor(scale))

        fun buildBands(
            points: StrokePoints,
            brush: BrushSpec,
            detail: LevelOfDetail.Detail = LevelOfDetail.Detail.FULL,
            tolerancePoints: Float = 0f,
        ): List<AndroidInkBand> {
            if (detail == LevelOfDetail.Detail.HAIRLINE) {
                val simplified = LevelOfDetail.simplifiedCentreLine(points, tolerancePoints)
                return listOf(
                    AndroidInkBand(
                        path = simplified.toAndroidPolyline(),
                        alpha = 1f,
                        strokeWidthPoints = brush.sizePoints,
                    ),
                )
            }
            val bands = mutableListOf<AndroidInkBand>()
            val inside = insideOfTape(points, brush)
            forEachBandOutline(points, brush) { outline, alpha, grain ->
                bands += AndroidInkBand(outline.toAndroidPath(), alpha, grain = grain, inside = inside?.toAndroidPath())
            }
            return bands
        }

        /** For geometry already smoothed by the caller. See [forEachRenderBandOutline]. */
        fun buildBandsFromRender(
            render: RenderStroke,
            brush: BrushSpec,
            startsTheStroke: Boolean = true,
            endsTheStroke: Boolean = true,
            distanceBefore: Float = 0f,
            isLast: Boolean = true,
        ): List<AndroidInkBand> {
            val bands = mutableListOf<AndroidInkBand>()
            forEachRenderBandOutline(
                render,
                brush,
                startsTheStroke = startsTheStroke,
                endsTheStroke = endsTheStroke,
                distanceBefore = distanceBefore,
                isLast = isLast,
            ) { outline, alpha, grain ->
                bands += AndroidInkBand(outline.toAndroidPath(), alpha, grain = grain)
            }
            return bands
        }
    }
}

/** Converts a page-space outline into an `android.graphics` path, one subpath per contour. */
internal fun StrokeOutline.toAndroidPath(into: AndroidPath = AndroidPath()): AndroidPath {
    into.reset()
    // WINDING is android.graphics' name for the non-zero rule. See toComposePath.
    into.fillType = AndroidPath.FillType.WINDING
    if (isEmpty) return into
    for (contour in 0 until contourCount) {
        val start = contourStart(contour)
        val end = contourEnd(contour)
        if (end - start < 3) continue
        into.moveTo(x[start], y[start])
        for (index in start + 1 until end) into.lineTo(x[index], y[index])
        into.close()
    }
    return into
}

/** As [toComposePolyline], for `android.graphics`. */
internal fun StrokePoints.toAndroidPolyline(into: AndroidPath = AndroidPath()): AndroidPath {
    into.reset()
    if (size == 0) return into
    into.moveTo(x[0], y[0])
    for (index in 1 until size) into.lineTo(x[index], y[index])
    return into
}
