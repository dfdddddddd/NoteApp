package com.example.noteapp.core.doc

import kotlin.math.abs
import kotlin.math.roundToInt

/** The colours a renderer should actually use, after theme resolution. */
data class ResolvedBackgroundColors(
    val paper: ArgbColor,
    val line: ArgbColor,
    val marginLine: ArgbColor,
    /** True when the paper was inverted, which renderers may want for shadow and edge treatment. */
    val inverted: Boolean,
) {
    /** Typed text nobody coloured: whichever of dark and light can be read on [paper]. */
    val text: ArgbColor get() = PaperColors.inkOn(paper)

    /**
     * What a pen nobody gave a colour writes in. Ink keeps its colour, so on paper that is only shown dark it
     * is one that is seen on the white paper too, which the note has in the light theme and when it is printed.
     */
    val unchosenInk: ArgbColor get() = if (inverted && !paper.isLightPaper) PaperColors.INK_ON_BOTH else text
}

/**
 * Dark-mode handling for paper, the behaviour section 4 asks for.
 *
 * Ink is left strictly alone. A user's annotation in red has to stay red - it carries meaning, and
 * "helpfully" recolouring it would change what the note says. Only the *paper and its ruling* flip,
 * which is what Samsung Notes does and what makes a white A4 page usable at night.
 *
 * Inversion works on lightness in HSL rather than by complementing each channel. Complementing
 * turns cream paper into dark blue; inverting lightness keeps the hue, so cream becomes a dark warm
 * brown and a page still looks like the paper the user chose. Saturation is damped on the way, as
 * fully saturated dark paper is unpleasant to write on. Paper that is dark already stays as it is:
 * turning navy paper pale blue at night would be the opposite of what was asked for.
 *
 * On white paper the ruling is [BackgroundSpec.lineColor]. On coloured paper that grey can vanish or
 * glare, so unless another colour was given the lines are a shade of the paper itself.
 */
fun BackgroundSpec.resolveColors(
    darkTheme: Boolean,
    invertPaperPreference: Boolean = true,
): ResolvedBackgroundColors {
    val shouldInvert = darkTheme && invertPaperPreference && invertInDarkTheme && paperColor.isLightPaper
    val ownRuling = lineColor == ArgbColor.RULE_GREY && paperColor != ArgbColor.WHITE
    if (!shouldInvert) {
        return ResolvedBackgroundColors(
            paper = paperColor,
            line = (if (ownRuling) rulingOn(paperColor) else lineColor).scaleAlpha(opacity),
            marginLine = marginLineColor.scaleAlpha(opacity),
            inverted = false,
        )
    }
    val dark = invertLightness(paperColor, saturationDamping = 0.35f)
    return ResolvedBackgroundColors(
        paper = dark,
        line = (if (ownRuling) rulingOn(dark) else invertLightness(lineColor, saturationDamping = 0.6f)).scaleAlpha(opacity),
        marginLine = invertLightness(marginLineColor, saturationDamping = 0.6f).scaleAlpha(opacity),
        inverted = true,
    )
}

/** Lines about as strong as grey ones are on white. */
private fun rulingOn(paper: ArgbColor): ArgbColor = paper.mixed(if (paper.isLightPaper) -0.28f else 0.28f)

/**
 * Flips a colour's lightness, keeping its hue and damping its saturation.
 *
 * Alpha is untouched: a 50%-opaque rule must stay 50% opaque.
 */
fun invertLightness(color: ArgbColor, saturationDamping: Float = 1f): ArgbColor {
    val (hue, saturation, lightness) = rgbToHsl(color)
    val flipped = 1f - lightness
    return hslToRgb(
        hue = hue,
        saturation = (saturation * saturationDamping).coerceIn(0f, 1f),
        lightness = flipped,
        alpha = color.alpha,
    )
}

/** Perceptual-ish luminance, for deciding whether a colour counts as light or dark. */
fun relativeLuminance(color: ArgbColor): Float =
    (0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue) / 255f

internal data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

internal fun rgbToHsl(color: ArgbColor): Hsl {
    val r = color.red / 255f
    val g = color.green / 255f
    val b = color.blue / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val lightness = (max + min) / 2f
    val delta = max - min

    if (abs(delta) < 1e-6f) return Hsl(0f, 0f, lightness)

    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val hue = when (max) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    return Hsl(if (hue < 0f) hue + 360f else hue, saturation.coerceIn(0f, 1f), lightness)
}

internal fun hslToRgb(hue: Float, saturation: Float, lightness: Float, alpha: Int): ArgbColor {
    val c = (1f - abs(2f * lightness - 1f)) * saturation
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
    val m = lightness - c / 2f
    fun channel(value: Float) = ((value + m).coerceIn(0f, 1f) * 255f).roundToInt()
    return ArgbColor.of(alpha, channel(r1), channel(g1), channel(b1))
}

/**
 * Spacing of the ruling in points, clamped to something drawable.
 *
 * A zero or negative spacing from a corrupt or hostile file would make a renderer draw an
 * unbounded number of lines, so the clamp belongs here rather than in each platform's renderer.
 */
fun BackgroundSpec.spacingPoints(): Float =
    Units.mmToPoints(spacingMm.coerceIn(MIN_SPACING_MM, MAX_SPACING_MM))

fun BackgroundSpec.marginOffsetPoints(): Float =
    Units.mmToPoints(marginOffsetMm.coerceIn(0f, MAX_SPACING_MM * 10f))

/** The spec's 3-20 mm range, with a little headroom for imported templates. */
const val MIN_SPACING_MM: Float = 1f
const val MAX_SPACING_MM: Float = 50f
