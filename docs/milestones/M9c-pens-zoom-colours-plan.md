# Milestone 9c: pens one can tell apart, a zoom lock and colours (plan)

> **Status: all eight parts are built**, 2 January 2027, not yet tried on a device. What is there, what was tested and what is left is in
> [progress.md](../../progress.md): [parts 1, 4, 5, 7 and 8](../../progress.md#pens-settings-presets-sizes-pictures-and-tape),
> [parts 2, 3 and 6](../../progress.md#zoom-lock-colour-of-recordings-and-colour-of-text).

Eight things the owner asked for after using the app on an iPad.

**iPad and Android alike.** All eight are in the code both share, and so are in the Windows and Linux app too. So one change serves all. Only the
zoom lock needs a second look on Android, which has a canvas of its own for *low-latency ink*.

| | What | Kind | Size |
|---|---|---|---|
| 1 | Pen settings stay as they were set | Fault | Medium |
| 2 | The colour of a recording colours only the recording | Fault | Small |
| 3 | Zoom lock | New | Small |
| 4 | Cover tape snaps to shapes | New | Small |
| 5 | A picture for each pen, in its colour | New | Medium |
| 6 | A colour for the app's text | New | Medium |
| 7 | Presets: as many pens as one likes, up to 20 of them on the bar | New | Medium, after 1 |
| 8 | Three size buttons, and a normal pen beside the presets | New | Small, after 7 |

They are built in this order, but 7 comes straight after 1, which it stands on: what is broken first, then what is quick. Each can be built and given out by itself.

## 1. Pen settings stay as they were set

Size, opacity, pressure, tilt and smoothing are saved today, and still get lost. Three causes:

* **Another open note puts the old ones back.** Each open tab keeps its own copy of all the pens, read when the note was opened. It never
  hears of a change made in another tab. The next time it saves anything about the pens, also just a newly used colour, its old copy replaces the new settings.
* **Changing the kind of pen and back.** Ballpoint to pencil to ballpoint gives a ballpoint as from the factory. This was on purpose, and is now to change.
* **A quick drag of a slider** saves many times at once, in no fixed order, so an earlier value can be the last one saved.

What it will do:

* There is one set of pens for the whole app. A change shows at once in every open note. Which pen is in hand stays each tab's own.
* A tab saves only what was changed, never its whole copy, and saves are made in order. The eraser and the tape, which are kept the same way, too.
* Each place on the bar remembers the settings of every kind of pen it has been. A kind never used there starts with its usual values.
* *Back to usual settings* in the pen's sheet, for when one wants them back. Nothing else resets a pen.

Code: `NoteEditorViewModel.applyPalette` and its `settings.collect`, `ToolPalette` and `PenPreset` in `Tools.kt`, `PenSettingsSheet`. Old settings files open as they are.

## 2. The colour of a recording colours only the recording

The player with its buttons takes the recording's colour as its background (`AudioBar`, `tint()`). It will have the app's usual background,
open and folded. The recording on the page keeps its colour. For one that is not on a page yet, the ring round the chosen
colour in the player still shows which it has.

## 3. Zoom lock

* **A padlock in the zoom bar**, beside the percentage. A tap locks the zoom where it is, and another unlocks it. Locked, it is lit.
* **The page still moves**, with two fingers, the wheel or the page list. Only its size stays.
* Locked, none of these change the size: a pinch, a double tap, + and −, *Fit*, the keys, Ctrl with the wheel, turning a page, going to a page or to a word found.
* It is for one tab, is kept with the tab when the app is closed, and is off in a newly opened note.

Code: `CanvasViewportState` holds the lock, so that there is one place to ask. Not every way goes through it now: the pinch in `CanvasInputHandler` sets
the view directly, and `fitPage` and `fitWidth` make a new one. `ViewAnchor` keeps it with the tab. To be checked on both canvases, `CanvasSurface` and `LowLatencyCanvasSurface`.

## 4. Cover tape snaps to shapes

A tape is left out of shape snapping on purpose (`InkSession.extendDrawing`). That goes:

* With *Freehand* tape, hold still at the end of the stroke, as with a pen. A nearly straight strip becomes straight; a circle, rectangle or
  triangle becomes a clean one. Moving on without lifting changes its size and turns it.
* It follows the same switch and holding time as the pens, under *Shapes*.
* *Rectangle* tape is a box already, and stays as it is.
* **A closed shape is filled**: a circle of tape covers all that is in it. In the tape's sheet, *Filled* or *Only the outline*, which runs along
  the shape as a pen's line does. Lines and arrows have nothing to fill.
* A filled tape is tapped, lifted and erased anywhere inside it, not only at its edge.

To watch for: a tape of exactly two points is taken for a box. A strip made straight has two points, and so gets square ends. That
suits a tape, but lifting, erasing and the lasso have to be tested with slanted ones. `CoverTapesTest` now expects that a tape is never straightened, and changes with this.

A filled tape is new in the file: a mark on the stroke that says so, written down in `FORMAT.md`. A version of the app from before this does not
lose it, but **draws only the outline, so what is under it can be seen there**. Drawing (`InkPathCaches`), `CoverTapes.covers`, the eraser and the exports have to know it.

## 5. A picture for each pen, in its colour

Today every pen on the bar is a round dot. Only its colour and size differ, so a pencil and a ballpoint look the same.

* **A picture for each of the seven kinds**: ballpoint, fountain pen, calligraphy pen, pencil, brush, marker, highlighter. Each is known by its outline alone: the pencil by its
  cut wooden point, the fountain pen by its nib, the brush by its hair, the highlighter by its broad slanted tip.
* **All stand with the tip up**, as pens in a cup.
* **The colour is on the pen**: on the tip and on a band round the body. A thin edge keeps black visible in the dark theme and white in the light one.
* **The width**: a short line under the pen, as thick as the pen writes, up to a limit. It replaces the size of the dot.
* The pen in hand stands a little higher and is lit, as now.
* **The tape** gets a roll in its colour in place of the crossed-out eye. Eraser, lasso, text and ruler have pictures of their own already and stay.
* **Five pictures for each kind of pen**, 35 in all, to tell presets of one kind apart: a ballpoint can be a click pen, one with a grip, with a clip, a twist pen or
  a chubby one. *Picture* in the pen's sheet shows the five in the colour of the pen. It changes only how the pen looks on the bar, not how it writes.
* A new pen has the first of the five. *Save as new preset* takes the next one that no preset of that kind on the bar has, so that the copy can be told from the first at once.
* The same pictures stand beside the names in the pen's sheet.

| Kind | Its five pictures, the usual one first |
|---|---|
| Ballpoint | Click pen, Grip, With a clip, Twist, Chubby |
| Fountain | Classic, Gold nib, Hooded nib, Dip pen, Ink window |
| Calligraphy | Slanted, Broad, Reed, Round plate, Flat plate |
| Pencil | With eraser, Mechanical, Stub, Clear stick, Striped |
| Brush | Round, Flat, Fan, Painter's, Long hair |
| Marker | Round tip, Wedge tip, Fineliner, Two ends, Jumbo |
| Highlighter | Block, Slim, Pocket, Gel stick, Ink tank |

![The 35 pictures, five for each kind of pen](images/M9c-pen-pictures.png)

Their shapes are in [M9c-pen-pictures.js](images/M9c-pen-pictures.js), to be taken over from there.

They are drawn for this app, as shapes and not as photographs, so that they are sharp at every size and can take any colour. The owner has seen all
of them below. Code: `PenChip` in `InkToolbar.kt`. The name and colour that TalkBack and VoiceOver read stay.

## 6. A colour for the app's text

* **Settings ▸ Look ▸ Colour of text**: *Usual*, a row of ready colours with purple among them, or one's own from the colour picker. It works with light, dark and follow-system.
* **What it colours**: names, headings and lines of text throughout the app, such as Library, Favourites, folders, notes and settings, and the plain icons beside
  them. Smaller text, such as dates, gets a quieter shade of it. The chosen row, such as Library when one is in it, has a text colour of its own today and has to take it too.
* **What it does not**: what is written in the notes, the paper, red warnings, coloured buttons, the colours of folders.
* **Always readable**: a dark purple cannot be read on a dark background. The app then uses a lighter shade of the same colour, and a darker one in the light theme. The
  choice itself is kept as picked. The mark is the one the app is checked for already, a contrast of 4.5 to 1.
* On Android it goes before the colours taken from the wallpaper, for text only.

Code: `NoteAppTheme` changes the text colours of the scheme, and most screens take theirs from there. `AppColors.onSelected` for the chosen row, and `AppSettings` for the choice.
Places with a fixed colour of their own have to be looked for.

## 7. Presets: several pens of one kind

For example a thin ballpoint for notes, a thick one for headings, and a third that reacts strongly to pressure.

* **Every pen on the bar is a preset**, with its own kind, colour, size, opacity, pressure, tilt, smoothing and line style. One tap takes it up.
* **Save as new preset**, in the pen's sheet: puts a copy of the pen in hand, as it is set now, beside it on the bar and takes it up. With the bar full it is kept in *All presets* only, and the app says so. What is changed
  next changes the new one. The one it came from stays as it was.
* **A name**, if one likes, such as *Headings*. It is shown in the sheet and read out by TalkBack and VoiceOver. Without one it is called by its kind and colour.
* **All presets**: a new button on the bar, just left of the palette. It opens every preset there is, **without a limit**.
  * A tap on a pen takes it up, whether it is on the bar or not. While a pen that is not on the bar is in hand, the button is lit.
  * A mark on each pen puts it on the bar or takes it off. **The bar holds up to 20**, in place of 10, and the count is shown. With 20 there, one has to come off first.
  * Taking a pen off the bar does not delete it. Deleting is separate, and can be taken back from the notice that follows. The last preset cannot be deleted.
  * *New preset*, and moving pens into another order, are here too.
* The bar can be pushed along already when the pens do not all fit.
* A change to a preset in its own settings is kept at once, as in part 1. There is no second *Save* to forget.
* Presets are for all notes, and stay on the device they were made on, as all settings do.

Presets of one kind and colour are told apart by their picture (part 5), by the line under the pen, and by the name.

Code: `ToolPalette.favourites` stays what is on the bar, so old settings open as they are. Beside it comes the list of the presets that are not on it, and a name and a picture in
`PenPreset`. A picture this version does not know is shown as the first of its kind. `withFavouriteAdded`, `withFavouriteRemoved` and `withFavouriteMoved` are there, but no button reaches them. The pen in hand is known by its place on the
bar today (`activeFavouriteIndex`) and has to be known by its `id`, as it may not be on the bar.

![Saving a preset, and the button that opens all presets](images/M9c-presets.png)

The sketch is from before the other pictures and the size buttons, so its pens have only the usual pictures.

## 8. Three size buttons

* **Three buttons just right of the palette**: small, middle and big, each a dot with its size under it. The one the pen in hand writes in is lit.
* **Each can be set.** A tap on the lit one, or holding any of them, opens a slider for that button. That is how the pens on the bar open their settings too.
* **With a preset in hand, a size does not change the preset.** The **normal pen** takes over everything the preset has (kind, colour, opacity, pressure, tilt, smoothing, line
  style) except its picture and name, gets the new size, and is in hand. A tap on the preset brings that back as it was.
* **With the normal pen in hand**, a size only changes its size.
* **The normal pen** is one pen that is no preset. It stands first on the bar with a thin line after it, always has the usual picture of its kind, does not count among the 20, and cannot be
  deleted. What it was last is kept. *Save as new preset* makes a preset of it.
* The three sizes are kept for each kind of pen, as a good size for a highlighter is far too big for a ballpoint. They start at about half, once and twice the usual size of the kind.
* With the eraser, the lasso or another tool in hand the three are grey.
* **A colour from the palette does the same as a size**: with a preset in hand it goes to the normal pen, with everything else of the preset, and the preset stays as it was.
* So a preset changes only in its own settings, and there it is kept at once, as in part 1. Its colour is to be chosen there too, which the pen's sheet cannot do today.

An update makes the normal pen a black ballpoint, and leaves the pens there are as presets.

Code: `InkToolbar`, and in `ToolPalette` the normal pen and three sizes for each `PenKind`. The three buttons, the normal pen and the button for all presets make the bar about 200 dp longer.

![The three size buttons and the normal pen](images/M9c-size-buttons.png)

## Chosen here, and easily changed

| Question | Chosen | Instead |
|---|---|---|
| Does a locked zoom also hold the page still? | No, only its size | Hold it still too |
| Is the lock for one note or for all? | For the tab it was set in | For the whole app |
| What does a snapped tape do at first? | Fills the shape, as the owner asked | Only the outline, one tap away in its sheet |
| Are the three sizes the same for all pens? | No, three for each kind of pen | One set of three for all |
| Is a change to a preset kept by itself? | Yes | Only after *Save*, and otherwise the preset comes back as it was |
| Does the theme colour more than text? | Only text and plain icons | Buttons and highlights in the same colour too |

## Done when

* **Tests.** *Pens*: two open notes and a change in one; a pen changed to another kind and back; a slider dragged quickly; an old settings file; all of it after a restart.
  *Recording*: the player's background is the same for every colour. *Zoom*: each way of zooming listed above, locked and unlocked, on both canvases, and moving the page
  still works. *Tape*: a line, a circle and a rectangle; filled and as an outline; lifted by a tap in the middle, erased, moved, exported, and opened again.
  *Presets*: a copy is changed and the first stays; named, moved, deleted and brought back; put on the bar and taken off; a
  twenty-first on a full bar; a pen in hand that is not on the bar; a hundred presets;
  a size or a colour picked with a preset in hand, which stays as it was, and with the normal pen; each size set, for two kinds of pen; all of it after a restart. *Text colour*: every ready colour reaches the contrast in light and dark,
  on every screen that is checked for it now.
* **Seen**, in light and dark, in the simulated iPad and on an Android tablet: the bar with all the pens at each edge of the screen, and the library in purple.
* **By the owner, on the iPad**: whether the pens are told apart at a glance, whether their settings stay over some days, and whether the lock is where the hand looks for it.
