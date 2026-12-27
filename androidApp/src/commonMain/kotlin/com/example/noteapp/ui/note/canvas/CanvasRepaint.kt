package com.example.noteapp.ui.note.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Decides which layer of the canvas a change repaints.
 *
 * The note and the stroke under the pen are two layers. While a stroke is being drawn nothing but
 * its own end moves, and a pen reports several times per frame - so repainting the note for each
 * one meant drawing every page, line of text and stroke on the screen again to add a millimetre of
 * ink, and the ink arrived that much later. Now only the stroke's layer is redrawn and the note
 * stays the picture it already is.
 *
 * The first sample still repaints the note as well: starting a stroke takes the hover ring away.
 * So does the end of one, which is when the stroke joins the note.
 */
class CanvasRepaint(private val isDrawing: () -> Boolean) {

    /** Read by the note's layer. */
    var note by mutableIntStateOf(0)
        private set

    /** Read by the live stroke's layer. */
    var stroke by mutableIntStateOf(0)
        private set

    private var wasDrawing = false

    fun changed() {
        val drawing = isDrawing()
        stroke += 1
        if (!(drawing && wasDrawing)) note += 1
        wasDrawing = drawing
    }
}
