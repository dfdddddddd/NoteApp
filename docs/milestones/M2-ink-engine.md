# Milestone 2 — Ink engine (paged mode)

**Scope from the spec:** pens, highlighter, erasers, colour picker, S Pen button mapping, palm
rejection, undo/redo, page sizes A3–A6/Letter/custom, and blank/lined/dotted/grid backgrounds with
spacing and opacity.

**Delivered:** all of the above. **Not delivered:** the front-buffered low-latency rendering path
the spec names for the 4 ms latency target — see [§4](#4-the-one-real-gap-low-latency-rendering),
which is the decision I most need you to weigh in on.

| | |
|---|---|
| Tests | 344, all passing (`./gradlew :core:jvmTest`) |
| New shared-core files | 12 (ink data path, tools, input routing) |
| New Android files | 8 (renderer, input, toolbar, colour picker, sheets) |
| Build | `./gradlew :androidApp:assembleDebug` |

---

## 1. What you can do now that you could not before

- **Draw**, with seven pens that actually feel different: ballpoint, fountain, calligraphy (a real
  chisel nib), pencil (opacity varies with pressure), brush, marker, and a highlighter that
  composites beneath the ink so it never darkens writing.
- **Adjust a pen**: size, opacity, pressure response, tilt response, and a stabilisation slider —
  reachable by tapping the pen that is already selected.
- **Pick a colour**: saturation/value square, hue strip, opacity strip with a chequerboard, hex
  entry, live RGBA readout, 14 swatches and your recently used colours.
- **Erase** whole strokes or partially, with an adjustable size, an "erase highlighter only" mode,
  and clear-page. An eraser sweep is one undo step however many strokes it crosses.
- **Use an S Pen properly**: hold the button to erase, click to undo, double-click to toggle
  pen/eraser, all remappable; the eraser end of the pen erases; a hover cursor previews the tip.
- **Rest your hand on the page.** Palm rejection covers both orders — a finger arriving while the
  pen writes, and a hand already down when the pen arrives.
- **Undo and redo** from the toolbar, a two- or three-finger tap, or Ctrl+Z / Ctrl+Y.
- **Set up a page**: paper size, orientation, ruling, spacing (with 5/7/8 mm presets), opacity,
  line width, margin line, and whether it darkens in a dark theme.

## 2. Files

<details>
<summary><strong>Shared core</strong> (new)</summary>

| Area | Files |
|---|---|
| Ink data path | `ink/` — `InkSample`, `StrokeBuilder`, `PressureCurve`, `StrokeSmoother`, `StrokeGeometry`, `StrokeSplitter`, `StrokeOutline`, `StrokePredictor`, `Viewport`, `PageStrokeIndex`, `PageInkCache`, `InkCommitter`, `InkSession` |
| Tools | `tools/` — `Tools` (tool model, presets, eraser, stylus, toolbar settings), `InputRouter` |
| Colour | `doc/ColorMath` |
| Extended | `doc/Specs` (per-pen feel defaults), `settings/AppSettings` (tools, stylus, finger) |

</details>

<details>
<summary><strong>Android</strong> (new)</summary>

`ui/note/ink/` — `InkPaths` (path cache and opacity banding), `InkPainter`, `PointerMapping`,
`InkController`, `InkInputHandler`, `InkSurface`.
`ui/note/tools/` — `ColorPicker`, `InkToolbar`, `ToolSheets` (pen, colour, eraser, page).
Rewritten: `NoteEditorViewModel`, `NoteEditorScreen`. Opened up for reuse: `PageSurface`.

</details>

<details>
<summary><strong>Tests</strong> (new)</summary>

`StrokeBuilderTest`, `StrokeSmootherTest`, `StrokeSplitterTest`, `StrokeGeometryTest`,
`PressureCurveTest`, `StrokeOutlineTest`, `PageStrokeIndexTest`, `ViewportTest`,
`StrokePredictorTest`, `InkCommitterTest`, `InkSessionTest`, `InputRouterTest`, `ToolsTest`,
`ColorMathTest`.

</details>

---

## 3. Decisions worth reviewing

### 3.1 Raw samples are stored; smoothing happens at render time

`StrokeBuilder` decimates but never filters. Stabilisation, the pressure curve and the tilt
response are all applied by `StrokeSmoother` on the way to the screen — for the live preview and
for every later redraw, from the same function.

Three consequences. The stroke cannot jump when it is committed, because the same code drew it
either way. The smoothing slider applies retroactively rather than only to the next stroke. And
handwriting recognition in milestone 8 gets the real signal rather than a filtered one.

### 3.2 Stabilisation that does not lag

The usual complaint about smoothing is that the ink trails the pen, which happens because the
filter is causal. A **centred** window has no phase shift; the window shrinks towards the stroke
tip so the last sample is untouched. `StrokeSmootherTest.theLastPointIsNeverMoved` pins it at every
smoothing level — a causal filter would fail that test.

### 3.3 Partial erasing splits strokes, it does not mask pixels

The naive implementation paints transparency over the ink. That breaks three promises at once: it
is not resolution-independent (erase at 100%, reappears at 800%), it cannot be stored as raw input
points, and it cannot be undone cleanly. So erasing cuts the stroke into fragments that are
themselves ordinary strokes of raw samples, with the cut interpolated to the eraser's edge rather
than to the nearest sample.

### 3.4 One silhouette per stroke, not one segment per sample

Variable width cannot be drawn by stroking a path. The alternatives are a draw call per sample —
millions for a large note — or building the outline once and filling it. The outline builder lives
in the core, so it is tested and shared, and the platform does one `drawPath` per stroke.

### 3.5 Palm rejection and the stylus button are tested logic, not UI code

`InputRouter` is a pure function over pointer type, button state, finger preference and whether a
stylus has ever been used. These are the rules that decide whether the app is pleasant or
infuriating to write on, so every combination is enumerated in `InputRouterTest` rather than
discovered on a device.

### 3.6 One gesture is one undo step *and* the result is visible immediately

Committing as the eraser moves gives feedback and thirty undo steps for one sweep; committing only
on release gives one undo step and no feedback. So `InkSession` commits once, on release, and tells
the renderer what the result *will* be — hidden strokes and preview fragments. The user sees the
outcome the whole time and the document receives one transaction.

### 3.7 A chisel nib, done the right way round

Calligraphy offsets its silhouette *along* the nib edge, so travelling along the edge leaves a
hairline and travelling across it lays down the full width. I had this backwards first; the test
caught it. Offsetting across the edge instead produces what reads as left-handed italic.

---

## 4. The one real gap: low-latency rendering

**The spec asks for `androidx.ink` plus front-buffered rendering (`androidx.graphics`) and motion
prediction (`androidx.input`), targeting 4 ms. I did not do that, and I want your decision before I
do.**

What I built instead: my own renderer drawing through Compose, and stroke prediction implemented in
shared code.

### Why I stopped short

I investigated `androidx.ink` properly rather than assuming — pulled the 1.1.0-alpha11 artifacts
and read the actual API. It is real and substantial: `InProgressStrokesView` does the front-buffered
work itself, and it brings `graphics-core` and `input-motionprediction` in transitively. So the spec's
plan is sound. Four things stopped me committing to it blind:

1. **I cannot run it.** It is native-backed (JNI) and alpha. Every other line of this milestone is
   either covered by a test or at least compiled against a real API; this would be the only part
   shipped on faith, on the most latency-critical path in the app.
2. **Two rasterisers, one stroke.** Its in-progress layer would draw the live stroke and my
   renderer would draw it once committed. Unless the two match closely, the stroke visibly changes
   at the moment of hand-off. Tuning that needs a device.
3. **The hand-off itself is fiddly.** `InProgressStrokesView` keeps a finished stroke visible until
   told to drop it; getting the ordering wrong gives either a flicker or a double-drawn stroke.
4. **Its brushes cover four of our seven pens.** `StockBrushes` offers pressure pen, marker,
   highlighter and dashed line. Fountain, calligraphy and a textured pencil would need the
   experimental custom-brush API.

### What this costs today

Compose draws through the normal render pipeline, so latency is a frame or two plus composition —
nothing like 4 ms. On a Galaxy Tab S writing will feel noticeably behind an S Pen compared with
Samsung Notes. The prediction I added closes part of the perceived gap but does not change the
pipeline.

### What I would do next, if you say so

The architecture is ready either way: strokes are stored engine-neutrally, and the live preview is
already a separate concern from committed rendering. Three options, in increasing order of work:

- **(a) `androidx.ink` for in-progress strokes only**, matched to my renderer for committed ones,
  with the hand-off tuned on a device. Closest to the spec. Needs a device session.
- **(b) Front-buffered rendering with *my* renderer** via `androidx.graphics`
  `CanvasFrontBufferedRenderer`. One rasteriser, so no hand-off mismatch, and it reuses the tested
  outline builder. Less proven against the 4 ms figure.
- **(c) Leave it until milestone 10** (performance tuning on real hardware), where measurement
  would drive it rather than guesswork.

My recommendation is **(b), then measure, then (a) if (b) falls short** — one renderer is worth a
lot, and milestone 10 has to measure on hardware regardless. But this is a priority-one item in
your list, so it is your call rather than mine.

---

## 5. Also flagged

| # | Concern | What I did |
|---|---|---|
| 1 | **Nothing here has run on a device.** The APK compiles; no instrumented tests exist. | Pushed as much as possible into the tested core: 344 tests cover the data path, geometry, splitting, routing and the gesture machine. The Android layer is thin by design. |
| 2 | **Pencil texture is approximated.** Opacity varies with pressure, but there is no graphite grain. | Real texture needs a stipple or shader tuned by eye. Flagged rather than guessed at. |
| 3 | **No zoom or pan yet** (milestone 3). Pages are fit-to-width, so a phone is cramped. | `Viewport` already implements `zoomedAbout` with the spec's 25–800% limits, tested — wiring, not rework. |
| 4 | **Highlighter self-overlap between two separate strokes darkens.** Within one stroke it does not. | A single fill handles self-overlap; cross-stroke would need a compositing layer. Minor, noted. |
| 5 | **Shape snapping and the ruler are absent.** | Milestone 3 in the spec's own ordering. The hold-to-snap delay is already a setting. |
| 6 | **Keyboard shortcuts are partial**: undo, redo, `P`, `E` only. | The rest need the features behind them (find, headings, tabs). Unhandled keys pass through. |

---

## 6. Verification

```bash
./gradlew :core:jvmTest                 # 344 tests
./gradlew :androidApp:assembleDebug     # debug APK
```

### What the new tests actually hold

| Property | Test |
|---|---|
| Stabilisation never moves the stroke tip, at any smoothing level | `StrokeSmootherTest` |
| Smoothing measurably reduces jitter | `StrokeSmootherTest` |
| The final sample is always kept, so a stroke ends where the pen lifted | `StrokeBuilderTest` |
| Unreported channels stay absent rather than becoming zeros | `StrokeBuilderTest` |
| Width is monotonic in pressure and never reaches zero | `PressureCurveTest` |
| Only the pencil fades; only tilt-responsive pens widen with tilt | `PressureCurveTest` |
| A fragment ends at the eraser's edge, not at the nearest sample | `StrokeSplitterTest` |
| An eraser crossing *between* two surviving samples still cuts | `StrokeSplitterTest` |
| No sample survives inside the eraser | `StrokeSplitterTest` |
| Fragments keep every channel and the original start time | `StrokeSplitterTest` |
| The spatial index never disagrees with a brute-force scan (fuzz) | `PageStrokeIndexTest` |
| A chisel nib is thin along its angle and broad across it | `StrokeOutlineTest` |
| Zoom keeps the pinch focus stationary, and clamps without drifting | `ViewportTest` |
| A palm never marks, in either arrival order | `InputRouterTest` |
| A finger draws with no pen present and pans once one is used | `InputRouterTest` |
| Releasing the stylus button restores the chosen pen | `InputRouterTest` |
| An eraser sweep is one undo step, with the result visible throughout | `InkSessionTest` |
| Geometry is durable before the operation that references it | `InkCommitterTest` |
| Highlighter-only erasing spares the writing underneath | `InkCommitterTest`, `InkSessionTest` |
| Prediction never modifies the stored stroke | `StrokePredictorTest` |

## 7. Suggested review order

1. [§4](#4-the-one-real-gap-low-latency-rendering) — the decision I need.
2. `ink/StrokeSmoother.kt` and `ink/StrokeBuilder.kt` — the raw-samples-plus-render-time-smoothing split.
3. `ink/StrokeSplitter.kt` — partial erasing, and why it splits rather than masks.
4. `tools/InputRouter.kt` with `InputRouterTest` — whether the palm and stylus rules match what you expect from an S Pen.
5. `ink/InkSession.kt` — one gesture, one undo step, visible immediately.

---

## 8. Fixes after a later device report

Reported while reviewing milestone 4, against milestone 2's code: with the ballpoint, white
spots appear where the pen rests or turns quickly, and a round point instead of a line might fix it.

The instinct was right — a round nib's mark **is** the polyline swept by a disc, so a disc at the
joints is exactly what was missing. What it took to arrive at the cheap version of that is the
interesting part, and there were two faults, not one.

### What was wrong

Each sample's offset was **shared** by the two quads meeting there, half a width along the bisector
of the turn. Sharing is what makes the ribbon seamless, and it was being used at every turn however
sharp.

* **It inverts at a sharp turn.** At a reversal the averaged direction collapses, so the offset
  that should lie *across* the line lies along it; the quad self-intersects, and a bowtie's two
  lobes wind oppositely, so under the non-zero rule one **subtracts** the other. That is the white
  spot. `everyContourIsWoundTheSameWay` had passed throughout, because it checks each contour's
  *net* signed area — which for a bowtie is the difference of its two lobes and says nothing about
  either. The invariant was right and the measurement of it was not.
* **It pinches at every bend.** Not in the report, and found only by testing the first fix: a
  bisector offset places the edge `halfWidth * cos(turn / 2)` from the centre line instead of a
  half width from it, so every bend narrowed the stroke — a fifth of its width at seventy degrees.
  Every stroke this app has ever drawn was thinner wherever the hand turned a corner.

A pen held still jitters a tenth of a point in every direction, so its turns are effectively random
and nearly every quad bowtied: that is why pausing showed spots as well as turning.

### What it does now

A sample is a *corner* rather than a bend when sharing would pinch it by more than
`JOIN_TOLERANCE_POINTS` (a fiftieth of a point), or when the turn exceeds `CORNER_TURN_DEGREES`
whatever the width. A corner's two quads each use their own segment's normal — across that segment
by construction, so each runs at full width to its butt end and neither can bowtie — and a round
join covers the wedge between them. Round caps close the two ends of the stroke.

Everywhere else nothing changed: offsets are still shared, edges still exactly common, still four
points per segment. At the few degrees per sample an ordinary hand turns, a stroke pays for no
joins at all.

### The wrong fix I wrote first

Using each segment's own normal everywhere, with a join only where a *miter* would have fallen
short. It makes every quad convex by construction, needs no special case, and is what most
descriptions of this problem recommend. It is also worse: butt-ended quads leave an uncovered wedge
at **every** sample, as wide as the turn and reaching the full half width, so an ordinary curve
gets a hairline crack down its outside edge — a permanent faint fringe traded for a rare white
notch. Closing it means a join per sample and three times the geometry for every stroke in the
note.

The probe test caught it, and then caught the pinch as well, in both cases by failing on geometry I
had already convinced myself about. Worth recording, because the reasoning that produced it sounded
exactly as plausible as the reasoning that produced the fix.

### What pins it

| Property | Test |
|---|---|
| No paper within a half width of the centre line, at every turn from 5 to 175 degrees, both senses | `StrokeOutlineTest` |
| No paper under a held pen's jitter, or when its samples never move at all | `StrokeOutlineTest` |
| A smooth curve needs no joins, and its quads share their edges bit for bit | `StrokeOutlineTest` |
| A thinner pen turns further before a bend becomes a corner | `StrokeOutlineTest` |
| Past the stated turn, every width is a corner | `StrokeOutlineTest` |
| Geometry that continues a stroke carries no cap, so translucent ink cannot double up | `StrokeOutlineTest` |
| A real stylus hairpin, zigzag and held pen leave no paper where the nib passed, in pixels | `InkDrawTest` |

`StrokeOutlineTest` asks the question through `windingNumberAt`, which *is* the non-zero fill rule,
so it is the same question the rasteriser answers. `InkDrawTest` asks it of real Skia pixels after a
real gesture through the real input handler, which is the half the core cannot see. Both suites were
run against the previous geometry and fail on it.

What still cannot be seen from here: the front-buffered surface, and how a join looks given its
polygon is drawn slightly outside the true circle so that it cannot leave the sliver it exists to
cover. Both are in [KNOWN_ISSUES](../../KNOWN_ISSUES.md).
