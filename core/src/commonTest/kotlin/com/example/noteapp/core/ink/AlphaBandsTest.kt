package com.example.noteapp.core.ink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AlphaBandsTest {

    private fun stroke(alpha: FloatArray?): RenderStroke = RenderStroke(
        x = FloatArray(alpha?.size ?: 5) { it * 5f },
        y = FloatArray(alpha?.size ?: 5),
        widthPoints = FloatArray(alpha?.size ?: 5) { 2f },
        alpha = alpha,
    )

    @Test
    fun aUniformStrokeIsOneBand() {
        val bands = AlphaBands.bandsFor(stroke(null))
        assertEquals(1, bands.size)
        assertEquals(AlphaBands.Band(0, 4, 1f), bands.single())
    }

    @Test
    fun nearlyUniformOpacityIsStillOneBand() {
        val bands = AlphaBands.bandsFor(stroke(floatArrayOf(0.5f, 0.52f, 0.49f, 0.51f, 0.5f)))
        assertEquals(1, bands.size, "variation under the tolerance should not split the stroke")
    }

    @Test
    fun aGradientIsSplitIntoSeveralBands() {
        val bands = AlphaBands.bandsFor(
            stroke(floatArrayOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)),
        )
        assertTrue(bands.size > 1, "a strong gradient should band")
        assertTrue(
            bands.map { it.alpha }.zipWithNext().all { (a, b) -> b > a },
            "band opacities should follow the gradient",
        )
    }

    /** Gaps would show as transparent slivers; overlap of one sample is what prevents seams. */
    @Test
    fun bandsCoverTheWholeStrokeWithoutGaps() {
        for (alpha in listOf(
            floatArrayOf(0.1f, 0.9f, 0.1f, 0.9f, 0.1f),
            floatArrayOf(0.1f, 0.2f, 0.5f, 0.8f, 1f),
            floatArrayOf(1f, 1f, 1f, 0.1f, 0.1f),
        )) {
            val bands = AlphaBands.bandsFor(stroke(alpha))
            assertEquals(0, bands.first().from, "banding must start at the first sample")
            assertEquals(
                alpha.size - 1,
                bands.last().to,
                "banding must reach the last sample for ${alpha.toList()}",
            )
            for (index in 1 until bands.size) {
                assertEquals(
                    bands[index - 1].to,
                    bands[index].from,
                    "bands must meet, not gap, for ${alpha.toList()}",
                )
            }
        }
    }

    @Test
    fun everyBandIsDrawable() {
        val bands = AlphaBands.bandsFor(stroke(floatArrayOf(0.1f, 0.5f, 0.9f, 0.5f, 0.1f)))
        for (band in bands) {
            assertTrue(band.to > band.from, "a band needs at least two samples: $band")
            assertTrue(band.alpha in 0f..1f)
        }
    }

    @Test
    fun aSingleSampleStrokeIsOneBand() {
        val dot = RenderStroke(floatArrayOf(1f), floatArrayOf(1f), floatArrayOf(3f), floatArrayOf(0.4f))
        assertEquals(listOf(AlphaBands.Band(0, 0, 0.4f)), AlphaBands.bandsFor(dot))
    }

    @Test
    fun anEmptyStrokeHasNoBands() {
        assertTrue(AlphaBands.bandsFor(RenderStroke.EMPTY).isEmpty())
    }

    @Test
    fun slicingKeepsEveryChannelAligned() {
        val full = stroke(floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f))
        val slice = full.slice(1, 3)

        assertEquals(3, slice.size)
        assertEquals(full.x[1], slice.x[0])
        assertEquals(full.x[3], slice.x[2])
        assertEquals(slice.size, slice.widthPoints.size)
        assertEquals(slice.size, slice.alpha!!.size)
        assertEquals(0.2f, slice.alpha!![0])
    }

    @Test
    fun slicingClampsOutOfRangeBounds() {
        val full = stroke(null)
        assertEquals(5, full.slice(-5, 99).size)
        assertEquals(1, full.slice(3, 1).size, "a reversed range collapses to one sample")
    }
}
