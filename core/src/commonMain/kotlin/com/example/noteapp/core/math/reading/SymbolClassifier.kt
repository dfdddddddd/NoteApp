package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke

/**
 * One sign some strokes may be, and how likely, from 0 to 1. [label] is by shape and not by meaning: x is
 * also X and a multiplication sign, because only size and place tell them apart.
 */
data class SymbolGuess(val label: String, val chance: Float)

/** Tells which one sign some strokes are. */
fun interface SymbolClassifier {
    /** The likeliest first. [JUNK] stands for strokes that are not one sign. */
    fun classify(strokes: List<InkStroke>): List<SymbolGuess>

    companion object { const val JUNK: String = "junk" }
}
