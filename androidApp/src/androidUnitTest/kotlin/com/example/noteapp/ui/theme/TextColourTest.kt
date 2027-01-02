package com.example.noteapp.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.ui.settings.TEXT_COLOURS
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class TextColourTest {
    private fun contrast(a: Color, b: Color) = ColorMath.contrast(ArgbColor(a.toArgb()), ArgbColor(b.toArgb()))

    @Test
    fun everyReadyColourCanBeReadWhereverTheAppWrites() {
        for ((dark, scheme) in listOf(false to LightColors, true to DarkColors)) for (picked in TEXT_COLOURS) {
            val text = Color(picked.packed)
            val worded = scheme.withText(text, dark)
            val colours = AppColors.of(worded, dark, text)
            for (ground in with(colours) { listOf(ground, card, field, strip, side) }) {
                assertTrue(contrast(worded.onSurface, ground) >= 4.5f, "${picked.toHex()}, dark: $dark")
                assertTrue(contrast(worded.onSurfaceVariant, ground) >= 4.5f, "small print in ${picked.toHex()}, dark: $dark")
            }
            assertTrue(contrast(colours.onSelected, colours.selected) >= 4.5f, "the chosen row in ${picked.toHex()}, dark: $dark")
            assertNotEquals(worded.onSurface, worded.onSurfaceVariant)
            // What means something keeps its colour.
            assertEquals(listOf(scheme.error, scheme.primary, scheme.onPrimary, scheme.onPrimaryContainer), listOf(worded.error, worded.primary, worded.onPrimary, worded.onPrimaryContainer))
        }
    }
}
