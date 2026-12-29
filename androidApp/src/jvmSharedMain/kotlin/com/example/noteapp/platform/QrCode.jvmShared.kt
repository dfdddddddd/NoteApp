package com.example.noteapp.platform

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

actual fun qrCodeOf(text: String): QrSquares? = runCatching {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
    QrSquares(matrix.width) { x, y -> matrix.get(x, y).toInt() == 1 }
}.getOrNull()
