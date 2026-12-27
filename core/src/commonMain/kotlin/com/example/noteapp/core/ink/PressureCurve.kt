package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/**
 * Turns what the pen reported into how wide and how dark the ink should be.
 *
 * Three decisions are encoded here, and all three are about how writing *feels* rather than about
 * what is mathematically neat:
 *
 * * **A floor on width.** A stroke that tapers to nothing at low pressure looks broken and makes
 *   fast handwriting drop out entirely, because the first samples of a quick stroke always report
 *   low pressure. [MIN_WIDTH_FRACTION] keeps a light touch thin but visible.
 * * **A curve, not a straight line.** Digitisers report pressure roughly linearly in force, but a
 *   hand does not vary force linearly. Raising pressure to [WIDTH_GAMMA] gives more width early in
 *   the range, which is where ordinary writing lives, and leaves headroom for a deliberate press.
 * * **Unknown is not zero.** A finger or a mouse reports no pressure, and then full width is the
 *   only honest answer.
 *
 * The amounts are per pen ([BrushSpec.pressureResponse], [BrushSpec.tiltResponse]) so a ballpoint
 * can be almost uniform while a brush is highly responsive.
 */
object PressureCurve {

    /** Width at zero pressure, as a fraction of the nominal width. */
    const val MIN_WIDTH_FRACTION: Float = 0.15f

    /** Below 1 this biases width towards the light end of the pressure range. */
    const val WIDTH_GAMMA: Float = 0.7f

    /** How much a fully flattened pen widens the stroke, for tilt-responsive pens. */
    const val MAX_TILT_WIDENING: Float = 1.8f

    /**
     * Multiplier on the nominal stroke width.
     *
     * @param pressure 0..1, or null when the hardware did not report it.
     * @param tilt radians from the normal, or null.
     */
    fun widthFactor(pressure: Float?, tilt: Float?, brush: BrushSpec): Float {
        val fromPressure = if (pressure == null || brush.pressureResponse <= 0f) {
            1f
        } else {
            val shaped = pressure.coerceIn(0f, 1f).pow(WIDTH_GAMMA)
            val responsive = MIN_WIDTH_FRACTION + (1f - MIN_WIDTH_FRACTION) * shaped
            lerp(1f, responsive, brush.pressureResponse.coerceIn(0f, 1f))
        }

        val fromTilt = if (tilt == null || brush.tiltResponse <= 0f) {
            1f
        } else {
            // cos(tilt) is 1 upright and 0 flat, so (1 - cos) rises as the pen is laid over -
            // which is what makes a flattened calligraphy nib or a brush lay down a broader mark.
            val flatness = (1f - cos(tilt.coerceIn(0f, HALF_PI))).coerceIn(0f, 1f)
            lerp(1f, 1f + (MAX_TILT_WIDENING - 1f) * flatness, brush.tiltResponse.coerceIn(0f, 1f))
        }

        return fromPressure * fromTilt
    }

    /**
     * Per-point opacity multiplier.
     *
     * Only pencils use it. Graphite genuinely deposits less pigment when pressed lightly, and
     * modulating alpha as well as width is what separates a pencil from a thin pen. Every other
     * pen keeps a uniform opacity, because a ballpoint that faded under a light touch would look
     * like a rendering bug.
     */
    fun alphaFactor(pressure: Float?, brush: BrushSpec): Float {
        if (!brush.pen.modulatesOpacityWithPressure) return 1f
        if (pressure == null || brush.pressureResponse <= 0f) return 1f
        val shaped = pressure.coerceIn(0f, 1f).pow(ALPHA_GAMMA)
        val responsive = MIN_ALPHA_FRACTION + (1f - MIN_ALPHA_FRACTION) * shaped
        return lerp(1f, responsive, brush.pressureResponse.coerceIn(0f, 1f))
    }

    private const val ALPHA_GAMMA: Float = 0.8f
    private const val MIN_ALPHA_FRACTION: Float = 0.25f
    private val HALF_PI: Float = (PI / 2).toFloat()

    private fun lerp(from: Float, to: Float, amount: Float): Float = from + (to - from) * amount
}
