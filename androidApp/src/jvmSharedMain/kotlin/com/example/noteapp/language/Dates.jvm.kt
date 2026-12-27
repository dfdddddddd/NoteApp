package com.example.noteapp.language

actual fun decimalText(value: Float): String = "%.1f".format(value)
