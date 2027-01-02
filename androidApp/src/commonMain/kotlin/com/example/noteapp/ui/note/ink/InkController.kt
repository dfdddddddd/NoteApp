package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.InkSession
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.tools.FingerAction
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.tools.ToolPalette

/**
 * Everything the input path needs, in one mutable object.
 *
 * Deliberately plain mutable fields rather than observable state. Pointer samples arrive in
 * batches every few milliseconds, and routing each one through a `StateFlow` and a recomposition
 * would put the slowest machinery in the app on its most latency-sensitive path. The view model
 * writes to these fields when the user changes tool; the input handler reads them directly and
 * signals redraws with a single counter.
 */
class InkController(
    val session: InkSession,
    val cache: PageInkCache,
    val committer: InkCommitter,
    /** What crowded pages are drawn from; null to draw every stroke every time. */
    val pictures: InkPictures? = null,
) {
    /**
     * Built paths for every page on screen.
     *
     * Shared rather than per surface: it is keyed by stroke, and a stroke belongs to one page, so
     * one cache serves them all and survives a page scrolling out of view and back.
     */
    val pathCache: InkPathCache = InkPathCache()

    /** Finds the text a highlighter runs along, for one that is as thick as that is high. */
    var highlightedText: HighlightedText? = null
        set(value) {
            field = value
            session.textLineUnder = { page, x0, y0, x1, y1 -> value?.lineUnder(page, x0, y0, x1, y1) }
        }

    /** Called for every page that is drawn: with such a highlighter in hand, what is on it is looked at ahead of the pen. */
    fun pageShown(page: ObjectId) {
        if ((tool as? Tool.Pen)?.brush?.run { fitsText && isGuided } == true) highlightedText?.prepare(page)
    }

    var tool: Tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
    var palette: ToolPalette = ToolPalette()
    var stylusSettings: StylusSettings = StylusSettings()
    var fingerAction: FingerAction = FingerAction.AUTO
    var stylusSeen: Boolean = false

    /**
     * Strokes not to draw right now: while a recording is replayed, the writing that comes later in
     * the recording than the playhead. Nothing is changed in the note; they are skipped on screen.
     */
    var hiddenStrokes: Set<ObjectId> = emptySet()

    /**
     * The strokes of [page] that are not to be drawn as the note has them: hidden, held by an
     * eraser, dragged away, or a cover tape that is lifted.
     */
    fun setAside(page: ObjectId, activePageId: ObjectId?, selection: SelectionSession?): Set<ObjectId> {
        val erasing = if (page == activePageId) session.touchedByEraser else emptySet()
        val dragged = selection?.takeIf { it.pageId == page && !it.pendingTransform.isIdentity }?.movingStrokes.orEmpty()
        val lifted = session.tapes.lifted
        if (hiddenStrokes.isEmpty() && erasing.isEmpty() && dragged.isEmpty() && lifted.isEmpty()) return emptySet()
        return hiddenStrokes + erasing + dragged + lifted
    }

    /** Of those [setAside], the ones that are seen all the same, drawn in a way of their own. */
    fun drawnApart(strokes: List<LoadedStroke>): List<LoadedStroke> {
        val touched = session.touchedByEraser
        val lifted = session.tapes.lifted
        if (touched.isEmpty() && lifted.isEmpty()) return emptyList()
        return strokes.filter { (it.id in touched || it.id in lifted) && it.id !in hiddenStrokes }
    }

    /** The pointer that owns the gesture in flight, or null. */
    var activePointerId: Int? = null
        internal set

    /** Whether that pointer was a stylus, which decides whether fingers are rejected. */
    var activePointerIsStylus: Boolean = false
        internal set

    /** Called the first time a stylus touches this install, so the finger default can settle. */
    var onStylusFirstSeen: () -> Unit = {}

    /** Called after a gesture commits, so the view model can refresh undo state and counts. */
    var onCommitted: () -> Unit = {}

    /** A one-shot stylus-button action: undo, redo, toggle, and so on. */
    var onStylusCommand: (StylusButtonAction) -> Unit = {}

    /**
     * A gesture that marks the page started (true) or finished (false).
     *
     * The screen uses it to stop the page list scrolling under the pen. Telling the scroll
     * container to keep its hands off is the first line of defence; this is the second, because a
     * stroke lost to a scroll is lost work, and that is the one thing the spec says must never
     * happen.
     */
    var onDrawingChanged: (Boolean) -> Unit = {}

    internal fun noteStylusSeen() {
        if (stylusSeen) return
        stylusSeen = true
        onStylusFirstSeen()
    }
}
