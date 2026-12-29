package com.example.noteapp.platform

import androidx.compose.runtime.Composable

@Composable
actual fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)? = null
