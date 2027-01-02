package com.example.noteapp.core.settings

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionCoverage
import com.example.noteapp.core.library.LibraryView
import com.example.noteapp.core.library.NoteGrouping
import com.example.noteapp.core.library.NoteSort
import com.example.noteapp.core.library.SortDirection
import com.example.noteapp.core.math.check.Angles
import com.example.noteapp.core.tools.FingerAction
import com.example.noteapp.core.tools.GestureSettings
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.core.tools.ToolbarSettings
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode { LIGHT, DARK, FOLLOW_SYSTEM }

@Serializable
enum class UiDensity { COMPACT, COMFORTABLE }

/**
 * All persisted preferences, in one serialisable value.
 *
 * A single immutable record rather than a bag of keys: it makes "what does the app currently
 * think" one readable object in a bug report, it versions as a whole, and new preferences get a
 * default by declaring one. Unknown keys written by a newer build are tolerated on read (see
 * [SettingsStore]); losing a preference is annoying but never destroys a note, so the heavier
 * preservation machinery the document format uses would be overkill here.
 */
@Serializable
data class AppSettings(
    /**
     * This install's identity in the operation log.
     *
     * Generated once on first launch and then never changed, because it is the tie-breaker for
     * concurrent edits. A new value would make this device look like a different author to every
     * note it has already written - harmless for correctness, but it would reorder history.
     */
    val actorId: ActorId? = null,

    /** The tour that opens by itself the first time has been gone through or skipped. */
    val tourSeen: Boolean = false,

    // --- appearance (section 12) ---
    val themeMode: ThemeMode = ThemeMode.FOLLOW_SYSTEM,
    val dynamicColor: Boolean = true,
    /** What the app's own words are written in, as it was picked. Null for the theme's own. */
    val textColor: ArgbColor? = null,
    val uiDensity: UiDensity = UiDensity.COMFORTABLE,
    /** Invert paper and ruling in dark themes while leaving ink colours alone. */
    val invertPaperInDarkTheme: Boolean = true,

    /**
     * Keep a single `.inknote` file for every note beside the library's folders, so a note can be
     * opened, sent or backed up as a file. See [com.example.noteapp.core.format.NoteMirror].
     */
    val keepInknoteCopies: Boolean = true,

    /**
     * Read handwriting only when asked to, with *Read handwriting now*. Otherwise it is read in the
     * background as it is written, which fetches the language's model once (the only network use);
     * reading happens on the device either way.
     */
    val readHandwritingOnlyWhenAsked: Boolean = false,
    /** The language handwriting is read in: a BCP-47 tag from the supported set. */
    val recognitionLanguage: String = "en",
    /** Whether angles are in degrees or radians when maths is checked and solved. */
    val angles: Angles = Angles(),
    /** How a mistake is marked with *Show on page*. */
    val mathsMarks: MathsMarkSettings = MathsMarkSettings(),

    // --- sync ---
    val sync: SyncSettings = SyncSettings(),

    // --- new-note defaults (sections 3-4) ---
    val defaultCanvasMode: CanvasMode = CanvasMode.PAGED,
    val defaultPageSize: PageSize = PageSize.DEFAULT,
    val defaultBackground: BackgroundSpec = BackgroundSpec.BLANK,

    // --- library (section 9) ---
    val noteSort: NoteSort = NoteSort.MODIFIED,
    val sortDirection: SortDirection = SortDirection.DESCENDING,
    val libraryView: LibraryView = LibraryView.LIST,
    /** What the headings in the library are made from. */
    val noteGrouping: NoteGrouping = NoteGrouping.DATE,
    /** List a folder's subfolders above its notes, rather than below them. */
    val foldersFirst: Boolean = true,
    val previews: PreviewSettings = PreviewSettings(),
    val trashRetentionDays: Int = 30,

    // --- drawing tools (section 5) ---
    val tools: ToolPalette = ToolPalette(),
    val stylus: StylusSettings = StylusSettings(),
    val fingerAction: FingerAction = FingerAction.AUTO,
    /**
     * What a scribble over text, and a double-tap on it, do. Both off until chosen.
     *
     * Its own record rather than two loose fields, so a third gesture lands beside these two and
     * the settings screen has one thing to bind.
     */
    val gestures: GestureSettings = GestureSettings(),
    /**
     * Whether a stylus has ever been used on this install.
     *
     * Drives [FingerAction.AUTO]: a finger draws on a device that has never seen a pen, and pans
     * once one has been used, because from then on a finger on the page is almost always the
     * user's hand rather than an intent to draw. Persisted, so picking the pen up once settles the
     * behaviour instead of it flipping back on every launch.
     */
    val stylusSeen: Boolean = false,
    val toolbar: ToolbarSettings = ToolbarSettings(),
    /**
     * Hide the status and navigation bars, everywhere in the app.
     *
     * On by default: a page of paper wants the whole screen, and the system bars are the one thing
     * on it that is never used while writing. They come back with a swipe from the edge, and every
     * screen is inset either way, so nothing is unreachable with this off.
     *
     * It covered only the note editor at first, which left the library and the settings screen
     * jumping back to a windowed layout on every visit; a device asked for the whole app. The
     * stored name is unchanged so that turning it off survives the rename.
     */
    @SerialName("fullscreenEditor")
    val fullscreen: Boolean = true,
    /**
     * Draw through a front-buffered low-latency surface rather than through Compose.
     *
     * **Off by default, deliberately.** It is the mechanism behind the spec's pen-latency target,
     * and both paths use the same renderer so a stroke looks identical either way - but the
     * front-buffered path has never run on a device and cannot be covered by tests, so making it
     * the default would put every user on unverified rendering code. It is opt-in until it has been
     * tried on hardware.
     *
     * There is also a real trade behind it: a preserved front buffer can only take geometry that
     * will not move again, so stabilisation holds the stroke tip back by its filter radius. See
     * `LowLatencyCanvasSurface`.
     */
    val lowLatencyInk: Boolean = false,
    /**
     * Draw the stroke a little past the pen's last reported place, to hide some of the lag.
     *
     * Off by default: it used to be always on, and the person writing asked for it to go. Where the
     * pen turns the guess is wrong for a moment, and the ink overshoots. The guess
     * is never stored either way. The low-latency surface does not guess at all.
     */
    val drawAheadOfPen: Boolean = false,
    /**
     * Settle a held stroke into a shape.
     *
     * On by default. The hold is what makes it safe to have on: handwriting never pauses half a
     * second mid-letter, so the gesture cannot fire by accident, and anything the recogniser does
     * not recognise is left exactly as drawn.
     */
    val shapeSnapEnabled: Boolean = true,
    /** How long the pen must be held still to snap a stroke to a shape. */
    val shapeSnapHoldMillis: Long = 500,
    /** Moving on without lifting the pen resizes and turns the shape, rather than undoing the snap. */
    val shapeAdjust: Boolean = true,
    /** The on-screen ruler, kept where the user left it. */
    val ruler: RulerState = RulerState(),
    /**
     * How much of a stroke a lasso must enclose to catch it.
     *
     * Whole-stroke by default: a loop drawn round a word should take that word and not the
     * underline running past it on both sides.
     */
    val selectionCoverage: SelectionCoverage = SelectionCoverage.CONTAINS,
    /**
     * Simplify ink that is too small on screen to show its detail.
     *
     * The spec's "cheap low-res preview while zooming", arrived at differently: rather than
     * rasterising tiles, a stroke whose drawn width is under a pixel is stroked as a simplified
     * centre line and one smaller than a couple of pixels becomes a dot. See
     * [com.example.noteapp.core.ink.LevelOfDetail]. On by default - it changes nothing at reading
     * or writing zoom - but it is a switch, because it is the kind of thing worth turning off when
     * investigating how something looks.
     */
    val simplifyDistantInk: Boolean = true,

    // --- autosave (section 2) ---
    /** Transactions to let the journal collect before folding it into a snapshot. */
    val snapshotEveryTransactions: Int = 200,
    /** Longest the journal may go unfolded, in milliseconds. The spec's 10-minute cadence. */
    val snapshotEveryMillis: Long = 10 * 60 * 1000,
)
