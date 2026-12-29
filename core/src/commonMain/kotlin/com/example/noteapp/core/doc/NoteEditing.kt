package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FractionalIndex
import com.example.noteapp.core.oplog.StructuralFields

/**
 * The editing vocabulary a user interface works in: pages, strokes, titles, backgrounds.
 *
 * Each function is one transaction, so each is one undo step. They are extensions rather than
 * methods to keep [NoteDocument] focused on the transaction machinery - as later milestones add
 * text, tables and objects, those get their own files here instead of growing one class.
 */

/**
 * Writes the initial structure of a brand new note: the document object and its first page.
 *
 * Infinite-scroll and infinite-canvas notes get exactly one page, which simply has no bounded
 * extent. See [DocumentState.pages].
 */
fun NoteDocument.initialiseNewNote(
    title: String,
    canvasMode: CanvasMode = CanvasMode.PAGED,
    pageSize: PageSize = PageSize.DEFAULT,
    background: BackgroundSpec = BackgroundSpec.BLANK,
    scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
    pageNavigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL,
    scrollWidthPoints: Float = PageSize.DEFAULT.widthPoints,
): ObjectId = edit("New note") {
    create(type = ObjectTypes.NOTE, id = DocumentState.ROOT)
    setText(DocumentState.ROOT, Fields.TITLE, title)
    setText(DocumentState.ROOT, Fields.CANVAS_MODE, canvasMode.name)
    setLong(DocumentState.ROOT, Fields.CREATED_AT, document.nowMillis())
    setSpec(DocumentState.ROOT, Fields.DEFAULT_PAGE_SIZE, pageSize)
    setSpec(DocumentState.ROOT, Fields.DEFAULT_BACKGROUND, background)

    when (canvasMode) {
        CanvasMode.PAGED ->
            setText(DocumentState.ROOT, Fields.PAGE_NAVIGATION, pageNavigation.name)

        CanvasMode.INFINITE_SCROLL -> {
            setText(DocumentState.ROOT, Fields.SCROLL_AXIS, scrollAxis.name)
            setFloat(DocumentState.ROOT, Fields.SCROLL_WIDTH_POINTS, scrollWidthPoints)
        }

        CanvasMode.INFINITE_CANVAS -> Unit
    }

    create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT)
}

fun NoteDocument.setTitle(title: String) = edit("Rename note") {
    setText(DocumentState.ROOT, Fields.TITLE, title)
}

/** Chooses the page that stands for the note in the library, or none. */
fun NoteDocument.setCoverPage(page: ObjectId?) = edit(if (page == null) "Clear cover page" else "Set cover page") {
    setText(DocumentState.ROOT, Fields.COVER_PAGE, page?.value.orEmpty())
}

fun NoteDocument.setDefaultBackground(background: BackgroundSpec) =
    edit("Change background") {
        setSpec(DocumentState.ROOT, Fields.DEFAULT_BACKGROUND, background)
    }

/** Gives every page this background, those with one of their own too, and pages added later. */
fun NoteDocument.setBackgroundOfEveryPage(background: BackgroundSpec) = edit("Change background") {
    setSpec(DocumentState.ROOT, Fields.DEFAULT_BACKGROUND, background)
    for (page in state.pages()) if (state.field(page, Fields.BACKGROUND) != null) setSpec(page, Fields.BACKGROUND, background)
}

fun NoteDocument.setDefaultPageSize(pageSize: PageSize) = edit("Change page size") {
    setSpec(DocumentState.ROOT, Fields.DEFAULT_PAGE_SIZE, pageSize)
}

fun NoteDocument.setPageNavigation(navigation: PageNavigation) = edit("Change page navigation") {
    setText(DocumentState.ROOT, Fields.PAGE_NAVIGATION, navigation.name)
}

fun NoteDocument.setScrollAxis(axis: ScrollAxis) = edit("Change scroll direction") {
    setText(DocumentState.ROOT, Fields.SCROLL_AXIS, axis.name)
}

fun NoteDocument.setScrollWidth(points: Float) = edit("Change paper width") {
    setFloat(DocumentState.ROOT, Fields.SCROLL_WIDTH_POINTS, points)
}

/**
 * Converts a note to another canvas mode.
 *
 * Nothing is thrown away and no ink moves. The three modes differ in how pages are *placed* and
 * how far they extend, not in what a stroke is, so a conversion is a change of a handful of fields
 * - which is also why it is one undo step and why it is reversible.
 *
 * The one real consequence is paged-to-infinite: a paged note's later pages keep existing as
 * pages, and an infinite note shows only the first. So converting to an infinite mode merges
 * nothing but does hide anything past page one until the note is converted back. The caller is
 * expected to show that as the spec's "preview of what changes"; refusing the conversion, or
 * silently discarding pages, would both be worse.
 */
fun NoteDocument.setCanvasMode(
    mode: CanvasMode,
    scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
    scrollWidthPoints: Float? = null,
) = edit("Change canvas mode") {
    setText(DocumentState.ROOT, Fields.CANVAS_MODE, mode.name)
    when (mode) {
        CanvasMode.PAGED -> Unit
        CanvasMode.INFINITE_SCROLL -> {
            setText(DocumentState.ROOT, Fields.SCROLL_AXIS, scrollAxis.name)
            setFloat(
                DocumentState.ROOT,
                Fields.SCROLL_WIDTH_POINTS,
                scrollWidthPoints ?: state.defaultPageSize.widthPoints,
            )
        }
        CanvasMode.INFINITE_CANVAS -> Unit
    }
}

fun NoteDocument.setPageBackground(page: ObjectId, background: BackgroundSpec) =
    edit("Change page background") {
        setSpec(page, Fields.BACKGROUND, background)
    }

fun NoteDocument.setPageSize(page: ObjectId, pageSize: PageSize) = edit("Change page size") {
    setSpec(page, Fields.PAGE_SIZE, pageSize)
}

/** Gives every page the space at its sides that [like] has, and pages added later too. Their sizes stay. */
fun NoteDocument.setSideSpaceOfEveryPage(like: PageSize) = edit("Change page size") {
    setSpec(DocumentState.ROOT, Fields.DEFAULT_PAGE_SIZE, state.defaultPageSize.withSideSpaceOf(like))
    for (page in state.pages()) {
        if (state.field(page, Fields.PAGE_SIZE) != null) setSpec(page, Fields.PAGE_SIZE, state.pageSize(page).withSideSpaceOf(like))
    }
}

/** Appends a page, or inserts one directly after [after]. */
fun NoteDocument.addPage(
    after: ObjectId? = null,
    pageSize: PageSize? = null,
    background: BackgroundSpec? = null,
): ObjectId = edit(if (after == null) "Add page" else "Insert page") {
    val page = create(
        type = ObjectTypes.PAGE,
        parent = DocumentState.ROOT,
        order = orderForInsert(state, after),
    )
    pageSize?.let { setSpec(page, Fields.PAGE_SIZE, it) }
    background?.let { setSpec(page, Fields.BACKGROUND, it) }
    page
}

/**
 * A page that is all one picture, as a scan is: the picture as large as [paper] allows, in the middle, and the paper
 * turned the way the picture lies. It becomes [on], a page with nothing on it, or a new one after [after]. One undo step.
 */
fun NoteDocument.addPicturePage(asset: String, pixelWidth: Int, pixelHeight: Int, paper: PageSize, on: ObjectId? = null, after: ObjectId? = null): ObjectId = edit("Add scan") {
    val turned = paper.withOrientation(if (pixelWidth > pixelHeight) Orientation.LANDSCAPE else Orientation.PORTRAIT)
    val page = on ?: create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT, order = orderForInsert(state, after))
    setSpec(page, Fields.PAGE_SIZE, turned)
    val scale = minOf(turned.widthPoints / pixelWidth, turned.heightPoints / pixelHeight)
    val width = pixelWidth * scale
    val height = pixelHeight * scale
    val image = create(type = ObjectTypes.IMAGE, parent = page)
    setText(image, Fields.ASSET, asset)
    setSpec(image, Fields.TRANSFORM, Transform((turned.widthPoints - width) / 2, (turned.heightPoints - height) / 2, width, height))
    page
}

/**
 * Copies a page and everything on it.
 *
 * Stroke geometry is *not* copied. The new stroke objects reference the same immutable point
 * files, so duplicating a densely drawn page costs a few hundred bytes rather than megabytes. The
 * garbage collector in [com.example.noteapp.core.format.NoteStore] only removes a point file once
 * nothing references it.
 */
fun NoteDocument.duplicatePage(page: ObjectId): ObjectId = edit("Duplicate page") {
    val copy = create(
        type = ObjectTypes.PAGE,
        parent = DocumentState.ROOT,
        order = orderForInsert(state, page),
    )
    copyFields(from = page, to = copy)

    // Everything below the page, not only what sits directly on it: a paragraph is a child of its
    // text block, and a table's words are two levels further down.
    val copies = LinkedHashMap<ObjectId, ObjectId>()
    copyChildren(from = page, to = copy, copies = copies)

    // A reference between two things that were both copied follows the copies: ink stays on the
    // copied sticky note, a picture stays beside the copied paragraph.
    for ((original, duplicate) in copies) {
        for (name in REFERENCES_WITHIN_A_PAGE) {
            val target = (state.field(original, name) as? FieldValue.Ref)?.value ?: continue
            val copiedTarget = copies[target]
            if (copiedTarget != null) set(duplicate, name, FieldValue.Ref(copiedTarget)) else clear(duplicate, name)
        }
    }
    copy
}

/** The fields that point at something else on the page, as opposed to at a parent or a recording. */
private val REFERENCES_WITHIN_A_PAGE =
    listOf(Fields.ATTACHED_TO, Fields.TEXT_ANCHOR, Fields.CONTINUES_FROM, Fields.GROUP)

/** Every field except the structural ones, which say where an object is rather than what it is. */
private fun NoteDocument.Editor.copyFields(from: ObjectId, to: ObjectId) {
    for (name in state.fieldNames(from).toList()) {
        if (name == StructuralFields.PARENT ||
            name == StructuralFields.ORDER ||
            name == StructuralFields.DELETED
        ) {
            continue
        }
        state.field(from, name)?.let { set(to, name, it) }
    }
}

private fun NoteDocument.Editor.copyChildren(
    from: ObjectId,
    to: ObjectId,
    copies: MutableMap<ObjectId, ObjectId>,
) {
    for (child in state.children(from).toList()) {
        val type = state.typeOf(child) ?: continue
        // Keep each child's own position key; it is meaningful within the new parent too.
        val childCopy = create(type = type, parent = to, order = state.orderOf(child))
        copies[child] = childCopy
        copyFields(from = child, to = childCopy)
        copyChildren(from = child, to = childCopy, copies = copies)
    }
}

fun NoteDocument.deletePage(page: ObjectId) = edit("Delete page") {
    state.recordingsOn(page).forEach { removeWithPage(it.id) }
    delete(page)
}

/**
 * Moves [page] so that it sits at [targetIndex] in the page list.
 *
 * Only the moved page is written; its neighbours are untouched, which is the reason ordering uses
 * fractional keys in the first place.
 */
fun NoteDocument.movePage(page: ObjectId, targetIndex: Int) = edit("Move page") {
    val others = state.pages().filterNot { it == page }
    val clamped = targetIndex.coerceIn(0, others.size)
    val before = others.getOrNull(clamped - 1)?.let { state.orderOf(it) }
    val afterPage = others.getOrNull(clamped)?.let { state.orderOf(it) }
    setOrder(page, FractionalIndex.between(before, afterPage))
}

/** Reorders any object among its siblings. Shared by pages, layers and z-order. */
fun NoteDocument.moveWithinParent(target: ObjectId, parent: ObjectId, targetIndex: Int) =
    edit("Reorder") {
        val others = state.children(parent).filterNot { it == target }
        val clamped = targetIndex.coerceIn(0, others.size)
        val before = others.getOrNull(clamped - 1)?.let { state.orderOf(it) }
        val after = others.getOrNull(clamped)?.let { state.orderOf(it) }
        setOrder(target, FractionalIndex.between(before, after))
    }

/**
 * Records a finished stroke.
 *
 * [strokeDataId] must already be written and flushed to `strokes/` by the caller. Ordering
 * matters: an operation that names a point file must never become durable before the file does,
 * or a crash could leave a stroke that cannot be drawn. [com.example.noteapp.core.format.NoteStore]
 * enforces that ordering.
 */
fun NoteDocument.addStroke(
    page: ObjectId,
    strokeDataId: String,
    brush: BrushSpec,
    bounds: RectPt,
    anchor: TiledPoint? = null,
    /** The sticky note the stroke was drawn on, if any. See [InkAttachment]. */
    attachedTo: ObjectId? = null,
    /** Where in an audio recording this stroke was written, when one was running. */
    audio: AudioMark? = null,
): ObjectId = edit("Draw") {
    val stroke = create(type = ObjectTypes.STROKE, parent = page)
    attachedTo?.let { set(stroke, Fields.ATTACHED_TO, FieldValue.Ref(it)) }
    audio?.let {
        set(stroke, Fields.AUDIO_REF, FieldValue.Ref(it.track))
        setLong(stroke, Fields.AUDIO_AT, it.atMillis)
    }
    setText(stroke, Fields.STROKE_DATA, strokeDataId)
    setSpec(stroke, Fields.BRUSH, brush)
    setSpec(stroke, Fields.BOUNDS, bounds)
    anchor?.let { setSpec(stroke, Fields.ANCHOR, it) }
    stroke
}

/** Whole-stroke erase. One transaction, so a sweep of the eraser is a single undo step. */
fun NoteDocument.eraseStrokes(strokes: Collection<ObjectId>) = edit("Erase") {
    strokes.forEach { delete(it) }
}

/**
 * Removes everything the user put on a page: ink, text, pictures.
 *
 * Not the PDF page underneath. Clearing is how you wipe your annotations off an imported document,
 * and a clear that also deleted the document would make that the one thing it could not be used
 * for; the page is the user's, the PDF is the source they were marking up.
 */
fun NoteDocument.clearPage(page: ObjectId, includeLocked: Boolean = true) = edit("Clear page") {
    state.clearableOn(page, includeLocked).forEach { removeWithPage(it) }
}

/** What [clearPage] takes away. */
fun DocumentState.clearableOn(page: ObjectId, includeLocked: Boolean = true): List<ObjectId> {
    val content = contentOf(page).filter { typeOf(it) != ObjectTypes.PDF_PAGE && typeOf(it) != ObjectTypes.GROUP }
    if (includeLocked) return content
    // Ink drawn on a locked sticky note is part of the note, so it stays with it.
    return content.filterNot { isLocked(it) || attachedNoteOf(it)?.let(::isLocked) == true }
}

/** The locked things a full clear would take away, which is what the user is asked about first. */
fun DocumentState.lockedOn(page: ObjectId): List<ObjectId> = clearableOn(page).filter { isLocked(it) }

fun NoteDocument.setStrokeBrush(stroke: ObjectId, brush: BrushSpec) = edit("Change pen") {
    setSpec(stroke, Fields.BRUSH, brush)
}

/**
 * Order key that places a new sibling directly after [after], or at the end when it is null.
 *
 * Note this reads the *live* page list, so inserting after a tombstoned page appends instead -
 * which is the behaviour a user expects when another device deleted that page meanwhile.
 */
private fun orderForInsert(state: DocumentState, after: ObjectId?): FractionalIndex? {
    if (after == null) return null
    val pages = state.pages()
    val index = pages.indexOf(after)
    // Inserting after a page another device has since deleted appends instead, which is what a
    // user expects rather than an error.
    if (index < 0) return null
    val before = state.orderOf(after)
    val next = pages.getOrNull(index + 1)?.let { state.orderOf(it) }
    return FractionalIndex.between(before, next)
}

/** Convenience for tests and the library: the first page of a freshly created note. */
fun DocumentState.firstPage(): ObjectId? = pages().firstOrNull()
