package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.example.noteapp.di.injectOrNull
import com.example.noteapp.lock.NoteLocking
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Google's own screen for it, so the app needs no leave to use the camera. The picture stays on the device. */
@Composable
actual fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val current by rememberUpdatedState(onRead)
    return remember(context) {
        {
            // Locked notes stay open meanwhile, as with the camera.
            runCatching { injectOrNull<NoteLocking>()?.expectBack() }
            try {
                val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
                GmsBarcodeScanning.getClient(context, options).startScan()
                    .addOnSuccessListener { current(it.rawValue?.let(QrRead::Text) ?: QrRead.Unavailable) }
                    .addOnCanceledListener { current(QrRead.Cancelled) }
                    .addOnFailureListener { current(QrRead.Unavailable) }
            } catch (_: Exception) {
                current(QrRead.Unavailable)
            }
        }
    }
}
