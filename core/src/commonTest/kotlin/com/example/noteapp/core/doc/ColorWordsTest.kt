package com.example.noteapp.core.doc

import com.example.noteapp.core.tools.ToolPalette
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorWordsTest {
    private fun said(hex: String) = ColorWords.of(ArgbColor.parse(hex)).let { "${it.tone} ${it.hue}" }

    @Test
    fun aColourIsCalledWhatAPersonWouldCallIt() {
        val expected = mapOf(
            "#000000" to "PLAIN BLACK", "#FFFFFF" to "PLAIN WHITE", "#8F8F8F" to "PLAIN GREY", "#424242" to "DARK GREY", "#E0E0E0" to "VERY_LIGHT GREY",
            "#FF0000" to "PLAIN RED", "#D32F2F" to "PLAIN RED", "#F57C00" to "PLAIN ORANGE", "#F9A825" to "PLAIN YELLOW", "#5D4037" to "DARK BROWN", "#5C4308" to "VERY_DARK BROWN", "#FFFF00" to "PLAIN YELLOW",
            "#8BC34A" to "PLAIN LIME", "#00FF00" to "PLAIN GREEN", "#00897B" to "DARK TEAL", "#00ACC1" to "PLAIN CYAN", "#0000FF" to "PLAIN BLUE",
            "#1A3A6B" to "DARK BLUE", "#7B1FA2" to "PLAIN PURPLE", "#C2185B" to "PLAIN PINK", "#BBDEFB" to "VERY_LIGHT BLUE", "#FDF6E3" to "VERY_LIGHT YELLOW",
        )
        assertEquals(expected, expected.mapValues { said(it.key) })
    }

    @Test
    fun noTwoOfTheEverydayColoursSoundTheSame() {
        val words = ToolPalette.defaultSwatches().map(ColorWords::of)
        assertEquals(words.size, words.toSet().size, "$words")
        val sticky = StickyColors.ALL.map(ColorWords::of)
        assertTrue(sticky.toSet().size >= sticky.size - 1, "$sticky")
    }
}
