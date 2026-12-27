package com.example.noteapp.core.doc

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.doubleOrNull
import com.example.noteapp.core.oplog.jsonOrNull
import com.example.noteapp.core.oplog.longOrNull
import com.example.noteapp.core.oplog.stringOrNull
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Typed reads over [DocumentState].
 *
 * The reducer stores untyped values on purpose, so this is where meaning is attached. Every
 * accessor is total: a missing, malformed, or newer-than-we-understand value falls back to a
 * sensible default rather than throwing. A note written by a future build has to stay openable,
 * and a half-readable note is worth more to a user than an error dialog.
 */

/** Decodes a compound field, falling back to [default] if it is absent or unreadable. */
inline fun <reified T> DocumentState.spec(target: ObjectId, name: String, default: T): T {
    val element = field(target, name).jsonOrNull() ?: return default
    return runCatching { NoteJson.decodeFromJsonElement<T>(element) }.getOrDefault(default)
}

/** Reads an enum stored by name, falling back when the name is unknown to this build. */
inline fun <reified T : Enum<T>> DocumentState.enumField(
    target: ObjectId,
    name: String,
    default: T,
): T {
    val raw = field(target, name).stringOrNull() ?: return default
    return enumValues<T>().firstOrNull { it.name == raw } ?: default
}

val DocumentState.noteTitle: String
    get() = field(DocumentState.ROOT, Fields.TITLE).stringOrNull().orEmpty()

/** The page chosen to stand for the note in the library, while it is still in the note. */
val DocumentState.coverPage: ObjectId?
    get() = field(DocumentState.ROOT, Fields.COVER_PAGE).stringOrNull()?.takeIf { it.isNotEmpty() }
        ?.let(::ObjectId)?.takeIf { it in pages() }

val DocumentState.canvasMode: CanvasMode
    get() = enumField(DocumentState.ROOT, Fields.CANVAS_MODE, CanvasMode.PAGED)

val DocumentState.scrollAxis: ScrollAxis
    get() = enumField(DocumentState.ROOT, Fields.SCROLL_AXIS, ScrollAxis.VERTICAL)

val DocumentState.pageNavigation: PageNavigation
    get() = enumField(
        DocumentState.ROOT,
        Fields.PAGE_NAVIGATION,
        PageNavigation.CONTINUOUS_VERTICAL,
    )

val DocumentState.createdAtMillis: Long
    get() = field(DocumentState.ROOT, Fields.CREATED_AT).longOrNull() ?: 0L

val DocumentState.defaultPageSize: PageSize
    get() = spec(DocumentState.ROOT, Fields.DEFAULT_PAGE_SIZE, PageSize.DEFAULT)

val DocumentState.defaultBackground: BackgroundSpec
    get() = spec(DocumentState.ROOT, Fields.DEFAULT_BACKGROUND, BackgroundSpec.BLANK)

/**
 * Fixed extent across the scroll axis of an infinite-scroll note.
 *
 * Falls back to the note's default page width, which is what "fit the paper you chose" means for a
 * note converted from paged mode.
 */
val DocumentState.scrollWidthPoints: Float
    get() = field(DocumentState.ROOT, Fields.SCROLL_WIDTH_POINTS).doubleOrNull()?.toFloat()
        ?: defaultPageSize.widthPoints

/**
 * The note's pages, in order.
 *
 * Every note has at least one page object, including the two infinite modes - they simply have
 * exactly one, whose extent is unbounded. Keeping that uniform means renderers, exporters and the
 * tile index all walk `note -> page -> content` without a special case per canvas mode.
 */
fun DocumentState.pages(): List<ObjectId> =
    children(DocumentState.ROOT, ObjectTypes.PAGE)

fun DocumentState.pageCount(): Int = pages().size

/** Resolved page size: the page's own override, else the note default. */
fun DocumentState.pageSize(page: ObjectId): PageSize =
    field(page, Fields.PAGE_SIZE).jsonOrNull()
        ?.let { runCatching { NoteJson.decodeFromJsonElement<PageSize>(it) }.getOrNull() }
        ?: defaultPageSize

/** Resolved background: the page's own override, else the note default. */
fun DocumentState.background(page: ObjectId): BackgroundSpec =
    field(page, Fields.BACKGROUND).jsonOrNull()
        ?.let { runCatching { NoteJson.decodeFromJsonElement<BackgroundSpec>(it) }.getOrNull() }
        ?: defaultBackground

/** Live content of a page, in draw order. */
fun DocumentState.contentOf(page: ObjectId): List<ObjectId> = children(page)

fun DocumentState.strokesOn(page: ObjectId): List<ObjectId> =
    children(page, ObjectTypes.STROKE)

fun DocumentState.brushOf(stroke: ObjectId): BrushSpec =
    spec(stroke, Fields.BRUSH, BrushSpec.DEFAULT_BALLPOINT)

/**
 * A stroke's post-hoc transform: what moving, resizing or rotating a selection recorded.
 *
 * Identity for anything never transformed, which is almost every stroke - so this costs nothing to
 * ask for. See [StrokeTransform] for why selections are stored this way rather than by rewriting
 * geometry.
 */
fun DocumentState.transformOf(stroke: ObjectId): StrokeTransform =
    spec(stroke, Fields.TRANSFORM, StrokeTransform.IDENTITY)

/** The tile an infinite-canvas object's coordinates are relative to, if it has one. */
fun DocumentState.anchorOf(target: ObjectId): TiledPoint? =
    field(target, Fields.ANCHOR).jsonOrNull()
        ?.let { runCatching { NoteJson.decodeFromJsonElement<TiledPoint>(it) }.getOrNull() }

fun DocumentState.boundsOf(target: ObjectId): RectPt? =
    field(target, Fields.BOUNDS).jsonOrNull()
        ?.let { runCatching { NoteJson.decodeFromJsonElement<RectPt>(it) }.getOrNull() }

/** Name of this stroke's point file under `strokes/`, without extension. */
fun DocumentState.strokeDataIdOf(stroke: ObjectId): String? =
    field(stroke, Fields.STROKE_DATA).stringOrNull()

/**
 * Every stroke data id the document references, *including* those of deleted strokes.
 *
 * Stroke point files are shared: duplicating a page creates new stroke objects pointing at the
 * same immutable point files instead of copying megabytes of geometry. So a file may only be
 * collected once *no* object names it, which is what this set is for.
 *
 * A deleted stroke still counts. Deleting only tombstones the object, and undo - or a merge from
 * another device - brings it back, at which point it needs its points. Autosave collects garbage on
 * a timer, so counting only live strokes meant erase, wait, undo returned a stroke with nothing in
 * it. The price is that erased ink's points stay on disk; the files are small and losing a
 * drawing is not a trade worth making for them.
 */
fun DocumentState.referencedStrokeDataIds(): Set<String> {
    val result = mutableSetOf<String>()
    for (id in objectIds()) {
        strokeDataIdOf(id)?.let(result::add)
    }
    return result
}

/** The asset file an image or imported PDF page shows, if it names one. */
fun DocumentState.assetNameOf(target: ObjectId): String? =
    field(target, Fields.ASSET).stringOrNull()

/**
 * Every asset name the document references, including those of deleted objects.
 *
 * Counted for the reason [referencedStrokeDataIds] counts tombstones, and it matters more here: the
 * thing a deleted image holds is a photograph, which cannot be redrawn.
 */
fun DocumentState.referencedAssetNames(): Set<String> {
    val result = mutableSetOf<String>()
    for (id in objectIds()) {
        assetNameOf(id)?.let(result::add)
    }
    return result
}

fun DocumentState.totalStrokeCount(): Int =
    countLive(ObjectTypes.STROKE)
