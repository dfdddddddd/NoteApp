package com.example.noteapp.platform

import androidx.compose.runtime.Composable

/** Comes with hosting on an iPad. Until then an invitation is passed on from there as text. */
actual fun qrCodeOf(text: String): QrSquares? = null

@Composable
actual fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)? = null
