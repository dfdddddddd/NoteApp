# Branch record: front-buffered ink with our own renderer

Built on a branch of its own, on top of milestone 2.

Milestone 2 left exactly one requirement unmet: the spec's **4 ms** pen latency. Compose draws ink
through the ordinary pipeline, which costs a frame or two no matter how fast the geometry code is.
Three ways to close that gap were put forward; this branch builds the second — **front-buffered
rendering driven by our own renderer** — and is deliberately a branch, so the `androidx.ink` option
can still be tried and compared on real hardware.

## 1. What front-buffering actually is

A normal frame is drawn into a back buffer and swapped in at the next vsync, behind whatever
composition the system does. `androidx.graphics.lowlatency.LowLatencyCanvasView` instead hands you a
**front** buffer: a surface that is already on screen, which you draw into directly. The draw is
visible almost immediately rather than at the next swap. That is the whole of the latency win, and
it is the same mechanism `androidx.ink` uses internally.

It comes with one hard constraint, which shapes everything below:

> **A front buffer is preserved between draws. You can add to it; you cannot un-draw.**

So the front buffer may only ever receive geometry that will **never change again**. Anything
provisional has to wait for the back buffer.

## 2. The design: one renderer, two surfaces

The risk flagged against `androidx.ink` was the **hand-off**: a stroke drawn by one renderer while
in progress and by another once committed will visibly shift at the commit, and matching two
renderers pixel-for-pixel is not something that can be verified without a device.

This branch removes that risk by construction rather than by effort. Page painting and stroke
outlining were pulled out of the Compose files into shared, platform-free, tested code:

| Shared code | What it owns |
| --- | --- |
| `core/render/PaintTarget` | A three-call drawing interface: `fillBackground`, `drawLine`, `fillCircle`. |
| `core/render/PagePainter` | Paper and all eight ruling patterns, drawn against a `PaintTarget`. |
| `core/ink/AlphaBands` | Splits a stroke into runs of near-constant alpha, plus `RenderStroke.slice`. |
| `core/ink/StrokeOutline` | The stroke silhouette (already present from milestone 2). |

`PaintTarget` has three implementations: `ComposePaintTarget` (a `DrawScope`), `AndroidPaintTarget`
(an `android.graphics.Canvas`), and `RecordingPaintTarget` in the core tests, which records calls so
the painter can be asserted against on the JVM with no device at all. `PagePainterTest` checks rule
counts, spacing, margin lines and the minimum-visible-spacing cutoff that way.

The result: **a stroke is pixel-identical on both paths**, because both paths run the same smoother,
the same outline builder and the same band splitter. The two surfaces differ only in which `Canvas`
they end up on.

## 3. The latency/stabilisation trade — the real finding

Centred moving-average stabilisation (milestone 2's reason the pen feels smooth without lagging)
keeps adjusting a sample until it has neighbours on **both** sides. A sample's final position is
therefore not known until `radius` more samples have arrived.

Against a preserved front buffer those two facts collide: smoothed geometry is provisional, and the
front buffer cannot take provisional geometry.

The resolution is `StrokeSmoother.settledIndex(sampleCount, brush)`: the front buffer receives only
the prefix of the stroke whose smoothing can no longer change, and `LowLatencyPageRenderer` tracks
how far it has drawn (`drawnUpTo`) so each callback appends only the new settled slice. The unsettled
tip appears on the next back-buffer frame.

So the honest statement of what this buys, per pen:

| Stabilisation | Filter radius | Tip held back | Net |
| --- | --- | --- | --- |
| Off | 0 samples | nothing | full win |
| Default | 2 samples | ~8 ms at 240 Hz | still a clear win |
| Maximum | 6 samples | ~25 ms | **worse than Compose** |

This is a genuine trade, not a bug, and it is the kind of thing only hardware can settle. It is
listed in `KNOWN_ISSUES.md` for exactly that reason. The pens whose feel defaults lean on heavy
stabilisation (brush, fountain) are the ones most likely to prefer the Compose path.

## 3a. What shipped broken the first time

The first version of this branch was pushed with the low-latency path **on by default**, and it did
not work on a real device: the page appeared but took no ink. Two defects, both found by reading the
code afterwards rather than by any test:

1. **No intrinsic size.** `LowLatencyCanvasView` is a `ViewGroup` whose `onLayout` only places its
   internal `SurfaceView`, and it does **not** override `onMeasure`. Measured against the unbounded
   height a `LazyColumn` offers, it collapses to zero pixels. `ComposeInkSurface` applies
   `Modifier.aspectRatio` *inside* itself; the new surface passed the caller's `fillMaxWidth()`
   straight through and inherited nothing. Fixed by applying the same aspect ratio in the same
   place.
2. **Input dropped while the viewport was unset.** The viewport was computed in `AndroidView`'s
   `update` block, which runs before the first layout pass, when the view's width is still zero -
   and the input lambda returned `false` whenever the viewport was null. So every pointer event was
   discarded until some unrelated recomposition happened to re-run `update`. Fixed by deriving the
   viewport from the view's real width on demand (`viewportFor`) and by setting it from
   `onSizeChanged`, so it follows layout rather than composition.

A third, latent one: nothing ever asked for the first scene draw, so the paper would have stayed
blank until the first stroke was committed. `commit()` is now called once the size is known.

Three lessons worth keeping:

* **The default was wrong.** A rendering path that has never run on a device and cannot be covered
  by tests should not have been the default for every user. It is now opt-in
  (`AppSettings.lowLatencyInk = false`), so the app works out of the box and this path is something
  you turn on to try.
* **Silent failure was the real problem**, not either bug. The surface was created without
  complaint and then did nothing. There is now a watchdog: if no scene has been drawn 1.5 s after
  the view is up, the surface reports itself unavailable and the Compose path takes over.
* **A View-based path needs its own diagnostics.** `adb logcat -s NoteAppInk` now reports surface
  creation, the laid-out size and scale, the first scene draw, each gesture, and the first
  front-buffer draw - enough to tell "no events arrive" from "events arrive and are rejected"
  without guessing.

## 4. Fallback

`LowLatencyCanvasView` is `final` and needs buffer support the device may not have. So:

* `InkHostLayout`, a `FrameLayout` wrapper, intercepts touch, hover and generic motion events —
  subclassing the view is not possible, and the input path must stay identical to the Compose one.
* Construction failure is caught once and reported through `onUnavailable`; `InkSurface` then uses
  `ComposeInkSurface` for the rest of the session and the editor says so out loud rather than
  leaving the user to wonder why the pen feels slow.
* `AppSettings.lowLatencyInk` (**default off**) exposes the same choice manually, with the
  trade-off explained in the settings text.
* A watchdog catches the surface that is created but never draws, which is how this path failed the
  first time it ran on hardware.

Both surfaces are interchangeable at any time, which is the point: the comparison is a toggle, not a
rebuild.

## 5. Files

New: `core/render/PaintTarget.kt`, `core/render/PagePainter.kt`, `core/ink/AlphaBands.kt`,
`core/.../PagePainterTest.kt`, `core/.../AlphaBandsTest.kt`,
`androidApp/.../ink/PaintTargets.kt`, `androidApp/.../ink/InkPathCaches.kt` (replaces `InkPaths.kt`),
`androidApp/.../ink/LowLatencyInkSurface.kt`.

Also: the hover cursor does **not** follow the pen on this path. Moving it means repainting the
scene layer, which is the whole page; doing that per hover sample would re-render every stroke on
the page several times a second. It appears at the next natural redraw instead - a real difference
between the two surfaces.

Changed: `InkSurface.kt` is now the chooser and the old Compose body moved to `ComposeInkSurface.kt`;
`PageSurface.kt` dropped from 230 lines to 50 by delegating to `PagePainter`;
`StrokeSmoother` gained `positionRadius`/`settledIndex`; the settings, editor view model and editor
screen carry the preference; `graphics-core:1.0.4` added to the version catalog.

## 6. What is **not** verified

Everything that matters most. The latency number, whether the front buffer actually engages on a
Galaxy device, whether `settledIndex` holds the tip back visibly, and whether the fallback path ever
triggers — none of it can be measured in this environment. The geometry is tested on the JVM; the
rendering is not tested at all. This branch is a candidate to measure, not a finished answer.

## 7. The lag behind the pen

Reported after milestone 8: the ink lags a little behind the pen, on the ordinary surface.
Nothing here can time a pen, so what follows was found by reading the path of a sample from the
digitiser to the glass, and each step is judged by how much work or waiting it removes.

| Found | Changed |
| --- | --- |
| The APKs were `debug` builds. Android does not use compiled code for a debuggable app, and Compose suffers most. | A `tablet` build type: not debuggable, same application id and signature, so it installs over the other. |
| Every pen sample repainted the whole note: paper, text, pictures and every stroke in view. | Three layers; a sample repaints the live stroke's only. |
| The live stroke was turned into a new path from its first sample on every frame, so a long stroke fell further behind than a short one. | Settled pieces of 48 samples are built once. A frame builds fewer than 150 samples however long the stroke. |
| The tip was guessed 20 ms ahead in a straight line. In simulated handwriting at 240 Hz that is 3.6 pt off on a fast loop, of the 6.1 pt it had to close. | The guess carries on the turn and the change of speed: 1.8 pt off. That pays for a longer lead, 25 ms at 120 Hz and 30 ms at 60 Hz. |
| Nothing asked for the display's fast mode. A frame is 17 ms at 60 Hz and 8 ms at 120 Hz, and ink takes two or three. | The fastest mode at the present resolution is asked for while a note is open. |

`androidx.input:input-motionprediction` was considered for the guess and not used: it aims one frame
past the present, about 10 ms, which on this surface would trail more than before.

**The guess was then turned off.** After trying it on a tablet the user asked for it to go, or to
be smaller. It is now a setting, *Draw slightly ahead of the pen*, off by default and 10 ms when on;
the longer leads in the table above are gone.

On the **front-buffered** surface, still opt-in:

* **The first stroke on a page was not drawn until it ended.** The renderer learnt which page the pen
  was on from the last composition, and putting a pen down composes nothing. This is a third reason,
  beside the two in 3a, for "the page appeared but took no ink".
* Samples are now taken as the digitiser reports them. Android otherwise saves them up for the next
  frame, which throws away most of what a front buffer is for.
* The render thread draws from a copy of the stroke instead of one still growing under it, and a
  late draw for one stroke can no longer mark the next one's samples as drawn.
* Strokes hidden by an audio replay are hidden here too.

**Seen running, for the first time.** The `tablet` build was run on an Android 11 emulator without
hardware acceleration, with pen samples written to its touchscreen as a digitiser would. On both
surfaces a stroke 500 samples long showed whole while the pen was held still on the glass, and was
saved when it lifted; the front buffer took ink from the first stroke. An emulator that draws one
frame a second says nothing about speed: **no latency has been measured**, before or after.

## 8. Only new ink was shown

Reported from the tablet: drawing is fine, but what the other pen functions do shows only after
leaving the note and opening it again. Three faults, the first two of which look
the same from outside.

**The page was never redrawn on this surface.** Everything was in one buffer, and a change to the page
was followed by `LowLatencyCanvasView.commit()`, taken to mean "draw it again". Its source says
otherwise: it shows the buffer there is. The library asks for the whole content when the surface is
made and when the app returns to the front, and at no other time. A new stroke is *added* to the
buffer, so drawing worked; erasing, moving, undo and scrolling happened in the note and not on the
glass. On the emulator, with the build that was on the tablet, the eraser lit up Undo and left the ink
standing.

There are now two layers. The page is an ordinary view, drawn whenever something in it changes. The
low-latency view lies over it, see-through, and holds the stroke under the pen alone; that ink is taken
out one frame after the page showing the finished stroke has been handed to the screen. A stroke that
becomes a shape, or whose page moves under it, is taken out and drawn again at once.

`cancel()`, the library's own way of dropping wet ink, is not used: it leaves the previous picture of
the buffer to be shown by the next ordinary frame.

**Moved ink was drawn in its old place, on both surfaces.** The outline built for a stroke was kept for
as long as its samples were the same ones. Moving, resizing, turning or thickening a selection changes
none of them. The cache now compares the transform and the pen as well.

**A lasso cut its corners when the tablet was busy.** Android then hands over many pen positions in one
event. Ink read them all; the lasso read the newest, went straight across what it was drawn round, and
caught nothing.

Seen on the emulator with the fix, low-latency on: a stroke while the pen is down and after it lifts,
erasing, undo, a lasso while it is drawn, a selection dragged and put back, the zoom bar, scrolling. With
it off: erasing. **Not seen**: a held stroke snapping to a shape, which only the tests cover, and
anything at the speed of a tablet.
