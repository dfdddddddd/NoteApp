# Architecture

This document explains the decisions that are expensive to change later. Mechanical detail about
the file format lives in [FORMAT.md](../FORMAT.md); this is about *why*.

---

## 1. The shape of the codebase

```
core/            Kotlin Multiplatform, no Android imports anywhere
  commonMain     document model, file format, library index, autosave, settings
  jvmSharedMain  DEFLATE + system clock, shared by the Android and JVM targets
androidApp       Compose UI
  commonMain     every screen, the texts and icons
  androidMain    S Pen, ML Kit, recorder, sign-in, Android's PDF writer
  skikoMain      shared by every system that is not Android
  desktopMain    Windows and Linux: window, files, folders, PDFBox
  iosMain        iPad and iPhone: files, Pencil, PDFKit, keychain, sound
iosApp           the Xcode project, and what has to be Swift: the start, and AES-GCM
```

`core` holds everything that is a *fact about documents* rather than a fact about a screen. The
test for whether something belongs there: would an iOS build need its own copy? A page size, a
stroke codec, a sort order and a trash retention window would not. A low-latency ink surface would.

The app module does use `expect`/`actual`, for what a screen needs from its system: files, sharing, the cursor,
PDF pages. What a system cannot do at all is a flag in `Features` (`platform/Screen.kt`), and the menus and
settings leave it out. See [milestone 12](milestones/M12-desktop.md).

### 1.1 No `expect`/`actual` in the core

The shared core has none. Instead it asks for five things:

```kotlin
data class CoreConfig(
    val fileSystem: FileSystem,   // Okio
    val libraryRoot: Path,
    val clock: Clock,             // one method: nowMillis()
    val deflate: Deflate,         // may decline; the format then stores uncompressed
)
// plus a SQL driver, provided by each platform's DI module, and:
interface GlyphMetrics {          // milestone 4: how wide is this text in this face
    fun advances(text: String, from: Int, to: Int, style: MetricsKey, into: FloatArray)
    fun lineMetrics(style: MetricsKey): LineMetrics
}
```

Two payoffs. The whole module tests against Okio's in-memory filesystem, a hand-driven clock and
deterministic font metrics, with no emulator and no device — which is why 848 tests run in seconds
and why none of them is flaky. The desktop app of milestone 12 supplies these
five things and compiles the rest unchanged, and so does the iPad app, rather than gaining a parallel set of `actual`
declarations that can drift.

`GlyphMetrics` is the one that needed a judgement. Text layout *could* have been handed to each
platform wholesale, but then line breaking, pagination, caret movement and hit-testing would be
written once per platform and tested nowhere. Injecting the measurement instead keeps every
decision in shared code and leaves the platform with the one job it cannot delegate. What that
does *not* buy is confidence that a particular sentence in a particular face wraps where a user
expects; that is checked on a device.

The one intermediate source set, `jvmSharedMain`, exists because Android and the JVM genuinely
share a `java.util.zip` backend. Everything else is injected.

---

## 2. The document model is an operation log

This is the decision the rest of the project rests on.

### 2.1 Why not a mutable tree

A tree of pages and strokes that gets mutated in place is the obvious model and it is a dead end
here, because three separate requirements all need the history:

* **Sync without losing edits.** Two devices edit a note offline. With mutable state the only
  options are "pick a winner" (loses work) or "ask the user" every time. With a log, the merge is
  defined.
* **Real-time collaboration** (milestone 13) needs operations on the wire. Deriving them after the
  fact from a mutated tree is guesswork.
* **AI as reviewable diffs** (milestone 14) needs proposed changes to exist as something other than
  "the document, but different".

Adding a log afterwards would mean rewriting every feature built against the tree. So the log is
there from the first commit — the spec is explicit that this is required, not optional.

### 2.2 The whole model, in one paragraph

A document is a **map of objects, each a map of last-writer-wins registers**. There are exactly two
operations: `create` (an object with a type and optional initial fields) and `set` (one field, LWW).
Deletion is `set deleted = true`. Parenting is a field. Ordering is a field holding a fractional
index. Moving, recolouring, resizing, erasing, restoring and retitling are all `set`.

That structure is a join-semilattice, so applying the same set of operations in any order on any
device yields the same state. `DocumentStateConvergenceTest` checks it by replaying thousands of
randomised histories in random permutations and comparing results, rather than asking the reader to
take it on trust.

### 2.3 Why ordering is fractional

Page order, z-order and list order all have to survive two devices inserting at the same place
while offline. An integer index cannot: both pick 3, and merging has to shift one of them, which is
an edit nobody made. A fractional key always subdivides, so an insert is **one assignment to one
object** and never touches a neighbour — which is what lets ordering be an ordinary LWW field and
keeps the model down to one CRDT primitive.

Appending uses the operation's own Lamport counter encoded behind a digit-count prefix, so keys grow
logarithmically: the 10 000th stroke on a page has a 5-character key, not a 300-character one. That
distinction matters — order keys are stored in the document and synced.

### 2.4 Why stroke geometry is immutable

A stroke's samples are written once and never changed. Erasing tombstones it; partial erasing
tombstones it and creates fragments. So the large, interesting data can never be in conflict, and
duplicating a page can share the geometry files instead of copying megabytes.

### 2.5 Known limits of the model

**Last-writer-wins does not merge concurrent text editing.** If two people type in the same
paragraph at once, one paragraph wins whole. That is correct for every other object this app has —
a stroke, a page, a background, a transform — and wrong for a shared paragraph, which needs a
sequence CRDT (RGA or similar) keyed per character.

Milestone 4 chose its granularity knowing this: a paragraph per object bounds the damage to one
paragraph rather than a document, and makes two people editing *different* paragraphs merge
correctly, which is what single-user multi-device sync (milestone 9) actually needs. It does not
remove the limit. Milestone 13 was built with it: the text that lost is kept and offered. Removing it means changing what a text
object is — a format change, not a layer above one.

That lands with the rich-text work. The operation schema has room: a new operation kind is
additive, and §6.2 of FORMAT.md explains why an older build meeting one does not lose data. Until
then, concurrent editing of one note's *text* is last-writer-wins at paragraph granularity, and
sync surfaces a conflict rather than merging silently.

**Undo is per session, not persisted.** Restoring a stack across restarts would mean replaying
intents against a document that may have changed elsewhere meanwhile. Version history (§3i) is the
durable mechanism.

---

## 3. Saving

There is no save action and nothing schedules one.

```
pen up
  → write stroke geometry to strokes/<dataId>.stroke, flush
    (with the notes in Documents: to the app's own storage, and half a second later to there)
  → append one transaction to journal.oplog, flush
  → return
```

Both steps are appends of a few hundred bytes to the end of a file. Nothing already written is
touched, so the cost does not grow with the size of the note. A separate `AutosaveController`
occasionally folds the journal into a snapshot to keep the *next open* fast; that is compaction, not
saving, and it never runs inline with input.

Three details carry the weight:

* **Write ordering.** Geometry is durable before the operation that names it. The reverse order
  would let a crash leave a stroke whose points do not exist — a hole in a drawing. This way a
  crash can only leave an unreferenced file, which is invisible and gets collected. With the notes in
  Documents, where one small file takes 13 ms, "durable" means in the app's own storage at first:
  see `NewInk` and [M10, 1.11](milestones/M10-performance-accessibility-release.md#111-lifting-the-pen).
* **Transaction framing.** One frame is one transaction, length-prefixed and checksummed, so a
  torn write is discarded whole. A stroke is never half-applied.
* **Flush, not fsync.** Flushing hands the bytes to the kernel, which survives the app being
  killed — the case the acceptance criteria name. `fsync` would cost milliseconds per stroke and
  only adds protection against sudden power loss. That gap is recorded in KNOWN_ISSUES.md rather
  than paid for on the pen path.

### 3.1 Why a note is not simply a ZIP while open

`.inknote` is a ZIP, and that is the right container for export, import, sync and backup. It is the
wrong thing to edit: adding one stroke means rewriting the archive, which for a 200-page note is
tens of megabytes per pen lift. So an open note lives unpacked in a working directory, and the ZIP
is produced on demand. FORMAT.md §1 specifies both.

---

## 3a. Ink

### 3a.1 Raw samples in, rendering decisions out

A stroke is stored as the samples the digitiser reported, plus engine-neutral brush parameters.
Nothing about how it *looks* is stored. Stabilisation, the pressure curve, the tilt response and
the silhouette are all computed on the way to the screen, by shared code, from the same functions
that drew the live preview.

That split buys several things at once. A stroke cannot jump when it is committed, because the same
code drew it before and after. Changing a pen's smoothing or pressure response re-renders existing
strokes instead of only affecting new ones. Handwriting recognition gets the real signal rather
than a filtered one. And the renderer can be replaced — `androidx.ink`, PencilKit, Metal, a desktop
canvas — without touching a single stored byte.

### 3a.2 Stabilisation that does not lag

Smoothing is usually implemented causally: each output depends only on past input, so the ink is
always behind the pen. `StrokeSmoother` uses a **centred** window instead, which has no phase
shift, and shrinks the window towards the stroke tip so the last sample is untouched. The ink
therefore always reaches the pen, and the tail firms up as more samples arrive. There is no
separate code path for a live stroke; edge shrinking handles both.

### 3a.3 Erasing cuts, it does not mask

Partial erasing splits a stroke into fragments that are themselves ordinary strokes of raw samples,
with the cut interpolated to the eraser's edge. Masking pixels would break three promises: it is not
resolution-independent, it cannot be stored as input points, and it cannot be undone cleanly.

### 3a.4 One gesture, one undo step, visible immediately

These pull against each other. Committing as the eraser moves gives feedback and thirty undo steps
for one sweep; committing only on release gives one step and no feedback. `InkSession` resolves it
by committing once, on release, while telling the renderer what the result *will* be — which
strokes are already gone and which fragments will replace a cut one.

### 3a.5 Input decisions are logic, not UI

Palm rejection and stylus-button mapping decide whether the app is pleasant or infuriating to write
on. They are also pure functions of pointer type, button state and a couple of preferences, so they
live in `InputRouter` in the core where every combination is enumerated in a test — rather than
inside a gesture handler where they could not be.

Two orders of palm rejection matter, and only one of them is expressible there: a finger arriving
while the pen writes is the router's job, and a hand already down when the pen arrives is the
handler's, which cancels the finger's gesture rather than committing a stray mark.

### 3a.6 One silhouette per stroke

Variable width cannot be drawn by stroking a path, and a draw call per sample would be millions of
calls for a large note. The outline builder turns a centre line with per-point widths into a
fillable polygon, in the core so it is tested and shared; the platform does one `drawPath` per
stroke. Paths are built in **page space** and the viewport is applied as a canvas transform, so
panning and zooming change two floats rather than every path on screen.

### 3a.6a A stroke is a union of quads, not one ribbon

The obvious silhouette is a single closed ribbon: out along one edge, back along the other. It is
wrong wherever a stroke crosses itself. The two passes are wound in opposite directions, so under
the non-zero fill rule their winding numbers cancel and the overlap is left unfilled — the stroke
shows the paper through itself. The calligraphy pen hits this on any stroke that doubles back,
because its offset is a fixed chisel angle rather than a rotating normal, so reversing direction
flips the ribbon over.

So the same ribbon is emitted as one quad per segment, each wound the same way. Adjacent quads
share their joint edge exactly, so the filled region is unchanged wherever the ribbon was already
correct; overlaps now add instead of cancelling. It remains one path and one draw call, which is
what keeps translucent ink from darkening where a stroke crosses itself.

`StrokeOutline.windingNumberAt` states the invariant directly — it *is* the non-zero rule — so
"no interior point of a stroke has zero winding" is a property the core can assert without a
screen.

### 3a.6b Corners are not bends: where quads stop sharing an offset

Each sample's offset was shared by both quads meeting there — half a width along the bisector of
the turn — which is what makes the ribbon seamless. A device found both ways that fails as the turn
grows.

It **inverts**: at a reversal the averaged direction collapses, the offset ends up along the line
instead of across it, and the quad becomes a bowtie whose two lobes wind oppositely — so one
subtracts the other and the stroke punches a white hole in itself. A pen held still jitters in
every direction and bowtied nearly every quad, which is why pausing showed spots as well as
turning.

It **pinches**: a bisector offset places the edge `halfWidth * cos(turn / 2)` from the centre line,
so the ribbon narrowed at every bend, by a fifth of its width at seventy degrees. That had always
been true and had never been noticed.

A sample is now a *corner* when sharing would pinch it by more than `JOIN_TOLERANCE_POINTS`, or
when the turn exceeds `CORNER_TURN_DEGREES` whatever the width. A corner's two quads each use their
own segment's normal — across that segment by construction, so full width to the butt end and no
bowtie possible — and a round join polygon covers the wedge their butt ends leave. Round caps close
the ends of the stroke.

The alternative, using each segment's own normal everywhere, was tried first and is worse: butt
ends leave that wedge at *every* sample, which at the few degrees per sample an ordinary curve
turns is a hairline crack down the outside of every stroke in the note. Closing it means a join per
sample and three times the geometry. Sharing the offset wherever the pinch cannot be seen costs
nothing, and real handwriting is almost all such samples.

Two things make this checkable without a screen. `windingNumberAt` is the non-zero rule, so the
core can assert "no point within half a width of the centre line has zero winding" directly; and
since milestone 4 the Compose painter can be pointed at an `ImageBitmap` under Robolectric's native
graphics mode, so the same question can be asked of real Skia pixels after a real stylus gesture.
Both suites fail against the previous geometry.

### 3a.7 One renderer, two surfaces - and since milestone 3, one input handler

Ink is drawn by two surfaces: Compose, and a front-buffered `LowLatencyCanvasView` that puts the
live stroke on screen without waiting for a frame swap. They are not two renderers. Page painting
(`core/render/PagePainter` against a `PaintTarget`), stroke outlining and alpha banding all live in
the core, so both surfaces execute the same geometry code and a stroke is identical either way.
That is deliberate: the alternative — a library's in-progress renderer handing over to ours at
commit — makes the stroke's appearance depend on two implementations agreeing, which cannot be
verified without a device.

A front buffer is **preserved**: you may add to it, never un-draw. Centred stabilisation, meanwhile,
keeps moving a sample until it has both neighbours. So only the *settled* prefix of a stroke
(`StrokeSmoother.settledIndex`) may go to the front buffer, and the unsettled tip waits for the next
ordinary frame. The low-latency path therefore trades stabilisation radius against latency, and the
trade is listed in `KNOWN_ISSUES.md` rather than hidden.

The Compose surface is itself three layers - the note, the stroke under the pen, the selection and
ruler - and a pen sample repaints only the middle one (`CanvasRepaint`). The note's layer is kept as
a finished picture meanwhile. The live stroke is built in pieces whose geometry has settled and one
short end that has not (`LiveInkBands`), so its cost per frame does not grow with its length.

---

## 3b. The canvas

### 3b.1 Three canvas modes, one coordinate space

A note is paged, endlessly scrolling, or an unbounded canvas. Those are genuinely different
products - different extents, different typed-text models - and the obvious implementation gives
each its own view. That was tried, in a sense: milestone 2 drew paged notes as a `LazyColumn` of
pages, and that shape could carry none of the rest. A list item has no transform, so zoom had
nowhere to live; an infinite canvas is not a list of anything; and the list competed with the pen
for the gesture, which is what made vertical strokes disappear.

So all three modes resolve to the same structure. `CanvasLayout` places pages into one continuous
coordinate space, and a single `Viewport` maps that space to the screen. Paged mode is the special
case where the pages happen to be bounded and stacked; an infinite note is one page whose extent is
derived from the ink. There is no per-mode drawing code and no per-mode input code.

Two details make this work rather than merely look tidy:

- **A page's origin is separate from its paper.** The origin is the coordinate system a stroke's
  points are relative to and never moves; the paper grows outwards as the ink does, and on an
  infinite canvas it extends to negative coordinates. Conflating them would make every stroke on
  the canvas appear to shift each time the note grew.
- **A page's own viewport is the canvas viewport with its origin moved** (`PlacedPage.viewportIn`).
  Every renderer written for milestone 2 took a viewport, so all of them work unchanged.

### 3b.2 Clamping is logic, not polish

"Don't let the user throw the page off the screen" sounds like a UI nicety and is the difference
between a canvas that feels like paper and one that feels broken. It is also pure arithmetic over a
rectangle and a transform, so it lives in `CanvasNavigation` where it is tested, alongside fitting,
resetting, page snapping and jump-to-content. The infinite canvas is deliberately *not* clamped:
panning into empty space is how a mind map is explored, and the answer to getting lost is the
minimap and a jump-to-content button, not a fence.

### 3b.3 Level of detail, and tiles for a crowd

The spec asks for bitmap tiles cached per zoom level. Three quarters of that is in place - a
spatial index from milestone 2, culling at page and stroke level - and the fourth quarter was built
and then removed. Tiles pay off when they persist across frames and only a few are new per frame,
which describes panning and not zooming; and rasterising a screenful at the start of a gesture
costs more than drawing the strokes once, so the cache would make the first frame of every pinch
worse.

The real cost at low zoom was building outlines: a stroke two pixels across was being rendered as a
two-hundred-point filled silhouette. `LevelOfDetail` matches the geometry to what can be seen - a
sub-pixel-wide stroke becomes a simplified centre line, a two-pixel stroke becomes a dot, a
sub-pixel stroke is skipped - and the result is cached per *octave* of zoom (`ZoomBuckets`) so a
pinch does not throw it away. Both renderers ask the same shared question, so they degrade
identically.

**This reasoning was half wrong.** A device report of an infinite
canvas going laggy as it filled up turned up three ordinary defects (recomposing the editor on
every pan sample, music-staff ruling that walked the page rather than the clip, and a path cache
whose single 4 096-entry pool a zoomed-out canvas exceeds within one frame) - all fixed. What is
left is the part the argument above got wrong: level of detail makes each stroke cheap but does
nothing about *how many* there are, and on an infinite canvas zoomed out, every stroke in the note
is legitimately on screen. Cheap times fifty thousand is still fifty thousand draw calls, and no
cache of geometry helps, because the geometry is not what is expensive - re-rasterising it every
frame is.

The objection to tiles still stands for *zooming*, and that is why they are tiles of finished ink
with the live stroke composited on top, rather than a snapshot of the whole scene. Milestone 10 built
them. `InkTiles` in the core is given what is in view and answers, for each page, with a list of parts
to draw: a picture with the piece of the page it covers, or strokes. Its one promise is that together
the parts show every stroke exactly once, whatever changed since a picture was painted, and a random
test holds it to that. During a pinch the old pictures are scaled, and the new zoom is swapped in when
all of its tiles in view are ready. Below 150 strokes in view it answers "the strokes", and up to
300 it does so whenever it has nothing as sharp as they are. `InkPictures` paints on a background thread with the same painter the
low-latency surface uses, so the two surfaces and the pictures cannot drift apart.
See [the record](milestones/M10-performance-accessibility-release.md).

### 3b.3a Ink is clipped, never trimmed

A stroke that runs off the paper keeps every sample the digitiser gave it; what stops at the edge
is the *drawing*. `CanvasLayout.inkClip` is the one place that decides what each mode holds ink
inside, and both renderers apply it in screen space before the page's own transform, so it costs
one rectangle rather than something every path has to carry.

The alternative - clamping the samples as they arrive - was rejected on the second priority in the
spec. Trimming is irreversible: widen the paper, or convert a paged note to an infinite one, and
the rest of the mark has to still be there. Clipping is a rendering decision and can be taken
back; trimming is data loss that looks like a feature.

The modes differ because their edges differ. Infinite scroll clips only across its fixed axis:
along the scroll axis the paper extends past the lowest stroke, but not until that stroke is
committed, so clipping there would cut the line off under the pen and let it reappear.

### 3b.4 A selection is a transform, not a rewrite

Moving a selection could rewrite every sample and save new geometry files. That would be simpler to
render and wrong three ways: dragging a page of handwriting would rewrite megabytes, it would break
the property that a geometry file is immutable and therefore shareable between a page and its
duplicate, and every nudge would be a new file rather than a changed field.

So a transform is stored on the stroke (`StrokeTransform`) and applied *once*, when
`PageInkCache` loads it. Everything downstream - the renderer, the eraser, the lasso, bounds,
export - sees transformed samples and needs no knowledge of transforms at all. A duplicate is a new
object pointing at the same geometry with a different transform, which is why duplicating a densely
drawn selection costs a few hundred bytes. It is also the shape a later CRDT merge needs to
reconcile two people nudging the same stroke.

### 3b.5 Shape recognition is thresholds, so it is tested rather than tuned

Hold the pen still and a stroke settles into a shape. Every part of that is a threshold, and the
one that matters most is telling a polygon from a circle - which corner counting cannot do, because
at any tolerance that keeps a hexagon's corners a circle also comes back with six or seven. What
separates them is whether the samples *lie on* the straight lines between those corners, measured
against the edge length so the answer does not depend on the shape's size or how densely the pen
sampled it. Every threshold in `ShapeSnapSettings` carries the measurement it came from.

The snap is shown before the pen lifts and released if the pen moves on, because a snap that only
appeared after release would be a surprise and one that latched would trap a user mid-stroke.

"Moves on" needs two radii rather than one, and that distinction came from a device. Settling and
escaping are different questions: before the shape appears, any wander outside 2 mm restarts the
hold, because holding still is what is being asked for; once it is on screen it takes 8 mm of
deliberate travel to lose it. With one radius for both, a hand holding a pen against glass crosses
it within a frame or two and the shape vanishes as fast as it appears. See M3 §10.1.

### 3b.6 Pulling past the end asks for a page

A paged note ends at a hard edge, and `ScrollPastEnd` turns pushing against that edge into "add
another page". What it measures is the pan the *clamp refused*, not whether the view is at the
bottom: the second is true for as long as you are reading the last page, the first only while you
are pulling. That difference is the whole design, and it is why reading can never trigger it.

It stays silent at the top edge, on an infinite canvas, and whenever the canvas is shorter than the
view - there the clamp is centring rather than holding, so every pan is refused and a pinch would
otherwise add pages. One drag adds one page, so the rule can be stated in a sentence.

## 3c. Typed text

### 3c.1 A paragraph is an object, and why that was forced

The operation log has exactly two operations and neither is a character-level edit (§2.1). So the
granularity of a text object determines the cost of a keystroke: a body held in **one** field is
rewritten in full every time a letter is typed, which for a forty-page chapter is 80 kB in the
journal per letter.

A paragraph per object makes a keystroke one field write on one object, and paragraph insertion,
reordering and deletion fall out of `parent`, `order` and `deleted` with no new machinery — the
reducer is untouched by milestone 4. A test asserts the consequence directly: typing into the last
of twenty paragraphs writes one operation.

The limit this leaves is in §2.5 and is the thing to argue about before milestone 13: two writers
in the *same* paragraph resolve last-writer-wins over the whole paragraph. Two writers in different
paragraphs merge, because they are editing different objects.

### 3c.2 Layout decides, the platform measures

Everything that *decides* anything about text — where a line breaks, how it is aligned, where the
caret goes for a tap, how tall a table row has to be — is in the core. The platform answers one
question: how wide is this string in this face at this size.

Three details of that interface earn their keep. It fills an array rather than returning a width,
because measuring a 2 000-character paragraph one character at a time across a platform boundary is
two thousand calls. It reports one advance per UTF-16 code unit with zero for a trailing surrogate,
so a prefix sum over any range is that range's width — which turns caret positioning into a lookup
rather than a re-measure. And its cache key is only the part that changes a glyph's width, so two
runs differing in colour alone share one entry.

### 3c.3 Styles are overrides, not copies

A character style stores only what it overrides; null means inherit from the paragraph's role. That
is not tidiness. If a run the user merely emboldened also carried a copy of the font family and
size, a later change to the body style would leave that run behind, and the file would hold a full
style record per word.

It has one consequence worth knowing: turning a property *off* is ambiguous. On body text, off
means removing the override; inside a heading, whose role is already bold, off means an explicit
`false`, because that is the only way to say "not this word". Getting that wrong leaves runs in the
file that no longer follow the style they came from.

### 3c.4 Flowing text is linked frames

A chain head owns every paragraph; each continuation frame renders a later slice of the same list.
The alternative — moving the paragraph that no longer fits onto the next page — turns a keystroke
into a reparenting operation and makes a paragraph growing across a page boundary bounce between
two parents.

A frame usually starts mid-paragraph. Rather than teaching the layout engine to begin at an offset,
the first paragraph of a continuation is sliced and the shift recorded on the frame; `toDocument`
and `fromDocument` are the only places that shift is applied, which is what stops a caret on page
three being recorded as a caret on page one.

### 3c.5 Durability per keystroke, undo per burst

Every keystroke is its own transaction, so the journal is flushed per letter and a crash loses at
most the one in flight (§3). Undo, though, folds a burst into one step through a coalesce key on
the recorded transaction. The two are independent on purpose: coalescing changes how far one press
of undo goes back and nothing else.

Where a burst *ends* is the editor's decision rather than the undo stack's, which keeps the clock
out of the undo stack and makes "a pause, a caret move, a style change or a split starts a new
one" a tested rule rather than a timer buried in a data structure.

### 3c.5a Arranging a box or a table is a control, not a canvas gesture

A text box and a table are placed by a `Transform`, and a table's shape is its column widths and
its row minimum heights. All three have been in the document model since milestone 4; what arrived
after a device report is a way to reach them with a finger.

The handles are an overlay above the canvas rather than a mode inside the input handler. The
handler's job is deciding between drawing, erasing, selecting and panning, and dragging a box is
none of those - it is a control, like the zoom buttons, and it has to be visible to be found at
all. So the canvas layer is untouched and the overlay is ordinary Compose.

Two properties of it are worth keeping if this code is rewritten. A drag is measured from the
transform the object had when the drag *began*, because accumulating per event makes the clamp at
the page edge permanent - out to the margin and back would not return. And every position is
computed in the *layout* phase (`Modifier.offset {}`), not in composition, because they all derive
from the viewport, which changes on every frame of a pan.

### 3c.5b A selected object is not a caret

The caret says where typing goes; a *selection* says which object the handles, the lock and the
style sheet are about. Keeping them separate is what lets a table stay reachable after you tap away
from it, lets a lasso pick one, and lets a locked object be selected but not typed into.

Picking is pure and shared (`ObjectPick`): the smallest candidate under the point, or the smallest
one the lasso touches. A lasso only has to *touch* a placed object, which is deliberately not the
rule strokes are picked by - a stroke is a line, a table is a block the size of half a page.

A lock is a field on the object, enforced in the document's own edits rather than in the UI, because
a lock the handles honour and a keyboard shortcut ignores is not a lock.

### 3c.5b-i The object menu, and holding a table on its page

A selected box or table carries a menu (Edit, Lock, Export, Delete) in a dark pill above it. It is
plain Compose with no popup, so it is testable, and it is placed by a custom `Layout` in the layout
phase so it follows a pan without recomposing.

A table is held *entirely* on its page by `TableConfinement`, where a text box may still hang into
the margin - because a table's every column matters. The rule is applied in the controller on the
proposed value, not in the handles and not in the document: the controller is the one place every
route passes through *and* that knows the page. Delete, like every other change, is refused for a
locked object in the document itself.

A handle's gesture takes its anchor when the drag *starts*, never from the composition it was first
built in; see M4, "A bug found on the way".

### 3c.5b-ii Typing into an object is a mode

Tapping a box or table only selects it. Typing happens while the menu's *Edit* is on
(`NoteTextController.editModeObjectId`), and while it is on every pointer on that object types - the
pen included - and when it is off the pen draws over the table. It is a flag and not a consequence
of where the caret is, because the text tool also puts a caret in a box and there a pen stroke
should still draw. The mode shows on the object (heavier outline, faint wash) and in the menu
("Done"), so it is never only in one place.

### 3c.5b-iii Gestures on text

A scribble erases (or is off); a double-tap does Select, Remove or toggles the eraser. Chosen in
settings, off by default. The
split is the same as for shape snapping: the *session* (core) decides **that** a gesture happened -
`ScribbleDetector` on a stroke that has just ended, a tap-pair detector for the pen - and a callback
says what is **under** it, because the session knows ink and not typed text. A scribble that was acted
on is not committed, so it leaves no mark; one with nothing under it is an ordinary stroke.

A stroke is read twice. Over the user's own handwriting a zigzag needs little proof of its own - it is
being done *to* those strokes, which writing never is - so the lenient reading applies; with nothing
of theirs under it, only the strict one can act on typed text. The strictness exists to stop writing
being taken for a scribble and is moot where there is nothing to act on.

`TextTargets` (core) turns a point or an area into a word range, widened to whole words and trimmed of
spaces, over the layout's own geometry so it is tested against fixed metrics. Removal enters the
frame through the controller's one `enter()` door, which is what refuses a locked table.

A pen double-tap has to take back the first tap's dot, which was committed before anything could know
it was the first of two. That is an undo guarded by the document's operation count, and a redo if
nothing was under the tap - so two dots, an ellipsis included, stay what they were.

### 3c.5c Exporting a table

A picture of a table is drawn by the canvas's own painters (`drawTableForExport` for the table and
its typed text, `drawInkLayer` for the pen strokes over it, in the canvas's own order), never by a
second renderer, so it cannot drift from what the table looks like. A spreadsheet carries any ink as
a transparent picture laid over cells sized to match the table. A spreadsheet is written by
`XlsxWriter` - a hand-written zip of five XML parts, which is the one place this project prefers
hand-rolling to a dependency, and the file says why at length. Both go out through the share route
the note exporter already owns.

### 3c.6 Keys and pointers are tables, not switch statements

Shortcuts and mouse rules are decisions over a handful of named inputs, exactly like palm rejection
(§3a.5), and they are wrong in the same invisible way: Ctrl-B typing a letter, Tab indenting
instead of moving to the next cell, a bare P selecting the pen while someone types "page". So keys
are named rather than numbered, commands are named by intent rather than by key, and two properties
are asserted over the whole table: no two shortcuts collide within a context, and nothing that
would type a character is also a command.

Naming commands by intent is also what makes remapping a stored map rather than a rewrite, and what
lets one command be reached from a key, a menu and a toolbar button.

---

## 3d. The workspace: tabs and panes

### 3d.1 A tree of panes, and why nothing else works

What is on screen is one value: a tree whose leaves are tab strips and whose branches are splits
(`core/workspace/Workspace.kt`). A flat "left pane, right pane" would model one screenshot of the
feature; the tree gives nesting, three panes and - the part that earns it - a single closing rule
that works at any depth: a leaf that loses its last tab is replaced by its sibling. Closing a tab,
closing a pane, moving the last tab out of a pane and deleting a note from the library all come out
right through that one rule, and none of them knows about panes.

This is also why no navigation library was adopted. The ones that come close model a stack of
screens; there is no back stack here, and "where am I" is a serialisable value rather than
navigation state. See `docs/DEPENDENCIES.md`.

### 3d.2 Every structural rule is a pure function

`WorkspaceEdits.kt` takes a workspace and returns a workspace, and every edit ends by restoring the
invariants (`Workspace.normalised`). The Android layer owns no structural state at all: the view
model holds the store, labels tabs from the library index, and turns a key command into an edit.

Two things follow. The whole feature is tested on the JVM, including the cases a device would be
needed for otherwise - a note deleted while a tab points at it, a session file from a newer build.
And session restore is a file read rather than a reconstruction, because what the screen shows is
exactly what was stored.

An edit that cannot be done returns the workspace unchanged rather than approximating. The app asks
first (`canOpenIn`, `canSplit`, `hasRoomForAnotherPane`), so a button is disabled or absent instead
of being tapped and ignored.

Those questions divide the same way the layer does. Whether the *tree* allows a split is
`Workspace.canSplit(paneId)`, which is pure. Whether there is *room* for it is
`WorkspacePolicy.splitFits(paneExtentDp)`, which needs a measurement, so the Android layer reports
each pane's size in dp as it is laid out (`WorkspaceViewModel.setPaneExtent`) and the policy answers
from that. The policy is still shared code, so the menu, the drop zones and the keyboard shortcut
cannot disagree about the answer - only the number comes from the platform.

### 3d.3 Two views of one note, and what repaints them

A note can be open in two panes - the library's "open beside this one" does it, and so does opening
the same note again in the other pane. (Splitting itself *moves* the tab; it copied at first, and a
device overturned that.) `NoteSessions` already handed out one writer per note and counted holders,
so two editors on one document was safe - but each editor keeps derived state (the page list, the
stroke count, how far the canvas reaches) that it recomputes when *it* edits something, so a stroke
drawn in one pane did not appear in the other.

`NoteDocument.revision` is a `StateFlow` bumped once per committed transaction, undo and redo
included. An editor collects it and refreshes when it moves; because a `StateFlow` collector is
dispatched rather than called synchronously, an editor that caused the change has already recorded
that revision by the time it runs, and skips. That is what keeps the cost off the pen path.

The revision is also read inside the canvas's draw block. A stroke drawn in the other pane leaves
the page list and the layout identical, so nothing the draw lambda captures changes and the memoised
lambda would never be invalidated - the same fault milestone 4 found with the text layer, reached
from a different direction.

### 3d.3a Collapsing an emptied pane is an edit, not an invariant

A leaf that loses its last tab is replaced by its sibling. That used to live in `normalised`, the
function every edit and every load ends with, which made "there are no empty panes" an invariant -
right while an empty pane could only be an accident.

It cannot be an invariant any more, because an empty pane is now something a user asks for: the back
arrow leaves one, and splitting a single-tab pane moves that tab out and leaves the pane it came
from on the library. So collapsing moved to the edits that actually empty a pane, and each of them
names the pane it emptied (`prunedIfEmpty`). The naming matters: pruning *every* empty pane would
mean closing a tab in one pane silently removed an empty pane somewhere else.

What `normalised` still collapses is a split with both halves empty - two library panes showing the
same thing, which no gesture produces and only a stale file can hold.

### 3d.4 A pane can show the library without closing its tabs

`Pane.Leaf.activeTabId` being null means *the library*, with the pane's tabs still in the strip
above it - not "no tabs". That is what the back arrow does, and the first version of it closed the
tab instead, which threw away the note and the place you were reading in it every time you went to
look at the library.

The same state covers a pane that genuinely has nothing in it, and a stored active tab whose note
has been deleted: both show the library, which is the one thing a pane with no note on screen can
usefully be.

### 3d.5 The toolbar belongs to the window, the title bar to the pane

With two panes open there were two pen toolbars, each half a window wide. The pen toolbar is now
the window's - one, whole, acting on whichever pane has the keyboard - while each pane keeps its
own title bar, because a title bar is per-note by nature: it carries that note's name, its page
count and its own menu.

The division has one consequence worth knowing: anything the toolbar needs about *where the view
is* has to be reported back out of the pane, because the toolbar is no longer inside the pane that
knows. "Clear this page" is the case that exists today (`UiState.currentPageId`).

### 3d.5a One set of controls, and pictures that are kept

Every screen is made of the pieces in `ui/components/Controls.kt` - card, menu row, pill, setting row,
sheet - and takes its colours from `appColors`, which is worked out from the Material scheme. A
colour or a corner radius written into a screen is a mistake.

The library's picture of a note is drawn by the same painters as the page and the exports
(`previews/NotePreviewDrawing.kt`), once for each version of the note, and kept as a file in the
cache folder named after the note, its last change, the page and the paper. So a row never draws a page, and nothing has
to be told when a picture is out of date: a changed note asks for a different file.

### 3d.6 The session file is not the settings file

`session.json` is where the user *was*; `settings.json` is what they *chose*. Different lifetimes,
different failure modes: losing a preference is annoying, losing the session loses nothing, because
every note is already on disk. Keeping them apart lets the session be written often and the
preferences rarely.

Writes are explicit. A pan changes a tab's view anchor every frame, so `set` only updates memory and
`flush` writes if anything changed; structural edits flush at once because a lost tab would be
noticed, and view anchors ride along on the next flush or when the app stops. A tab's view is stored
as a canvas-space centre and a zoom rather than as a viewport, because a viewport's pixel offset
means "the top left of a window of this exact size" and would restore to somewhere else in a rotated
or resized pane.

## 3e. Objects, assets, scanning and PDF

Milestone 6 added things a note holds that are not strokes or text. The decisions are argued in
[the milestone document](milestones/M6-objects-and-pdf.md#4-decisions-worth-knowing); the shape of
them is this.

### 3e.1 A big thing is a file, and the document holds its name

A picture or a PDF is a file under `assets/`, named by the SHA-256 of its content. The document holds
only the name, on an `image` or `pdfPage` object, so the journal stays small however large the file,
the same photo is stored once however often it is placed, and moving or resizing it is a transform
write like any other. Three rules carry over from strokes, because they are the same problem: the
file is written **before** the operation that names it (a crash may leave an unreferenced file,
never a reference to nothing); it is only deleted once **no object at all** names it - deleted ones
included, since undo and a merge both bring an object back; and a name read from a document is
**validated** before it reaches the filesystem, because documents come from imported packages.

### 3e.2 A new kind of object is a flag on an old one when it can be

A sticky note is a text box whose frame spec has a `fill`. Selection, typing, the keyboard, locking,
deleting, undo and the object menu all already work on a text box, so there is no second copy of any
of them to keep in step. Where a new type *is* needed - an image holds no text - it still goes
through the same selection, picking, locking and transform code: `ObjectPick` takes rectangles and
does not know what they are.

### 3e.3 Image processing is shared logic, and the camera is the only platform part

Finding a page, flattening it and removing the shadows are pure functions over pixel arrays in
`core/scan`, tested on synthetic photographs. Finding a page is *generate and score*: many candidate
outlines - from straight lines, from the frame, from bright regions - are judged by one measure of
how well their sides sit on real edges, so a new way of proposing outlines can be added without
touching how they are judged. The Android layer supplies bytes in and a bitmap out.
That is the same line the text engine draws: the platform measures, shared code decides. It also
means the scanner is ours, with no dependency to license, update or be unavailable without Google
services.

### 3e.4 A PDF sits beneath the page, never inside it

The imported PDF is drawn first and is never written to. Annotations are objects on a page whose
size is the PDF page's, so the PDF is always recoverable byte for byte and "remove my marks" is
"clear the page". `PdfRenderer` is native and cannot run in the JVM tests, so it is hidden behind a
three-method interface; the cache, the choice of resolution and the importer are tested against a
fake, and the adapter is the one part that is not.

### 3e.5 Slow things never run on the draw path

A picture is decoded, and a PDF page rendered, on a background dispatcher. The draw path asks a
cache; on a miss it draws a placeholder (or, for a PDF page, nothing - the paper is already white),
starts the work, and the layer calls back to repaint. Both caches are bounded by **bytes**, not
count, because the items differ in size by a factor of a thousand.

### 3e.5a One stacking order for everything that floats

Boxes, sticky notes, tables, pictures and placed PDF pages are drawn in a single order - their order
among the page's children - between the page's own flowing text (always beneath) and ink (always on
top). Both canvases ask the same function, `floatingObjectsOn`, so they cannot disagree about what is
in front. Bringing an object forward is one fractional-index write that puts it after the next
floating sibling, wherever the strokes between them are.

### 3e.5b Derived positions are derived, not stored

A picture anchored to text is drawn at its paragraph's laid-out top plus an offset. That position is
computed whenever it is drawn or picked and is never written back, for the same reason a growing text
box's height is not: writing it as text reflows would put one transaction per keystroke in the undo
stack for an object nobody touched. The stored transform is the last place a person put it, and the
fallback when the paragraph is gone.

### 3e.5c Ink attached to an object is a reference, decided where the platform knows the geometry

A stroke drawn on a sticky note carries a reference to it (`attachedTo`) and the note carries
nothing: the note's move, delete and page-duplicate each look up the strokes that point at it. The
*decision* - which note a new stroke is on - is the platform's, passed to the committer as a function
that returns each note's laid-out body, because only the platform knows how tall a note has grown;
the shared core owns the rule (the centre of the stroke, the topmost note) and applies it in the same
transaction as the stroke, so the stroke is never durable without its attachment.

### 3e.6 A template is layout; the user's work is not part of it

A template records paper, size and text boxes. It is applied by adding to a page and never by
replacing what is on it, so the worst a mistaken application can do is leave some extra boxes, and
one undo removes them.

## 3f. Export

Detail in [the record](milestones/M7-export.md). Four decisions worth keeping:

**The shared core decides *what*, the platform draws it.** `ExportPlanner` turns a note's layout
into sheets - rectangles of pages with a scale - and is pure and tested: it trims an endless note to
its writing, cuts a long one into sheets that tile, and scales a huge canvas to fit a PDF page. The
Android `PageSheetRenderer` then draws a sheet with the editor's own painters, so an export cannot
disagree with the screen. A picture and a PDF page are the same drawing into different canvases.

**One counting of a list.** `ListCounter` was lifted out of the layout engine; the screen, a Word
file and a text file number a list with the same code.

**Exporting a note is a job on a note id, not on an editor.** `NoteExportRunner` opens the note
through `NoteSessions` and builds its own drawing stack, so it sees every committed edit, leaves the
editor's main-thread caches alone, and works on a note nobody has open - which is what batch is.

**An annotated PDF is the original with marks over it.** The note is drawn without the PDF beneath
(`ExportLayers.MARKS_OVER_ORIGINAL`) and `PdfOriginalMerger` places each marks page over its
original; if that fails the export is redone with the PDF as a picture and says so.

---

## 3g. Recognition, search, audio, time

Detail in [the record](milestones/M8-recognition-search-audio-time.md). Decisions worth keeping:

**The engine is one file.** Everything about handwriting except the reading itself - which strokes
belong together, what changed since the last reading, where the text is stored, how it is searched -
is shared code tested against a fake `HandwritingRecognizer`. ML Kit is `MlKitRecognizer` and nothing
else imports it.

**Derived data lives in the note and can be thrown away.** `index/search.txt` and
`index/recognised.json` are rebuildable and stamped; the library database holds nothing that is not
in a note. The one thing that is *not* derived is `sessions.jsonl`, the record of time spent, which is
merged across devices by identity so nothing is counted twice.

**A recogniser's failure is not an unreadable scribble.** They were counted together, and a request
that threw every time looked like handwriting nobody could read. A failure now leaves the page marked
unread, so it is tried again, and is reported to whoever asked.

**Reading gives way to the pen** (`PenQuiet`): before every line it waits for the pen to have been
still, and it holds the document only long enough to list a page or load a few strokes.

**A recording is tied to writing by a mark, not a clock.** A stroke written while recording carries
the track and its offset into it. Touch-screen timestamps restart at boot, so comparing them with a
recording's start would be silently wrong after a restart.

**Bookkeeping edits are not undoable** (`edit(undoable = false)`): starting and finishing a
recording are in the journal but not on the undo stack, so undo undoes the person's last stroke.

**An equation is a tree, and LaTeX is only how it travels** (`core/math`). Recognisers answer in LaTeX, each
with its own habits; `MathParser` makes a `MathExpr` of it and `MathPrinter` writes it in one way, so two
readings are compared by what they say. The parser returns its failure with a place and never throws, since what
it is given comes from outside. `MathLayout` sets an expression out as text and lines, given only a way
to measure text, so each platform draws it with a few lines of its own.

**Reading maths is rules around one small network** (`core/math/reading`). `InkLines` and `SignFinder` cut ink into
signs, `SymbolModel` says which sign one is, `SignReader` makes the equation by size and place. The network is behind
`SymbolClassifier`, so the rules are tested without it. It is plain convolutions run by our own loops, a few milliseconds a sign on a
PC, which saves a native inference library and is the same on every platform. The input it is given is computed twice, in
Python for the training and in Kotlin here; `SymbolModelTest` holds the two together with a fixture made by the
Python that is handed out in [`TRAINING_PROMPT.md`](../tools/maths-model/TRAINING_PROMPT.md).

The network sees only shape, and there a 9 is a g and a q. `SignsInContext` weighs its guesses by what it cannot see: how often a sign is
written, how large it is beside the others, and whether it hangs below their line. `RealInkTest` runs the app's own network on equations made of
signs that people drew. What a person puts right (`SignCorrection`) is kept by stroke in `index/maths.json` and **goes in before the
reading, not after**: the strokes are settled first and all the rest is read around them, so one tap can also mend a fraction.

---

## 3h. Sync

The reasoning is in [the design](milestones/M9-sync-history-lock-design.md); this is how it fits.

* **Each device writes its own files, once.** A `SyncStorage` only lists, reads, writes and deletes, so two
  devices never write the same file and no storage has to resolve a conflict. Merging is the
  operation log's, on the device (§2).
* **What has been seen is a `VersionVector`**, one number per device. A segment says what it builds on
  and what it brings one to; a segment whose predecessors are missing is applied but not vouched for,
  so nothing is skipped because something later arrived first.
* **What the storage holds is worked out from what is there**, never remembered, so files lost from it
  are sent again.
* **Three layers.** `SegmentLog` (one stream of segments), `NoteSync` and `LibrarySync` (what a note and
  the library put in them), `SyncEngine` (a whole run). The app adds `SyncService` (when, and what
  the screens are told), and a `CloudProvider` for each service (signing in, and making its storage).
* **One note by itself** is the same run with the others left out. The library's own segments always
  go: a note that arrived without its folder would be filed anew by the device that got it. What the
  storage said about the other notes is remembered as still to do.
* **What sync remembers is private to the device** (`noBackupFilesDir`), not in the visible library
  folder: a copied library must not make two devices one. All of it can be lost; the next run then
  compares everything again.
* **The pen comes first.** A run waits while the pen is down or was moments ago.

---

## 3i. Version history

* **A version is contents, not a point in the log.** The document keeps one value per field and folds the
  log away (§2), so an earlier point cannot be worked out from it. `VersionContent` holds the objects that
  were there and their fields, without stamps: equal contents are equal bytes, which is how "nothing
  changed" is found.
* **Files are shared, not copied.** Garbage collection asks the versions, and the undo stack, before it
  deletes. It reads versions only when there is something to delete, and without holding the note.
* **Restoring is an edit** that writes only the differences, so undo, sync and an open editor need to know
  nothing about history.
* **Looking at a version** is a read-only `OpenNote` over the note's folder, drawn by the exports' code.
* `NoteHistory` is the only way in; it does one thing at a time. The editor keeps a version on opening and
  leaving, `AppRoot` when the app goes out of sight.

---

## 3j. Locked notes

The bytes are in [FORMAT.md](../FORMAT.md) §1.5, the reasons in [the plan](milestones/M9-lock-plan.md).

* **Sealing is a file system.** `SealingFileSystem` sits under `NoteStore` and seals or opens whatever goes
  through it by what the note's `lock.json` says, so the journal, snapshots, history and packing contain no
  encryption, and a new kind of file is sealed without anyone thinking of it. What stays readable is one short list.
* **The lock is said first, the files follow.** From the moment `lock.json` is written everything new is sealed.
  `OpenNote.settleLock` then goes through what is there, one file at a time, and can be cut short anywhere.
* **Two sets of keys.** `NoteLocks` has the opened vaults, which decide whether a note may be *opened*, and the
  keys of notes that are open, which let them be *saved* after the vaults are dropped. Leaving the app drops
  the first at once if it has to, and loses nothing.
* **`NoteLocking` decides when**: closing on leaving, sending what was written, dropping the keys, and telling
  the previews, the search and the `.inknote` copies. `LockViewModel` only asks the questions.
* **A new password or code counts once the words have been checked**, not before (`NoteLocks.Prepared`).
* **A fingerprint opens the vaults, not the password.** `FingerprintKeys` keeps the vaults' own keys, which stay
  the same when the password changes, in one file outside the library and outside backups. It is encrypted with
  a Keystore key that works once after each strong biometric reading and is destroyed when a finger is added.
  `LockViewModel` offers it where a note is to be opened, never where the password or code is to be changed.
* **Sync** carries the lock in the library's own segments and a locked note's segments and files sealed.
  A device without the password passes them by.

---

## 4. The library index is disposable

Folders, favourites, sort keys and the trash live in SQLite (SQLDelight). Every column in it is
derived from a note's `manifest.json`, and `LibraryRepository.rebuildFrom` reconstructs the whole
database from the note files on disk — which the app does at launch for any note it finds unindexed.

That is a deliberate safety property. A corrupt or deleted index costs a rescan, never a note. It
also keeps sync simple: sync reconciles *files*, and the index follows. Nothing ever has to merge
database rows.

Consequences worth knowing:

* The trash stores a timestamp on a row. A trashed note's directory stays exactly where it is until
  the retention window closes, so "restore" is one column update.
* Purging returns what it removed instead of deleting files itself. A repository that quietly
  removed a user's data as a side effect of a query would be far too easy to call by accident.
* Sorting happens in Kotlin, not SQL. A folder holds hundreds of notes, so the cost is irrelevant,
  and in exchange five sort keys and two directions are one tested comparator rather than twenty
  hand-written statements — and titles can sort in natural order ("Lecture 2" before "Lecture 10"),
  which SQLite cannot express.

---

## 5. Coordinates and units

Everything positional is stored in **typographic points, 1/72 inch**. Not pixels, not dp. A note is
a document with a physical size: A4 must measure 210 mm when printed and when opened on a device
whose density differs from the tablet it was written on. Converting to pixels only at draw time is
what makes that true, and it makes an export a unit change rather than a re-layout.

Infinite-canvas objects are anchored to a **tile index plus a local offset**. A single `Float` has
24 bits of mantissa, so a few hundred thousand points from the origin the coordinate step grows
coarser than a pen sample and strokes visibly quantise. The tile index also doubles as the spatial
key for the tiled renderer in milestone 3.

---

## 6. Backgrounds are described, not drawn

A background is a pattern name, a spacing in millimetres, a colour, an opacity and a few flags. The
ruling is generated at render time, every time. That is what keeps a hairline crisp at 2000% zoom,
what lets the PDF exporter emit real vector lines instead of a resampled bitmap, and what makes
dark-mode inversion a rendering decision rather than a second stored copy of the page.

Dark mode inverts *lightness in HSL* rather than complementing each channel, so cream paper becomes
a dark warm brown instead of dark blue. **Ink is never recoloured** — an annotation in red carries
meaning, and changing it would change what the note says.

A new note's white paper follows the dark theme; a colour picked for the paper does not, unless the page asks for it,
and paper that is dark already is never inverted (`BackgroundSpec.withPaperColor`, `resolveColors`).
Typed text is different from ink: most of it has no colour of its own, so `TextFrameCache` gives it
one that can be read on what is behind it - the page's paper, a sticky note, a filled table cell. That
colour is worked out when drawing and is not stored.

---

## 7. Seams left for later milestones

These exist now so that later work is additive rather than a rewrite.

| Seam | Why it is already there |
|---|---|
| Strokes stored as raw samples plus brush parameters | Lets the same file re-render on `androidx.ink`, PencilKit, a Metal renderer or whatever replaces them. A rendered path would bake in one engine's idea of how pressure becomes width. |
| `BrushSpec` is engine-neutral | Nothing in the format refers to a rendering library's types, so swapping ink engines is a rendering change, not a file migration. |
| Every note has at least one `page` object, including the infinite modes | Renderers, exporters and the tile index all walk `note → page → content` with no per-mode special case. |
| Compound field values are raw JSON, edited by merging | A new kind of object needs no schema change, and unknown properties inside a value survive a round trip for free. |
| Unsupported operations are stored and re-emitted | An old build can open, edit and save a newer build's note without destroying what it did not understand. |
| Time-tracking columns already in the schema | Milestone 8 adds the feature without a migration. The totals are a cache recomputed from a session log inside the note, which is what lets two devices' logs merge without double counting. |
| Deterministic packaging | The same note content always packs to identical bytes, so two packages can be compared by hash. Sync turned out not to need it: it sends changes, not packages. |
| `Deflate` may decline | A platform with no compression still reads and writes valid `.inknote` files, just larger ones. Keeps the format portable to targets not yet built. |
| Live preview is separate from committed rendering | The in-progress stroke is drawn from the session, committed strokes from the cache. Dropping a low-latency front-buffered layer in for the live stroke touches one of the two, not both. |
| Stroke prediction is confined to the preview | Predicted samples are never stored, so swapping the shared predictor for a hardware-aware one is a local change with no format implications. |
| A transform on the stroke, applied once at load | A selection is moved, resized and rotated without rewriting geometry, which is also the shape a CRDT merge needs to reconcile two people nudging the same stroke. |
| Zoom banding (`ZoomBuckets`) separate from what uses it | Level-of-detail geometry is cached per octave, whoever draws it. The ink tiles of milestone 10 did not need it: they are painted for one exact zoom, and scaled until the next is ready. |
| One input handler for both ink surfaces | A gesture rule is written once. Milestone 2 had it twice, and the second copy is where several bugs lived. |
| Glyph metrics injected rather than text layout delegated | Line breaking, pagination, caret movement and hit-testing are written and tested once. A PDF or DOCX export in milestone 7 paginates with the same engine the screen uses, so what is exported matches what was seen. |
| Character and paragraph styles are the intersection of what `.docx` and HTML can express | Milestone 7's exports are lossless by construction rather than by a mapping table with holes in it. |
| Named paragraph roles rather than ad-hoc formatting | A heading is a `HEADING_1`, not "18 point bold", which is what an export maps onto `<h1>`, what an outline view in a later milestone can read, and what makes "change every heading" possible. |
| Commands named by intent, keys named rather than numbered | Remapping becomes a stored map; a desktop target writes one translation function and inherits every shortcut. |
| Reserved object types (`image`, `pdfPage`) filled in by milestone 6 | `stickyNote` is still reserved and unused - a sticky note turned out to be a filled text box - and `audioTrack` waits for milestone 8. |
| Assets are content-addressed files, with their own garbage collection | Milestone 7's export reads them by name; milestone 9's sync sends each once, under that name. |
| A PDF page is a marker on a page, not part of it | Milestone 7 exports the annotated PDF by drawing the source page and the page's own objects together, with no change to the note. |
| A paragraph's three fields degrade independently | A note written by a newer build opens with its words intact even when its formatting cannot be parsed. |

## 8. Threading, and one writer per note

One note is mutated from one writer. `NoteDocument.edit` is not re-entrant and nothing in the
reducer is synchronised — guarding every register write would put a lock on the pen path, which is
the one place in this app that cannot afford one. The UI layer enforces the discipline with a mutex
around document access, off the main thread.

That discipline has to hold across the *whole app*, not just within one screen. An open note owns a
journal handle and a Lamport clock, so opening the same note twice would give two handles appending
to one file and two clocks issuing stamps from the same counter — interleaved frames and duplicate
operation ids, which is corruption rather than a glitch. And it is not hypothetical: renaming from
the library while the editor has the note open does exactly that, as does navigating back and
immediately forward so a close overlaps an open.

`NoteSessions` is the single gate. It reference-counts holders behind a mutex: the first opens, later
holders get the same instance, the last to leave closes. It also owns the note's
`AutosaveController`, so there is one compaction loop per note rather than one per holder racing to
rewrite the same snapshot. Renaming from the library therefore reaches the *live* document when the
editor has it open. Since milestone 5 this is routine: the same note can be open in two panes and
must show the same document in both.

Releasing a note writes a snapshot, which for a large document must not run on the main thread —
and `ViewModel.onCleared` cannot suspend. So the editor releases on an application-scoped,
`NonCancellable` coroutine that outlives it.

`AutosaveController` polls rather than hooking the commit path, for the same reason: snapshotting a
large document serialises every object, and a callback from the writer would make it tempting to do
that inline with a stroke.
