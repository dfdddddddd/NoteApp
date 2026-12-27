package com.example.noteapp.core.doc

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Colour conversions the picker needs, in shared code so every platform's picker behaves alike.
 *
 * HSV rather than HSL, because that is the model a saturation/value square plus a hue strip
 * represents - the arrangement people recognise from every drawing app. (The dark-mode paper
 * inversion in [resolveColors] uses HSL instead, because *lightness* is what needs flipping there,
 * and HSV has no lightness axis.)
 */
object ColorMath {

    data class Hsv(
        /** 0..360. Undefined for greys, where it is reported as 0. */
        val hue: Float,
        /** 0..1. */
        val saturation: Float,
        /** 0..1. */
        val value: Float,
    )

    fun toHsv(color: ArgbColor): Hsv {
        val r = color.red / 255f
        val g = color.green / 255f
        val b = color.blue / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min

        val hue = when {
            delta < 1e-6f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        return Hsv(
            hue = if (hue < 0f) hue + 360f else hue,
            saturation = if (max <= 0f) 0f else delta / max,
            value = max,
        )
    }

    fun fromHsv(hue: Float, saturation: Float, value: Float, alpha: Int = 255): ArgbColor {
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val hPrime = ((hue % 360f) + 360f) % 360f / 60f
        val x = c * (1f - abs((hPrime % 2f) - 1f))
        val (r1, g1, b1) = when {
            hPrime < 1f -> Triple(c, x, 0f)
            hPrime < 2f -> Triple(x, c, 0f)
            hPrime < 3f -> Triple(0f, c, x)
            hPrime < 4f -> Triple(0f, x, c)
            hPrime < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = v - c
        fun channel(component: Float) = ((component + m).coerceIn(0f, 1f) * 255f).roundToInt()
        return ArgbColor.of(alpha.coerceIn(0, 255), channel(r1), channel(g1), channel(b1))
    }

    fun withHsv(color: ArgbColor, hsv: Hsv): ArgbColor =
        fromHsv(hsv.hue, hsv.saturation, hsv.value, color.alpha)

    /**
     * Black or white, whichever stays legible on [background].
     *
     * Uses the WCAG relative-luminance threshold rather than naive brightness, so a saturated
     * yellow correctly gets black text and a mid blue gets white.
     */
    fun contrastingInk(background: ArgbColor): ArgbColor =
        if (relativeLuminance(background) > CONTRAST_THRESHOLD) ArgbColor.BLACK else ArgbColor.WHITE

    /** Composites [foreground] over [background], honouring the foreground's alpha. */
    fun flatten(foreground: ArgbColor, background: ArgbColor): ArgbColor {
        val alpha = foreground.alpha / 255f
        fun blend(front: Int, back: Int) = (front * alpha + back * (1f - alpha)).roundToInt()
        return ArgbColor.of(
            255,
            blend(foreground.red, background.red),
            blend(foreground.green, background.green),
            blend(foreground.blue, background.blue),
        )
    }

    private const val CONTRAST_THRESHOLD = 0.45f
}
