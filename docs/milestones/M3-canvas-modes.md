# Milestone 3 — Canvas modes

**Scope from the spec:** infinite scroll (vertical/horizontal), infinite canvas with tiling and a
minimap; lasso selection, shape snapping, ruler. Plus the navigation from §3 that milestones 1 and
2 deferred: pinch zoom, two-finger pan, zoom-to-fit, zoom-to-width, double-tap to 100%,
jump-to-content, and a page thumbnail sidebar.

**Delivered:** all of it, with one substitution I need you to weigh in on — bitmap tile caching was
replaced by level-of-detail rendering, see [§4](#4-the-substitution-tiles-became-level-of-detail).

| | |
|---|---|
| Tests | **566**, all passing — 528 shared core, **38 Android** |
| New shared-core files | 14 (canvas geometry, shapes, selection, ruler, level of detail) |
| New Android files | 10 (one canvas, one input handler, overlays, sidebar, sheets) |
| Deleted Android files | 4 (the per-page surfaces and their duplicated input handler) |
| Build | `./gradlew :core:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug` |

---

## 1. What you can do now that you could not before

- **Zoom and pan.** Pinch to zoom, two fingers to pan, double-tap to go back to 100%, buttons and
  a percentage read-out for a mouse, `Ctrl+=` / `Ctrl+-` / `Ctrl+0` for a keyboard. Pages are held
  to 25–800% and the infinite canvas to 5–2000%, as the spec sets out.
- **Write on an endless page.** An infinite-scroll note is as wide as the paper you chose and grows
  downwards (or sideways) a full page past your last stroke, so you never meet an edge.
- **Use an infinite canvas.** Unbounded in every direction, with a minimap that appears when the
  note outgrows the screen and a *Jump to content* button that appears only when you have panned
  into empty space.
- **Select ink.** Draw a lasso round it or drag a box, then move, resize, rotate (with 15° detents),
  recolour, change thickness, duplicate, delete, bring to front, send to back, or straighten it.
  Cut, copy and paste work *between notes*.
- **Snap shapes.** Hold the pen still at the end of a stroke and it settles into a line (snapped to
  15° when it is close), an arrow, a circle, an ellipse, a triangle, a rectangle, a regular polygon
  or a star. You see the shape before you lift the pen, and moving on cancels it.
- **Use a ruler.** Switch it on, drag it with a finger, turn it with two, and the pen draws dead
  straight along its edge — but only when the stroke starts against the edge, so the rest of the
  page stays free to write on. It reads out its own angle and settles onto 15° detents.
- **Navigate pages.** A thumbnail sidebar for notes with more than one page, scroll-down,
  scroll-across or one-page-at-a-time navigation, and a page counter that follows the view.
- **Convert a note** between the three canvas models, with a plain statement of what changes.

## 2. The structural change

Milestone 2 drew the pages as items in a `LazyColumn`, each fitted to the width. **That shape could
not carry this milestone at all**, and it is worth being precise about why rather than calling it a
refactor:

- A list item has no transform, so there was nowhere for zoom to live.
- An infinite canvas is not a list of anything, so there was no item to make.
- The list competed with the pen for the gesture. That is where your "the pen also moves the page up
  and down, and the drawn line disappears" came from: the list claimed the pointer past touch slop
  and the half-drawn stroke was cancelled. Milestone 2b patched it by asking the list not to; the
  real fix is that **there is no scroll container any more** — panning is the canvas's own gesture.

So all three canvas models now resolve to the same thing: pages placed into one continuous
coordinate space by `CanvasLayout`, with a single `Viewport` mapping that space to the screen. Paged
mode is the special case where the pages happen to be bounded and stacked. There is no per-mode
drawing code and no per-mode input code.

The piece that made this cheap is that a page's *own* viewport is just the canvas viewport with its
origin moved (`PlacedPage.viewportIn`). Every renderer written for milestone 2 took a viewport, so
all of them work unchanged.

## 3. Files

<details>
<summary><strong>Shared core</strong> (new)</summary>

| Area | Files |
|---|---|
| Canvas geometry | `canvas/` — `CanvasLayout` (page placement per mode), `CanvasNavigation` (clamping, fit, reset, jump-to-content, page snapping), `ZoomLimits`, `Minimap`, `ZoomBuckets` |
| Shapes | `ink/ShapeGeometry` (ideal shapes), `ink/ShapeSnapper` (the recogniser) |
| Selection | `ink/LassoPath`, `ink/SelectionSession`, `ink/StrokeClipboard`, `doc/StrokeTransform`, `ink/StrokeTransforms` |
| Ruler | `ink/Ruler` (`RulerState`, `RulerGuide`) |
| Performance | `ink/LevelOfDetail` |

Extended: `ink/Viewport` (zoom limits on the viewport itself), `ink/PageInkCache` (bakes transforms;
answers an unchanged document without walking it), `ink/InkSession` (hold-to-snap, ruler),
`ink/InkCommitter` (selection operations), `render/PagePainter` (page frames and clipping),
`doc/NoteEditing` (canvas-mode conversion), `tools/Tools` and `tools/InputRouter` (selection tools),
`settings/AppSettings`.

</details>

<details>
<summary><strong>Android</strong> (new)</summary>

| Area | Files |
|---|---|
| The canvas | `ui/note/canvas/` — `CanvasSurface` (Compose), `LowLatencyCanvasSurface` (front-buffered), `NoteCanvas` (chooser), `CanvasInputHandler`, `CanvasPainter`, `CanvasGeometry`, `CanvasViewportState`, `CanvasOverlays` (minimap, zoom controls, jump-to-content, thumbnail sidebar) |
| Tools | `ui/note/tools/SelectionBar`, `ui/note/tools/CanvasModeSheet` |

Deleted: `ComposeInkSurface`, `InkSurface`, `LowLatencyInkSurface`, `InkInputHandler` — the
per-page surfaces, and the input handler that had been **duplicated** between the two of them.
That duplication is where several of milestone 2's bugs lived: a fix applied to one path and not
the other looks like an intermittent fault. There is now exactly one input implementation and the
two surfaces differ only in how they draw.

</details>

## 4. The substitution: tiles became level of detail

**This is the one place I did not do what the spec says, so it needs your decision.**

The spec (§2) asks for "spatial tiles with an R-tree/quadtree index, render only visible tiles,
cache tiles as bitmaps per zoom level, and draw a cheap low-res preview while zooming". Three of
those four are in place:

| Spec | Status |
|---|---|
| Spatial index | **Done** since milestone 2 — `PageStrokeIndex`, a uniform grid |
| Render only what is visible | **Done** — pages culled against the view, strokes culled within a page |
| Cheap preview when zoomed out | **Done, differently** — `LevelOfDetail` |
| Bitmap tile cache per zoom level | **Done in [milestone 10](M10-performance-accessibility-release.md)**; what follows is why not here |

I built the tile machinery, measured what it would buy, and then took it back out. The reasoning:

- Tiles pay off when tiles *persist* across frames and only a few are new per frame. That is true
  of panning. It is **not** true of zooming, which changes the zoom level and therefore the whole
  tile set — the one case the spec names it for.
- Rasterising a screenful of tiles at the start of a gesture costs more than drawing the strokes
  once. The cache would make the first frame of every pinch *worse*.
- The actual cost at low zoom is not compositing, it is building outlines: a stroke two pixels
  across was being rendered as a two-hundred-point filled silhouette.

So `LevelOfDetail` matches the geometry to what can be seen. A stroke whose drawn width is under
about a pixel and a half is stroked as a simplified centre line instead of having its silhouette
filled; one smaller than a couple of pixels becomes a dot; one under a pixel is skipped. The
simplification tolerance is sub-pixel, so nothing visible is lost, and the geometry is cached per
*octave* of zoom (`ZoomBuckets`) so a pinch does not throw it away. Both renderers ask the same
shared question, so they degrade identically.

**What this does not do:** it has not been measured against the acceptance criterion (10 000 strokes
at 60 fps) because that needs hardware. For a paged note the criterion is met structurally — only a
page or two is ever in view. For a zoomed-out infinite canvas it is an argument, not a measurement.
Milestone 10 is where it gets measured, and if level of detail falls short, bitmap tiles are the
next lever and the zoom banding they need is already here and tested.

**If you would rather I built the bitmap cache now, say so** — it is perhaps a day's work, and the
honest reason I did not is that I cannot tell here whether it helps or hurts.

## 5. The other thing worth your attention: this layer now has tests

Four of the five defects you reported in milestone 2 were in the Android input and layout code,
and that code had **no tests at all**. The reason I gave at the time — no device, no emulator — was
half of an excuse. The bugs were not about pixels. A pen that drew nothing, a pen that scrolled the
page, a stroke cancelled halfway: every one of those was a *decision about pointer events*, and
Robolectric gives real pointer events on the JVM.

So there are now **38 Android tests**, driving real `MotionEvent`s through the real input handler
against a real note on an in-memory filesystem. Each one names the failure it would have caught:

| Property | Test |
|---|---|
| A stylus drag draws a stroke and commits it | `aStylusDragDrawsAStrokeAndCommitsIt` |
| A **vertical** stylus drag draws and does not move the view | `aVerticalStylusDragDrawsAndDoesNotMoveTheView` |
| A stroke on page two is stored in page two's coordinates | `aStrokeOnTheSecondPageIsStoredInThatPagesCoordinates` |
| A page added mid-session is still writable on | `aPageAddedAfterTheHandlerWasBuiltIsStillWritableOn` |
| A hand resting beside a writing pen does not lose the stroke | `aFingerLandingWhileTheStylusWritesIsIgnored…` |
| A pen arriving after a finger discards the finger's stroke | `aStylusArrivingAfterAFingerHasStartedDrawing…` |
| A second finger turns a finger stroke into a gesture and leaves no mark | `aSecondFingerTurnsAFingerStroke…` |
| Pinching zooms, and cannot leave the mode's limits | `twoFingersPinchToZoom…`, `zoomCannotLeaveTheModesLimits` |
| A pan is never mistaken for a tap | `aTwoFingerPanIsNotATap` |
| A lasso selects what it encloses and nothing else | `aLassoDragSelectsWhatItEncloses` |
| Dragging a selection moves it once, undoably | `draggingTheSelectionMovesTheStrokeOnce` |
| A pen against the ruler draws dead straight; away from it, free | `aPenAgainstTheRulerDrawsAStraightLine` |
| There is no transform until a real size has been measured | `CanvasViewportStateTest` |
| A growing note does not move the view under the pen | `aGrowingNoteKeepsTheViewWhereItIs` |

**They found one bug immediately:** a selection drag committed the position of the last `MOVE`
rather than where the finger lifted, so every drag stopped a fraction short. Fixed.

**What they still cannot see:** anything about appearance or timing. Whether ink lands in the right
place on a real screen, whether the front buffer actually beats Compose, whether a gesture feels
right. Those remain untested and are in [KNOWN_ISSUES.md](../../KNOWN_ISSUES.md).

## 6. Decisions I made that you might want changed

| # | Decision | Why, and the alternative |
|---|---|---|
| 1 | **"Straighten" means tidy each shape**, not line handwriting up on a baseline. | The spec lists it without defining it. This reading reuses the shape recogniser and is well defined. The other reading is a different feature; say the word. |
| 2 | **Group/ungroup deferred to milestone 6.** | A group is a new object type in the file format, and milestone 6 is where objects and layering land. Adding it now would mean a format decision taken for one feature. |
| 3 | **Resizing a selection scales the pen with it** (width by √\|det\|). | A scaled-up word drawn with an unscaled pen looks like a different pen. Could be a setting. |
| 4 | **A lasso must enclose a stroke completely** to take it. | So a loop round a word leaves the underline running past it alone. There is a setting for the other behaviour. |
| 5 | **An octagon is recognised as a circle.** | At the tolerance that keeps a hexagon's corners, an eight-sided hand-drawn shape genuinely reads as round. Drawing a regular octagon deliberately is rare. |
| 6 | **A rotated ellipse is fitted to its bounding box**, so it comes out fatter and upright. | Fitting a tilted ellipse properly needs a least-squares conic fit. Noted rather than bodged. |
| 7 | **"Fit screen" paper width is not offered** for infinite-scroll notes — A4, A5 and Letter are. | It depends on the view size, which the document model does not know. Needs a small amount of plumbing. |
| 8 | **The ruler's position is remembered, its visibility is not.** | A straightedge lying across a note you have just opened is startling. |

## 7. Verification

```bash
./gradlew :core:jvmTest                 # 528 tests
```

```bash
./gradlew :androidApp:testDebugUnitTest # 38 tests, on the JVM via Robolectric
```

```bash
./gradlew :androidApp:assembleDebug     # debug APK
```

### What the new shared tests actually hold

| Property | Test |
|---|---|
| An infinite note's origin does not move when the paper grows | `CanvasLayoutTest` |
| A stroke that runs off the paper still lands on the nearest page | `CanvasLayoutTest` |
| The paper cannot be panned off the screen; the infinite canvas can | `CanvasNavigationTest` |
| Content narrower than the view is centred, not pinned left | `CanvasNavigationTest` |
| Jump-to-content does nothing while the ink is on screen | `CanvasNavigationTest` |
| The minimap's indicator stays inside the minimap when you pan into nothing | `MinimapTest` |
| Tapping the minimap navigates without zooming | `MinimapTest` |
| A hexagon is a polygon and a circle is a circle | `ShapeSnapperTest` |
| A rectangle begun halfway along an edge still has four corners | `ShapeSnapperTest` |
| Handwriting is left alone | `ShapeSnapperTest` |
| A line close to 15° settles on it; one between detents does not | `ShapeSnapperTest` |
| The shape appears before the pen lifts, and moving on cancels it | `ShapeSnapGestureTest` |
| A stroke caught by the ruler stays on its edge and stops at its end | `RulerTest`, `ShapeSnapGestureTest` |
| A lasso that crosses itself has no hole in the selection | `LassoPathTest` |
| A drag is one undo step, with the result visible throughout | `SelectionSessionTest` |
| A duplicate shares its geometry file with the original | `SelectionSessionTest` |
| Copy and paste carry ink between notes | `SelectionSessionTest` |
| Resizing scales the line weight and leaves the stored brush alone | `SelectionSessionTest` |
| The ink cache notices a stroke's geometry, transform or brush changing | `PageInkCacheTest` |
| An unchanged document is answered without being walked | `PageInkCacheTest` |
| Zooming out degrades a stroke step by step and never loses the ends | `LevelOfDetailTest` |

## 8. Suggested review order

1. [§4](#4-the-substitution-tiles-became-level-of-detail) — the decision I need.
2. [§6](#6-decisions-i-made-that-you-might-want-changed) — eight smaller ones, items 1 and 3 most of all.
3. `canvas/CanvasLayout.kt` — the one idea the whole milestone rests on: three modes, one coordinate space.
4. `ui/note/canvas/CanvasInputHandler.kt` with `CanvasInputHandlerTest` — whether the gesture rules match what you expect from an S Pen and two fingers.
5. `ink/ShapeSnapper.kt` with `ShapeSnapperTest` — the thresholds are measured, and the comments say what they were measured against.
6. `ink/SelectionSession.kt` — one gesture, one undo step, visible throughout.

---

## 9. Fixes after the first device report

Five things came back from running milestone 3 on hardware. Four are fixed; the fifth is partly
fixed and partly scheduled, which is the one worth reading.

### Ink ran off the paper

A stroke started on the page and carried past its edge was drawn in full, so a line could cross
the gap and appear over the next sheet.

The fix is a clip, not a trim. `CanvasLayout.inkClip` says what each mode holds ink inside, and
both renderers apply it in screen space before the page's own transform. The samples the digitiser
reported are still stored whole, because the data is the thing this app must not lose and widening
the paper later has to bring the rest of the mark back - `aStrokeCarriedOffThePaperIsStillStoredInFull`
pins exactly that.

The three modes differ, and the differences are the substance:

* **Paged** clips to the sheet. There is a physical edge.
* **Infinite scroll** clips only *across* the scroll axis. Along it the paper is still growing,
  and it only grows past the lowest stroke once that stroke has been committed - so clipping there
  would cut the line off under the pen and let it reappear a moment later, which looks like a
  fault rather than like an edge.
* **Infinite canvas** clips nothing. There is no edge.

### A new infinite-scroll note was one page long

It opened exactly one sheet long and grew when the writing reached the bottom, which made it
indistinguishable from a paged note and made its first growth feel like the app changing its mind.
It now opens three lengths long (`CanvasLayout.INITIAL_SCROLL_LENGTHS`), and growth past that is
unchanged.

### The version was invisible, and therefore wrong

The build reported itself as `0.1.0-m1` while running milestone 3's code, and that string is
written into every note's manifest as `writerVersion` - a note whose manifest names the wrong
build is a bug report that cannot be answered. The version now sits beside the title on the
library screen, and `VersionTest` asserts that `AppInfo.VERSION` and the package's `versionName`
are the same string, because they had already drifted once.

### The icons named the wrong actions

A wastebasket for the eraser, a pencil for the lasso selector, a hamburger for the ruler, a star
for shape snapping, a plain back arrow for undo and a refresh circle for redo. An icon that names
the wrong action is worse than no icon, because it is read rather than examined.

They are now Material Symbols path data (Apache-2.0) copied into nine vector drawables - see
[DEPENDENCIES](../DEPENDENCIES.md) for why they are copied rather than depended on. Redo is the
undo glyph rotated through half a circle, as asked: redo *is* undo the other way round, and one
glyph means the pair cannot drift into looking like unrelated actions.

### The infinite canvas got laggy as it filled up

This is the interesting one, and it is in [KNOWN_ISSUES](../../KNOWN_ISSUES.md) in full.

Three certain causes were found and fixed: the whole editor screen recomposed on every pointer
sample of a pan, because the current-page derivation read the viewport during composition; the
music-staff ruling walked the page instead of the clip, so a long note asked for every system in
the document on every frame; and the ink path cache held one pool of 4 096 entries for every level
of detail, which a zoomed-out canvas of more than about four thousand strokes exceeds within a
single frame, after which every frame rebuilt every path on screen. That last one is a cliff at a
stroke count rather than a gradual slope, which is what "laggy when it gets bigger" sounds like
from outside.

What remains is structural: the frame cost is proportional to the strokes on screen, and on an
infinite canvas zoomed out, every stroke in the note is on screen. Level of detail makes each one
cheap but there is no cache of *geometry* that fixes a count that large. The fix is to stop
re-rasterising unchanged ink - a bitmap tile cache - and it is scheduled for milestone 10.

I did not build it now, and the reason is worth disagreeing with if you want to. It is a change to
the middle of both renderers, none of it can be verified without a screen, and milestone 3 has not
itself been reviewed yet. A guess shipped into that makes the next report harder to read. If you
would rather have it before milestone 5, say so and it goes first.

## 10. Fixes after the second device report

Three things, two of them bugs in gestures that had tests passing for the wrong reason.

### 10.1 A snapped shape reverted while the pen was still down

Reported as: *the shape-snapping tool only creates the shape while I am holding it, and then turns
it back into the drawing.*

Hold-to-snap had one radius doing two jobs. `SNAP_STILL_RADIUS_POINTS` decided both *has the pen
settled* (so a hold can be timed) and *has the pen moved on* (so the shape is dropped and the
stroke continues). At 1 mm that is far too tight for the second job: a hand holding a pen against
glass drifts past it within a frame or two of settling, so the shape was dropped as fast as it was
found, and the stroke that got committed was the wobbly one.

It is two radii now. Before a shape appears, any wander outside 2 mm restarts the hold - the user
is being asked to hold still, so that is the right question. Once it has appeared, it takes 8 mm of
deliberate travel to take it away. The gap between them is the fix, and it is also what makes
*lifting* the pen reliable, because a stylus usually slides a little on the way up.

The existing tests all passed because they held the pen at the identical coordinate every frame,
which no digitiser has ever done. `ShapeSnapGestureTest` now has a hold that jitters and drifts,
and that test fails under the old rule.

### 10.2 Scrolling past the last page adds one

In paged mode a note ended at a hard edge: the clamp refused to pan past the last page, so a
reader who kept scrolling got nothing and had to go and find the add-page button. The button stays,
because a gesture nobody discovers is not a feature, but scrolling on now continues the paper.

What is measured is not "is the view at the bottom" - which is true for as long as you are reading
the last page - but *how much pan the clamp had to refuse*. That is zero until the edge is reached
and grows only while the user keeps pulling, so reading can never trigger it. `ScrollPastEnd` holds
both halves: the refusal, and the gesture that accumulates it.

Three deliberate silences, each of which would otherwise be a page appearing from nowhere: the top
edge (pulling the first page down asks for nothing), the infinite canvas (no end to pull past), and
a canvas shorter than the view, where the clamp is *centring* rather than holding - without that
exclusion a pinch on a zoomed-out note would add pages.

One drag adds one page, however far it is pulled. The alternative - a page per threshold crossed -
makes a single long pull add a chapter, and it depends on a recomposition landing between two
pointer events to stop, because it is the page already added that stops the clamp refusing.

Measured in screen pixels rather than points: this is a finger crossing glass, and a gesture that
needs four centimetres of drag zoomed in and four millimetres zoomed out is two different gestures.

### 10.3 The page setup sheet showed stale values

Reported as: *when I change the page setup, the menu of that does not update until I go back to the
page and open the menu again.*

Exactly what the code said. The sheet's state was `PageInfo?` - the page *as a value*, copied when
the menu item was tapped - so changing the size or the background updated the document, the layout
and the canvas, and left every control in the sheet reading back the page as it had been when the
sheet opened.

It holds the page's id now and resolves it from the live page list on each composition. The same
bug fixed the apply-to-all-pages button, which was applying the background the page had on open
rather than the one on screen.

Worth noting as a class rather than an instance: this is the third bug in this project caused by
capturing a value where an id was wanted (the input handler's stale layout, the editor keyed by
slot rather than by tab, this). All three looked right in a review.

