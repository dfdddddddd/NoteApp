# Progress

What each piece of work has done, what was tested, what still has to be, and what does not work. Every thread keeps its own section.

## Maths and graphs

_Last updated 29 December 2026. Branch `claude/project-thread-8jm3d5`._

### Part A: graphs in notes

**Done**

- Insert → Graph asks for an equation, shows a preview, and adds a live graph or a plain picture of it.
- Under a live graph is a slider for every letter that is not on an axis. Moving one redraws the curve. A whole drag is one undo step.
- Edit in the graph's menu changes the equation and how far the axes and sliders go.
- It draws `y = …`, `f(x) = …` (also with other letters, `s(t) = …`), `x = …`, and equations with both letters such as `x^2 + y^2 = r^2`. It leaves a gap where there is one, as in `1/x`.
- A graph moves, resizes, stacks, locks, copies, anchors to text and is deleted like a picture. It is in page thumbnails and in exports.
- It is a new kind of object in the note (FORMAT.md §4.6). Notes made before this open as they did.
- English and Czech wording. When an equation cannot be drawn, the app says why. Nothing goes over the network.

**Tested, by automatic tests on a computer**

- The core's tests: 2401 passed. Eleven of them first failed only because they were run from the wrong folder, and passed from the right one.
- The Android app's editor, export and language tests: 676 passed, and then 3 new runs for the sliders. The rest of the app's tests were not run.
- The desktop version compiles. Its own tests were not run.

**Still to test**

- Everything on a real device: Galaxy tablet, iPad, Windows. No finger or pen has touched a slider yet.
- How smooth a slider is on a tablet, above all for circles and other equations with both x and y, which take the most work.
- A graph going to a second device by Google Drive, and two people changing one at the same time. The later change wins for the whole graph, so two sliders moved at once on two devices may keep only one of them.
- The iPad version was not compiled.
- How an exported PDF and Word file with a graph look.

**Not working, or not there**

- One equation in a graph, not several. No inequalities.
- Angles are in radians only.
- The numbers beside a slider have a decimal point in Czech too. A decimal comma can be typed.
- An app from before this shows an empty place where a graph is. It does not lose the graph.
- Searching in notes does not find a graph by its equation.

### Part B: maths that cannot be solved yet

Started 29 December 2026. Seven steps, each with its own pull request: algebra, calculus, matrices, complex numbers, differential equations, statistics, physics. Not planned: proofs, abstract algebra, tensors, integrals with no elementary answer.

#### 1. Algebra (branch `claude/maths-algebra`)

**Done**

- Only the solutions between two numbers: `sin x = 1/2` with `0 ≤ x ≤ 2π` or `x ∈ [0, 2π]`, for other equations and inequalities too.
- Inequalities with a sine, cosine or tangent, with all their turns or in a range, in radians and degrees.
- Three unknowns with a curve, such as `x + y + z = 6, x - y = 1, x² + y² + z² = 14`.
- Checking: every line of a system with a curve is now called right or wrong, and a solution that was left out is named. So are ranges.

**Tested, by automatic tests on a computer**

- The maths checker's tests: 143 passed. Among them are 80 random inequalities whose answers are held against the numbers and whose lines all go through the checker.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the tests were not run for this step.

**Still to test**

- On a real device with handwriting: whether `≤` and `π` in a range are read well.

**Not working, or not there**

- Two curves where no letter can stand alone without a root, such as `x² + y² = 25, x² - y² = 7`.
- Lines of a system with no solution are "not certain".

#### 2. Calculus (branch `claude/maths-calculus`)

**Done**

- Integrals with `x = sin t` and its relatives, such as `∫ √(1 - x²) dx`. Your own `x = sin t`, `x = t²` or `x = eᵗ` is checked too.
- Slopes of a function of several letters, first and second, solved and checked.
- Double and triple integrals, also with bounds that hold the other letter.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 284 passed. New among them are 72 made-up problems whose every shown line goes through the checker.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: whether `∬` and `∂` are read well.

**Not working, or not there**

- A double integral over a region that only has a name, and polar coordinates.
- Lowest and highest points of a function of two letters.

#### 3. Matrices, lines and planes (branch `claude/maths-matrices`)

**Done**

- Systems written as a table with a bar, solved row by row and checked. Systems with no solution or with endless ones are solved too.
- The rank of a matrix, and eigenvalues with their eigenvectors.
- Points, lines and planes: what they have in common, distances, angles, a line or a plane through points.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 297. Two failed at first, in new tests; after the fix the new tests were run again and passed. Made-up problems (over 200) go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: the long line in a table, `∩`, `∥` and a name with a colon.

**Not working, or not there**

- Letters inside a table that is turned row by row.
- Eigenvectors of three rows and more when the eigenvalues have roots in them.
- Circles, spheres and conics.

#### 4. Complex numbers (branch `claude/maths-complex`)

**Done**

- All roots of `z^n = w`, and equations of the third and fourth degree that come apart into factors.
- Powers by de Moivre, `e^z`, ln, sin and cos of complex numbers, `e^z = w`, and functions `f(z)` with a number put in.
- Sets of points: circles, discs, rings, lines and half planes.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 302 passed. Over 115 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `Re`, `Im`, the bar over z, and bars around a length.

**Not working, or not there**

- Ellipses are checked but not solved. No integrals along a path.

#### 5. Differential equations (branch `claude/maths-differential`)

**Done**

- Letters before y: `x'' + ω² x = 0`, with a force on the right and with `x(0) = A`.
- Up to the fifth order, with values at the start.
- Constants that change (variation of constants), `u = y/x`, and equations with a power of y (Bernoulli).
- Two equations that hold together, such as `x' = x + 2y, y' = 3x + 2y`.
- Integrals of `1/cos x` and `1/sin x`, which these needed.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 308 passed. About 110 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `y'''`, dots over a letter, `C₁'`.

**Not working, or not there**

- Damping with letters only (`x'' + 2δ x' + ω² x = 0`), because the app cannot know which letter is greater. With numbers it works.
- Equations written with dx and dy from the start, three or more functions, the Laplace transform.

#### 6. Statistics (branch `claude/maths-statistics`)

**Done**

- Normal, Poisson, hypergeometric, exponential and uniform distributions, and `P(X < k) = 0.9` solved for k.
- Tables of how often or how likely each number is.
- The line that fits points best, and the correlation.
- Tests of a mean (t and z), confidence intervals, and the χ² test.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 316 passed. Over 135 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `~`, `Φ`, `χ²`, `Po`, `Exp`, and rows of numbers with commas.

**Not working, or not there**

- One-sided tests, tests of two samples, classes such as 10–20, curves other than a line.

#### 7. Physics (branch `claude/maths-physics`)

**Done**

- About 70 school formulas. With `v = ?` or `v =` the app finds the one that fits, or two one after the other.
- Degrees Celsius: as a temperature (293.15 K) and as a difference (20 K).
- Angles as results: `cos α = 0.5`, so `α = 60°`.
- Letters that cancel: `m` in `m g h = 1/2 m v²`.
- `E_k = m v²` is called a formula that goes otherwise, and a gas law worked out with degrees Celsius is called so.
- Asking for heat with `ΔT` given crashed the solver before. That is fixed.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 326 passed. 59 made-up problems without a formula go through the checker line by line.
- All tests of the Android app, with all seven steps together: 1145 passed.

**Still to test**

- On a real device with handwriting: `v =`, `v = ?`, `°C`, `ΔT`, and letters with an index such as `E_k`.

**Not working, or not there**

- A question mark may not be read from handwriting. `v =` does the same.
- More than two unwritten formulas in a row, vectors with units, areas and volumes of shapes.

## Sync with a NAS

_Last updated 29 December 2026. Branch `claude/project-thread-ef9cue`._

**Done**

- Settings, Sync, *Use your own NAS*: address, folder, user and password. Any make that speaks WebDAV. English and Czech.
- Merging, conflicts, locked notes and trying again are the same as with Google Drive and OneDrive; only the place is new.
- A file arrives under another name, is measured there, and only then gets its own. So a connection that breaks leaves no half file that counts.
- An emptied or missing folder on the NAS removes nothing here. A missing one is reported, not made anew.
- A certificate the NAS made itself is shown with its fingerprint before the password is sent. Without https only in one's own network.
- No new library. Setup for Synology, QNAP, Asustor, Nextcloud and others: [SYNC-SETUP.md](docs/SYNC-SETUP.md).

**Tested, by automatic tests on a computer**

- All tests of the core, the Android app and the computer app: 3720 run, 1 failed. It was one about accessibility, disturbed by the search still running after an earlier test, and passed when run again. The release build shrinks without errors.
- The app twice, as two computers, with Apache, nginx, an https server in front of Apache, and WsgiDAV between them: writing on both, a file of 12 MB, a wrong password. That found one fault, with the https server in front, which is mended.
- Two devices whose connection breaks at random hundreds of times, with the app started anew in between: every stroke was on both in the end.

**Still to test**

- With a real NAS, on real devices: the list is at the end of [SYNC-SETUP.md](docs/SYNC-SETUP.md).
- Everything on an iPad. It compiles; the connection and the question about a certificate have never run there.

**Not working, or not there**

- See *On your own NAS* in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

## Galaxy Watch

_Last updated 29 December 2026. Branch `claude/project-thread-u2kkmw`. The plan is [M14c](docs/milestones/M14c-watch-plan.md)._

### Stage 1: choosing a note

**Done**

- *Show on watch* is in a note's menu, in the library and in the open note, with a tick when it is chosen.
- The choice travels with sync, and is written beside the notes, so a reinstalled app still knows it.
- A locked note does not offer it. Locking a note takes the choice away on every device, and removing the lock does not bring it back.
- English and Czech wording.

**Tested, by automatic tests on a computer**

- Choosing and taking off, in both menus; two devices; locking; three devices doing anything in any order.

**Still to test**

- Choosing on a real tablet and seeing the tick on the phone after a sync.

**Not working, or not there**

- A device with an app from before this ignores the choice. It does not lose it.

### Stage 2: the phone sends the pages

**Done**

- The phone draws every page of a chosen note as a picture, an A4 page 1428 pixels across, and puts it into the Wearable Data Layer, which brings it to the watch when it can.
- It runs by itself a moment after something changes, whoever changed it, and also after the app was left. Only pages that look different are sent again. A new title sends no picture.
- Taken off, thrown away or locked, a note is taken out of the Data Layer. A locked note is never sent, not even one that is locked while it is being sent.
- Without a watch that has the app, nothing is drawn. When the watch app is opened it asks the phone to look.
- An endless note is one picture of all that is on it.
- A page with a photo that is still on its way from the cloud is sent without it and again when it has come.

**Tested, by automatic tests on a computer**

- All of the above up to the Data Layer, with a stand-in for it. That stand-in is the limit: Google's own part has not run.

**Still to test**

- That it arrives, on a real phone and watch, and how long a note of many pages takes.

**Not working, or not there**

- A very large endless note is less sharp: its picture is held to 8 million pixels, so that a phone has the memory to draw it.

### Stage 3: the app on the watch

**Done**

- A new app for Wear OS 3 and later, made first for a round screen of 480 pixels: a list with the note changed last at the top, and the pages of a note.
- A page opens as large as fits in the circle with no corner cut off. A tap zooms in there, a drag moves, a double tap shows it whole again.
- The bezel or crown goes from page to page, and up and down while zoomed in. Some watches have only the touch bezel, which can be switched off, so a swipe up or down changes the page too.
- Notes are kept as files on the watch. A page that has changed shows its old picture until the new one is there. What the phone took away is deleted, also while it is open.
- A phone refuses to install the watch app, which has the same id as the phone app and would replace it.
- English and Czech. How to use it, install it over Wi-Fi and what to try: [WATCH.md](docs/WATCH.md).

**Tested, by automatic tests on a computer**

- The list, zooming, dragging, bezel, swiping back, the Back button, a note that is taken off while it is open, pictures that are late, on a round screen of 480 pixels.
- Building the watch app as a test app and as a release.

**Still to test**

- Everything on a real watch: the list is at the end of [WATCH.md](docs/WATCH.md). The connection between a real phone and a real watch has never run.

**Not working, or not there**

- Both apps have to be built on the same computer, or the watch gets nothing: the system goes by the signing key.
- The screen goes dark when the watch decides, also while reading.

## Bringing in Excel and PowerPoint

_Last updated 29 December 2026. Branch `claude/project-thread-1yw4ko`._

### Stage 1: Excel

**Done**

- Insert → Excel sheet. Every sheet becomes a table that can be typed in, cut down to the filled cells, on a page of its own at the end of the note. In an endless note and on a canvas it is placed as a PDF is.
- Kept: values as the sheet shows them (dates, percentages, currencies), bold and the like, colours, fills, alignment, merged cells, widths of columns.
- A sheet that cannot be a table comes as pages to write on, and the app says why.
- One undo takes the whole import away. A file that cannot be read changes nothing.
- English and Czech wording. No new library.

**Tested, by automatic tests on a computer**

- Reading, cropping, number formats, damaged files, all three kinds of note, and on a computer the whole way through a real PDF.
- By eye: files written by LibreOffice and openpyxl, drawn on a computer.

**Still to test**

- A file saved by Excel itself.
- Choosing a file, and a large table, on a real tablet.

**Not working, or not there**

- Charts and pictures in a sheet, formulas that go on working, `.xls` files. The list is in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

### Stage 2: PowerPoint

**Done**

- Insert → PowerPoint slides. A note of pages asks how: as pages to write on, or as pictures, several to an ordinary page, that can be moved, resized and deleted. An endless note and a canvas take them as pictures.
- Drawn: text with its lists, colours and sizes, pictures, shapes, lines and arrows, groups, tables, SmartArt, backgrounds, and all that comes from the design of the presentation.
- One undo takes the whole import away. English and Czech wording. No new library.

**Tested, by automatic tests on a computer**

- Reading, damaged files, both ways of bringing slides in, and on a computer the whole way through a real PDF.
- By eye, next to LibreOffice: 13 presentations, among them simple ones saved by PowerPoint and designs that come with LibreOffice.

**Still to test**

- A large presentation of real work.
- Choosing a file, the question and moving slides as pictures, on a real tablet.

**Not working, or not there**

- Animations, shadows and old EMF pictures are missing. The list is in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

### Charts in PowerPoint files

_1 January 2027. Branch `claude/project-thread-7yh4ud`._

**Done**

- A chart in a presentation is drawn from the numbers in the file, as pages and as pictures. Before, it was an empty frame.
- Kinds: columns and bars (side by side, stacked, shares of 100 %), lines, areas, pies, rings, points, bubbles, radars, prices.
  With title, legend, both scales, names, numbers at the points, dates and the colours of the presentation.
- It is in the shared code, `core/…/office/SlideChart.kt`, so it is the same on Android, iPad and computers. No new library.
- A chart that cannot be drawn is still an empty frame, and the app says so.

**Tested**

- Automatic tests of each kind, of scales, damaged and strange files, and of `garden.pptx`, which has a chart, both ways with
  Android's and with the computer's drawing.
- By eye, next to LibreOffice: 16 charts of 12 kinds, made by a program for this, and the one in `garden.pptx`.

**Still to test**

- A chart made in PowerPoint itself, and any of this on a real tablet or in the simulated iPad.

**The question that once did not appear (simulated iPad): cause not found**

- The pictures and the log of that run show: the file was pressed once, the window for files closed, then there was neither the
  question nor new pages. The next picture is from more than 30 seconds later, when a short message would be gone again.
- So it cannot be told whether the system reported "cancelled", the file could not be read, or the answer got lost in the app.
  In the code nothing was found that explains it. Of the other runs, two asked normally, and so did the eight repeats.
- A picture right after a file is chosen would tell these apart, should it happen again. Nothing was changed for this.

### Stage 3: a new note from a PDF, and several scans

**Done**

- *New note from a PDF* in the library: in the window for a new note, in its menu and in the Create tile. The note is called what the file is called and has no empty page. A PDF that cannot be read makes no note, and the app says why.
- *Insert, and scan the next* after a scan: every page gets a page of its own, and the camera or the pictures open again. One undo for each page.
- English and Czech wording. No new library.

**Tested, by automatic tests on a computer**

- Notes made from PDFs, damaged ones too, and several scans in all three kinds of note.

**Still to test**

- Choosing a PDF, and going from one photograph to the next with the camera, on a real tablet and phone.

## Features in the note editor

_Last updated 29 December 2026. Branch `claude/project-thread-v8iisn`. Each step has its own pull request._

### 1. Find and replace

**Done**

- The search in a note has a new button, *Replace*. Ctrl+H opens it straight away.
- *Replace* changes the place the search stands on and goes to the next. *Replace all* changes every one. One undo takes back all of it.
- Bold, colour and size stay. Locked boxes and tables are left alone, and the app says how many.
- The search takes no notice of accents and capitals. A switch beside the field makes it do so, for changing `cas` but not `čas`.
- English and Czech wording.

**Tested, by automatic tests on a computer**

- 2,471 tests of the shared part: all passed.
- 1,172 tests of the app: one failed. The two buttons were cut off with the largest text on a phone. That is put right, and the accessibility and search tests pass again.
- The desktop version builds. The iPad version was not built.

**Still to test**

- On a real tablet and phone: whether the bar leaves enough of the page above the keyboard, and Enter on a real keyboard.

**Not working, or not there**

- Handwriting and text in PDFs cannot be replaced.
- A phrase that goes over from one page to the next is not found.

### 2. Turning, cropping and describing a picture

**Done**

- A selected picture's *Arrange* menu has three new buttons: *Rotate*, a quarter turn clockwise, *Crop* and *Describe*.
- Cropping shows the whole picture with a frame to drag. What is cut off stays in the note and can be brought back.
- A description is found by the search, in the note and in the library, and is read aloud with the page.
- A picture copied to another app goes turned and without what was cut off.
- English and Czech wording. FORMAT.md describes the new `crop` field; older notes open as before.

**Tested, by automatic tests on a computer**

- 2,482 tests of the shared part: all passed.
- 1,181 tests of the app: two failed, both in the tests themselves. One had to be told of the new full-screen crop window, the other did not wait for undo to finish. Both pass now.
- The desktop version builds. The iPad version was not built.

**Still to test**

- On a real tablet and phone: dragging the crop frame with a finger and with the pen, and pasting a cropped picture into another app.
- A cropped picture in an exported PDF, looked at by eye.

**Not working, or not there**

- Only quarter turns, no other angles.
- An older version of the app shows a cropped picture whole and squeezed. The crop is not lost.

### 3. Grouping

**Done**

- A loop round several things, writing, pictures, boxes, sticky notes or tables, shows them as one selection with a new button, *Group*. *Ungroup* is in the same place.
- Moving any one of a group moves all of it, with the lasso or by the handle of a picture. One undo takes it back.
- A group can be dragged to another page, is copied with its page, and stays together when the eraser splits a line in it.
- FORMAT.md has the new object type `group`. Older notes open as before, and an older app shows a group as separate things.
- English and Czech wording.

**Tested, by automatic tests on a computer**

- 2,550 tests of the shared part, with the PowerPoint and NAS work in: all passed.
- 1,203 tests of the app: all passed.
- The desktop version builds. The iPad version was not built.

**Still to test**

- On a real tablet: dragging a group with a large picture in it, by pen and by finger.
- A group made on one device and moved on another at the same time.

**Not working, or not there**

- A group with anything but writing in it can only be moved, not turned or resized.
- Copy, Cut, Duplicate and the colour act on the writing only.

### 4. Turning handwriting into typed text

**Done**

- Select writing with the lasso, then the menu with three dots, *Turn into typed text*. Android only: the computer and the iPad have no recogniser, so the button is not there.
- What was read is shown first and can be corrected. It then takes the place of the ink, or goes below it if the ink is to be kept.
- What could not be read stays as ink. One undo brings everything back.
- English and Czech wording.

**Tested, by automatic tests on a computer**

- 2,557 tests of the shared part: all passed.
- 1,208 tests of the app: all passed. The recogniser in them is a stand-in.
- The desktop version builds. The iPad version was not built.

**Still to test**

- On a real tablet, with the real recogniser: how well it reads, and whether the size of the text fits the writing.

**Not working, or not there**

- Not on Windows, Linux or the iPad.
- The text does not take the colour of the pen, and does not move with a sticky note it lies on.

## Send to back and Bring to front

_Last updated 29 December 2026. Branch `claude/project-thread-caxz15`._

**Done**

- Ink was always drawn over everything else, so *Send to back* could only move a drawing behind other ink. Now it goes behind pictures, text, sticky notes, tables, graphs and placed PDF pages, and *Bring to front* puts it back on top.
- A pen line can also go behind a highlighter. A cover tape stays on top.
- A group goes as one, and writing on a picture stays on that picture.
- Pictures, notes and boxes circled together with the lasso have both commands as well.
- *Forward* and *Backward* take a picture past a drawing that was sent back, in one step.
- The screen, the low-latency surface, page previews and exports all draw it the same way.
- FORMAT.md has the new field `stacked`. Notes look as they did until something is sent to the back. An older app shows such ink on top and keeps the field.

**Tested, by automatic tests on a computer**

- 2,568 tests of the shared part: all passed.
- 1,219 tests of the app: all passed but one, which failed in the full run on an error left over from another test, and passed on its own.
- The tests of the desktop version passed. The iPad version compiles.

**Still to test**

- On a real tablet: a drawing sent behind a picture, and how smooth a page is with very much ink sent to the back.

**Not working, or not there**

- A picture cannot be brought over ink that was not sent to the back.
- A single note, box or table has no such command in its own menu.

## Writing together without a computer

_Last updated 29 December 2026. Branch `claude/project-thread-swmntk`. The plan is [M13b](docs/milestones/M13b-together-without-a-computer-plan.md)._

### Stages 1 and 2: an Android device hosts, and the others scan

**Done**

- *Write together…*, *Host on this device*: a tablet or phone is the meeting place. A password of its own is made up each time and shown to nobody.
- The invitation is shown as a QR code. Android scans it in *Join with an invitation*; an iPad reads it with its camera. A tapped invitation opens the app, which asks first.
- A new address, another Wi-Fi or another host keep the note's secret, so it stays the same note.
- While the hosted note is on the screen, the screen stays on.
- Passwords are kept for each server, and none is offered to another.
- English and Czech.

**Tested, by automatic tests on a computer**

- Two and three copies of the app over real connections: writing at once, a guest who is there before the host, the host leaving and another going on, another network, a port that is taken, a stranger.
- The server by itself on a simulated Android 14.

**Still to test**

- Between two real devices: the steps are in [WRITE-TOGETHER.md](docs/WRITE-TOGETHER.md#trying-it-between-two-devices).
- On an iPad: that the camera opens an invitation in the app.

**Not working, or not there**

- An iPad and a computer cannot host this way. A computer can still be the server.
- The host has to keep NoteApp on the screen.

### Stages 3 and 4: remembered devices, and looking through each other's notes

**Done**

- Devices that met once are remembered on both sides and can be invited into a note by name. The other side is always asked first. *Forget* ends it.
- A code of twelve letters to type, for five minutes and one use, where there is no camera.
- For each remembered device: nothing, read, or read and edit. It begins with nothing.
- The library shows who is looking, and which note they have open. *Stop* ends it.
- For each note: editing from other devices by nobody, by chosen devices, or by all.
- Changes that could not be sent are kept and sent later. Nothing else stays with the visitor.
- English and Czech.

**Tested, by automatic tests on a computer**

- Between copies of the app over real connections: both settings in every combination, a setting changed while somebody looks, a changed app that
  sends edits anyway, locked and deleted notes, a connection lost with changes on their way and the app restarted in between.
- The new screens in both languages, with large text, in the dark and on a phone.
- All tests: 2,576 of the shared part, 1,255 of the Android app, 69 of the computer app and 6 of the server passed. The release build can be shrunk, and the iPad code compiles.

**Still to test**

- Everything between two real devices, above all that they find each other on a real Wi-Fi. The steps are in
  [WRITE-TOGETHER.md](docs/WRITE-TOGETHER.md#trying-it-between-two-devices).

**Not working, or not there**

- One of the two has to be an Android device. An iPad or a computer can look, let others look, and be invited, but two of them alone cannot meet this way.
- In a note of another device the pens of the others are not shown while they move.

## Pens, zoom lock and colours

_Last updated 1 January 2027. Branch `claude/project-thread-w2mzly`._

**Planned, not begun:** [docs/milestones/M9c-pens-zoom-colours-plan.md](docs/milestones/M9c-pens-zoom-colours-plan.md). Eight things asked for after using the app on an iPad. All are in the code
that iPad and Android share. Pen settings that get lost and the colour of recordings come first, as they are faults.

## The speed test, and documents that were out of date

_Last updated 2 January 2027. Branch `claude/project-thread-x87nwm`._

**Done**

- The speed test counts a frame once, also on a device that reports it twice. Before, such a device showed about double the frames a second. Results from before this fix are too high there.
- README.md and KNOWN_ISSUES.md say what is true now: what has been used on real devices, the number of tests, and faults that were mended since.

**Tested, by automatic tests on a computer**

- A new test hands every frame over twice. It failed before the change and passes now.
- All tests: 2,624 of the core and 6 of the server passed. Of 1,278 of the Android app one failed: a QR code made from random letters was not found by the test's reader. Of 71 of the computer app two failed for want of a screen. All three passed when run again, the two with a screen.

**Still to test**

- The speed test on the tablet that showed the double number. That it reports frames twice is the likely cause and a known fault of some Android devices, but it was not seen happening.

## Pens: settings, presets, sizes, pictures and tape

_Last updated 1 January 2027. Branch `claude/project-thread-t6bob0`. Parts 1, 4, 5, 7 and 8 of the [plan](docs/milestones/M9c-pens-zoom-colours-plan.md)._

This comes after the section above, and the first pen being black on dark paper, named under the iPad, is mended here.

**Done**

- **Pen settings stay as they were set.** There is one set of pens for the whole app, so another open note no longer puts old ones back. Each pen remembers the settings of every kind it has been. Saves are made in order. *Back to usual settings* is in the pen's sheet.
- **The first pen can be seen.** Until it is given a colour it goes by the paper: black on light, light on dark, blue on white paper in the dark theme. A colour someone picked is never changed.
- **Presets.** A button shows all of them, any number, and up to 20 are on the bar. Each has a name and a picture. They are saved from the pen in hand, put in another order, and deleted with a way back.
- **A normal pen and three size buttons.** The normal pen stands first on the bar. A tap on a size button changes the size, holding it sets what the button stands for.
- **35 pictures**, five for each kind of pen, drawn in the preset's colour with the tip up.
- **Cover tape snaps to shapes.** With a freehand tape, hold still at the end as with a pen. A strip becomes straight with square ends, a closed shape becomes a clean one and covers everything in it, or only its outline if that is chosen in the tape's sheet. A filled tape is tapped, picked and erased anywhere inside.

**Tested, by automatic tests on a computer**

- The core's tests: all 2605 passed. The Android app's tests: 1275 ran and 2 failed, both because of very large text (names in the list of all presets were cut, and a check looked at a button scrolled out of sight). Both are mended, and those tests and the ones beside them passed when run again.
- The tests of pen settings were run against the old code first, where 4 of 5 failed. That quick changes of a slider are saved in the right order is tested on the settings alone, because the fault itself could not be made to happen in a test.
- Snapping of tape: strips at an angle, circles, rectangles, arrows, lifting, each of the three ways of erasing, moving, turning, resizing, and opening the note again. Filled and lifted tape is also looked at pixel by pixel in the low-latency ink of Android.
- The tests of the Windows and Linux app: all 70 passed, two of them only once there was a screen for them to open a window on.
- The iPad version and the shrunk Android version compile. Neither was run.

**Still to test, on a real iPad and a real Android tablet**

- All of it. No pen or finger has touched this yet, and it was not tried in the simulated iPad either.
- How the pictures look at their real size, and whether the bar is easy to hit with 20 pens on it.
- Holding still at the end of a tape with the Pencil and the S Pen, above all with a narrow tape.
- A large filled tape in a long note, for speed.
- Two devices with different versions of the app.

**Not working, or not there**

- An earlier version of the app shows a filled tape only as its outline, so what is under it can be seen there. It does not lose the mark.
- A closed shape drawn without holding still is not filled.
- Presets are kept on each device and do not go to another one.

## Zoom lock, colour of recordings and colour of text

_Last updated 2 January 2027. Branch `claude/project-thread-t6bob0`. Parts 2, 3 and 6 of the [plan](docs/milestones/M9c-pens-zoom-colours-plan.md), which is all of it._

**Done**

- **Zoom lock.** A padlock in the zoom bar, beside the percentage. Locked, the page moves and its size stays: pinching, double tap, the buttons, the keys, Ctrl with the wheel, turning a page and going to a page or a found word change nothing about it. It is for one tab, is kept with the tab when the app is closed, and is off in a newly opened note.
- **One page at a time, locked:** a page larger than the screen can be rested on at any part, and the next one is gone to at its top.
- **The colour of a recording colours only the recording.** Its player looks the same for every colour, open and folded.
- **Colour of text**, in *Settings, Look and layout*: the usual one, eight ready ones with purple first, or one's own. It is for names, headings and plain icons, in a shade that can always be read. Small print is quieter. Notes, warnings, buttons and folder colours keep theirs.
- A standing pen bar that floats now stops above the zoom bar. With the padlock there, it covered a button.

**Tested, by automatic tests on a computer**

- All of them, on the final state: 2630 for the core, 1297 for the Android app, 72 for the Windows and Linux app. None failed.
- Zoom lock: each way of zooming, locked and unlocked, that the page still moves, and that the lock comes back with its tab.
- Recording: the player's background is the same for every colour. The test fails with the old code.
- Text: every ready colour reaches a contrast of 4.5 to 1, light and dark. The checks of every screen were also run with a dark purple in the dark theme and a yellow in the light one.
- The iPad version and the shrunk Android version compile. Neither was run.

**Still to test, on a real iPad and a real Android tablet**

- All of it. Neither a finger nor a pen has tried it, and it was not tried in the simulated iPad.
- Low-latency ink on Android with the zoom locked. A computer has no such surface, so only its handling of fingers was tested.
- The colour of text together with the wallpaper colours of a real Android device.

**Not working, or not there**

- The colour of text and the zoom lock are kept on each device and do not go to another one.

## The iPad, tried in a simulator

_Last updated 30 December 2026. Branch `claude/project-thread-a49f3b`._

**Done**

- A script on GitHub's Macs goes through the app in a simulated iPad as a person would, looks at the screen after each step and
  keeps pictures: see [docs/IPAD.md](docs/IPAD.md#trying-every-button-in-a-simulated-ipad).
- The installable file for a real iPad is built again. It no longer fitted into the memory of GitHub's newer Macs, so it is made
  on the older kind, in about 50 minutes.
- Faults it found, put right:
  - A ruler could lie half outside the screen, and was drawn thinner than it is when zoomed in.
  - The library kept the old name and number of pages of a note that was open.
  - Choosing Czech closed the settings.
  - Back from *Time spent on notes* went to the library, not to the settings.
  - The line between two panes was hard to hit with a finger, which drew on the paper instead.
  - *Darken paper in dark theme* and other settings did not reach a note that was already open.
  - The first pencil line appeared only after some seconds on a slow device.
  - After a table was put in, the menu still belonged to the box that was selected before, and Delete would have deleted that.
  - Pressing the middle of a tab with a very short name closed it, as the cross reached that far.

**Tested**

- In the simulator, the last round of each group: settings, tabs and panes 133 of 133 steps; pens, erasers and lasso 178 of 178;
  library 115 of 115; pages, export, recording, versions, the lock and maths 111 of 111; text, tables, graphs, pictures and files
  110 of 111; the buttons none of these press 43 of 43.
- The one that failed: once, nothing was asked after PowerPoint slides were chosen. Chosen eight times more, it was asked each
  time, so the cause is not known.
- Not pressed: most single signs of the maths list, the copy buttons of the help, *Import a note*, *New note from a PDF* and the
  download of the model for searching handwriting.
- The shared tests on a Mac passed. On a computer all 3836 tests of the core and the Android app passed.

**To try on a real iPad**

- The Pencil: pressure, tilt, how it feels, squeeze and double tap, the palm on the screen.
- How fast it is, above all a long PDF and a full page.
- The camera (scanning, QR codes), Face ID or a fingerprint for locked notes, the microphone.
- Dragging the toolbar up from the bottom edge.
- Command and A with a keyboard, when a folder is renamed: in the simulator it did not always take everything.
- Signing in to Google Drive or OneDrive, and two devices writing together.

**Not working, or not there**

- The first pen is black and does not show on dark paper. See [KNOWN_ISSUES.md](KNOWN_ISSUES.md#coloured-paper).

### Next: reading handwriting on the iPad

Built since: see [Reading handwriting on the iPad](#reading-handwriting-on-the-ipad).

## Reading handwriting on the iPad

_Last updated 2 January 2027. Branch `claude/project-thread-tqpxjp`. The plan: [M11b](docs/milestones/M11b-ipad-handwriting-plan.md)._

**Done**

- The iPad reads handwriting with Google's ML Kit, as Android does: *Turn into typed text* in the lasso's menu, *Read handwriting now* in
  the note's menu, the search, and the languages in the settings. English, Czech, German and Slovak.
- The strokes, their times and the size of the writing are handed over exactly as on Android.
- A language is fetched once. Without a network the app says so at once, and gives a slow one ten minutes. The message on an iPad does not speak of Google Play.
- The settings say what Google learns: the kind of device, the language chosen, how well the reading runs. Not what is written.
- The app for a real iPad is put together with CocoaPods. An app made without the library still works and does not show the buttons.

**Google's library, tried by itself on a Mac**

- On an Intel Mac of GitHub's it fetched, read and deleted all four languages. The lines are neat print that a computer wrote, so this says that the
  reader works and knows the letters, not how well it reads a hand.
- English, Czech and German came back letter by letter, with ů, ň, í, č, ř, š, ť, ž, é, ö, ä and ü. One Czech line began with a small *p* instead of a large one.
- Slovak: every word, but the marks of *ľ*, *Ľ* and *ď* were left out, and that of one *ň* of three. Whether that is the print or the reader, a hand will show.
- It adds about 10 MB to the file to install, and 34 MB on the iPad.

**Tested**

- On a computer: the full suite on the final state, 4003 tests of the core, the Android app and the computer app. New ones: what is handed
  over is what Android hands over, a missing model, a download that fails, a deleted model.
- **No run of the Android app's 1301 tests on the final state was all green.** In each of two, one test failed, a different one each time, and passed
  when it was repeated alone: `TextObjectMenuTest.aTextBoxHasNoCopyOrMore`, over something another test had left running, and
  `RememberedDevicesTest.lettersPairTooAndRunOut`, which waited too long for a code to run out. Neither touches what was changed here. Before the
  newest `main` was brought in, one full run failed the first way, in `AudioBarTest`, and one was all green.
- Merged on trial with pull requests 34 and 35, which mends the first way: all 4071 tests pass.
- In a simulated iPad, with a stand-in for the reader: 13 of 13 steps, from the lasso to the typed text, undo, the search and the languages. Twice, the second
  time on the final state.
- On the Intel Mac, without a network: the app says so at once. That a slow download is waited for was seen to be needed there, and not seen again since.
- The whole app was put together with the real library for a real iPad, as a trial version. The one to install was not made.

**Still to test**

- Everything on a real iPad: how well it reads a real hand in each language, how fast, and the first download there.
- That a note read on one device is found on the other.
- A network that goes away in the middle of a download, and mobile data.

**Not working, or not there**

- Windows and Linux have no reader. Two languages in one note are not read.
- CocoaPods takes no new versions any more: a newer ML Kit will have to come another way.
