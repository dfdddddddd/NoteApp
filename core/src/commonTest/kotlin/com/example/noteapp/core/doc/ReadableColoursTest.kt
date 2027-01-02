package com.example.noteapp.core.doc

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReadableColoursTest {
    private val purple = ArgbColor.parse("#4A148C")

    @Test
    fun contrastIsReckonedAsEverywhere() {
        assertEquals(21f, ColorMath.contrast(ArgbColor.BLACK, ArgbColor.WHITE), 0.01f)
        assertEquals(1f, ColorMath.contrast(purple, purple))
        assertEquals(4.54f, ColorMath.contrast(ArgbColor.WHITE, ArgbColor.parse("#767676")), 0.01f)
    }

    @Test
    fun aColourThatCanBeReadStaysAsPicked() =
        assertEquals(purple, ColorMath.readableOn(purple, listOf(ArgbColor.WHITE, ArgbColor.parse("#DFE4EA"))))

    @Test
    fun anyColourBecomesAShadeThatCanBeReadOnDarkAndOnLight() {
        val dark = listOf("#0B0C10", "#1E2026", "#33363D").map(ArgbColor::parse)
        val light = listOf("#FFFFFF", "#EDF0F4", "#D0D5DA").map(ArgbColor::parse)
        for (hue in 0 until 360 step 30) for (saturation in listOf(0f, 0.5f, 1f)) for (value in listOf(0f, 0.5f, 1f)) {
            val picked = ColorMath.fromHsv(hue.toFloat(), saturation, value)
            for (grounds in listOf(dark, light)) {
                val shade = ColorMath.readableOn(picked, grounds)
                assertTrue(grounds.all { ColorMath.contrast(shade, it) >= ColorMath.READABLE }, "${picked.toHex()} became ${shade.toHex()}")
            }
        }
        // And is still the colour it was.
        assertEquals(ColorMath.toHsv(purple).hue, ColorMath.toHsv(ColorMath.readableOn(purple, dark)).hue, 3f)
    }
}
