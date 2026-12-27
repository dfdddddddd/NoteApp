package com.example.noteapp.ui.note.image

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.strokeWidth


private val paper = paintOf(0x33808080)
private val arrow = paintOf(0xFF808080.toInt(), stroke = true, round = true)

/** Stands for a picture or a page of a PDF that is still to be downloaded: a grey box with an arrow down. */
internal fun drawOnItsWay(canvas: Canvas, box: RectPt) {
    canvas.drawRect(box.left, box.top, box.right, box.bottom, paper)
    val size = minOf(box.width, box.height) * 0.25f
    if (size <= 0f) return
    arrow.strokeWidth = size * 0.1f
    val x = (box.left + box.right) / 2f
    val y = (box.top + box.bottom) / 2f
    canvas.drawLine(x, y - size / 2, x, y + size * 0.3f, arrow)
    canvas.drawLine(x - size * 0.3f, y, x, y + size * 0.3f, arrow)
    canvas.drawLine(x + size * 0.3f, y, x, y + size * 0.3f, arrow)
    canvas.drawLine(x - size / 2, y + size / 2, x + size / 2, y + size / 2, arrow)
}
