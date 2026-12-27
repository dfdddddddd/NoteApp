package com.example.noteapp.core.settings

import com.example.noteapp.core.doc.ArgbColor
import kotlinx.serialization.Serializable

/** How a mistake in handwritten maths is marked on the page. */
@Serializable
data class MathsMarkSettings(val style: Style = Style.HIGHLIGHTER, val color: ArgbColor = COLORS[0]) {
    @Serializable
    enum class Style { HIGHLIGHTER, UNDERLINE }

    companion object {
        /** Red, orange, green, blue, purple: to be seen on white paper and on black, as a wash and as a line. */
        val COLORS: List<ArgbColor> = listOf("#E53935", "#FB8C00", "#43A047", "#1E88E5", "#8E24AA").map(ArgbColor::parse)
    }
}
