package com.example.noteapp.core.office

import com.example.noteapp.core.doc.ArgbColor
import kotlin.math.pow
import kotlin.math.roundToInt

/** The arithmetic Office does on colours: lighter and darker shades of one, by hue, saturation and lightness. */
internal object OfficeColors {
    fun hex(text: String?): ArgbColor? = text?.takeIf { it.length == 6 || it.length == 8 }?.toUIntOrNull(16)?.let {
        ArgbColor((it.toInt() and 0xFFFFFF) or (0xFF shl 24))
    }

    /** [tint] from -1, black, to 1, white. */
    fun tinted(color: ArgbColor, tint: Double): ArgbColor =
        if (tint == 0.0) color else withLightness(color) { if (tint < 0) it * (1 + tint) else it * (1 - tint) + tint }

    fun withLightness(color: ArgbColor, change: (Double) -> Double): ArgbColor {
        val (h, s, l) = hsl(color)
        return rgb(color.alpha, h, s, change(l).coerceIn(0.0, 1.0))
    }

    fun withSaturation(color: ArgbColor, change: (Double) -> Double): ArgbColor {
        val (h, s, l) = hsl(color)
        return rgb(color.alpha, h, change(s).coerceIn(0.0, 1.0), l)
    }

    /** Changes how much light there is of each colour, which is not how the numbers of a colour count it. */
    fun withLight(color: ArgbColor, change: (Double) -> Double): ArgbColor {
        fun channel(value: Int): Int {
            val part = value / 255.0
            return ofLight(change(if (part <= 0.04045) part / 12.92 else ((part + 0.055) / 1.055).pow(2.4)))
        }
        return ArgbColor.of(color.alpha, channel(color.red), channel(color.green), channel(color.blue))
    }

    /** A share of the light, from 0 to 1, as a number from 0 to 255. */
    fun ofLight(share: Double): Int {
        val light = share.coerceIn(0.0, 1.0)
        return ((if (light <= 0.0031308) light * 12.92 else 1.055 * light.pow(1 / 2.4) - 0.055) * 255).roundToInt()
    }

    private fun hsl(color: ArgbColor): Triple<Double, Double, Double> {
        val r = color.red / 255.0
        val g = color.green / 255.0
        val b = color.blue / 255.0
        val most = maxOf(r, g, b)
        val least = minOf(r, g, b)
        val l = (most + least) / 2
        val spread = most - least
        if (spread == 0.0) return Triple(0.0, 0.0, l)
        val s = if (l > 0.5) spread / (2 - most - least) else spread / (most + least)
        val h = when (most) {
            r -> (g - b) / spread + if (g < b) 6 else 0
            g -> (b - r) / spread + 2
            else -> (r - g) / spread + 4
        } / 6
        return Triple(h, s, l)
    }

    private fun rgb(alpha: Int, h: Double, s: Double, l: Double): ArgbColor {
        val q = if (l < 0.5) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun channel(turn: Double): Int {
            val t = turn - kotlin.math.floor(turn)
            val value = when {
                t < 1.0 / 6 -> p + (q - p) * 6 * t
                t < 0.5 -> q
                t < 2.0 / 3 -> p + (q - p) * (2.0 / 3 - t) * 6
                else -> p
            }
            return (value * 255).roundToInt().coerceIn(0, 255)
        }
        return ArgbColor.of(alpha, channel(h + 1.0 / 3), channel(h), channel(h - 1.0 / 3))
    }
}
