# Milestone 6 — Objects and PDF

**Scope from the spec:** images, document scanning, sticky notes, PDF import and annotation, page
templates.

**Delivered:** all five, plus one fix to a data-loss bug in earlier milestones that building this
exposed. **Not delivered:** grouping a selection, which the roadmap had pencilled in here and which
still needs a group object type — see [§7](#7-decisions-you-may-want-reversed).

| | |
|---|---|
| Tests | **1 515** at the start; **1 727** at the end of the first round; **1 824** after the second (§8); **1 829** after the page finder (§9); **1 853** after sticky-note ink (§10) — 1 368 shared core, 485 Android |
| New shared-core files | 12 — assets (`format/AssetNames`), pictures (`doc/ImageEditing`), sticky notes (`doc/StickyNotes`), PDF pages (`doc/PdfPages`), scanning (`core/scan`: images, page detector, perspective warp, clean-up, crop editing), templates (`core/template`: model, edits, store) |
| New Android files | 9 — image layer and importer, scan photos and flow, PDF source / layer / importer, template picker |
| New dependencies | **none** — see [DEPENDENCIES.md](../DEPENDENCIES.md#milestone-6-nothing-added) |
| Build | `./gradlew :core:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug` |

> **None of this has been seen on a screen or held in a hand.** The tests are real — real Skia
> pixels, real `MotionEvent`s, real bitmaps — but the camera and Android's PDF renderer have never
> run, and every scan test uses a synthetic photograph. [§6](#6-not-verified) says exactly which.

---

## 1. What you can do now that you could not before

All of it from the editor's **⋮ menu**.

- **Insert image.** Pick a picture with the system picker (so no storage permission). It lands
  inside the page's margins, sized to fit and never enlarged. Tap it or loop it with the lasso to
  select it; move it, resize it (it keeps its proportions), lock it, delete it. Photos taken
  sideways come out upright.
- **Insert sticky note.** A coloured, shadowed square with the caret already in it. Six colours from
  the object menu; it grows downward as you type, so nothing you type is ever hidden.
- **Scan with camera / Scan from photo.** Take or pick a photograph of a page. The app finds the
  page and puts four handles on its corners; drag them if it is wrong. *Next* shows the flattened
  page with three finishes — **Original**, **Document** (shadows and the paper's tint removed, ink
  keeps its colour) and **Black and white**. *Insert* places it as a picture.
- **Import PDF.** Each PDF page becomes a page of the note at the PDF page's own size, with the PDF
  drawn underneath. Write, draw, type and add pictures over it. **Clear page** removes your
  annotations and leaves the PDF.
- **Page templates.** Ten built in — blank, lined, grid, dots, graph, Cornell, music staves, weekly
  planner, checklist, meeting notes — and your own: *Save this page as a template* keeps its paper,
  size and text boxes. Tap a template to add a page from it, or *Apply here* to re-paper the page
  you are on.

## 2. Files

| | |
|---|---|
| Assets | `core/format/AssetNames.kt` — the name of a file under `assets/`, and which names are acceptable. `NoteStore.OpenNote.writeAsset / readAsset / assetPath / assetExists`, and `collectGarbage` now sweeps `assets/` too |
| Pictures | `core/doc/ImageEditing.kt` — place, describe, delete, `ImageFit`. `androidApp/.../image/ImageLayer.kt` (decode, cache, draw), `ImageImporter.kt` |
| Sticky notes | `core/doc/StickyNotes.kt` — the palette, `addStickyNote`, `setStickyColor`; `TextFrameSpec.fill` |
| Scanning (shared) | `core/scan/ScanImages.kt` (`Quad`, `GrayImage`, `ArgbImage`), `PageDetector.kt`, `PerspectiveWarp.kt`, `DocumentCleanup.kt` (+ `ScanPipeline`), `QuadEditing.kt` |
| Scanning (Android) | `androidApp/.../scan/ScanPhotos.kt` (decode upright, encode), `ScanFlow.kt` (crop, then finish) |
| PDF | `core/doc/PdfPages.kt` — `addPdfPages`, `pdfPageOf`. `androidApp/.../pdf/PdfPageSource.kt` (the interface and the `PdfRenderer` adapter), `PdfLayer.kt`, `PdfImporter.kt` |
| Templates | `core/template/PageTemplate.kt` (+ `BuiltInTemplates`), `TemplateEditing.kt`, `TemplateStore.kt`. `androidApp/.../tools/TemplatePickerSheet.kt` |
| Tests | `NoteAssetsTest`, `AssetNamesTest`, `StickyNotesTest`, `PdfPagesTest`, `PageDetectorTest`, `PerspectiveWarpTest`, `DocumentCleanupTest`, `ScanPipelineTest`, `QuadEditingTest`, `TemplatesTest`, `TemplateStoreTest` (core); `ImageLayerTest`, `ImageImporterTest`, `ImageObjectTest`, `StickyNoteTest`, `ScanFlowTest`, `PdfLayerTest`, `PdfImporterTest`, `PdfCanvasIntegrationTest`, `TemplatePickerTest` (Android) |

## 3. A bug that was already there

Building assets meant deciding when a file may be deleted, and writing the test for it found that
the same rule had been wrong for **strokes since milestone 1**.

Autosave collects garbage on a timer, and it treated a *deleted* stroke as unreferenced. Deleting
only tombstones an object, and undo brings it back. So: **erase a stroke, let autosave run, undo** —
and the stroke came back *with no points*. A test now reproduces exactly that sequence
(`anErasedStrokeIsStillThereToUndoAfterGarbageCollection`) and passes.

Deleted objects now count as references, for strokes and for assets. The cost is that erased ink's
points stay on disk; they are small, and tombstones are never purged, so nothing reclaims them.
**A note whose erased strokes were already collected before this fix cannot be repaired** — the
points are gone, and only undo history in a live session ever reached them.

## 4. Decisions worth knowing

**Assets are content-addressed.** A file under `assets/` is named by the SHA-256 of its bytes
(Okio's, so no new dependency) plus an extension. The same photo inserted ten times is one file; a
file can be checked against its own name. The name is validated on every read — it comes out of
the document, and the document can come out of an imported package, so `../../settings` must never
reach the filesystem. Files are written beside and moved into place, and *before* the operation
that names them, the same ordering rule strokes follow.

**A sticky note is a text box with a fill colour.** The format reserved a `stickyNote` type; it is
deliberately not used. A separate type would need its own copy of typing, the keyboard, selection,
locking, deleting, undo and export, and each copy is somewhere for the two to drift. As a box it
gets all of it. A build that has never heard of sticky notes opens the note and shows plain text
boxes with the text intact. A filled box is laid out in dark ink whatever the theme: pale text on
yellow is unreadable in a dark theme.

**Pictures decode off the main thread, once, bounded by bytes.** A picture that is not decoded yet
is a pale placeholder and repaints when it lands. Each is decoded at up to 2 048 px on its long
side, so a 12-megapixel photo costs about 12 MB, not 48. The original is untouched in the note. The
one exception: a photo whose EXIF orientation says "turn me" is turned and stored as a JPEG (long
side at most 4 096), because `BitmapFactory` ignores that tag and a portrait photo would otherwise
sit on its side.

**Scanning is plain image processing in the shared core.** No OpenCV, no ML Kit — you chose this,
and it means the scanner is Apache-2.0 code of ours, works on a tablet with no Google services, and
can be tested on synthetic images. The steps:

1. **Find the page.** Blur, split paper from not-paper at Otsu's threshold, keep the largest
   connected bright region, take the hull of its outline, and pick the four hull vertices that
   enclose the most area. It *assumes the paper is brighter than what it lies on*. When that fails
   it returns nothing, and the app offers the whole photo to adjust by hand.
2. **Flatten it.** Solve the 3×3 map from the page's four corners to a rectangle and sample the photo
   backwards through it with bilinear filtering.
3. **Clean it.** Estimate the light on every spot from the paper itself (a max filter to erase the
   ink, then a blur, on a small copy) and divide it out — *per colour channel*, which removes a
   yellow lamp's tint along with a shadow and still leaves a red pen red.

**A PDF is never modified.** It is stored once; each of its pages becomes a note page of the same
size (a PDF's unit is 1/72 inch, which is exactly a point here) with a marker object saying which
page of which file to draw beneath everything. Your annotations are ordinary objects. The result of
annotating is something you *export* (milestone 7), which draws the PDF page and your marks
together. **Clear page** keeps the marker — clearing is how annotations come off, and a clear that
also deleted the document would make that the one thing it could not do. **Duplicate page** shares
the one file.

**PDF pages render in the background at the resolution the zoom needs.** One small render covers
reading; a larger one is requested only when the zoom would make it soft and replaces it on arrival.
A page not rendered yet draws nothing, so the white paper shows. The renderer opens one page at a
time, so rendering is serialised; fast scrolling queues rather than races. Import stores and
inspects the file off the main thread, and only the quick edit that creates the pages runs on the
one that draws the note — a damaged or locked PDF therefore leaves the note exactly as it was.

**Templates carry layout, never your work.** Paper, size and text boxes (sticky colour included).
Never ink, pictures or tables: a template of a page of handwriting would stamp that handwriting on
every new page. *Apply here* adds the template's text beside what is there and removes nothing. The
saved-templates file is the one place in the app that **keeps a file it cannot read** (moved aside
as `templates.json.damaged`) instead of replacing it, because a template is something a person made;
one bad entry is skipped without dropping the rest, and a file cannot claim a built-in's id.

## 5. What the tests caught while this was being built

None of these needed a device — they are why it is worth testing the decisions rather than hoping:

- **Erase, autosave, undo lost the stroke's points** (§3) — from the asset test, in old code.
- **The corner finder picked a point seven pixels along the edge** instead of the corner. Dropping
  the cheapest hull vertex until four remain can discard the true corner when the edge is a
  staircase. Replaced with the four outermost vertices; the failing case is now its own test.
- **The first clean-up left a yellow cast on the paper.** It divided every channel by one luminance
  estimate. Per-channel estimates fix it, and the test that found it now checks all three channels
  against an orange lamp.
- **Dragging a scan corner lost most of the drag** — first because each move was built on a stale
  outline (several move events arrive per frame), then because a drag gesture waits out the touch
  slop and the corner trailed the finger. It is now a raw gesture that places the corner at the
  finger.
- **Recolouring a sticky note kept drawing the old colour** — the frame was invalidated but never
  re-laid-out.
- **PDF pages never drew in the controller test** — the layer ignored the injected dispatcher.

The main guards of each feature were then checked the other way round — by temporarily breaking the
code and watching a test fail — and two of those checks found tests that could not have failed
(a tint test that only looked at one colour channel, and an assertion that was always true); both
were fixed. Not every test in the milestone has been through that, and the ones for the picker, the
crop-corner rules and the cache bounds have not.

## 6. Not verified

- **Nothing has been seen on a screen or used by hand.** The layout of the picker, the look of a
  sticky note's shadow, how the crop handles feel under a thumb.
- **The camera path has never run.** It starts the system camera app through a `FileProvider` file;
  everything after the photo exists is tested, the hand-off to the camera is not.
- **Android's PDF renderer has never run.** `PdfRenderer` is a native class the JVM test runtime
  cannot execute, so it sits behind a small interface and everything above it — caching, resolution
  choice, drawing, import, error messages — is tested against a fake. The adapter itself (about 40
  lines) is not, and neither is what happens with a real password-protected or damaged file: the
  code relies on `PdfRenderer` throwing `SecurityException` for a locked PDF, which is its documented
  behaviour.
- **The scanner has only ever seen synthetic photographs** — flat-coloured pages on flat-coloured
  desks. Real photographs have texture, glare, a hand in the corner and a desk the same colour as
  the paper. The detector's assumptions are stated; how often they hold is not known.
- **Memory under a large PDF.** A 96 MB cache bounds what is *held*; the transient cost of rendering
  a 3 072-px page was reasoned, not measured.
- **Built-in template layouts were judged by arithmetic** (boxes inside the page, none overlapping),
  not by looking at them.

## 7. Decisions you may want reversed

- **A scan becomes a picture on the current page, not a page of its own.** It is one tap to make it
  the whole page, and "scan several pages into one note" is the obvious next step; say if you want it
  the other way round.
- **Importing a PDF appends to the open note.** A new note made from a PDF would be the more natural
  way in from the library and would not leave a blank first page behind; it needs the library's
  new-note flow and was left out rather than half-done.
- **Sticky notes are boxes.** Cheap and safe; the cost is that they cannot (yet) be torn off,
  pinned across pages or given a fold.
- **Grouping a selection** was listed for this milestone and is *not* here. It needs a group object
  type in the format and is more than a side task; it stays on the list.
- **Pictures cannot be rotated from the screen.** The format and the drawing code handle rotation;
  there is no handle for it yet. Likewise cropping, and typing alternative text (the field exists).

## 8. The second round

> *Instead of the plus adding a page, make it a button for adding image, PDF, table, etc.; put add
> page with delete page. Let a picture be resized without keeping its proportions, so pulling a side
> widens it. An option to turn drawing with a finger on and off. The left bar on paged notes does
> not show what is on the pages. PDF import does not work in endless scroll or the infinite canvas -
> put it after the last drawing or text, or where I am looking. For pictures: copy and paste, lock to
> text and back to free moving, move backward and forward, and reset to the default size.*

Three of these could each mean two quite different things, so I asked first. Your answers: lock to
text (since renamed **Anchor to text**, so it is not confused with the padlock) means **move with its paragraph** (not laid out inside the text); stretching uses **side
handles** (corner keeps proportions); copy and paste works **with other apps too**.

| Asked | Done |
|---|---|
| Insert button | The title bar's **+** opens an Insert menu in every mode: Paste picture (while there is one), Image, Scan with camera, Scan from photo, PDF, Table, Text box, Sticky note, and Page from template (paged notes). **Add page** is in the ⋮ menu with Duplicate, Clear and Delete page. |
| Stretching | A picture has handles in the middle of its right and bottom edges that change only the width or only the height; the corner still keeps the proportions. The choice moved out of the controller, which now writes what it is given, into the handle (`ObjectDrag.widened`, `heightened`, `resizedProportionally`). |
| Finger drawing | A toolbar button with a finger on it, lit when one finger draws. Saved as the preference. |
| Thumbnails | The sidebar draws each page with its ink, text, pictures and PDF, using the canvas's own painters, and redraws a thumbnail only when its page changes (a per-page fingerprint of everything on it). |
| PDF in endless / infinite | PDF pages are placed as objects on the note's one page, each keeping its own proportions: below everything in an endless note, fitted to the paper's width (beside it, at the paper's height, if it scrolls sideways); where you are looking on the canvas, at their own size, or failing that at the left of what is there and below it. They move, resize, stack, lock and delete like pictures. |
| Copy / paste | **Copy** in a picture's menu; **Paste picture** in the Insert menu. A copy is held with its size and turn, so it pastes looking the same (offset a little, so it is seen to be a copy; shrunk if it is bigger than the page it lands on), and is put on Android's clipboard for other apps. A paste prefers another app's newer picture when there is one. |
| Anchor to text | **More ▸ Anchor to text / Free moving.** A anchored picture is pinned to the paragraph of the page's text it sits beside and keeps its distance from that paragraph's top. Where it is drawn is worked out from the laid-out text, never written as the text reflows - typing above a picture must not put a transaction in the undo stack for it. |
| Forward / backward | **More ▸ Forward / Backward.** This needed a real change: pictures used to be drawn *under all* text, so no step could put one in front of a sticky note. Boxes, sticky notes, tables, pictures and placed PDF pages now share one stacking order and both canvases draw them in it. |
| Reset size | **More ▸ Reset size**: the picture's own proportions, fitted inside the page's margins, never enlarged, unturned, its top-left corner where it is. |

**Caught by tests on the way:** the thumbnail renderer decided a thumbnail was complete *after*
drawing it, so a picture that finished decoding during the draw would have stayed a placeholder in
the sidebar for good; and a placed PDF page could have been mistaken for the whole page's
background. The stacking change, the follow-the-paragraph rule, the side handles and the thumbnail
cache were each mutation-checked: broken on purpose, and a test failed.

**Still not verified:** all of it on a device; pasting into and from real third-party apps; how
long thumbnails take on a real tablet.

## 9. The page finder, rewritten

> *Take a look at the scan from photo and camera, it doesn't recognise paper well.*

There are no real photos in this environment, so the first step was to make the test photographs
harder and *measure*: 25 scenes (six kinds of desk, perspective, rotation, falloff, glare, noise,
soft edges, a bright phone beside the page, a second sheet, a page running off the frame) in four
random variations each. The original finder - "the largest bright region" - found **68 of 100**, and
none at all on a light grey or white desk, beside a bright object, or in heavy noise. On a light
desk there is no brightness that separates paper from desk, even though the edge between them is
plain to see.

The finder now works from edges:

1. **Edges** (`EdgeMap`): a Sobel gradient, with a threshold set from the image's own noise level,
   so a dozen grey levels between a white sheet and a white table still count.
2. **Lines** (`LineFinder`): a Hough transform in which each edge pixel votes only for lines along
   its own edge, so desk texture and letters scatter their votes while a page's sides line up.
3. **Outlines**: pairs of roughly parallel lines crossed with another such pair, plus the frame's own
   edges for a page that runs off the photo, plus the old bright-region outline as one more
   candidate.
4. **Scoring** (`QuadScorer`), the part that decides: how much of each side lies on an edge *facing
   one way* (a side stitched from two different edges gets credit for one), with the weakest side
   weighted as much as the average; plus the step from paper to surroundings on the weakest side,
   measured at several distances so a line of text - paper on both sides once past the ink - cannot
   pass for the edge of the sheet. At least two sides must be real edges inside the photo, so the
   whole frame is never offered as a page.
5. **Refining**: each side of the winner is re-fitted by least squares to the edge pixels along it,
   preferring those facing into the page, and the corners are where the fitted sides meet.

Result on the same scenes: **100 of 100** found, every corner within **3 px** at the working size,
and **nothing** found on 18 empty desks. About 60 ms per photo on the JVM. Each of the pieces was
broken on purpose and a test failed; one piece, a "paper-ness" (bright and colourless) view of the
photo, changed nothing when removed - every outline is judged on edges, so a region only it could see
could never win - and was taken out rather than left in.

**Still synthetic.** The scenes are built to fail the way real photos fail, but they are not real
photos; [KNOWN_ISSUES](../../KNOWN_ISSUES.md#the-scanner-has-only-met-synthetic-photographs) lists
what is expected to beat it. A photo that fools it is the most useful thing to send back.

## 10. Ink on a sticky note belongs to the note; "lock to text" became "anchor to text"

> *Change the sticky note so anything I draw on it is locked to it. Change the lock to text into
> anchor to text.*

**Anchor to text.** A rename, in the picture's More menu (*Anchor to text* / *Free moving*), the
undo labels, the messages, the code (`anchorToText`, `isAnchoredToText`, `TextAnchor`) and these
documents. "Lock" is now only the padlock, which stops an object being moved, resized or deleted;
anchoring is a different thing - it makes a picture follow its paragraph - and the two had the same
word.

**Ink on a sticky note.** Whatever you draw on a sticky note is attached to it:

- **Moving the note moves its ink**, in the same step - one drag is one undo, and undo puts note and
  drawing back together. Resizing from the corner does not move it (the top-left stays put).
- **Deleting the note deletes its ink**, and one undo brings both back. This is the one new way to
  lose drawing with a single tap, so it is worth knowing: it is what "locked to it" means, and it is
  undoable, but it is not what deleting a text box does.
- **What counts as "on" the note** is the *centre* of the stroke. A word written across the note with
  the tail of the last letter over the edge belongs to it; a line scored along its edge from outside
  does not. Where notes overlap, the one higher in the stacking order gets the ink.
- **Strokes are re-decided when you move them.** Lasso ink off a note and it stops following; drop
  ink onto one and it starts. What the eraser leaves of ink on a note is still on it.
- **The note's body is as drawn, not as stored.** A note grows as it is typed into, so ink on the
  part that grew counts; the stored size would have ignored it.
- **Duplicating a page** attaches the copied ink to the *copy* of the note, not the original.
- **Not retroactive.** Ink drawn on a note before this change is not attached and nothing happens
  to it.

**A bug found on the way, in selection moves.** Moving strokes with the lasso wrote their *stored
bounds* twice as far as the move: the cache had already picked up the new transform by the time the
move was applied to its bounds a second time (a stroke moved 350 pt up was recorded 700 pt up). Drawing
is unaffected - the cache recomputes bounds from the points - which is why it was never seen, but
the stored value is what anything reading a stroke's bounds before its points are loaded would
use. Fixed, with a test of the stored value; it surfaced because deciding which note a moved stroke
landed on read the wrong number.

**Still not verified:** all of it on a device. The decision of which note a stroke is "on" is
tested with the real pen events and the laid-out body, but how it feels when a stroke starts on a
note and finishes off it is a judgement a hand has to make.
