package com.example.noteapp.platform

import androidx.compose.runtime.Composable

/** Made by the app. The system's own gives a picture, and where it has no graphics to draw it with, nothing at all. */
actual fun qrCodeOf(text: String): QrSquares? = qrSquaresOf(text)

@Composable
actual fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)? = null
