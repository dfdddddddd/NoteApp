package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.LevelOfDetail
import com.example.noteapp.core.ink.LoadedStroke
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the ink path cache keeps when it is full.
 *
 * This is part of the "infinite canvas gets laggy as it grows" report, reduced to the decision
 * behind it. The cache held one pool of 4 096 entries for every level of detail. Zoomed out on an
 * infinite canvas every stroke in the note is legitimately on screen, drawn as a hairline or a
 * dot - so past about four thousand strokes the frame's own working set no longer fitted in the
 * cache, and from then on every frame rebuilt every path on screen. That is a cliff at a stroke
 * count, not a gradual slowdown, which is what "it gets laggy when it gets bigger" sounds like
 * from the outside.
 *
 * The pools are now separate and sized for their populations. Eviction is least-recently-used
 * rather than oldest-inserted, which is the defensible policy, but it is worth being clear that
 * it is *not* the fix: for a working set larger than the pool, every policy thrashes, and for one
 * that fits, no policy evicts. The capacity is the fix.
 */
class InkBandCacheTest {

    /** Counts how many times it was asked to build, which is the cost the cache exists to avoid. */
    private class CountingCache(
        maxFull: Int = 4,
        maxSimplified: Int = 4,
    ) : InkBandCache<String>(maxFull, maxSimplified) {
        var builds = 0
            private set

        override fun build(
            points: StrokePoints,
            brush: BrushSpec,
            detail: LevelOfDetail.Detail,
            tolerancePoints: Float,
        ): List<String> {
            builds += 1
            return listOf("$detail")
        }
    }

    private fun stroke(index: Int) = LoadedStroke(
        id = ObjectId("stroke${index.toString().padStart(8, '0')}"),
        dataId = "data$index",
        points = StrokePoints(
            x = floatArrayOf(0f, 10f),
            y = floatArrayOf(index * 10f, index * 10f + 10f),
            startTimeMillis = 0L,
        ),
        storedBrush = BrushSpec(),
    )

    @Test
    fun aStrokeDrawnAgainAtTheSameZoomComesBackFromTheCache() {
        val cache = CountingCache()
        val one = stroke(1)

        cache.bandsFor(one, LevelOfDetail.Detail.FULL, scale = 1f)
        cache.bandsFor(one, LevelOfDetail.Detail.FULL, scale = 1f)

        assertEquals(1, cache.builds)
        assertEquals(1, cache.hits)
        assertEquals(1, cache.misses)
    }

    /**
     * A whole zoomed-out canvas redraws from the cache, not from scratch.
     *
     * Twenty thousand strokes is the shape of the note that was reported as laggy, and at that
     * zoom every one of them is a hairline on screen. The second pass must build nothing: if it
     * builds, the frame rate is bounded by the number of strokes in the note rather than by the
     * screen, which is the bug.
     */
    @Test
    fun aWholeZoomedOutCanvasRedrawsWithoutRebuilding() {
        val cache = CountingCache(
            maxFull = InkBandCache.DEFAULT_MAX_FULL_ENTRIES,
            maxSimplified = InkBandCache.DEFAULT_MAX_SIMPLIFIED_ENTRIES,
        )
        val note = (1..20_000).map(::stroke)

        note.forEach { cache.bandsFor(it, LevelOfDetail.Detail.HAIRLINE, scale = 0.08f) }
        val afterFirstPass = cache.builds
        note.forEach { cache.bandsFor(it, LevelOfDetail.Detail.HAIRLINE, scale = 0.08f) }

        assertEquals(note.size, afterFirstPass)
        assertEquals(
            afterFirstPass,
            cache.builds,
            "the second pass over the same strokes should have come entirely from the cache",
        )
    }

    /**
     * Past the capacity it does thrash, and that is on the record rather than hidden.
     *
     * No eviction policy saves a working set larger than the pool. The cache cannot be the answer
     * for an arbitrarily large canvas; rasterised tiles are, and they are scheduled for milestone
     * 10. This test exists so that nobody reads the pool sizes as a guarantee.
     */
    @Test
    fun aWorkingSetLargerThanThePoolRebuildsEveryPass() {
        val cache = CountingCache(maxFull = 4, maxSimplified = 4)
        val screenful = (1..8).map(::stroke)

        screenful.forEach { cache.bandsFor(it, LevelOfDetail.Detail.FULL, scale = 1f) }
        val afterFirstPass = cache.builds
        screenful.forEach { cache.bandsFor(it, LevelOfDetail.Detail.FULL, scale = 1f) }

        assertEquals(screenful.size, afterFirstPass)
        assertTrue(
            cache.builds > afterFirstPass,
            "a working set twice the pool cannot be served from it",
        )
    }

    /**
     * Hairlines have their own, much larger pool.
     *
     * Zoomed out on an infinite canvas every stroke in the note is on screen at once as a hairline
     * or a dot. Sharing one pool with full silhouettes meant either a pool too small for that or
     * one that held tens of thousands of silhouettes after a pan - tens of megabytes.
     */
    @Test
    fun hairlinesDoNotEvictSilhouettes() {
        val cache = CountingCache(maxFull = 4, maxSimplified = 64)
        val drawn = stroke(1)
        cache.bandsFor(drawn, LevelOfDetail.Detail.FULL, scale = 1f)

        (10..60).forEach { cache.bandsFor(stroke(it), LevelOfDetail.Detail.HAIRLINE, scale = 0.1f) }

        val before = cache.builds
        cache.bandsFor(drawn, LevelOfDetail.Detail.FULL, scale = 1f)
        assertEquals(before, cache.builds, "the silhouette should not have been evicted")
        assertTrue(cache.size > 1)
    }

    @Test
    fun editingAStrokeInvalidatesWhateverWasBuiltForIt() {
        val cache = CountingCache()
        val before = stroke(1)
        cache.bandsFor(before, LevelOfDetail.Detail.FULL, scale = 1f)

        // Same identity, new geometry: the data id is what says so.
        val after = LoadedStroke(
            id = before.id,
            dataId = "edited",
            points = before.points,
            storedBrush = before.storedBrush,
        )
        cache.bandsFor(after, LevelOfDetail.Detail.FULL, scale = 1f)

        assertEquals(2, cache.builds)
    }

    /** The same samples somewhere else, or with another pen, are another shape. */
    @Test
    fun aMovedOrRestyledStrokeIsBuiltAgainAndOnlyOnce() {
        val cache = CountingCache()
        val one = stroke(1)
        val moved = LoadedStroke(one.id, one.dataId, one.points, one.storedBrush, StrokeTransform.translate(5f, 5f))
        val thicker = LoadedStroke(one.id, one.dataId, one.points, BrushSpec(sizePoints = 30f), moved.transform)
        for (stroke in listOf(one, one, moved, moved, thicker, thicker)) cache.bandsFor(stroke)
        assertEquals(3, cache.builds)
        assertEquals(1, cache.size)
    }
}
