package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LineDasher
import com.example.noteapp.core.ink.RenderStroke
import com.example.noteapp.core.ink.StrokePredictor
import com.example.noteapp.core.ink.StrokeSmoother
import com.example.noteapp.core.ink.slice

/**
 * The shape of the stroke under the pen, built again only where it can still change.
 *
 * ## Why
 *
 * The live stroke used to be rebuilt whole for every frame, so the longer a stroke got the later
 * its tip arrived: a line of joined-up writing is a thousand samples, and every frame turned all of
 * them into a new path that the graphics driver had never seen and had to work out from nothing.
 * But all of it except the last few samples is final - smoothing reaches only [settledFor] samples
 * ahead. So the settled part is cut into pieces of [PIECE_SAMPLES], each built once and handed back
 * as the *same* path every frame after, and only the short end is built anew.
 *
 * ## When it does not
 *
 * The pieces meet with a round join, which overlaps. That cannot be seen in opaque ink and would be
 * a dark spot in a highlighter, so translucent ink is still built whole. So is a stroke that has
 * settled into a shape, which is not the samples at all and is short in any case. A pencil is
 * translucent too, but its pieces can do without the join, for its grain hides the seam - and as each
 * of them is three outlines it has the most to gain.
 */
class LiveInkBands {

    private val pieces = mutableListOf<InkBand>()

    /** The last sample the pieces reach. The next one starts on it, so that they meet. */
    private var builtTo = 0
    private var stroke: Any? = null
    private var brush: BrushSpec? = null

    /** How many samples were turned into paths by the last call. For tests: it must stay small. */
    var samplesBuilt = 0
        private set

    /**
     * @param strokeKey what tells one stroke from the next; the pieces of another are dropped.
     * @param live the samples so far, with no prediction in them.
     */
    fun bandsFor(
        strokeKey: Any,
        live: StrokePoints,
        brush: BrushSpec,
        isShape: Boolean,
        lookaheadMillis: Float,
        /** Pixels to the point: a line thinner than a pixel is drawn as finished ink is there. */
        scale: Float = 1f,
    ): List<InkBand> {
        // Extended ahead of the last sample, when asked for, to close some of the gap to the pen. For
        // the preview only: the committed stroke holds exactly what the hardware reported.
        val shown = if (isShape) live else StrokePredictor.withPrediction(live, lookaheadMillis)

        if (LevelOfDetail.detailInProgress(shown, brush, scale) == LevelOfDetail.Detail.HAIRLINE) {
            samplesBuilt = shown.size
            return InkPathCache.buildBandsInProgress(shown, brush, scale)
        }
        if (isShape || !(isOpaque(brush) || brush.textured)) {
            samplesBuilt = shown.size
            return InkPathCache.buildBands(shown, brush)
        }
        if (strokeKey != stroke || brush != this.brush || live.size <= builtTo) {
            pieces.clear()
            builtTo = 0
            stroke = strokeKey
            this.brush = brush
        }

        val render = StrokeSmoother.toRenderStroke(shown, brush)
        samplesBuilt = 0
        val settled = settledFor(live.size, brush)
        while (builtTo + PIECE_SAMPLES <= settled) {
            val to = builtTo + PIECE_SAMPLES
            pieces += build(render, builtTo, to, brush)
            builtTo = to
        }
        return pieces + build(render, builtTo, render.size - 1, brush)
    }

    private fun build(render: RenderStroke, from: Int, to: Int, brush: BrushSpec): List<InkBand> {
        samplesBuilt += to - from + 1
        val bands = mutableListOf<InkBand>()
        InkBandCache.forEachRenderBandOutline(
            render.slice(from, to), brush,
            // A join at the seam would show in a pencil line, and grain hides that there is none.
            startsTheStroke = from == 0 || isOpaque(brush),
            endsTheStroke = to == render.size - 1 || isOpaque(brush),
            distanceBefore = if (brush.line == null) 0f else LineDasher.distanceTo(render, from),
            isLast = to == render.size - 1,
        ) { outline, alpha, grain ->
            bands += InkBand(outline.toComposePath(), alpha, grain = grain)
        }
        return bands
    }

    companion object {
        /** Long enough that a stroke is a handful of paths, short enough that the end stays cheap. */
        const val PIECE_SAMPLES = 48

        /**
         * The last sample whose place and width no later sample can change.
         *
         * Width is averaged over at least [StrokeSmoother.MIN_WIDTH_RADIUS] either side even when
         * position is not smoothed at all, so this is stricter than [StrokeSmoother.settledIndex].
         */
        fun settledFor(sampleCount: Int, brush: BrushSpec): Int =
            sampleCount - 1 -
                maxOf(StrokeSmoother.positionRadius(brush), StrokeSmoother.MIN_WIDTH_RADIUS)

        fun isOpaque(brush: BrushSpec): Boolean =
            brush.opacity >= 1f && brush.color.alpha == 255 && !brush.pen.modulatesOpacityWithPressure
    }
}
