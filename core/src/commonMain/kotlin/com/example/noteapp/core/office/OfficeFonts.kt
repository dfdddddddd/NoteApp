package com.example.noteapp.core.office

import com.example.noteapp.core.text.FontFamily

/** Which of the app's four kinds of letters stands in for a font by its name. */
internal object OfficeFonts {
    private val SERIF = listOf("times", "cambria", "georgia", "garamond", "book antiqua", "bookman", "palatino", "century", "constantia", "serif", "didot", "baskerville", "minion", "roman")
    private val EVEN = listOf("courier", "consolas", "mono", "lucida console", "menlo", "code")

    fun familyOf(name: String): FontFamily {
        val plain = name.lowercase()
        return when {
            EVEN.any { it in plain } -> FontFamily.MONOSPACE
            "sans" in plain || "century gothic" in plain -> FontFamily.SANS_SERIF
            SERIF.any { it in plain } -> FontFamily.SERIF
            else -> FontFamily.SANS_SERIF
        }
    }

    /**
     * How much smaller letters have to be for a line to hold as many of them as in the font of that name. The app's own
     * are wider than those most presentations are set in, and a line that breaks elsewhere no longer fits its box.
     */
    fun fitOf(name: String): Float {
        val plain = name.lowercase()
        return when {
            "narrow" in plain || "condensed" in plain -> 0.82f
            "calibri" in plain || "carlito" in plain || "gill sans" in plain || "times" in plain || "garamond" in plain -> 0.92f
            "cambria" in plain || "corbel" in plain || "candara" in plain || "aptos" in plain -> 0.95f
            else -> 1f
        }
    }
}
