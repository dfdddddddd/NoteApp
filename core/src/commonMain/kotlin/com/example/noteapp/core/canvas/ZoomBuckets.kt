package com.example.noteapp.core.canvas

import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/**
 * Power-of-two zoom bands, used to cache geometry across a pinch.
 *
 * ## Why geometry is cached per octave rather than per scale
 *
 * A pinch changes the scale continuously. Anything built for the exact current scale - a
 * simplified centre line, a rasterised preview - would be thrown away on every frame of the
 * gesture, which is worse than not caching at all. Keyed to the power-of-two band instead, the
 * work survives the whole gesture.
 *
 * The cost is bounded by construction: within one band the scale varies by less than a factor of
 * two, so geometry simplified to a sub-pixel tolerance at the bottom of the band is at most about
 * a pixel and a half out at the top of it. That bound is the reason the bands are octaves and not
 * something coarser.
 *
 * ## Not for tiles
 *
 * The pictures of finished ink ([com.example.noteapp.core.ink.InkTiles]) are not banded: one is
 * painted for an exact zoom, so that it is sharp at rest, and scaled until the next is ready.
 */
object ZoomBuckets {

    /**
     * Band range, chosen to cover the widest zoom limits with room to spare.
     *
     * The infinite canvas allows 5%-2000%, which is bands -5 to 4. The clamp exists so a
     * nonsensical scale cannot produce a tolerance either absurdly coarse or absurdly fine.
     */
    const val MIN_BUCKET: Int = -6
    const val MAX_BUCKET: Int = 6

    /** The power-of-two band at or below [scale]. */
    fun bucketFor(scale: Float): Int {
        require(scale > 0f) { "scale must be positive, was $scale" }
        return floor(log2(scale.toDouble())).toInt().coerceIn(MIN_BUCKET, MAX_BUCKET)
    }

    /** The scale geometry in a band is built for. */
    fun scaleOf(bucket: Int): Float =
        2.0.pow(bucket.coerceIn(MIN_BUCKET, MAX_BUCKET).toDouble()).toFloat()

    /**
     * How far the current scale has drifted from the band it was built for.
     *
     * Always in `[1, 2)` for a scale inside the clamped range, which is the bound that keeps
     * cached geometry within about a pixel and a half of correct.
     */
    fun driftAt(scale: Float): Float = scale / scaleOf(bucketFor(scale))
}
