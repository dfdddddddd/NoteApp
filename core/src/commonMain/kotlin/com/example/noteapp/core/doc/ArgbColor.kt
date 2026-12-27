package com.example.noteapp.core.doc

import kotlin.jvm.JvmInline
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A colour as packed ARGB8888.
 *
 * Serialised as `"#AARRGGBB"` rather than as the raw integer. The integer form would appear in
 * files as a negative number whenever alpha exceeds 0x7F, which is both unreadable and an easy
 * source of sign bugs in a future reader on another platform. The string form costs a few bytes
 * per object and is worth it in a format meant to be inspected by hand.
 */
@Serializable(with = ArgbColorSerializer::class)
@JvmInline
value class ArgbColor(val packed: Int) {

    val alpha: Int get() = (packed ushr 24) and 0xFF
    val red: Int get() = (packed ushr 16) and 0xFF
    val green: Int get() = (packed ushr 8) and 0xFF
    val blue: Int get() = packed and 0xFF

    fun withAlpha(newAlpha: Int): ArgbColor =
        ArgbColor((packed and 0x00FFFFFF) or ((newAlpha.coerceIn(0, 255)) shl 24))

    /** Multiplies the existing alpha by [opacity] in 0..1. */
    fun scaleAlpha(opacity: Float): ArgbColor =
        withAlpha((alpha * opacity.coerceIn(0f, 1f)).toInt())

    /**
     * Mixed towards white (a positive [amount]) or black (negative), keeping the alpha.
     *
     * What a palette's lighter and darker shades of one hue are made with. Linear in sRGB rather
     * than in a perceptual space, which is what every tint table in a design system does and is
     * close enough for choosing a pen colour; a perceptual mix would be the right answer for
     * interpolating a gradient, which this is not.
     */
    fun mixed(amount: Float): ArgbColor {
        val towards = if (amount >= 0f) 255 else 0
        val weight = if (amount >= 0f) amount else -amount
        fun blend(channel: Int): Int =
            (channel + (towards - channel) * weight.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return of(alpha, blend(red), blend(green), blend(blue))
    }

    fun toHex(): String = "#" + packed.toUInt().toString(16).padStart(8, '0').uppercase()

    override fun toString(): String = toHex()

    companion object {
        fun of(alpha: Int, red: Int, green: Int, blue: Int): ArgbColor = ArgbColor(
            ((alpha and 0xFF) shl 24) or
                ((red and 0xFF) shl 16) or
                ((green and 0xFF) shl 8) or
                (blue and 0xFF),
        )

        /** Accepts `#AARRGGBB`, `#RRGGBB`, and the same without the leading `#`. */
        fun parse(text: String): ArgbColor {
            val hex = text.removePrefix("#")
            val value = hex.toUIntOrNull(16)
                ?: throw IllegalArgumentException("not a hex colour: '$text'")
            return when (hex.length) {
                8 -> ArgbColor(value.toInt())
                6 -> ArgbColor(value.toInt() or (0xFF shl 24))
                else -> throw IllegalArgumentException(
                    "colour must be 6 or 8 hex digits, got ${hex.length} in '$text'",
                )
            }
        }

        val TRANSPARENT = ArgbColor(0x00000000)
        val BLACK = ArgbColor(0xFF000000.toInt())
        val WHITE = ArgbColor(0xFFFFFFFF.toInt())
        /** Default ruling colour: a mid grey that stays legible under ink. */
        val RULE_GREY = of(0xFF, 0xB0, 0xB8, 0xC0)
    }
}

object ArgbColorSerializer : KSerializer<ArgbColor> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ArgbColor", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ArgbColor) =
        encoder.encodeString(value.toHex())

    override fun deserialize(decoder: Decoder): ArgbColor =
        ArgbColor.parse(decoder.decodeString())
}
