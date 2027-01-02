package com.example.noteapp.ui.note.text

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.setTableSpec
import com.example.noteapp.core.doc.setObjectTransform
import com.example.noteapp.core.doc.insertTableColumn
import com.example.noteapp.core.doc.deleteTextObject
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.TableConfinement
import com.example.noteapp.core.ink.PickableObject
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.deleteImage
import com.example.noteapp.core.doc.GraphContent
import com.example.noteapp.core.doc.deleteGraph
import com.example.noteapp.core.doc.graphContent
import com.example.noteapp.core.doc.graphsOn
import com.example.noteapp.core.doc.imageContent
import com.example.noteapp.core.doc.floatingObjectsOn
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.isPlacedPdf
import com.example.noteapp.core.doc.placedPdf
import com.example.noteapp.core.doc.placedPdfsOn
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.moveAnchoredToText
import com.example.noteapp.core.doc.freeFromText
import com.example.noteapp.core.doc.anchorToText
import com.example.noteapp.core.doc.isAnchoredToText
import com.example.noteapp.core.doc.textAnchorOf
import com.example.noteapp.core.doc.TextAnchoring
import com.example.noteapp.core.doc.setStickyColor
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.ImageCrop
import com.example.noteapp.core.doc.PictureShape
import com.example.noteapp.core.doc.asShown
import com.example.noteapp.core.doc.asStored
import com.example.noteapp.core.doc.cropOf
import com.example.noteapp.core.doc.reshapeImage
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.core.doc.AudioTrack
import com.example.noteapp.core.doc.RecordingShape
import com.example.noteapp.core.doc.audioTrackOf
import com.example.noteapp.core.doc.recordingsOn
import com.example.noteapp.core.ink.ObjectPick
import com.example.noteapp.core.ink.LassoPath
import com.example.noteapp.core.doc.isLocked
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.bodyOf
import com.example.noteapp.core.doc.cellColumnOf
import com.example.noteapp.core.doc.cellRowOf
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.doc.insertTableRow
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.TableNavigation
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.TextClipboard
import com.example.noteapp.core.text.TextEditor
import com.example.noteapp.core.text.TextFrameSpec
import com.example.noteapp.core.text.TextLayout
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.text.TextRange
import com.example.noteapp.core.text.TextTargets
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.KeyCommand
import com.example.noteapp.platform.SharedMap
import com.example.noteapp.platform.ioDispatcher

/** How much of a placed thing has to be in the circling eraser's loop for it to be erased: all of it, drawn by hand. */
private const val ERASED_WHEN_INSIDE = 0.9f

/**
 * The typed-text half of the editor: which frame is being edited, and what the commands do.
 *
 * ## Why this is not in the view model
 *
 * Two reasons, and both are the same reason the ink stack is separate. It holds a glyph-metrics
 * cache and a laid-out copy of every text frame, neither of which should travel through
 * recomposition. And a keystroke has to reach the editor without a state round trip, or typing
 * lags behind the keyboard in exactly the way the pen must not lag behind the hand.
 *
 * ## Entering and leaving a frame
 *
 * There is at most one [TextEditor] at a time, and it exists only while a frame is being edited.
 * That is what makes the keyboard's presence meaningful: no editor means no soft keyboard and no
 * caret, so the canvas is back to drawing.
 */
class NoteTextController(
    private val note: NoteDocument,
    private val clock: Clock,
    private val clipboard: TextClipboard,
    /** Called when text changed, so the canvas redraws and the view model refreshes. */
    private val onChanged: () -> Unit,
    /** Called when the keyboard should be shown or hidden. */
    private val onKeyboardVisibilityChanged: (Boolean) -> Unit = {},
    /** Reads an asset file of this note, for the pictures on its pages. */
    readAsset: (String) -> ByteArray = { throw okio.FileNotFoundException(it) },
    imageScope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
    imageDecoding: kotlinx.coroutines.CoroutineDispatcher = ioDispatcher,
    /** Opens an imported PDF by asset name, for the pages that show one. */
    openPdf: (String) -> com.example.noteapp.ui.note.pdf.PdfPageSource? = { null },
    /** Whether a picture's or a PDF's file has yet to arrive from another device. */
    isMissing: (String) -> Boolean = { false },
) {
    /** The imported PDF pages of the note, drawn beneath its other content. */
    val pdf = com.example.noteapp.ui.note.pdf.PdfLayer(
        pdfOf = { page -> note.state.pdfPageOf(page) },
        placedOf = { page -> note.state.placedPdfsOn(page) },
        openSource = openPdf,
        scope = imageScope,
        onReady = onChanged,
        rendering = imageDecoding,
        isMissing = isMissing,
    )

    /**
     * The note's pictures. Owned here because a picture is selected, moved, locked and deleted by
     * exactly the machinery a text box is, and this is where that machinery lives.
     */
    val images = com.example.noteapp.ui.note.image.ImageLayer(
        read = readAsset,
        imagesOf = { page ->
            // Where each picture is drawn: its stored place, or - anchored to the text - beside its
            // paragraph as the text is laid out now.
            val tops by lazy { paragraphTopsOn(page) }
            note.state.imagesOn(page).mapNotNull { id ->
                note.state.imageContent(id)?.let { content ->
                    val anchor = note.state.textAnchorOf(id)
                    if (anchor == null) content else content.copy(transform = TextAnchoring.resolve(content.transform, anchor, tops))
                }
            }
        },
        scope = imageScope,
        onReady = onChanged,
        decoding = imageDecoding,
        isMissing = isMissing,
    )

    /** Files may have arrived: draws what was waiting for them. */
    fun filesArrived() {
        val pictures = images.retryMissing()
        val pages = pdf.retryMissing()
        if (pictures || pages) onChanged()
    }

    /**
     * The top of every paragraph of [page]'s flowing text that starts on it, in page points: what a
     * picture anchored to the text is placed against. A paragraph continued from the previous page
     * does not start here and is not listed.
     */
    fun paragraphTopsOn(page: ObjectId): List<TextAnchoring.ParagraphTop> {
        val result = ArrayList<TextAnchoring.ParagraphTop>()
        for (frame in frames.framesOn(page)) {
            if (frame.kind != TextFrameKind.BODY) continue
            val ids = note.state.paragraphIdsOf(frame.container)
            for (line in frame.layout.lines) {
                if (!line.isFirstOfParagraph) continue
                if (line.paragraphIndex == 0 && frame.firstOffset > 0) continue
                val id = ids.getOrNull(line.paragraphIndex + frame.firstParagraph) ?: continue
                result += TextAnchoring.ParagraphTop(id, frame.textOriginY + line.topPoints)
            }
        }
        return result
    }

    /**
     * Where everything typed, placed or imported on [page] is, as rectangles: the page's text up to
     * its last line, boxes, tables, pictures and - unless [pdf] is off - placed PDF pages. Ink is the caller's to add.
     */
    fun contentRectsOn(page: ObjectId, pdf: Boolean = true): List<RectPt> = buildList {
        for (frame in frames.framesOn(page)) {
            if (frame.kind == TextFrameKind.BODY) {
                if (!frame.layout.isEmpty) {
                    add(RectPt(frame.outer.left, frame.outer.top, frame.outer.right, frame.textOriginY + frame.layout.heightPoints))
                }
            } else {
                add(frame.outer)
            }
        }
        frames.tablesOn(page).forEach { add(it.bounds) }
        images.imagesOn(page).forEach { add(it.transform.asShown().bounds) }
        if (pdf) this@NoteTextController.pdf.placedOn(page).forEach { add(it.transform.bounds) }
        recordingsOn(page).forEach { recording -> recording.placement?.let { add(it.transform.bounds) } }
        graphsOn(page).forEach { add(it.transform.bounds) }
    }

    /** The recordings put on this note's pages. Moved, locked and stacked by the same code as pictures. */
    val recordings = com.example.noteapp.ui.note.audio.RecordingLayer(::recordingsOn)

    /** The graphs of equations on this note's pages. Moved, locked and stacked by the same code as pictures. */
    val graphs = com.example.noteapp.ui.note.graph.GraphLayer(::graphsOn)

    /** The graphs on [page], bottom first, each where the text it is anchored to has carried it. */
    fun graphsOn(page: ObjectId): List<GraphContent> {
        val revision = note.revision.value
        val stored = graphsByPage[page]?.takeIf { it.first == revision }?.second
            ?: note.withDocumentLock { note.state.graphsOn(page) }.also { graphsByPage[page] = revision to it }
        return stored.map { if (note.state.isAnchoredToText(it.id)) it.copy(transform = placementOf(it.id)) else it }
    }

    // As for the recordings below: asked for every frame, and read from JSON.
    private val graphsByPage = SharedMap<ObjectId, Pair<Int, List<GraphContent>>>()

    /** The graphs whose sliders can be moved: not a locked one's, and none that something lies over. */
    fun reachableGraphsOn(page: ObjectId): List<com.example.noteapp.ui.note.graph.ReachableGraph> = graphsOn(page).filterNot { it.locked }.mapNotNull { graph ->
        val worked = graphs.workedOut(graph)
        val rows = com.example.noteapp.core.doc.GraphLayout(graph.transform.bounds, worked.letters.size).rows
        if (rows.isEmpty()) return@mapNotNull null
        val sliders = RectPt(rows.first().left, rows.first().top, rows.last().right, rows.last().bottom)
        val order = floatingOrder(page)
        val at = order.indexOf(graph.id)
        val isCovered = pickableOn(page).any { it.id != graph.id && order.indexOf(it.id) > at && it.bounds.intersects(sliders) }
        if (isCovered) null else com.example.noteapp.ui.note.graph.ReachableGraph(page, graph, worked)
    }

    // The drawing asks for these every frame, and finding them means looking at every stroke on the
    // page - so they are kept until the document next changes.
    private val recordingsByPage = SharedMap<ObjectId, Pair<Int, List<AudioTrack>>>()

    /** The recordings on [page], bottom first, each where the text it is anchored to has carried it. */
    fun recordingsOn(page: ObjectId): List<AudioTrack> {
        val revision = note.revision.value
        val stored = recordingsByPage[page]?.takeIf { it.first == revision }?.second
            ?: note.withDocumentLock { note.state.recordingsOn(page) }.also { recordingsByPage[page] = revision to it }
        if (stored.none { note.state.isAnchoredToText(it.id) }) return stored
        return stored.map { recording ->
            recording.copy(placement = recording.placement?.copy(transform = placementOf(recording.id)))
        }
    }

    /**
     * The recordings whose play button can be reached: one that is under a picture or a note is
     * not, just as writing on something that is covered cannot be touched.
     */
    fun playableRecordingsOn(page: ObjectId): List<AudioTrack> = recordingsOn(page).filter { recording ->
        val button = com.example.noteapp.ui.note.audio.RecordingLayout.button(
            recording.placement?.transform?.bounds ?: return@filter false,
        )
        val x = (button.left + button.right) / 2f
        val y = (button.top + button.bottom) / 2f
        val order = floatingOrder(page)
        val at = order.indexOf(recording.id)
        pickableOn(page).none {
            it.id != recording.id && order.indexOf(it.id) > at &&
                x in it.bounds.left..it.bounds.right && y in it.bounds.top..it.bounds.bottom
        }
    }

    /** Where [image] is drawn now: its stored place, or beside its paragraph when anchored to text. */
    fun placementOf(image: ObjectId): Transform {
        val stored = note.state.transformOfObject(image).let {
            if (note.state.typeOf(image) == ObjectTypes.AUDIO_TRACK) RecordingShape.sized(it) else it
        }
        val anchor = note.state.textAnchorOf(image) ?: return stored
        val page = pageOf(image) ?: return stored
        return TextAnchoring.resolve(stored, anchor, paragraphTopsOn(page))
    }

    /**
     * Anchors a picture to the page's text, or frees it. Either way it stays exactly where it is
     * drawn. False when there is no text on its page to anchor to, or it is locked against edits.
     */
    fun setAnchoredToText(image: ObjectId, anchoredToText: Boolean): Boolean {
        if (note.state.isLocked(image)) return false
        val placed = placementOf(image)
        if (!anchoredToText) {
            note.freeFromText(image, placed)
        } else {
            val page = pageOf(image) ?: return false
            val paragraph = TextAnchoring.paragraphFor(placed.y, paragraphTopsOn(page)) ?: return false
            note.anchorToText(image, placed, paragraph.paragraph, paragraph.top)
        }
        onChanged()
        return true
    }

    /**
     * Where the sticky notes on [page] are, bottom of the stacking order first. The laid-out body,
     * not the stored size: a note grows downwards as it is typed into, and ink written on the part
     * that grew is as much on the note as ink written on the part it started with.
     */
    fun stickyBodiesOn(page: ObjectId): List<Pair<ObjectId, RectPt>> {
        val boxes = frames.framesOn(page)
            .filter { it.kind == TextFrameKind.BOX && it.spec.fill != null }
            .associateBy { it.id }
        return note.state.floatingObjectsOn(page).mapNotNull { id -> boxes[id]?.let { id to it.outer } }
    }

    /**
     * Makes [committer] attach each new stroke to the sticky note it is drawn on. One place, used by
     * the editor and by the tests, so the two cannot differ about what "on a note" means.
     */
    fun attachInkWith(committer: com.example.noteapp.core.ink.InkCommitter) {
        committer.attachmentCandidates = ::stickyBodiesOn
    }

    /** What a highlighter can find text in, and lies under. */
    val highlightable get() = com.example.noteapp.ui.note.ink.HighlightedThings(frames, images, pdf, ::floatingOrder)

    /** The floating objects of [page], bottom first: the order everything that floats is drawn in. */
    fun floatingOrder(page: ObjectId): List<ObjectId> = note.state.floatingObjectsOn(page)

    val metrics = FontGlyphMetrics()
    val engine = TextLayoutEngine(metrics)

    private var darkPaper = false

    /** Where every frame and table is, with its text laid out. Made anew when [setDarkPaper] changes. */
    var frames: TextFrameCache = TextFrameCache(engine)
        private set

    /**
     * Whether white paper is shown dark, as a dark theme does.
     *
     * Ink is left alone, because its colour carries meaning. Typed text that is simply the default
     * was never a choice, so each page's paper decides whether it is dark or light. Text the
     * person coloured keeps its colour.
     */
    fun setDarkPaper(dark: Boolean) {
        if (darkPaper == dark) return
        darkPaper = dark
        frames = TextFrameCache(engine, darkPaper = dark)
    }

    var editor: TextEditor? = null
        private set

    /** The frame object the caret is in, which may be a continuation of a chain. */
    var activeFrameId: ObjectId? = null
        private set

    /** The table cell being edited, for Tab to know where to go next. */
    var activeCell: Pair<ObjectId, CellPosition>? = null
        private set

    val isEditing: Boolean get() = editor != null

    /** Brings the laid-out frames up to date. Cheap on an unchanged note. */
    /**
     * How many times the text layer has been brought up to date.
     *
     * A diagnostic, in the same spirit as the ink path cache's hit and miss counters - and the one
     * thing a test can see of the canvas's *composition*, because both surfaces sync the text
     * layer once per composition pass. That matters because the canvas being silently skipped on a
     * keystroke is a bug that shipped: typing worked and was invisible until an unrelated toolbar
     * toggle recomposed the canvas. See `CanvasRepaintTest`.
     *
     * Counted here rather than on [frames], which [setDarkPaper] replaces outright - a counter
     * there would be reset by a theme change and read zero for reasons that have nothing to do
     * with composition.
     */
    var syncPasses: Int = 0
        private set

    fun sync(canvas: CanvasLayout) {
        syncPasses += 1
        // Under the note's lock: this runs from the draw path on the main thread and reads
        // document state whose derived caches a background edit would be mutating.
        note.withDocumentLock { frames.sync(note, canvas) }
    }

    /** Invalidates the layout cache after an edit this controller did not make. */
    fun invalidate() {
        frames.invalidate()
    }

    /**
     * The frame the caret is in, as currently laid out.
     *
     * Looked up rather than held, because the frame object is replaced on every reflow - holding
     * one would draw the caret at the position it had before the last keystroke.
     */
    fun activeFrame(): PlacedTextFrame? {
        val id = activeFrameId ?: return null
        val container = editor?.container ?: return null
        val caret = editor?.caret ?: return null
        // The caret may have moved onto a different page of the same chain, so the frame showing
        // it is the one to draw into - not necessarily the one that was clicked.
        return frames.frameShowing(container, caret)
            ?: frames.editableFramesOn(pageOf(id) ?: return null).firstOrNull { it.id == id }
    }

    /** Where the caret is, or the end of the selection that moves: the page and the place on it. Null when nothing is typed into. */
    fun caretOnPage(): Pair<ObjectId, RectPt>? {
        val frame = activeFrame() ?: return null
        val at = frame.fromContainerPosition(editor?.selection?.focus ?: return null) ?: return null
        // Past the end of a full page there is no line for it, and no place to show.
        if (frame.layout.lineOf(at) == null) return null
        return frame.pageId to frame.layout.caretRect(at).movedBy(frame.textOriginX, frame.textOriginY)
    }

    /**
     * The locked box or table this frame belongs to, or null.
     *
     * A cell's lock is its table's: locking a table means the whole thing, and a lock that left
     * every cell typeable would not be one.
     */
    private fun lockedOwnerOf(frame: PlacedTextFrame): ObjectId? =
        ownerOf(frame)?.takeIf { note.state.isLocked(it) }

    /** The box or table a frame belongs to; null for a page body, which is the page itself. */
    private fun ownerOf(frame: PlacedTextFrame): ObjectId? = when (frame.kind) {
        TextFrameKind.TABLE_CELL -> tableOf(frame.id)
        TextFrameKind.BOX -> frame.id
        TextFrameKind.BODY -> null
    }

    /** The layout the caret is in, for the movement commands that need one. */
    fun activeLayout(): TextLayout? = activeFrame()?.layout

    /**
     * The box or table being edited, with the geometry its handles need. Null for a page body.
     *
     * Here rather than in the overlay because this is the only place that has the frame cache,
     * and the cache is deliberately not observable - a keystroke must not go through
     * recomposition. The overlay asks for this again whenever the text or the document changes.
     *
     * A page's own body is excluded on purpose: it *is* the page, so moving or resizing it is
     * what page setup is for.
     */
    fun editedObject(canvas: CanvasLayout): EditedTextObject? {
        val id = selectedObjectId ?: objectIdBeingEdited() ?: return null
        return describe(id, canvas)
    }

    /**
     * The box or table the user has selected, whether or not the caret is in it.
     *
     * The thing that was missing. Before this, handles existed only while a frame was being
     * *edited*, so tapping away from a table took its handles with it and the only way back was
     * to choose the text tool. A selection is a separate idea from a caret: it survives the caret
     * leaving, a lasso can make one, and it is what the handles and the style sheet act on.
     */
    var selectedObjectId: ObjectId? = null
        private set

    /**
     * True while the selected object is locked, so the UI can show the padlock and nothing else.
     */
    val selectedObjectIsLocked: Boolean
        get() = selectedObjectId?.let { note.state.isLocked(it) } == true

    /**
     * Selects a box or table, without entering it.
     *
     * Returns false when the id is not one of those - a page body cannot be selected, because it
     * *is* the page and moving or resizing it is what page setup is for.
     */
    fun selectObject(id: ObjectId): Boolean {
        val type = note.state.typeOf(id)
        val floats = type == ObjectTypes.TEXT_BOX || type == ObjectTypes.TABLE || type == ObjectTypes.IMAGE ||
            type == ObjectTypes.AUDIO_TRACK || type == ObjectTypes.GRAPH || note.state.isPlacedPdf(id)
        if (!floats) return false
        selectedObjectId = id
        onChanged()
        return true
    }

    fun clearObjectSelection() {
        editModeObjectId = null
        if (selectedObjectId == null) return
        selectedObjectId = null
        onChanged()
    }

    /**
     * The box or table a lasso caught, selected. Only part of it has to be inside the loop.
     *
     * A table is often half a page, so requiring the loop to enclose the whole of one means
     * circling a table selects nothing - which is what the report said. [ObjectPick] decides, so
     * the rule is pure and tested; this only supplies the candidates.
     */
    fun selectObjectIn(pageId: ObjectId, lasso: LassoPath, wholly: Boolean = false): Boolean {
        val there = pickableOn(pageId)
        val caught = (if (wholly) ObjectPick.enclosedBy(lasso, there) else ObjectPick.touchedBy(lasso, there)) ?: return false
        return selectObject(caught.id)
    }

    /** Everything a loop goes right round, for making a group of it. */
    fun objectsIn(pageId: ObjectId, loop: LassoPath): List<ObjectId> =
        pickableOn(pageId).filter { loop.shareOf(it.bounds) >= com.example.noteapp.core.ink.LassoSelection.WHOLE_FRACTION }.map { it.id }

    /** Where something that floats is on its page, as it is seen. */
    fun boundsOf(pageId: ObjectId, id: ObjectId): RectPt? = pickableOn(pageId).firstOrNull { it.id == id }?.bounds

    /** What the circling eraser takes along with the ink. See [com.example.noteapp.ui.note.canvas.TextGestures]. */
    fun takeErasableIn(pageId: ObjectId, loop: LassoPath): List<ObjectId> {
        val gone = pickableOn(pageId).filter { thing ->
            val type = note.state.typeOf(thing.id)
            type != ObjectTypes.PDF_PAGE && type != ObjectTypes.AUDIO_TRACK && !note.state.isLocked(thing.id) &&
                loop.shareOf(thing.bounds) >= ERASED_WHEN_INSIDE
        }.map { it.id }
        gone.forEach { id ->
            releaseEditing(id)
            if (selectedObjectId == id) selectedObjectId = null
        }
        return gone
    }

    fun objectsErased() {
        frames.invalidate()
        onChanged()
    }

    // ------------------------------------------------------- writes that keep a table on its page

    /**
     * Moves or resizes a box or a table to [proposed].
     *
     * A table is held entirely on its page; a box may still hang a little into the margin. The
     * rule is applied *here*, on the proposed transform, so it holds however the transform was
     * arrived at - a drag from an anchor, a nudge, anything later - and the handles never need to
     * know about the page.
     */
    fun moveObject(
        id: ObjectId,
        proposed: Transform,
        canvas: CanvasLayout,
        coalesceKey: String?,
    ): Boolean {
        val info = describe(id, canvas) ?: return false
        // A picture anchored to the text stays locked, re-pinned to whichever paragraph it is now
        // beside - so dragging it down past a paragraph moves it to that one.
        if (info.isImage && note.state.isAnchoredToText(id)) {
            val paragraph = TextAnchoring.paragraphFor(proposed.y, paragraphTopsOn(info.page.id))
            if (paragraph != null) {
                note.moveAnchoredToText(id, proposed.asStored(), paragraph.paragraph, paragraph.top, coalesceKey, from = placementOf(id))
                return true
            }
        }
        // It was moved as it is seen, and a turned one is stored as it was before the turn.
        if (note.state.typeOf(id) == ObjectTypes.IMAGE) return note.setObjectTransform(id, proposed.asStored(), coalesceKey).let { true }
        // A picture is written as proposed: whether its proportions are kept is the handle's
        // decision - the corner keeps them, the side handles stretch - and is made in ObjectDrag.
        val placed = if (info.isTable) {
            TableConfinement.confined(
                proposed,
                info.outer.width,
                info.outer.height,
                info.pageBounds,
            )
        } else {
            proposed
        }
        note.setObjectTransform(id, placed, coalesceKey)
        return true
    }

    /** Turns a picture a quarter clockwise, about its middle and on its page. */
    fun turnPicture(id: ObjectId, within: RectPt?) = reshape(id) { at, crop -> PictureShape.turned(at, within) to crop }

    /** Leaves [part] of a picture, where it is. */
    fun cropPicture(id: ObjectId, part: ImageCrop) = reshape(id) { at, crop -> PictureShape.cropped(at, crop, part) to part }

    private fun reshape(id: ObjectId, change: (Transform, ImageCrop) -> Pair<Transform, ImageCrop>) {
        val page = pageOf(id) ?: return
        val (placed, crop) = change(placementOf(id), note.state.cropOf(id))
        val beside = if (note.state.isAnchoredToText(id)) TextAnchoring.paragraphFor(placed.asShown().y, paragraphTopsOn(page)) else null
        note.reshapeImage(id, placed, crop, beside)
        onChanged()
    }

    /** Sets a column's width, capped so the table's right edge stays on its page. */
    fun setColumnWidth(
        table: ObjectId,
        column: Int,
        requested: Float,
        canvas: CanvasLayout,
        coalesceKey: String?,
    ): Boolean {
        val info = describe(table, canvas) ?: return false
        val spec = note.state.tableSpecOf(table)
        val width = TableConfinement.columnWidth(
            spec = spec,
            column = column,
            requested = requested,
            tableLeft = note.state.transformOfObject(table).x,
            within = info.pageBounds,
        )
        if (width == spec.columnWidth(column)) return false
        note.setTableSpec(table, spec.withColumnWidth(column, width), coalesceKey)
        return true
    }

    /** Sets a row's least height, capped so the table's bottom edge stays on its page. */
    fun setRowMinHeight(
        table: ObjectId,
        row: Int,
        requested: Float,
        canvas: CanvasLayout,
        coalesceKey: String?,
    ): Boolean {
        val info = describe(table, canvas) ?: return false
        val spec = note.state.tableSpecOf(table)
        val height = TableConfinement.rowMinHeight(
            row = row,
            requested = requested,
            measuredHeights = info.rowHeightsPoints,
            tableTop = note.state.transformOfObject(table).y,
            within = info.pageBounds,
        )
        if (height == spec.rowMinHeight(row)) return false
        note.setTableSpec(table, spec.withRowMinHeight(row, height), coalesceKey)
        return true
    }

    /** Inserts a column after [column], keeping the table on its page. */
    fun insertColumnKeepingOnPage(table: ObjectId, at: Int, canvas: CanvasLayout) {
        val info = describe(table, canvas)
        note.insertTableColumn(table, at, within = info?.pageBounds)
    }

    // ------------------------------------------------------- what the object menu does

    /**
     * The box or table whose *Edit* is switched on, or null.
     *
     * A mode rather than a consequence of the caret being somewhere, because the two come apart:
     * the text tool puts a caret in a box without anyone having chosen to *edit* it, and in that
     * case a pen stroke across it should still draw. This is set only by [toggleEditSelected], and
     * cleared by anything that ends editing.
     */
    var editModeObjectId: ObjectId? = null
        private set

    /** Whether a point is on the object whose Edit is switched on. */
    fun isEditModeAt(pageId: ObjectId, x: Float, y: Float): Boolean {
        val mode = editModeObjectId ?: return false
        return objectAtPoint(pageId, x, y) == mode
    }

    /**
     * The menu's Edit: switches typing on for the selected object, or off if it is already on.
     *
     * Returns whether the caret is in the object afterwards. A toggle rather than a button that
     * only ever turns it on, because without a way out the only way to get the pen back on a table
     * was to tap away and lose the selection.
     */
    fun toggleEditSelected(): Boolean {
        val id = selectedObjectId ?: return false
        if (objectIdBeingEdited() == id) {
            exit()
            return false
        }
        if (!editSelected()) return false
        editModeObjectId = id
        return true
    }

    /** Takes the caret out of [id] if it is in it. For a lock or a delete, which end editing. */
    fun releaseEditing(id: ObjectId) {
        if (objectIdBeingEdited() == id) exit()
        if (editModeObjectId == id) editModeObjectId = null
    }

    /**
     * Starts editing the selected object: the caret goes into a table's first cell, or to the end
     * of a box's text.
     *
     * Refused for a locked object, like every other way in - see [enter].
     */
    fun editSelected(): Boolean {
        val id = selectedObjectId ?: return false
        if (note.state.isLocked(id)) return false
        val pageId = pageOf(id) ?: return false

        frames.tablesOn(pageId).firstOrNull { it.id == id }?.let { table ->
            val first = table.cells.firstOrNull { it.position == CellPosition(0, 0) }
                ?: table.cells.firstOrNull()
                ?: return false
            enter(first.frame, TextPosition.START)
            return true
        }
        val box = frames.framesOn(pageId)
            .firstOrNull { it.id == id && it.kind == TextFrameKind.BOX }
            ?: return false
        val last = box.layout.paragraphs.lastIndex.coerceAtLeast(0)
        enter(box, TextPosition(last, box.layout.paragraphs.lastOrNull()?.length ?: 0))
        return true
    }

    /**
     * Deletes a box or a table, leaving editing and selection first so nothing is left pointing at
     * an object that is no longer there. Returns false for a locked object.
     *
     * The label says what was deleted, because it is what the undo button will read.
     */
    fun deleteObject(id: ObjectId): Boolean {
        if (note.state.isLocked(id)) return false
        val type = note.state.typeOf(id)
        releaseEditing(id)
        if (selectedObjectId == id) selectedObjectId = null
        when (type) {
            ObjectTypes.IMAGE -> note.deleteImage(id)
            ObjectTypes.GRAPH -> note.deleteGraph(id)
            ObjectTypes.PDF_PAGE -> note.deleteTextObject(id, "Delete PDF page")
            ObjectTypes.AUDIO_TRACK -> note.deleteTextObject(id, "Delete recording")
            ObjectTypes.TABLE -> note.deleteTextObject(id, "Delete table")
            else -> note.deleteTextObject(id, "Delete text box")
        }
        frames.invalidate()
        onChanged()
        return true
    }

    // ------------------------------------------------------- gestures that act on typed text

    /**
     * Applies [action] to the word of typed text under a point. False when there is no word there.
     *
     * What a double-tap does. "Under" means on it, not nearest it - see [TextTargets.wordAt].
     */
    fun actOnWordAt(page: ObjectId, x: Float, y: Float, action: GestureAction): Boolean {
        val frame = frames.frameAt(page, x, y) ?: return false
        val range = TextTargets.wordAt(frame.layout, frame.toFrameX(x), frame.toFrameY(y))
            ?: return false
        return actOn(frame, range, action)
    }

    /**
     * Applies [action] to the typed text a scribble over [area] covers, in page points. False when
     * it covers none.
     *
     * The frame is the one the scribble overlaps most, innermost on a tie - a table's cell beats
     * the page body it sits on, and a box beats the body behind it.
     */
    fun actOnTextIn(page: ObjectId, area: RectPt, action: GestureAction): Boolean {
        val frame = frames.editableFramesOn(page)
            .map { it to overlapArea(it.outer, area) }
            .filter { it.second > 0f }
            .sortedWith(
                compareByDescending<Pair<PlacedTextFrame, Float>> { it.second }
                    .thenBy { it.first.outer.width * it.first.outer.height },
            )
            .firstOrNull()?.first ?: return false
        val local = RectPt(
            frame.toFrameX(area.left),
            frame.toFrameY(area.top),
            frame.toFrameX(area.right),
            frame.toFrameY(area.bottom),
        )
        val range = TextTargets.rangeUnder(frame.layout, local) ?: return false
        return actOn(frame, range, action)
    }

    /**
     * Selects or removes [range] (in the frame's own coordinates) of [frame]'s text.
     *
     * Goes through [enter], which is what refuses a locked table: removal is a text edit, and a
     * lock the handles honour and a scribble ignores is not a lock. If entering did not take, the
     * gesture did nothing - and says so, so the stroke is kept rather than lost.
     *
     * Removal leaves editing again straight away. The caret was only ever the means of deleting a
     * range; a keyboard that popped up after a scribble would be a second surprise.
     */
    private fun actOn(frame: PlacedTextFrame, range: TextRange, action: GestureAction): Boolean {
        if (action == GestureAction.OFF) return false
        val container = TextRange(
            frame.toContainerPosition(range.start),
            frame.toContainerPosition(range.end),
        )
        enter(frame, container.start)
        val editor = editor ?: return false
        if (editor.container != frame.container) return false
        editor.select(container)
        if (action == GestureAction.REMOVE) {
            editor.deleteSelection()
            exit()
        }
        onChanged()
        return true
    }

    private fun overlapArea(a: RectPt, b: RectPt): Float {
        val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (width > 0f && height > 0f) width * height else 0f
    }

    /** The page a box or table is on, for finding the ink that lies over it. */
    fun pageIdOf(id: ObjectId): ObjectId? = pageOf(id)

    /** One laid-out table, for the exporter. Null when it is no longer in the note. */
    fun placedTable(id: ObjectId): PlacedTable? {
        val pageId = pageOf(id) ?: return null
        return frames.tablesOn(pageId).firstOrNull { it.id == id }
    }

    /**
     * A table as it is on its own paper, with that paper's colour: what a picture of it shows. The
     * one on the screen may have pale text for a dark theme.
     */
    fun tableOnItsPaper(id: ObjectId, canvas: CanvasLayout): Pair<PlacedTable, ArgbColor>? {
        val page = pageOf(id)?.let(canvas::page) ?: return null
        val laidOut = TextFrameCache(engine)
        note.withDocumentLock { laidOut.sync(note, canvas) }
        val paper = if (note.state.pdfPageOf(page.id) != null) ArgbColor.WHITE else page.background.paperColor
        return laidOut.tablesOn(page.id).firstOrNull { it.id == id }?.let { it to paper }
    }

    /** The box or table under a point, for a tap. */
    fun objectAtPoint(pageId: ObjectId, x: Float, y: Float): ObjectId? =
        ObjectPick.at(x, y, pickableOn(pageId))?.id

    private fun pickableOn(pageId: ObjectId): List<PickableObject> =
        frames.framesOn(pageId)
            .filter { it.kind == TextFrameKind.BOX }
            .map { PickableObject(it.id, it.outer) } +
            frames.tablesOn(pageId).map { PickableObject(it.id, it.bounds, isTable = true) } +
            pdf.placedOn(pageId).map { PickableObject(it.id, it.transform.bounds) } +
            recordingsOn(pageId).mapNotNull { recording ->
                recording.placement?.let { PickableObject(recording.id, it.transform.bounds) }
            } +
            graphsOn(pageId).map { PickableObject(it.id, it.transform.bounds) } +
            images.imagesOn(pageId).map {
                PickableObject(
                    it.id,
                    com.example.noteapp.ui.note.image.ImageLayer.rotatedBoundsOf(
                        it.transform.bounds,
                        it.transform.rotationDegrees,
                    ),
                )
            }

    /** The id of the box or table the caret is in, or null for a page body. */
    private fun objectIdBeingEdited(): ObjectId? {
        activeCell?.let { return it.first }
        val frameId = activeFrameId ?: return null
        val pageId = pageOf(frameId) ?: return null
        return frames.framesOn(pageId)
            .firstOrNull { it.id == frameId && it.kind == TextFrameKind.BOX }
            ?.id
    }

    /** One object's geometry, whichever kind it is. Null when it is not on a page any more. */
    fun describe(id: ObjectId, canvas: CanvasLayout): EditedTextObject? {
        val pageId = pageOf(id) ?: return null
        val page = canvas.pages.firstOrNull { it.id == pageId } ?: return null

        frames.tablesOn(pageId).firstOrNull { it.id == id }?.let { table ->
            return EditedTextObject(
                id = table.id,
                page = page,
                transform = note.state.transformOfObject(table.id),
                outer = table.bounds,
                spec = table.spec,
                rowHeightsPoints = table.layout.rowHeightsPoints,
                locked = note.state.isLocked(table.id),
                editing = objectIdBeingEdited() == table.id,
            )
        }
        note.state.placedPdf(id)?.let { placed ->
            // A placed PDF page handles like a picture: moved, resized, stacked, locked, deleted.
            return EditedTextObject(
                id = id,
                page = page,
                transform = placed.transform,
                outer = placed.transform.bounds,
                spec = null,
                rowHeightsPoints = emptyList(),
                locked = placed.locked,
                isImage = true,
                isPdfPage = true,
            )
        }
        val recording = note.state.audioTrackOf(id)
        val isGraph = note.state.graphContent(id) != null
        if (note.state.typeOf(id) == ObjectTypes.IMAGE || recording != null || isGraph) {
            val transform = placementOf(id).asShown()
            return EditedTextObject(
                id = id,
                page = page,
                transform = transform,
                outer = transform.bounds,
                spec = null,
                rowHeightsPoints = emptyList(),
                locked = note.state.isLocked(id),
                editing = false,
                isImage = true,
                anchoredToText = note.state.isAnchoredToText(id),
                canAnchorToText = paragraphTopsOn(pageId).isNotEmpty(),
                isRecording = recording != null,
                isGraph = isGraph,
                stickyColor = recording?.let { it.color ?: AudioColors.DEFAULT },
            )
        }
        val box = frames.framesOn(pageId)
            .firstOrNull { it.id == id && it.kind == TextFrameKind.BOX }
            ?: return null
        return EditedTextObject(
            id = box.id,
            page = page,
            transform = note.state.transformOfObject(box.id),
            outer = box.outer,
            spec = null,
            rowHeightsPoints = emptyList(),
            locked = note.state.isLocked(box.id),
            editing = objectIdBeingEdited() == box.id,
            stickyColor = box.spec.fill,
        )
    }

    private fun pageOf(frame: ObjectId): ObjectId? =
        note.state.field(frame, com.example.noteapp.core.oplog.StructuralFields.PARENT)
            ?.let { (it as? com.example.noteapp.core.oplog.FieldValue.Ref)?.value }

    /** Starts editing [frame], putting the caret at [at]. */
    fun enter(frame: PlacedTextFrame, at: TextPosition) {
        // A locked object is not typed into. The caret is refused here rather than in the gesture
        // code, because this is the one door every route in - a tap, the text tool, a keyboard
        // command - goes through.
        if (lockedOwnerOf(frame) != null) {
            selectedObjectId = lockedOwnerOf(frame)
            onChanged()
            return
        }
        // Moving the caret into some *other* object ends the Edit that was on for this one.
        if (editModeObjectId != null && ownerOf(frame) != editModeObjectId) editModeObjectId = null
        // And its menu: with the caret in a new table, Delete took away the box that was selected before.
        if (selectedObjectId != null && ownerOf(frame) != selectedObjectId) selectedObjectId = null
        if (activeFrameId != frame.id || editor?.container != frame.container) {
            editor = TextEditor(note, frame.id, clock) {
                frames.invalidate()
                onChanged()
            }
            activeFrameId = frame.id
            activeCell = if (frame.kind == TextFrameKind.TABLE_CELL) {
                tableOf(frame.id)?.let { table -> table to cellPositionOf(frame.id) }
            } else {
                null
            }
            onKeyboardVisibilityChanged(true)
        }
        editor?.moveTo(at)
    }

    /** Starts editing a frame at a point in page coordinates, if there is one there. */
    fun enterAt(page: ObjectId, x: Float, y: Float): Boolean {
        val frame = frames.frameAt(page, x, y) ?: return false
        enter(frame, frame.positionAtPagePoint(x, y))
        return true
    }

    /**
     * Starts editing the page's flowing body, creating it if the page has none.
     *
     * What tapping with the text tool on bare paper does. Creating on demand rather than giving
     * every page a body up front keeps a note that is only ever drawn in free of empty text
     * objects - which matters for the file size of a 200-page sketchbook.
     */
    fun enterBody(page: ObjectId, x: Float, y: Float, canvas: CanvasLayout): Boolean {
        val existing = note.state.bodyOf(page)
        if (existing == null) {
            val unbounded = canvas.pages.firstOrNull { it.id == page }?.isUnbounded == true
            note.addTextBlock(
                page = page,
                frame = if (unbounded) TextFrameSpec.SCROLL_BODY else TextFrameSpec.PAGE_BODY,
            )
            frames.invalidate()
            sync(canvas)
        }
        return enterAt(page, x, y) || run {
            // The tap may have landed outside the body's margin; put the caret at the end instead
            // of refusing, since the user asked to type.
            val frame = frames.framesOn(page).firstOrNull { it.kind == TextFrameKind.BODY }
                ?: return false
            val last = frame.layout.paragraphs.lastIndex.coerceAtLeast(0)
            enter(
                frame,
                TextPosition(last, frame.layout.paragraphs.lastOrNull()?.length ?: 0),
            )
            true
        }
    }

    /** Adds a text box at a point and starts editing it. */
    fun addBoxAt(page: ObjectId, x: Float, y: Float, canvas: CanvasLayout): Boolean {
        val size = TextFrameCache.DEFAULT_BOX_SIZE_POINTS
        val box = note.addTextBox(
            page = page,
            bounds = RectPt(x, y, x + size, y + size / 3f),
        )
        frames.invalidate()
        sync(canvas)
        val frame = frames.framesOn(page).firstOrNull { it.id == box } ?: return false
        enter(frame, TextPosition.START)
        return true
    }

    /** Adds a text box with [text] in it, a paragraph for each line, all of it one step to undo. */
    fun addBoxWith(page: ObjectId, x: Float, y: Float, width: Float, text: String, canvas: CanvasLayout) {
        val lines = text.lines()
        note.addTextBox(page, RectPt(x, y, x + width, y + TextFrameCache.DEFAULT_BOX_SIZE_POINTS / 3f), initial = RichParagraph(lines.first()), more = lines.drop(1).map { RichParagraph(it) })
        frames.invalidate()
        sync(canvas)
    }

    /** Adds a sticky note at a point and starts typing in it. */
    fun addStickyAt(page: ObjectId, x: Float, y: Float, canvas: CanvasLayout): Boolean {
        val sticky = note.addStickyNote(page, x, y)
        frames.invalidate()
        sync(canvas)
        val frame = frames.framesOn(page).firstOrNull { it.id == sticky } ?: return false
        enter(frame, TextPosition.START)
        return true
    }

    /** Recolours the sticky note [id]. Quietly nothing for a locked one or one that is not. */
    fun setStickyColor(
        id: ObjectId,
        color: com.example.noteapp.core.doc.ArgbColor,
        canvas: CanvasLayout,
    ) {
        note.setStickyColor(id, color)
        // Re-laid out now, not left stale: the fill lives in the cached frame, so a colour that was
        // only invalidated would keep drawing the old one until something else made it sync.
        frames.invalidate()
        sync(canvas)
        onChanged()
    }

    /** Adds a table at a point, sized to the page's body width. */
    fun addTableAt(
        page: ObjectId,
        x: Float,
        y: Float,
        rows: Int,
        columns: Int,
        widthPoints: Float,
        canvas: CanvasLayout,
    ): ObjectId {
        val table = note.addTable(
            page = page,
            bounds = RectPt(x, y, x + widthPoints, y + TableSpec.DEFAULT_ROW_MIN_POINTS * rows),
            spec = TableSpec.of(rows = rows, columns = columns, widthPoints = widthPoints),
        )
        frames.invalidate()
        sync(canvas)
        frames.tablesOn(page).firstOrNull { it.id == table }?.cells?.firstOrNull()?.let {
            enter(it.frame, TextPosition.START)
        }
        return table
    }

    /** Stops editing. The keyboard goes away with it. */
    fun exit() {
        editModeObjectId = null
        if (editor == null) return
        editor?.finishComposing()
        editor = null
        activeFrameId = null
        activeCell = null
        onKeyboardVisibilityChanged(false)
        onChanged()
    }

    /**
     * Runs a resolved key command, returning whether it was handled.
     *
     * Only the commands that belong to text; the canvas ones are the caller's. Returning a boolean
     * rather than throwing on an unknown command is what lets the key handler try text first and
     * fall through to the canvas.
     */
    fun execute(command: KeyCommand, extendSelection: Boolean, pageHeightPoints: Float): Boolean {
        val editor = editor ?: return false
        val layout = activeLayout()

        when (command) {
            KeyCommand.MOVE_LEFT -> editor.moveLeft(extendSelection)
            KeyCommand.MOVE_RIGHT -> editor.moveRight(extendSelection)
            KeyCommand.MOVE_WORD_LEFT -> editor.moveWordLeft(extendSelection)
            KeyCommand.MOVE_WORD_RIGHT -> editor.moveWordRight(extendSelection)
            KeyCommand.MOVE_UP -> layout?.let { editor.moveUp(it, extendSelection) }
            KeyCommand.MOVE_DOWN -> layout?.let { editor.moveDown(it, extendSelection) }
            KeyCommand.MOVE_LINE_START -> layout?.let { editor.moveToLineStart(it, extendSelection) }
            KeyCommand.MOVE_LINE_END -> layout?.let { editor.moveToLineEnd(it, extendSelection) }
            KeyCommand.MOVE_DOCUMENT_START -> editor.moveToDocumentStart(extendSelection)
            KeyCommand.MOVE_DOCUMENT_END -> editor.moveToDocumentEnd(extendSelection)
            KeyCommand.MOVE_PAGE_UP ->
                layout?.let { editor.movePage(it, pageHeightPoints, down = false, extend = extendSelection) }
            KeyCommand.MOVE_PAGE_DOWN ->
                layout?.let { editor.movePage(it, pageHeightPoints, down = true, extend = extendSelection) }

            KeyCommand.NEW_PARAGRAPH -> editor.splitParagraph()
            KeyCommand.DELETE_BACKWARD -> editor.backspace()
            KeyCommand.DELETE_FORWARD -> editor.deleteForward()
            KeyCommand.DELETE_WORD_BACKWARD -> editor.deleteWordBackward()
            KeyCommand.DELETE_WORD_FORWARD -> editor.deleteWordForward()
            KeyCommand.SELECT_ALL -> editor.selectAll()

            KeyCommand.COPY -> editor.copy()?.let(clipboard::put) ?: return false
            KeyCommand.CUT -> editor.cut()?.let(clipboard::put) ?: return false
            KeyCommand.PASTE -> pasteRich()
            KeyCommand.PASTE_PLAIN -> editor.pastePlainText(clipboard.plainText)

            KeyCommand.BOLD -> editor.toggleBold()
            KeyCommand.ITALIC -> editor.toggleItalic()
            KeyCommand.UNDERLINE -> editor.toggleUnderline()
            KeyCommand.STRIKETHROUGH -> editor.toggleStrikethrough()
            KeyCommand.CLEAR_FORMATTING -> editor.clearCharacterStyle()
            KeyCommand.SUPERSCRIPT -> editor.applyCharacterStyle(
                com.example.noteapp.core.text.CharacterStyle(
                    baseline = com.example.noteapp.core.text.BaselineShift.SUPERSCRIPT,
                ),
                "Superscript",
            )
            KeyCommand.SUBSCRIPT -> editor.applyCharacterStyle(
                com.example.noteapp.core.text.CharacterStyle(
                    baseline = com.example.noteapp.core.text.BaselineShift.SUBSCRIPT,
                ),
                "Subscript",
            )

            KeyCommand.ALIGN_START -> editor.setAlignment(TextAlign.START)
            KeyCommand.ALIGN_CENTER -> editor.setAlignment(TextAlign.CENTER)
            KeyCommand.ALIGN_END -> editor.setAlignment(TextAlign.END)
            KeyCommand.ALIGN_JUSTIFY -> editor.setAlignment(TextAlign.JUSTIFY)

            KeyCommand.STYLE_BODY -> editor.setRole(StyleRole.BODY)
            KeyCommand.STYLE_HEADING_1 -> editor.setRole(StyleRole.HEADING_1)
            KeyCommand.STYLE_HEADING_2 -> editor.setRole(StyleRole.HEADING_2)
            KeyCommand.STYLE_HEADING_3 -> editor.setRole(StyleRole.HEADING_3)

            KeyCommand.BULLET_LIST -> editor.toggleList(ListKind.BULLET)
            KeyCommand.NUMBERED_LIST -> editor.toggleList(ListKind.NUMBERED)
            KeyCommand.CHECKLIST -> editor.toggleList(ListKind.CHECKBOX)
            KeyCommand.INDENT -> editor.indent()
            KeyCommand.OUTDENT -> editor.outdent()

            KeyCommand.NEXT_CELL -> return moveCell(forward = true)
            KeyCommand.PREVIOUS_CELL -> return moveCell(forward = false)

            KeyCommand.ESCAPE -> exit()

            // Everything else belongs to the canvas.
            else -> return false
        }
        return true
    }

    /** Types a character. Separate from [execute] because it is not a command. */
    fun type(text: String) {
        editor?.insert(text)
    }

    private fun pasteRich() {
        val editor = editor ?: return
        val content = clipboard.contentFor(clipboard.plainText)
        if (content != null) editor.paste(content) else editor.pastePlainText(clipboard.plainText)
    }

    /**
     * Tab between cells, adding a row when Tab is pressed in the last one.
     *
     * The behaviour a table is unusable without: otherwise extending one means reaching for a menu
     * in the middle of typing.
     */
    private fun moveCell(forward: Boolean): Boolean {
        val (table, position) = activeCell ?: return false
        val spec = note.state.tableSpecOf(table)
        val move = if (forward) {
            TableNavigation.tab(spec, position)
        } else {
            TableNavigation.shiftTab(spec, position)
        }
        val target = move.position ?: run {
            exit()
            return true
        }
        if (move.needsNewRow) {
            note.insertTableRow(table, spec.rowCount)
            frames.invalidate()
            onChanged()
        }
        val page = pageOf(table) ?: return false
        val cell = frames.tablesOn(page)
            .firstOrNull { it.id == table }
            ?.cells
            ?.firstOrNull { it.position == target }
            ?: return false
        enter(cell.frame, TextPosition.START)
        // Tab into a cell selects what is in it, as it does in a spreadsheet, so typing replaces
        // rather than appending to whatever was there.
        editor?.selectAll()
        return true
    }

    private fun tableOf(cell: ObjectId): ObjectId? {
        val parent = pageOf(cell) ?: return null
        return if (note.state.typeOf(parent) == ObjectTypes.TABLE) parent else null
    }

    private fun cellPositionOf(cell: ObjectId): CellPosition = CellPosition(
        note.state.cellRowOf(cell),
        note.state.cellColumnOf(cell),
    )
}

/**
 * A text box or a table as its handles need it: what it is, where it is, and what it is made of.
 *
 * In *page* coordinates, like everything else the text layer produces. Turning those into screen
 * pixels is the overlay's job, because only the overlay knows the viewport - and the viewport
 * changes on every frame of a pan, which is exactly what this must not depend on.
 */
class EditedTextObject(
    val id: ObjectId,
    val page: com.example.noteapp.core.canvas.PlacedPage,
    /** What is stored: where the object is and how big it was asked to be. */
    val transform: com.example.noteapp.core.doc.Transform,
    /** Where it ended up, which for a growing box is taller than the transform asked for. */
    val outer: RectPt,
    /** The table's shape, or null for a text box. */
    val spec: TableSpec?,
    /** Each row's measured height. The stored minimum is in [spec]; this is what it came out as. */
    val rowHeightsPoints: List<Float>,
    /** Pinned against being moved, resized, reshaped or typed into. */
    val locked: Boolean = false,
    /** Whether the caret is in it right now, as opposed to it merely being selected. */
    val editing: Boolean = false,
    /** A picture: no text to edit, and it keeps its proportions when resized. */
    val isImage: Boolean = false,
    /** The fill, when the box is a sticky note: the menu offers to change it. */
    val stickyColor: com.example.noteapp.core.doc.ArgbColor? = null,
    /** A picture that moves with its paragraph of the page's text. */
    val anchoredToText: Boolean = false,
    /** Whether there is text on its page to anchor a picture to. */
    val canAnchorToText: Boolean = false,
    /** A PDF page placed as an object: arranged like a picture, but not copied or reset. */
    val isPdfPage: Boolean = false,
    /** A recording: a picture in every way but what it shows, plus a colour and its sound. */
    val isRecording: Boolean = false,
    /** A graph of an equation: a picture, and its Edit changes the equation. */
    val isGraph: Boolean = false,
) {
    val isTable: Boolean get() = spec != null

    /** The page to keep the object on, or null on an unbounded canvas where there is no edge. */
    val pageBounds: RectPt? get() = if (page.isUnbounded) null else page.size?.paper

    /**
     * The inner column borders, as (column index, x in page coordinates).
     *
     * The *left* column of each border is the one that resizes, which is the convention every
     * spreadsheet uses: dragging a border moves that border, leaving everything to its right
     * where it is relative to the table's own origin.
     */
    val columnBorders: List<Pair<Int, Float>>
        get() {
            val table = spec ?: return emptyList()
            var x = outer.left
            return (0 until table.columnCount).map { column ->
                x += table.columnWidth(column)
                column to x
            }
        }

    /** The row borders, as (row index, y in page coordinates). */
    val rowBorders: List<Pair<Int, Float>>
        get() {
            if (spec == null) return emptyList()
            var y = outer.top
            return rowHeightsPoints.mapIndexed { row, height ->
                y += height
                row to y
            }
        }
}
