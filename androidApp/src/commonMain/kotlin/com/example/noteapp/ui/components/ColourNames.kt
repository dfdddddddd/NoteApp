package com.example.noteapp.ui.components

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorHue
import com.example.noteapp.core.doc.ColorTone
import com.example.noteapp.core.doc.ColorWords
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res

/** "Dark blue": a colour in words, for TalkBack. */
fun ArgbColor.spokenName(): String {
    if (alpha == 0) return appText(Res.string.colour_none)
    val words = ColorWords.of(this)
    val hue = appText(
        when (words.hue) {
            ColorHue.BLACK -> Res.string.colour_word_black
            ColorHue.WHITE -> Res.string.colour_word_white
            ColorHue.GREY -> Res.string.colour_word_grey
            ColorHue.BROWN -> Res.string.colour_word_brown
            ColorHue.RED -> Res.string.colour_word_red
            ColorHue.ORANGE -> Res.string.colour_word_orange
            ColorHue.YELLOW -> Res.string.colour_word_yellow
            ColorHue.LIME -> Res.string.colour_word_lime
            ColorHue.GREEN -> Res.string.colour_word_green
            ColorHue.TEAL -> Res.string.colour_word_teal
            ColorHue.CYAN -> Res.string.colour_word_cyan
            ColorHue.BLUE -> Res.string.colour_word_blue
            ColorHue.PURPLE -> Res.string.colour_word_purple
            ColorHue.PINK -> Res.string.colour_word_pink
        },
    )
    return when (words.tone) {
        ColorTone.VERY_DARK -> appText(Res.string.colour_very_dark, hue)
        ColorTone.DARK -> appText(Res.string.colour_dark, hue)
        ColorTone.PLAIN -> hue
        ColorTone.LIGHT -> appText(Res.string.colour_light, hue)
        ColorTone.VERY_LIGHT -> appText(Res.string.colour_very_light, hue)
    }
}

/** The name of each, with a number to those that would sound the same. */
fun List<ArgbColor>.spokenNames(): List<String> {
    val seen = HashMap<String, Int>()
    return map { color ->
        val name = color.spokenName()
        val nth = (seen[name] ?: 0) + 1
        seen[name] = nth
        if (nth == 1) name else "$name $nth"
    }
}
