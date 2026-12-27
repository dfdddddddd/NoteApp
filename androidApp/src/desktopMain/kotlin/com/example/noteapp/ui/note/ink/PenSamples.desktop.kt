package com.example.noteapp.ui.note.ink

import androidx.compose.ui.input.pointer.PointerEvent

// Java reports a pen as a mouse and nothing more.
internal actual fun PointerEvent.penSamples(): List<PenSample>? = null
