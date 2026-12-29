package com.example.noteapp.core.doc

/**
 * Object type tags as they appear in a file.
 *
 * These are strings, not an enum, because [com.example.noteapp.core.oplog.DocumentState] must be
 * able to hold an object whose type a future version introduces. An unknown type is stored,
 * persisted and skipped by renderers rather than being a load failure.
 */
object ObjectTypes {
    /** The document object. Always [com.example.noteapp.core.oplog.DocumentState.ROOT]. */
    const val NOTE = "note"
    const val PAGE = "page"
    const val STROKE = "stroke"

    /**
     * A flowing text body, or one frame of one. Child of a page.
     *
     * A block with no [Fields.CONTINUES_FROM] owns the paragraphs; one with it is a continuation
     * frame rendering a later slice of the same text. See [Fields.CONTINUES_FROM].
     */
    const val TEXT_BLOCK = "textBlock"

    /** A floating, movable text container. The only text container on an infinite canvas. */
    const val TEXT_BOX = "textBox"

    /**
     * One paragraph. Child of a [TEXT_BLOCK], [TEXT_BOX] or [TABLE_CELL].
     *
     * The unit of storage for text, which is what makes typing in a long note affordable: the log
     * has no character-level operation, so a keystroke rewrites the paragraph it is in and nothing
     * else. See [com.example.noteapp.core.text.RichParagraph].
     */
    const val PARAGRAPH = "paragraph"

    /** A text the [PARAGRAPH] it is in lost to another device's. See `TextConflict`. */
    const val TEXT_CONFLICT = "textConflict"

    const val TABLE = "table"

    /** One cell of a [TABLE]. Holds [PARAGRAPH] children, so a cell is a small text frame. */
    const val TABLE_CELL = "tableCell"

    // Introduced by later milestones; declared now so the names are fixed in the format.
    const val IMAGE = "image"
    const val STICKY_NOTE = "stickyNote"
    const val PDF_PAGE = "pdfPage"
    const val AUDIO_TRACK = "audioTrack"

    /** A graph of an equation, with sliders. A build that does not know it keeps it and draws nothing. */
    const val GRAPH = "graph"

    /** Things on a page that are moved as one. Holds nothing itself: see [groupOf]. */
    const val GROUP = "group"
}

/**
 * Semantic field names. Structural ones live in
 * [com.example.noteapp.core.oplog.StructuralFields].
 */
object Fields {
    // --- note (on ROOT) ---
    const val TITLE = "title"

    /** The page chosen to stand for the note in the library. An earlier build carries it along unread. */
    const val COVER_PAGE = "coverPage"
    const val CANVAS_MODE = "canvasMode"
    const val SCROLL_AXIS = "scrollAxis"
    const val PAGE_NAVIGATION = "pageNavigation"
    const val CREATED_AT = "createdAt"

    /** Default for pages that do not override it. */
    const val DEFAULT_PAGE_SIZE = "defaultPageSize"
    const val DEFAULT_BACKGROUND = "defaultBackground"

    /** Infinite-scroll notes: the fixed extent across the scroll axis, in points. */
    const val SCROLL_WIDTH_POINTS = "scrollWidthPoints"

    // --- page ---
    /** Per-page override of [DEFAULT_PAGE_SIZE]. Absent means inherit. */
    const val PAGE_SIZE = "pageSize"

    /** Per-page override of [DEFAULT_BACKGROUND]. Absent means inherit. */
    const val BACKGROUND = "background"

    // --- content objects ---
    /** [com.example.noteapp.core.oplog.FieldValue.Json] holding a [BrushSpec]. */
    const val BRUSH = "brush"

    /** Name of the file under `strokes/` holding this stroke's points. */
    const val STROKE_DATA = "strokeData"

    /**
     * The sticky note a stroke was drawn on: it moves, and is deleted, with that note. Absent for
     * ink drawn on the bare page. See [com.example.noteapp.core.doc.StickyInk].
     */
    const val ATTACHED_TO = "attachedTo"

    /** The group this belongs to. Absent, or a group that is deleted, is none. See [groupOf]. */
    const val GROUP = "group"

    /**
     * True on a stroke that lies at its own place among the things that float on the page, and may so be
     * under a picture or a note. Absent for all other ink, which is over everything. See [isStacked].
     */
    const val STACKED = "stacked"

    /** Cached [RectPt] so hit-testing and tile indexing need not decode the points. */
    const val BOUNDS = "bounds"

    /** Draw order within a parent, as a fractional index. Separate from [StructuralFields.ORDER]. */
    const val Z_ORDER = "z"

    /** [Transform] for placeable objects. */
    const val TRANSFORM = "transform"

    /** Infinite canvas only: the [TiledPoint] an object is anchored to. */
    const val ANCHOR = "anchor"

    /** Recognised text for a stroke group, filled in by milestone 8. */
    const val RECOGNISED_TEXT = "recognisedText"

    // --- paragraph ---
    /** The paragraph's characters, as a plain string. */
    const val TEXT = "text"

    /** [com.example.noteapp.core.text.StyleRun] list: the character formatting. */
    const val STYLE_RUNS = "runs"

    /** [com.example.noteapp.core.text.ParagraphStyle]. */
    const val PARAGRAPH_STYLE = "paraStyle"

    // --- textBlock, textBox, tableCell ---
    /** [com.example.noteapp.core.text.TextFrameSpec]: insets and how the frame sizes itself. */
    const val TEXT_FRAME = "textFrame"

    /**
     * The chain head this frame continues, for text that flows from one page to the next.
     *
     * Linked frames rather than moving paragraphs between parents: the head owns every paragraph
     * and a continuation renders a later slice of the same list. Typing therefore never reparents
     * an object, which keeps a keystroke to one field write even when it pushes a paragraph onto
     * the next page.
     */
    const val CONTINUES_FROM = "continuesFrom"

    /**
     * Whether this object is pinned against being moved, resized, reshaped or typed into.
     *
     * On the object rather than inside its spec, because it applies to a text box and a table
     * alike and neither of their specs is the other's. Absent means unlocked, so every note ever
     * written reads back exactly as before.
     */
    const val LOCKED = "locked"

    // --- image, pdfPage ---
    /**
     * Name of the file under `assets/` this object shows: a content hash and an extension.
     *
     * The name, not a path: it can arrive inside an imported package, so every reader validates it
     * with [com.example.noteapp.core.format.AssetNames] before it touches the filesystem.
     */
    const val ASSET = "asset"

    /** An audio track's length in milliseconds. Absent while it is still being recorded. */
    const val AUDIO_DURATION = "audioDuration"

    /** When an audio track began, in wall-clock milliseconds. */
    const val AUDIO_STARTED_AT = "audioStartedAt"

    /**
     * On a track: the page it is on, as an earlier version recorded it. A placed track is now a
     * child of its page; [adoptPlacedRecordings] moves old ones there when a note is opened.
     */
    const val AUDIO_PAGE = "audioPage"

    /** On a track: its colour, as an [ArgbColor]. Absent means the default. */
    const val AUDIO_COLOR = "audioColor"

    /** On a stroke: the audio track that was recording while it was written. */
    const val AUDIO_REF = "audioTrack"

    /** On a stroke: how far into that track it began, in milliseconds. */
    const val AUDIO_AT = "audioAt"

    /** Which page of the PDF named by [ASSET] a `pdfPage` object shows, counting from 0. */
    const val PDF_PAGE_INDEX = "pdfPageIndex"

    /**
     * The paragraph a picture is locked to: it moves with that paragraph as the text above it
     * grows and shrinks. Absent for a freely placed picture. See
     * [com.example.noteapp.core.doc.TextAnchoring].
     */
    const val TEXT_ANCHOR = "textAnchor"

    /** How far below the top of its [TEXT_ANCHOR] paragraph an anchored picture's top sits, in points. */
    const val TEXT_ANCHOR_DY = "textAnchorDy"

    /** Alternative text for an image, for screen readers and for export. */
    const val ALT_TEXT = "altText"

    /** What is left of a picture whose edges were cut off. See [ImageCrop]. */
    const val CROP = "crop"

    // --- graph ---
    /** [com.example.noteapp.core.doc.GraphSpec]: the equation, the sliders, the part of the plane shown. */
    const val GRAPH = "graph"

    // --- table ---
    /** [com.example.noteapp.core.text.TableSpec]: column widths, borders, header row. */
    const val TABLE_SPEC = "tableSpec"

    // --- tableCell ---
    const val CELL_ROW = "cellRow"
    const val CELL_COLUMN = "cellColumn"

    /** How many rows and columns this cell spans; absent or 1 means no span. */
    const val CELL_ROW_SPAN = "cellRowSpan"
    const val CELL_COLUMN_SPAN = "cellColumnSpan"

    /** [com.example.noteapp.core.text.CellStyle]: this cell's own fill and borders. */
    const val CELL_STYLE = "cellStyle"
}
