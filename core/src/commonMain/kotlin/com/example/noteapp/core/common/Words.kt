package com.example.noteapp.core.common

/**
 * The pieces of this text made only of what [belongs], in order; whatever is between them is left out.
 *
 * Not a regular expression: `\p{L}`, any letter of any language, is one that Kotlin does not know on an iPad, and it
 * says so only when it is used.
 */
inline fun String.piecesOf(belongs: (Char) -> Boolean): List<String> {
    val pieces = ArrayList<String>()
    var from = -1
    for (i in indices) {
        if (belongs(this[i])) { if (from < 0) from = i } else if (from >= 0) { pieces += substring(from, i); from = -1 }
    }
    if (from >= 0) pieces += substring(from)
    return pieces
}

/** A letter or a number of any kind, ² and ½ too. Half of a rare letter, such as 𝑥, counts as well: both halves stay together. */
fun Char.isLetterOrNumber(): Boolean =
    isLetterOrDigit() || isSurrogate() || category == CharCategory.LETTER_NUMBER || category == CharCategory.OTHER_NUMBER
