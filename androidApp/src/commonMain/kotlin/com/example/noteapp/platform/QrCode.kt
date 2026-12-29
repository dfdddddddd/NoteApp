package com.example.noteapp.platform

import androidx.compose.runtime.Composable

/** The squares of a QR code, without the empty edge it needs around it. */
class QrSquares(val size: Int, private val isDark: (x: Int, y: Int) -> Boolean) {
    fun dark(x: Int, y: Int): Boolean = isDark(x, y)
}

/** Null where none can be made. */
expect fun qrCodeOf(text: String): QrSquares?

sealed interface QrRead {
    data class Text(val text: String) : QrRead
    data object Cancelled : QrRead
    /** No Google Play services, or what they need for it could not be fetched. */
    data object Unavailable : QrRead
}

/** Reads a QR code with the camera. Null where the app cannot: an iPad's own camera opens an invitation in it. */
@Composable
expect fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)?
