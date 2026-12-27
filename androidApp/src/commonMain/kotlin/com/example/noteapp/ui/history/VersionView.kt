package com.example.noteapp.ui.history

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import com.example.noteapp.core.export.ExportPlanner
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.export.ExportLayers
import com.example.noteapp.export.ExportSource
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.toBitmap
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The pages of one open version, each drawn when it is asked for, with the painters of the exports. */
class VersionView(val versionId: String, private val source: ExportSource, private val service: NoteExportService, private val darkPaper: Boolean) {
    /** One at a time: the drawing keeps things from one page to the next. */
    private val mutex = Mutex()
    private var closed = false

    val sheets: List<ExportSheet> = inParts(ExportPlanner.plan(source.layout, contentBounds = source.contentBounds()))

    init {
        if (darkPaper) source.controller?.let { text ->
            text.setDarkPaper(true)
            text.sync(source.layout)
        }
    }

    /** Null once it is closed. */
    suspend fun picture(sheet: ExportSheet, widthPx: Int): Bitmap? = mutex.withLock {
        if (closed) return null
        val scale = widthPx / sheet.source.width
        service.settle(source, sheet.pageId, ExportLayers.EVERYTHING, scale, sheet.source)
        withContext(Dispatchers.Default) {
            val height = (sheet.source.height * scale).roundToInt().coerceAtLeast(1)
            val image = ImageBitmap(widthPx, height)
            source.renderer.draw(
                Canvas(image), source.layout, sheet, widthPx.toFloat(), height.toFloat(), ExportLayers.EVERYTHING, darkPaper = darkPaper,
            )
            image.toBitmap()
        }
    }

    /** Waits for the page being drawn; what it draws from is about to be closed. */
    suspend fun close() = mutex.withLock { closed = true }
}

/**
 * [sheets] with those much longer than a page, or much wider, cut into pieces: an endless note can
 * be many metres, which is more than one picture can hold.
 */
internal fun inParts(sheets: List<ExportSheet>): List<ExportSheet> = sheets.flatMap { sheet ->
    val area = sheet.source
    val down = if (area.height > LONGEST * area.width) ceil(area.height / (PIECE * area.width)).toInt() else 1
    val across = if (area.width > LONGEST * area.height) ceil(area.width / (PIECE * area.height)).toInt() else 1
    val parts = maxOf(down, across)
    if (parts == 1) listOf(sheet)
    else (0 until parts).map { part ->
        fun cut(from: Float, length: Float) = from + length * part / parts to from + length * (part + 1) / parts
        val piece = if (down > 1) cut(area.top, area.height).let { area.copy(top = it.first, bottom = it.second) }
        else cut(area.left, area.width).let { area.copy(left = it.first, right = it.second) }
        sheet.copy(part = part, partCount = parts, source = piece)
    }
}

private const val LONGEST = 2.5f
private const val PIECE = 1.5f
