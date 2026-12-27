package com.example.noteapp.core.doc

import kotlin.math.max
import kotlin.math.min

enum class ColorHue { BLACK, WHITE, GREY, BROWN, RED, ORANGE, YELLOW, LIME, GREEN, TEAL, CYAN, BLUE, PURPLE, PINK }

enum class ColorTone { VERY_DARK, DARK, PLAIN, LIGHT, VERY_LIGHT }

/** What a person would call a colour, for someone who hears it instead of seeing it. The words are the app's. */
data class ColorWords(val hue: ColorHue, val tone: ColorTone) {
    companion object {
        fun of(color: ArgbColor): ColorWords {
            val most = max(color.red, max(color.green, color.blue)) / 255f
            val least = min(color.red, min(color.green, color.blue)) / 255f
            val lightness = (most + least) / 2f
            val vivid = most - least
            val tone = when {
                lightness < 0.2f -> ColorTone.VERY_DARK
                lightness < 0.36f -> ColorTone.DARK
                lightness < 0.62f -> ColorTone.PLAIN
                lightness < 0.8f -> ColorTone.LIGHT
                else -> ColorTone.VERY_LIGHT
            }
            if (lightness < 0.06f) return ColorWords(ColorHue.BLACK, ColorTone.PLAIN)
            if (lightness > 0.975f) return ColorWords(ColorHue.WHITE, ColorTone.PLAIN)
            // Near white and black a colour can be told from grey by less of it.
            if (vivid < 0.07f * (1f - 0.6f * kotlin.math.abs(2f * lightness - 1f))) return ColorWords(ColorHue.GREY, tone)
            val hue = when (val angle = ColorMath.toHsv(color).hue) {
                // Amber and cream are nearer to yellow; as dark as that, they are brown.
                in 12f..36f -> if (lightness < 0.4f) ColorHue.BROWN else ColorHue.ORANGE
                in 36f..45f -> if (lightness < 0.4f) ColorHue.BROWN else ColorHue.YELLOW
                in 45f..64f -> ColorHue.YELLOW
                in 64f..98f -> ColorHue.LIME
                in 98f..160f -> ColorHue.GREEN
                in 160f..180f -> ColorHue.TEAL
                in 180f..198f -> ColorHue.CYAN
                in 198f..256f -> ColorHue.BLUE
                in 256f..300f -> ColorHue.PURPLE
                in 300f..344f -> ColorHue.PINK
                else -> if (angle.isNaN()) ColorHue.GREY else ColorHue.RED
            }
            return ColorWords(hue, tone)
        }
    }
}
