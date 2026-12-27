package com.example.noteapp.ui.note.ink

import kotlin.math.PI
import kotlin.math.pow

/**
 * Apple calls an ordinary touch of the pen 1 and the hardest about 4; Android goes from 0 to 1 and an ordinary touch
 * is somewhat under a half. The bend brings the two together, so that a line is as thick here as there.
 */
internal fun pressureOf(force: Double, most: Double): Float = if (most <= 0.0) 1f else (force / most).coerceIn(0.0, 1.0).pow(LIGHTER).toFloat()

/** Android measures from upright, Apple from the glass. */
internal fun tiltOf(altitude: Double): Float = (PI / 2 - altitude).coerceIn(0.0, PI / 2).toFloat()

/** Android says where the tip points, counted from the top; Apple says where the other end is, counted from the right. */
internal fun orientationOf(azimuth: Double): Float {
    val turned = (azimuth - PI / 2).mod(2 * PI)
    return (if (turned > PI) turned - 2 * PI else turned).toFloat()
}

private const val LIGHTER = 0.6
