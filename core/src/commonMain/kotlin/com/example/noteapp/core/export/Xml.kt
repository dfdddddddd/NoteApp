package com.example.noteapp.core.export

/** The little XML the document writers share. */
internal object Xml {

    /**
     * [text] made safe to put in element content or an attribute.
     *
     * Characters XML 1.0 cannot carry at all - most control characters - are dropped rather than
     * escaped, because a file with one in it is rejected outright by Word. Tab and newline are kept.
     */
    fun escape(text: String): String = buildString(text.length + 8) {
        for (character in text) {
            when {
                character == '&' -> append("&amp;")
                character == '<' -> append("&lt;")
                character == '>' -> append("&gt;")
                character == '"' -> append("&quot;")
                character == '\'' -> append("&apos;")
                character == '\t' || character == '\n' || character == '\r' -> append(character)
                character.code < 0x20 -> Unit
                character.code == 0xFFFE || character.code == 0xFFFF -> Unit
                else -> append(character)
            }
        }
    }

    const val DECLARATION: String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
}
