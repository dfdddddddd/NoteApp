package com.example.noteapp.graphics

import java.awt.image.BufferedImage

/** Java's kind of picture, which PDFs and the clipboard use, and the one that is drawn here. */
fun BufferedImage.toPicture(): Bitmap = bitmapOfRows(width, height) { y, row -> getRGB(0, y, width, 1, row, 0, width) }

fun Bitmap.toBufferedImage(): BufferedImage {
    val image = BufferedImage(widthPx, heightPx, BufferedImage.TYPE_INT_ARGB)
    val row = IntArray(widthPx)
    for (y in 0 until heightPx) {
        readRow(y, row)
        image.setRGB(0, y, widthPx, 1, row, 0, widthPx)
    }
    return image
}
