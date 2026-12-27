package com.example.noteapp.ui.note.pdf

actual fun Throwable.isForPassword(): Boolean = this is SecurityException
