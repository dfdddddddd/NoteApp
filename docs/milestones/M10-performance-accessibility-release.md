# Milestone 10 — Performance, accessibility, a signed release

> **Status: built. Part 1 was measured on a tablet. Part 2 has not been tried with TalkBack on a device, and no release build has run on one.**

| Part | State |
|---|---|
| 1. Large notes stay smooth | built, see below |
| 2. Accessibility: TalkBack, large text, touch targets, contrast | built and checked on every screen here, see [below](#2-accessibility); not tried with TalkBack on a tablet |
| 3. A signed release: a key of your own, shrinking, and moving over from the debug-signed app | built, see [below](#3-a-signed-release); you make the key yourself: [guide](../RELEASE.md) |

A document-wide spell check, once listed here, is not part of it; the keyboard brings its own.

## 1. Large notes stay smooth

### 1.1 What was slow

Two things grew with the number of strokes in the note:

* **Every frame drew every stroke in view again.** Zoomed out on an infinite canvas, that is all of them.
* **Lifting the pen walked and sorted all of them**, several times over, before the stroke was in.

### 1.2 Finished ink is kept as pictures

`InkTiles` (core) decides, `InkPictures` (app) paints, and both canvas surfaces draw what it says.

* **Only with a crowd on screen**, from 150 strokes. Pictures that are not sharp are shown only from 300;
  below that the strokes themselves are, all through a pinch. It was 1 500 at first, see [1.9](#19-an-ordinary-canvas-was-slower-than-a-huge-one).
* **The stroke under the pen is never part of it.** It is drawn as it always was, and once finished it
  is drawn over the picture until the pen has rested for a second. Nothing was added to the pen's path.
* **Zooming uses the pictures there are**, scaled, and swaps in sharp ones when all of those in view are
  ready. That is why ink can look a little soft *during* a pinch with more than 300 strokes in view. This answers the
  [objection from milestone 3](M3-canvas-modes.md#4-the-substitution-tiles-became-level-of-detail):
  a pinch never waits for tiles.
* **Where there is no picture yet**, a coarse one of the whole page stands in, or the strokes themselves.
* **What is changing is left out of the pictures**: strokes being dragged, resized, erased, or lifted
  from under a cover tape are drawn by themselves. What is erased is gone in the same frame: the piece
  around it is drawn from its strokes until its picture is painted again, up to 1 500 strokes a frame.
* They are painted in the background, take at most 96 MB, and are dropped when the note is closed or
  the app is left.

### 1.3 Lifting the pen

A page's strokes are kept in order as they change instead of being sorted again, and only strokes that
changed since the last look are read again (`DocumentState`, `PageInkCache`).

### 1.4 Measured here

On the build machine, drawing in software at 2560 × 1600, a note of 12 000 strokes. **These are not a
tablet's numbers**: only the comparison means anything.

| | Every stroke | Pictures |
|---|---|---|
| Moving, all in view | 67 ms a frame | 5 ms |
| Zooming in and out | 345 ms | 28 ms |
| Scrolling at reading size | 153 ms | 161 ms |
| Writing a stroke and drawing the frame | 43 ms | 16 ms |

At reading size few strokes are in view and they are drawn themselves, so nothing is gained there.
Putting a stroke into the note went from 20 ms to under 5.

### 1.5 Measured on a tablet

Version 0.9.4 on a large Android tablet at 60 Hz, 12 000 strokes. A typical frame:

| | Every stroke | Pictures |
|---|---|---|
| Moving, all in view | 244 ms | 20 ms |
| Zooming in and out | 248 ms | 18 ms |
| Scrolling at reading size | 176 ms | 15 ms |
| Writing, all in view | 153 ms | 53 ms |

**The pictures do what they are for. Putting a stroke into the note took 43 ms**, which the build machine had
not shown: under 5 ms there. It was walking the page's strokes, several times for each stroke, and looking
each one up. That is gone since:

* `DocumentState` keeps the children of a page by type, and puts only what was written in its place.
  Asking a page for its pictures, tables or text no longer walks its ink either, which the editor does
  many times after every stroke.
* `DocumentState.changedSince` says what has been written to, so `PageInkCache` takes in a new stroke
  without looking at the others.
* A new stroke is not read back from the storage it was just written to.

A test holds it to that: a stroke goes into a page of 20 000 as quickly as into an empty one.

**"Late" was judged too harshly.** 0.9.4 called a frame late when it took longer than 16.7 ms from
beginning to end, but the system lets frames overlap and often allows more. So "100% late" at 20 ms does
not say that frames were missed. The test now goes by the system's own limit, counts frames a second,
and says what the time went on. It also writes with a pen of its own, sending what a real one
sends, and times saving a stroke where the notes are, which can be slower than where the test note is.

**Version 0.9.6 on the same tablet**, from pictures. Typical, slow (one in twenty) and longest frame:

| | Typical | Slow | Longest | Late | A second |
|---|---|---|---|---|---|
| Moving, all in view | 15.3 ms | 19.2 ms | 26.2 ms | 1 % | 60 |
| Zooming in and out | 20.1 ms | 21.2 ms | 34.8 ms | 0 % | 60 |
| Scrolling at reading size | 15.6 ms | 25.2 ms | 40.6 ms | 1 % | 60 |
| Writing, all in view | 11.3 ms | 26.6 ms | 46.6 ms | 6 % | 47 |

With every stroke drawn the same takes 173 to 251 ms. **Writing went from 53 ms to 11.**

* **47 frames a second while writing is mostly the test's own doing**: its pen rests for a quarter of the time, and where nothing
  changes no frame is drawn. 60 × ¾ is 45.
* **The late ones are most likely where the pen lifts**: putting the stroke into the note took 23.8 ms, longest 26.9, which is more than a frame.
  The line itself is on the screen by then. The same took 9.2 ms when every stroke was drawn. The work is
  the same, so the processor probably runs slower when it has little to do; that could not be checked here.
* Since then a touch or a lift of the pen no longer walks all strokes of the page to look for cover tapes (`PageInkCache.tapesOn`).
  How much that saves on the tablet has not been measured.
* Saving a stroke where the notes are takes 13.5 ms, longest 26.9, against 0.4 ms in the app's own storage. That is the price of notes
  in a folder one can see.

**Version 0.12.0 on the same tablet**, from pictures:

| | Typical | Slow | Longest | Late | A second |
|---|---|---|---|---|---|
| 1 200 strokes: moving | 15.1 ms | 18.3 ms | 25.0 ms | 1 % | 60 |
| 1 200 strokes: zooming | 19.9 ms | 23.8 ms | 38.5 ms | 0 % | 60 |
| 1 200 strokes: scrolling at reading size | 11.7 ms | 15.1 ms | 34.1 ms | 1 % | 60 |
| 1 200 strokes: writing | 10.3 ms | 23.9 ms | 36.9 ms | 4 % | 47 |
| 12 000 strokes: moving | 20.4 ms | 21.8 ms | 36.3 ms | 1 % | 60 |
| 12 000 strokes: zooming | 20.1 ms | 21.3 ms | 32.9 ms | 0 % | 60 |
| 12 000 strokes: scrolling at reading size | 13.6 ms | 28.0 ms | 43.7 ms | 1 % | 60 |
| 12 000 strokes: writing | 10.9 ms | 25.1 ms | 41.9 ms | 4 % | 47 |

* **Lifting the pen in the huge note went from 23.8 ms to 7.2**, longest 8.3.
* An ordinary note with dotted paper keeps 60 frames a second: the fault of 1.9 is gone.
* Moving the huge note takes longer from beginning to end than in 0.9.6 (20.4 against 15.3 ms). No more frames are late for it.
* **Saving a stroke where the notes are is what is left:** 13.1 ms, longest 56.9, against 0.5 in the app's own storage. The test writes in its
  own note, so this comes on top of the 7 ms for lifting the pen in a real one.

### 1.6 Measuring again

**Settings → About, tap the version seven times.** It writes a note of 1 200 strokes on dotted paper into the
app's cache and then one of 12 000, moves about in them by itself for about a minute and a half, in the huge
one first without the pictures and then with them, and shows how long the frames took. *Share* passes the numbers on as text: device model, Android
version, display, and times. The test note is deleted afterwards, and no other note is touched.

Some devices report a frame twice. Up to 0.14.0 the test counted both, and showed about twice the frames a second there. Now reports with the
same starting time are one frame, the longer of them. The results in 1.5 are not affected: they stay within the 60 of that display.

### 1.7 Two faults found on the way

* **Bring to front and send to back** did not show until the note was opened again.
* **Ink under a lifted cover tape** showed as lifted only on the page being worked on.

### 1.8 What it does not do

* Opening a very large note was not looked at then. It was later: see [1.10](#110-opening-saving-and-closing).
* Notes with hundreds of PDF pages or pictures are not covered. Those have a store of their own.

### 1.9 An ordinary canvas was slower than a huge one

After 0.9.11 the infinite canvas was reported as laggy. The speed test had a note of 12 000 strokes on blank
paper and nothing in between, and so did not show it. Two causes, both older than that version:

* **Pictures began at 1 500 strokes in view.** At 0.02 ms a stroke on the tablet, 1 400 of them take
  28 ms of a frame that has 16. A canvas with a tenth of the ink was slower than the huge one.
* **Dotted paper was drawn dot by dot.** Zoomed out there are up to 185 000 on the screen, in every frame.
  The canvas now lays one small piece of dotted paper side by side.

A third thing went along: the ring under a hovering pen had the whole note drawn again as it moved. It is
drawn with the selection now, in the ordinary way of drawing. (The low-latency way draws its page as one.)

Counted here, at that tablet's resolution:

| In one frame | Before | Now |
|---|---|---|
| Dots drawn, dotted paper at 25 % | 183 183 | one piece |
| Strokes drawn while moving, 700 in view | 669 | 0 (8 pictures) |
| Strokes drawn while moving, 1 400 in view | 1 340 | 0 (12 pictures) |
| Time to move, 1 400 in view, drawn in software | 22 ms | 4 ms |
| Time to zoom, 1 400 in view, drawn in software | not measured | 9 ms |

**Not measured on a tablet yet.** Lined and grid paper are still drawn line by line, at most 860 lines.

### 1.10 Opening, saving and closing

Drawing was looked at in 1.1 to 1.9. What was left were the moments when everything stands still. Four were found, all of them the
drawing thread, or the pen, waiting for files:

* **Opening a note read the ink of every page before the first one was shown**, on the drawing thread, to learn how far the ink
  reaches. Only an endless note needs to know that. A paged note no longer asks, and an endless one is read in the background.
* **A page was read when it was first drawn**, a file for each stroke. Now the first two pages are read before the note is shown, and
  the ones around the page in view (up to four ahead, two behind) in the background. The sidebar shows empty paper until a page is read.
* **The autosave held the note while it wrote it**, and the pen waited. It is held only to take down what is in it (`snapshotAside`) and
  to put the finished file in its place. What is written meanwhile stays in the journal, as after a crash. The list of files that is
  looked through for ink nobody needs any more is made without holding the note as well.
* **Closing a note that was only looked at wrote all of it again**, and the next note could not open until that was done. Now nothing is
  written.

**One file for the ink, for reading** (`InkPack`). A stroke is still a file of its own in the note: that is what makes writing and
syncing safe. The same strokes are also kept in one file per note in the app's own storage, where a page is a few reads. It is only ever a
copy: it can be deleted at any time, anything wrong with it means that the note's own files are read, and a locked note has none.

Measured here (JVM, local disk), a note of 100 pages with 12 000 strokes, the middle one of 7 times:

| | Before | Now |
|---|---|---|
| Drawing thread reads ink when the note opens | 308 ms | 0.1 ms |
| Read in the background before the note is shown | – | 9 ms |
| Pen waits while the note is saved, at most | about 300 ms | about 13 ms |
| Closing a note that was only looked at | 209 ms | 0.1 ms |

**Not measured on a tablet:** the speed test draws and saves, but does not open or close a note. Where the notes are in Documents every file costs more there (13.5 ms to store one, against 0.4 ms in the app's
own storage), so the difference should be larger, but that is a guess until it is measured.

**What it costs:** the ink is there twice, about 0.2 MB for every 1 000 strokes. **What is as before:** reading `document.json` itself, some
150 ms here for this note, and the first building of the outlines of a page.

### 1.11 Lifting the pen

Where the notes are in Documents, storing one stroke took 13 ms and up to 57 (1.5), and every lift of the pen waited for it. In the app's own
storage it takes half a millisecond. So with the notes in Documents (`CoreConfig.isLibrarySlow`) a new stroke goes there first (`NewInk`), and to
its note half a second later, in the background. Notes in the app's own storage, the iPad and computers write as before.

**The rule stays, a little wider:** a stroke is stored before anything names it, in the note's folder *or* in the app's own storage. What is
kept so that nobody finds a note with a stroke missing:

* A snapshot moves the strokes first. Closing, packing, copying a version, locking and sync all come after one, or move them themselves.
* When moving fails there is no snapshot: the changes stay in the journal and the strokes where they are.
* A stroke is deleted from the app's storage only after it is in the note. Whoever reads looks in the app's storage first, so a file that is
  half written in the note is never read.
* Left by a crash, they are moved when the app starts or the note is opened, also if the notes have been moved elsewhere meanwhile.
* A locked note does not use it: nothing of it may lie about unsealed.

**What it costs:** if the app crashes within that half second *and* is then uninstalled or its data cleared, those strokes are gone.

**Tested:** killed at every step of writing and saving, one storage full or the other, several writers and a reader at once, the lock and sync
tests with it switched on. **Not measured on the tablet:** the line *lifting the pen* in the speed test writes in the test's own note, and says
nothing about this.

## 2. Accessibility

### 2.1 How it is checked

A test opens the app's screens, menus, sheets and dialogs one after another, nearly 60 of them, and looks at each for:

* a control without a name, or one that does not say what it is (a button, a switch, a choice);
* a touch target under 44 dp with another beside it, or overlapping one;
* words cut off, ended with dots or broken in the middle;
* words and icons too near the colour behind them: 4.5 to 1, or 3 to 1 for large words and icons;
* whatever Google's Accessibility Test Framework, which Play uses too, finds besides.

It does so three times: on a tablet in English in the light theme, in Czech in the dark one, and on a phone
in Czech with the text at **200 %**. It is part of the normal test run, so a new button without a name fails it.

The check is `ScreenCheck`, and `ScreenCheckTest` shows it faulty controls to see that it finds them.
That was worth doing: Google's contrast check finds nothing in Compose, not even pale grey on white,
so contrast is worked out here instead, from the picture of the screen.

### 2.2 What it found, and what was done

* **"New note" had no name** for TalkBack; it was read as a nameless button. So were colour swatches,
  the bars in the colour picker, several sliders, and the line between two panes.
* **Colours have names now**: "dark blue", "very light yellow". Two that would sound the same are numbered.
* **What is chosen is said to be chosen**: tools, pens, colours, pages, ticked menu entries.
* **Things that needed dragging have another way**: the colour square can be made brighter, darker,
  stronger or paler by an action, and the line between two panes is a slider that can also swap them.
* **Targets** are at least 44 dp, or stand apart. Where a button had to grow, the space around it shrank, so
  the lists are as compact as before.
* **Large text**: rows wrap where they were cut off, sliders get a line of their own, the sidebar is wider,
  and bars that cannot fit scroll.
* Contrast needed no change in either theme.

### 2.3 Reading a page aloud

To TalkBack the canvas is a picture that says nothing. While TalkBack is on, touching the page says which
page it is and reads its words: PDF text, typed text, then handwriting that has been recognised.
"Next page" and "Previous page" are among its actions. While TalkBack is off, none of this is there, and
nothing was added to the pen's path.

### 2.4 What it does not do

* **Not tried with TalkBack on a tablet.** The tests say what TalkBack is given, not how it is to use.
* Writing, resizing or moving things by their handles, selecting with the lasso, and the corners of a
  scan need a pen or a finger.
* A page is read as one text, not line by line, and pictures and drawings on it are not mentioned.

## 3. A signed release

How to make one is in [RELEASE](../RELEASE.md). What was built for it:

### 3.1 The build

* **The key is read from outside the repository** (`config/signing.properties`, ignored by git). Nobody but the
  publisher has it; without it a release comes out unsigned.
* **Code and resources nobody uses are left out.** The app is 55 MB instead of 88, its code 8 MB instead of 40. Of what is left,
  42 MB is the handwriting recogniser, once for each of four kinds of processor. Google Play sends a device only its own and
  packs it tighter: by the sizes in the bundle, a download of about 11 MB.
* **Nothing is renamed**, so the report of a crash can be read, and names that end up in files stay what they are.
* All languages are in every download, as the language can be chosen in the app.
* The test builds are called "NoteApp test" under their icon, so that the two can be told apart.

### 3.2 Folders, favourites and trash are kept beside the notes

They were only in the app's own database. A reinstall would have lost every folder and brought back what was in the trash, and
so would the first signed release. They are now also in `library.json` ([FORMAT](../../FORMAT.md#10-libraryjson-and-used-byjson)),
which an app reads once when it finds one that it did not write. In doubt a note is *not* in the trash, because the trash is emptied.
Moving the library now also takes `locks.json` along.

### 3.3 One app at a time

The test app and the release find the same folder. A note has one writer: two apps adding to one journal would each lose what the
other wrote. So the app that uses the notes says so in the folder, and any other asks before it touches anything. It is looked
at when an app starts, when it comes to the front, and before a sync in the background. An app that takes the notes back starts
afresh, as what it had in memory is old.

### 3.4 How it was checked

* Tests for the two files, for the start of a second app, and for a library found by an app that was just installed.
* The release was built and signed with a throwaway key. All classes named in its manifest are in it, and of the names its code and
  native libraries mention, none that is missing belongs to something that is used.
* **The shrunk code was run**, on the JVM with a simulated Android: starting, a new note, writing, the menus, version history, a
  password with its twelve words, and sharing as `.inknote` and as a Word file (the same size as the full app's). PDF export could
  not be tried: the simulation cannot write a PDF with the full app either.

### 3.5 What it does not do

* **No release has run on a device.** Handwriting recognition, signing in, the camera and the microphone need one, and each is a
  library that shrinking could have hurt.
* Test apps up to 0.9.10 do not know of 3.3: they neither ask nor step aside. The guide has the test app updated first.
* Two apps opened side by side in the same second could both think they are the one.
