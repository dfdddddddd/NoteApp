package com.example.noteapp.ui.performance

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.ClipContent
import com.example.noteapp.core.ink.ClipStroke
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.platform.JvmNoteLock
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** An infinite canvas full of something like handwriting, to see how the app does with a great deal of ink. */
object HugeNote {
    const val STROKES = 12_000
    /** As many as a canvas that has been written on for a few pages. */
    const val ORDINARY = 1_200
    private const val AT_ONCE = 250

    private const val LINES = 100
    private const val LINE_HEIGHT = 34f
    private const val LETTERS_IN_A_LINE = STROKES / LINES
    private const val LETTER = 21f

    /**
     * Makes one in [directory], which must be nobody else's. Told how much is there by [onProgress],
     * which can throw to stop it.
     */
    fun make(directory: File, clock: Clock, strokes: Int = STROKES, onProgress: (Float) -> Unit = {}): NoteStore.OpenNote {
        directory.deleteRecursively()
        val store = NoteStore(FileSystem.SYSTEM, directory.toOkioPath(), clock, noteLockFactory = ::JvmNoteLock)
        val note = store.create(Ids.note(), Ids.actor(), "", canvasMode = CanvasMode.INFINITE_CANVAS)
        val page = note.state.pages().first()
        val committer = InkCommitter(note, PageInkCache(note))
        for (from in 0 until strokes step AT_ONCE) {
            val some = (from until minOf(strokes, from + AT_ONCE)).map(::stroke)
            val bounds = some.map { it.points.bounds() }.reduce { all, one -> all.union(one) }
            committer.pasteStrokes(page, ClipContent(some, bounds), bounds.left, bounds.top)
            onProgress(minOf(1f, (from + AT_ONCE).toFloat() / strokes))
        }
        return note
    }

    /** The [index]th stroke: a letter or two in its line, now and then a marker over some of them. */
    fun stroke(index: Int): ClipStroke {
        val random = Random(index)
        val left = index % LETTERS_IN_A_LINE * LETTER + random.nextFloat() * 4
        val base = index / LETTERS_IN_A_LINE * LINE_HEIGHT
        if (index % 97 == 0) {
            return ClipStroke(StrokePoints(FloatArray(12) { left + it * 12f }, FloatArray(12) { base }), BrushSpec.DEFAULT_HIGHLIGHTER)
        }
        val size = 36 + random.nextInt(24)
        val high = 5f + random.nextFloat() * 6
        val turns = 1.5f + random.nextFloat() * 2
        val points = StrokePoints(
            x = FloatArray(size) { left + LETTER * 0.8f * it / size + 2.5f * sin(it * turns * 4 * PI.toFloat() / size) },
            y = FloatArray(size) { base + high * sin(it * turns * 2 * PI.toFloat() / size) },
            pressure = FloatArray(size) { 0.4f + 0.3f * sin(it / 6f) },
        )
        return ClipStroke(points, PENS[index / LETTERS_IN_A_LINE % PENS.size])
    }

    private val PENS = listOf(
        BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFF1A1A1A.toInt()), 1.4f),
        BrushSpec(PenKind.FOUNTAIN, ArgbColor(0xFF1565C0.toInt()), 2f),
        BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFFC62828.toInt()), 1f),
        BrushSpec(PenKind.PENCIL, ArgbColor(0xFF1A1A1A.toInt()), 2f),
    )
}
