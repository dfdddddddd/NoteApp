package com.example.noteapp.ui.note.ink

/** What the hand feels of the app through the pen. Nothing, except with an Apple Pencil Pro. */
object PenFeel {
    /** Called when a drawn shape is put straight, so that it is known without looking. */
    var shapeSnapped: () -> Unit = {}
}
