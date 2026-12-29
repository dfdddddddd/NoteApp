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

Not started. It waits for Adam.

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

- A new app for Wear OS 3 and later, made first for the 480 pixel round screen of a Galaxy Watch Ultra: a list with the note changed last at the top, and the pages of a note.
- A page opens as large as fits in the circle with no corner cut off. A tap zooms in there, a drag moves, a double tap shows it whole again.
- The bezel or crown goes from page to page, and up and down while zoomed in. The Ultra has only the touch bezel, which can be switched off, so a swipe up or down changes the page too.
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
