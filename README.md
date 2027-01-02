# NoteApp

A handwriting-first note-taking app for Android, iPad, Windows and Linux, with a viewer for the Galaxy Watch, built around three canvas models (fixed pages,
infinite scroll, infinite canvas), a Word-like typed-text layer, browser-style tabs with split
panes, and sync to hardware you own.

The name is a placeholder. It lives in exactly two places —
[`AppInfo.NAME`](core/src/commonMain/kotlin/com/example/noteapp/core/AppInfo.kt) and `app_name` in
`androidApp/src/androidMain/res/values/strings.xml` — so renaming it is a two-line change.

> **Status: milestones 1 to 14 are built, except for 11b; 15, Google Play, is planned** (see the
> [roadmap](#roadmap)). It has been used on a real Android tablet, an iPad, a Windows computer and a watch, and Google Drive
> sync and the AI helper (with a real model) have worked. Much of the rest has only been tested automatically. You can draw, zoom, pan, select, snap shapes, use a
> ruler, type — flowing rich text, text boxes and tables you can select, drag, resize, reshape,
> lock and export as a picture or a spreadsheet, and scribble to erase or double-tap if you ask it
> to — keep several notes open in tabs and split the screen between them — and put pictures,
> sticky notes, scanned pages and annotated PDFs on a page, or start one from a template — and
> **export** a note as a PDF (an annotated PDF keeps its original page), pictures, a Word document
> or text, one note or many — **search** every note's title, typed text and handwriting (accents
> ignored), **read handwriting** on the device in English, Czech, German or Slovak, **record audio**
> beside your writing and tap a word to hear it, and see **how long** you spend on each note.
> The app speaks **English and Czech**; another language is one translated file and one line
> ([how](docs/LANGUAGES.md)).
> **3,979 tests** (January 2027): 2,624 in the shared core, 1,278 driving real pointer
> events, real keyboard input, a real font and real Skia pixels through the Android layer on the
> JVM, 71 for the app on a computer and 6 for the server.
>
> A few things are worth reading before judging it. The front-buffered low-latency drawing path the
> spec asks for is built and merged but **defaults off** and its latency is **unmeasured** — there
> is no device in this build environment; see
> [the record](docs/milestones/M2b-front-buffered-ink.md). Very full notes are drawn
> from stored pictures of the ink; on a tablet that is
> [twelve times quicker](docs/milestones/M10-performance-accessibility-release.md#15-measured-on-a-tablet).
> And milestone 4 stores text a paragraph at a time, which means two people typing in the *same*
> paragraph will not merge letter by letter: one text wins and the other is kept and offered, as
> [argued out here](docs/milestones/M4-text.md#3-why-text-is-stored-a-paragraph-at-a-time).
> Milestone 5's panes and tabs have been through two device reports and the
> [record says what changed](docs/milestones/M5-tabs-and-panes.md#8-fixes-after-the-first-device-report);
> what remains unbound is Ctrl-1 to Ctrl-9, which are the heading styles here.
> Milestone 8's **handwriting recogniser (ML Kit) has never been seen to read a word** - it needs a
> device, and the version first tried on one could not work (fixed since) - and how strokes are gathered
> into lines is tuned on synthetic strokes, not your writing
> ([record](docs/milestones/M8-recognition-search-audio-time.md#5-not-verified-and-not-built)).
> Milestone 7's PDFs are written by Android's own PDF writer, which **cannot run here**: no PDF this
> app writes has been opened yet. Its Word files *have* been opened — in LibreOffice and
> python-docx, not in Word ([record](docs/milestones/M7-export.md#5-what-is-not-verified-and-what-is-not-built)).
> Milestone 6 found and fixed a **data-loss bug from the first milestone** — erase a stroke, let
> autosave run, undo, and the stroke came back with no points — and says which notes it may already
> have hurt ([record](docs/milestones/M6-objects-and-pdf.md#3-a-bug-that-was-already-there)). Its
> camera and PDF renderer have never run here, and the page scanner has only seen synthetic photos.
> [KNOWN_ISSUES.md](KNOWN_ISSUES.md) has the rest.

---

## What is actually working today

**Writing**

* Seven pens that genuinely differ: ballpoint, fountain, calligraphy (a real chisel nib), pencil
  (opacity varies with pressure), brush, marker, and a highlighter that lies under the writing:
  ink, typed text, and the letters of an imported PDF or a picture stay as dark, or on a dark page as light, as they were.
* **A highlighter that helps**: in its settings, *Always straight* makes every stroke a straight line in any direction, and
  *As thick as the text* fits it to the line it runs along, typed, printed in a PDF or a picture, or written by hand. Nothing
  is sent anywhere for that.
* A **pencil with grain**: rough at the edges, denser the harder you press, the same on the screen and in
  a PDF.
* **Dashes, dots, or both in turn, evenly spaced**, with any pen: choose the line style in the pen's settings, and how long
  and how far apart.
* **Cover tape**: hide an answer under a box drawn from corner to corner, or a freehand strip, in any
  colour. Tap it to see what is under it - a thin border shows where it was - and again to cover it.
  Hold still at the end of a freehand one and it becomes a clean shape, filled if it is closed.
* Per-pen size, opacity, pressure response, tilt response and stabilisation — and the stabilisation
  does not make the ink lag behind the pen.
* **Presets**: any number of pens, each with a name, a picture in its own colour and its own settings. Up to 20 are on the bar,
  and a button shows them all. Beside them are a normal pen and three size buttons, whose sizes you set.
* A full colour picker: saturation/value square,
  hue and opacity strips, hex and RGB entry, swatches and recent colours.
* Whole-stroke and partial erasers with adjustable size, **circle to erase** (draw round it and
  everything inside goes, in one undo step), "erase highlighter only" and "erase cover tape only" modes, and clear-page. Partial erasing cuts strokes into fragments rather than masking pixels, so it holds
  at any zoom and exports as vectors.
* S Pen: hold the button to erase, click to undo, double-click to toggle pen/eraser — all
  remappable, though on Android so far only in `settings.json`. The eraser end of the pen erases. A hover cursor previews the tip.
* Palm rejection, in both arrival orders: a finger landing while the pen writes, and a hand already
  resting when the pen arrives.
* All tools are in one bar that scrolls. Take it by its six dots and drag it to any edge, or leave it floating over the page.
* Undo and redo from the toolbar, a two- or three-finger tap, or Ctrl+Z / Ctrl+Y.
* Hold the pen still at the end of a stroke and it settles into a line (snapped to 15° when close),
  arrow, circle, ellipse, triangle, rectangle, square, diamond, polygon or star — and you see it
  before you lift. Rounded corners, overlaps and small gaps are allowed for; what fits no shape is
  left as you drew it. Keep the pen down and move it away or closer to resize the shape, sideways to
  turn it (Settings can switch that off).
* An on-screen ruler: drag it with a finger, turn it with two, and the pen draws dead straight
  along its edge. Only when the stroke starts against the edge, so the rest of the page stays free.

**Moving around**

* Pinch to zoom, two fingers to pan (one while typing), double-tap for 100%, buttons and a percentage for a mouse, and
  Ctrl+= / Ctrl+- / Ctrl+0 for a keyboard. Pages are held to 25–800%, the infinite canvas to
  5–2000%.
* Three canvas models that actually work: fixed pages, an endless scroll that grows as you write
  (down or across, on the paper width you choose), and a canvas unbounded in every direction with a
  minimap and a *Jump to content* button when you lose your work off screen. Its paper grows round
  everything on it; a PDF goes where you are looking, or in the canvas's corner when you see it all.
* A page thumbnail sidebar, scroll-down / scroll-across / one-page-at-a-time navigation, and
  conversion between the three models with a plain statement of what changes.

**Typing**

* A flowing rich-text body on every page, floating text boxes anywhere, and tables whose cells are
  small text frames of their own.
* Bold, italic, underline, strikethrough, superscript and subscript; colour, size and highlight;
  eight named paragraph styles from Title to Code, so a document has structure rather than just
  formatting.
* Left, centred, right and justified alignment; indents; line spacing; bullet, numbered and
  checkbox lists that nest and renumber themselves.
* Text overflows onto the next page through linked frames, so a body can run the length of a note
  without a paragraph ever changing which page it belongs to.
* **Graphs** of an equation, such as `y = ax + b`: a slider under it for each letter, and Edit for the
  equation. Or the same graph as a plain picture.
* **Pictures** can be turned, cut to a part and described in words. What is cut off stays in the note and can be
  brought back; the search finds a picture by its description.
* **Excel files**: Insert → Excel sheet brings in every sheet as a table you can go on typing in, cut to the
  filled cells. A sheet too large for a table comes as pages to write on, as a PDF does, and the app says why.
* **PowerPoint files**: Insert → PowerPoint slides brings in the slides as pages to write on, or as pictures, several
  to a page, that can be moved, resized and deleted.
* **A new note from a PDF**, made in the library, and **several pages scanned** one after the other, each on a page of
  its own.
* **Groups**: draw a loop round writing, pictures, boxes and notes, and tap Group. Moving one of them then moves all.
* Tables: insert and delete rows and columns, merge and split cells, Tab between them — and Tab in
  the last cell adds a row.
* Cut, copy and paste with formatting intact, inside a note and between notes.
* A keyboard shortcut for all of it, context-aware: on the canvas `P`, `E` and `L` pick tools; in a
  paragraph they type letters.
* Mouse and trackpad: wheel to scroll, Ctrl-wheel to zoom, middle-drag or space-drag to pan,
  right-click for a context menu, and a cursor that says what a click will do.

**Selecting**

* Lasso or box select — circle a thing whole, or only touch it: tap the lasso again to choose — then move, resize, rotate (with 15° detents), pull onto another page, recolour, change thickness,
  duplicate, delete, bring to front, send to back, or straighten. The menu for it is beside what is selected: above
  it, or below where there is no room.
* Cut, copy and paste — including between notes: a Paste button while the lasso is chosen, the Insert
  menu, or Ctrl+V.

**Notes and the library**

* Create notes in any of the three canvas modes, in A3–A6 / B5 / Letter / Legal / Tabloid, portrait
  or landscape, with procedurally drawn blank, lined, dotted, grid, graph, Cornell, isometric and
  music-staff backgrounds — with spacing, opacity, line width and margin controls.
* **Coloured paper**: fifteen named colours, from ivory to blackboard, or any colour of your own, for a
  new note, for one page or for the whole note. Typed text and the ruling stay readable on it.
* **Room beside a PDF**: Page setup widens the paper at the left, the right or both, for one page or all
  of them, and what is on the page stays where it is.
* **Search inside a note** (the magnifier, the note menu on a phone, or Ctrl+F): typed text, handwriting that was read and
  the text of imported PDFs, marked on the page, with next and previous. **Replace** (Ctrl+H) writes something else in place
  of typed words, one place at a time or all at once, and one undo takes it back.
* Add, insert, duplicate, reorder, clear and delete pages; set paper and background per page or for
  the whole note.
* Continuous autosave with no save button, and recovery of work committed before an abrupt exit.
* Nested folders, favourites, recents, five sort keys, a trash that keeps notes for 30 days, and
  three views: list, grid, and **folders** drawn large with their notes beside them.
* A folder can have any colour, and one of the built-in icons or **a picture of your own** (PNG, JPG
  or WebP).
* Light, dark and follow-system themes with Material You, a compact layout option, and dark-mode
  paper inversion that leaves ink colours alone. Only white paper follows the dark theme by itself.
* **Search** the library by title, typed text and handwriting, which is read on the device in the
  background as you write (or only when you ask - Settings → Handwriting recognition).
* **Turn handwriting into typed text** (Android only): select it with the lasso, then ⋮ → *Turn into typed text*. You see what was read
  and can correct it before it takes the place of the ink, or goes below it. One undo brings the ink back.
* **Read handwritten maths**: select an equation with the lasso, then ⋮ → *Read maths*. It is read on the device, shown as it would be printed,
  and signs the app is not sure of are outlined: tap one to say what it is, and the rest is read again around it. Copy it as LaTeX.
* **Check your working**, offline: write the steps under each other and the app finds the first line that does not follow, boxes the
  part that is wrong and says what kind of slip it is. Or ask for a **hint**, or for the whole **solution** step by step. School algebra
  (equations, inequalities, also beside a condition such as `x ≠ 5`, fractions, powers, roots, logarithms, linear systems) and calculus (derivatives, integrals, limits, sums).
  Angles in degrees or radians, chosen apart for calculus. *Show on page* marks the mistakes in the note itself, with a highlighter or
  an underline, in one of five colours.
* **Record audio** while writing and tap writing to hear it, or replay the note being written. A
  recording sits on the page like a picture: move, resize, lock, colour, copy, put it in front or
  behind, anchor it to text; its play button works whatever tool is chosen.
* **Time spent** per note and a statistics screen.
* **Sync** notes, folders, icons and the trash between devices through your own **Google Drive** or
  **OneDrive**, or **your own NAS** of any make over WebDAV, over Wi-Fi only, with big files on Wi-Fi only, or over mobile data too. Writing done on
  two devices without a connection is merged; a paragraph typed differently on both is shown for
  you to choose. **Sync now** is one touch in the library, and **Sync this note** is in every note's
  menu. It has to be [set up once](docs/SYNC-SETUP.md). Google Drive has worked between real devices; OneDrive and a real NAS have not been tried yet.
* **Version history**: a version of a note is kept each time you finish editing it - all of today's, then
  the last of each day, then of each week - and any you name stay. Look at one, restore it, or save it
  as a new note, from the note's menu or the library's. Kept on this device only.
* **Locked notes**: choose **Lock** in a note's menu. One password opens all of them, and they lock again
  when you leave the app. A locked note is encrypted on the device, in its `.inknote` copy and in the cloud;
  only its title can be read. The first lock also gives you a **recovery code of 12 words**, made the way
  Bitcoin wallets make theirs, to copy or save as a PDF or a picture. Without the password and the code
  nobody can open the note again. **A fingerprint** can open them
  instead of the password: turn it on in Settings, Locked notes.
* **Import** a `.inknote` file from the library's top bar (any file manager or cloud app).
* A single **`.inknote` file beside every note** in Documents/NoteApp (the notes themselves are
  working folders), refreshed when you leave a note; tap it in Files to open the note.
* Export, share and import a note as a `.inknote` package; tapping one in Files opens it in the app.
* Export as **PDF** (vector; an imported PDF keeps its original page under your marks), **PNG/JPEG**
  at a chosen resolution, **Word** (editable text, lists and tables; drawing as pictures) or
  **text** — all pages, this page or a range — to the share sheet or a folder. In the library,
  **Select** several notes and export them together.

**For everyone**

* Every control has a name and says what it is and whether it is chosen, colours included, so that
  TalkBack can be used to get about; touching a page reads its words aloud.
* The system's text size is followed up to 200 % without words being cut off, on a phone too, and
  contrast is checked in both themes
  ([how](docs/milestones/M10-performance-accessibility-release.md#2-accessibility)). Not tried with
  TalkBack on a device yet.

## Build

### Requirements

| | |
|---|---|
| JDK | 17 or newer (21 is used in CI) |
| Android SDK | platform **36**, build-tools **36.0.0** |
| Minimum device | Android 10 (API 29) |
| Gradle | supplied by the wrapper — do not install it |

### Steps

```bash
git clone https://github.com/dfdddddddd/NoteApp NoteApp
cd NoteApp
```

```bash
cp local.properties.example local.properties
```

Point `sdk.dir` in `local.properties` at your Android SDK, then:

```bash
./gradlew :androidApp:assembleTablet   # to use on a tablet
./gradlew :androidApp:assembleDebug    # to develop with; the pen is slower
```

For Windows and Linux:

```bash
./gradlew :androidApp:run              # start it
```

```bash
./gradlew :androidApp:packageDeb       # a package for Linux; packageMsi on Windows
```

More on both, and what they lack, is in [milestone 12](docs/milestones/M12-desktop.md).

For the iPad and iPhone, which need a Mac or GitHub's: [docs/IPAD.md](docs/IPAD.md).

For a release signed with your own key, see [docs/RELEASE.md](docs/RELEASE.md).

The APK lands in `androidApp/build/outputs/apk/tablet/` (or `debug/`). Install it with:

```bash
./gradlew :androidApp:installTablet
```

If you only want to work on the shared core, nothing above needs the Android SDK except the
`androidApp` tasks.

### Tests

```bash
./gradlew :core:jvmTest
```

2,624 tests covering the document model, sync between simulated devices, locked notes, search, recognition grouping, audio sync, time tracking, export planning, the Word writer, the file format, the ink data path, erasing, canvas
geometry, shape recognition, selection, the ruler, the text engine, line breaking, tables, input
routing, the keyboard table, the tab and split-pane model, session restore, the library and
autosave. Everything in the shared core is tested
against an in-memory filesystem, a hand-driven clock and deterministic font metrics, so the suite
is reproducible and takes seconds.

```bash
./gradlew :androidApp:testDebugUnitTest
```

1,278 tests driving real `MotionEvent`s, real `InputConnection` calls, a real font and real Skia
rasterisation through the editor on the JVM, via Robolectric. These exist because four of the five defects reported against
milestone 2 were in this layer and it had no tests; see
[KNOWN_ISSUES.md](KNOWN_ISSUES.md#nothing-has-run-on-a-device-here--but-the-android-layer-is-no-longer-untested).
They cover pointer routing, palm rejection in both arrival orders, pan versus draw, pinch limits,
selection, the ruler, when a tap belongs to text rather than to the pen, text frame placement and
page flow, the soft keyboard's contract, and the workspace: tab labels, when a window is too
narrow to split, what happens to a tab when its note is trashed. Some run under Robolectric's native graphics mode,
which gives real Skia offline: those point a `DrawScope` at a bitmap and count pixels, which is how
"typed text comes out of the painter", "handwriting covers the glyphs it crosses" and "a hairpin
leaves no paper where the nib passed" stopped being arguments. They still cannot see timing, cannot
see the front-buffered surface, and cannot say whether the result *looks* right.

```bash
./gradlew :androidApp:desktopTest
```

71 tests of what is different on a computer: the mouse, typing, folders, signing in and sync, one app at a time, language, PDFs.
Two of them open a window and need a screen; on a machine without one, put `xvfb-run -a` in front.

```bash
./gradlew :server:test
```

6 tests of the small server for writing together.

To check that a produced package is a valid archive by someone else's definition:

```bash
./gradlew :core:jvmTest --tests '*ZipDeflateTest*' && ./scripts/verify-package.sh
```

### Optional configuration

```bash
cp config/app-config.example.properties config/app-config.properties
```

Only sync needs it: OneDrive for its client id, and Google Drive on a computer, where a file can be used instead. A NAS needs nothing there. How to register the app with Google and Microsoft is in
[docs/SYNC-SETUP.md](docs/SYNC-SETUP.md). The real file is gitignored, and no credential is ever committed —
the app ships as source, so a baked-in key would be public anyway.

## Project layout

```
core/            Kotlin Multiplatform shared core — no Android imports
  commonMain/      document model, .inknote format, ink, text, tools, library, autosave, settings
  commonTest/      the bulk of the test suite
  jvmSharedMain/   DEFLATE and a system clock, shared by Android and the JVM
  jvmTest/         tests needing a real SQLite driver or real DEFLATE
androidApp/      the app; its screens are shared by every system
  commonMain/      every screen, the texts and icons
  androidMain/     what only Android has
  skikoMain/       what every other system shares
  desktopMain/     Windows and Linux
  iosMain/         iPad and iPhone
watchApp/        the app on a Galaxy Watch
watchLink/       what the watch and the phone share
server/          the small server for writing together
iosApp/          what Xcode needs to make the iPad app of it, and its start, in Swift
docs/            architecture notes and per-milestone records
FORMAT.md        the normative file-format specification
```

The shared core deliberately contains **no `expect`/`actual` declarations**. Clocks, filesystems
and compression are injected as interfaces, which is why the whole module tests without a device
and why Windows and Linux needed no change in it.

## Documentation

| | |
|---|---|
| [FORMAT.md](FORMAT.md) | The `.inknote` format: containers, the operation log, the binary stroke codec, and exactly how compatibility is preserved. |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Why the document model is an operation log, where the model's limits are, and how the layers fit together. |
| [docs/LANGUAGES.md](docs/LANGUAGES.md) | The app's languages, how to add one, and how to write new text so that it can be translated. |
| [docs/SYNC-SETUP.md](docs/SYNC-SETUP.md) | Setting up sync with Google Drive, OneDrive or your own NAS, step by step. |
| [docs/IPAD.md](docs/IPAD.md) | Building the iPad and iPhone app without owning a Mac, and putting it on an iPad. |
| [docs/RELEASE.md](docs/RELEASE.md) | Making a release signed with your own key, and moving over from the test app. |
| [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md) | Every dependency and its licence. |
| [KNOWN_ISSUES.md](KNOWN_ISSUES.md) | What is missing, what is deliberately deferred, and what has not been measured. |
| [docs/milestones/](docs/milestones/) | What each milestone delivered, and the decisions taken in it. Start with [milestone 2](docs/milestones/M2-ink-engine.md). |

## Roadmap

| | Milestone | State |
|---|---|---|
| 1 | Foundation: document model, `.inknote` format, library, autosave, theming | **done** |
| 2 | Ink engine for paged mode: pens, erasers, S Pen button, palm rejection | **done**; low-latency path behind a setting, unmeasured |
| 3 | Canvas modes: infinite scroll, infinite canvas, lasso, shape snapping, ruler | **done**; first device report fixed, bitmap tiles came with 10 |
| 4 | Text: flowing rich text, text boxes, tables, keyboard and mouse support | **done**; no bidi, paragraph-level merging |
| 5 | Tabs and split screen | **done**; two device reports fixed, no system multi-window |
| 6 | Objects and PDF: images, scanning, sticky notes, PDF annotation, templates | **done**; camera not confirmed on a device, scanner met only synthetic photos; grouping came later |
| 7 | Export: PDF, image, TXT, DOCX, batch | **done**; no PDF written on a device yet, Word files opened in LibreOffice not Word - [record](docs/milestones/M7-export.md) |
| 8 | Recognition, search, audio synced to writing, time tracking | **done**; a recording has been made on a tablet, ML Kit has not been seen to read a word on one - [record](docs/milestones/M8-recognition-search-audio-time.md) |
| 8b | **Reading handwritten maths**: turn ink into structured equations, with the strokes behind each part, how sure the reading is, and a tap to correct it - on the tablet, or opt in to a cloud service or **a recogniser you run on your own PC** - the foundation for the maths checker in 14 | **first part done**: select an equation with the lasso and have it read on the device, with a tap to put a sign right. The rest is 14b - [the plan and what is built](docs/milestones/M8b-handwritten-maths-reading.md) |
| 9 | Sync (Google Drive, OneDrive, your own NAS), version history, note lock with a password and a 12-word recovery code | **done**; Google Drive works between real devices, OneDrive and a real NAS are not tried yet; a fingerprint opens locked notes - [setup](docs/SYNC-SETUP.md), [design](docs/milestones/M9-sync-history-lock-design.md) |
| 9b | **A modern look, with lists better organised and compacted**: cards, stored page previews, a folder tree, the library as the first tab, grouped menus, settings in sections with search, a phone layout | **done**; scrolling with previews unmeasured - [record](docs/milestones/M9b-modern-gui.md) |
| 9c | **Pens, zoom lock and colours**: a picture for each pen in its colour, pen settings that stay, presets of pens, size buttons, a zoom lock, cover tape that snaps to shapes, a colour for the app's text | built, not yet tried on a device - [plan](docs/milestones/M9c-pens-zoom-colours-plan.md) |
| 10 | Performance, accessibility, signed release | **done**; full notes are drawn from stored pictures, twelve times quicker on a tablet for very full ones; every screen is checked for TalkBack names, touch targets, contrast and 200 % text, not yet tried with TalkBack on a device; a release can be signed with your own key, is a third smaller, and has not run on a device - [guide](docs/RELEASE.md), [record](docs/milestones/M10-performance-accessibility-release.md) |
| 11 | iOS and iPadOS, **including iPhone** (a phone-sized layout, not only the tablet one), **sharing notes with Android both ways** | **done**: in use on a real iPad, and nearly every button pressed in a simulated one; the camera, Face ID and cloud sign-in are not confirmed there - [plan](docs/milestones/M11-ipad-plan.md), [how to build it](docs/IPAD.md) |
| 11b | **Reading handwriting on the iPad**: search and *Turn into typed text*, as on Android | planned - [plan](docs/milestones/M11b-ipad-handwriting-plan.md) |
| 12 | Windows and Linux | **runs on both**, with the same screens; syncing with the tablet; no handwriting reading or recording there; used on a real Windows computer, Linux only on a virtual screen - [record](docs/milestones/M12-desktop.md) |
| 13 | Real-time collaboration over your own server | **done**: see each other write, sealed end to end, with the server inside the Windows and Linux app or as a small program; not yet tried between two real devices - [how to use it](docs/WRITE-TOGETHER.md), [record](docs/milestones/M13-writing-together.md) |
| 13b | **Writing together without a computer**: a tablet or phone hosts, and the others scan a QR code; then remembered devices, and looking through each other's notes | **built** for Android as the host; not yet tried on real devices. An iPad as the host is still to come - [how to use it](docs/WRITE-TOGETHER.md), [plan](docs/milestones/M13b-together-without-a-computer-plan.md) |
| 14 | AI features, off by default. **Maths help came first**: read an equation, solve it, and check your own working line by line, highlighting where it goes wrong | **done**: the maths is offline - see [the plan and what is built](docs/milestones/M14-ai-features-plan.md); the AI helper sums up, explains, asks practice questions, writes out neatly, and turns word problems into equations, with a model on your own computer or Claude with your own key - [how to set it up](docs/AI-HELPER.md); it has worked with a real model |
| 14b | **The rest of the maths**: finding equations with the search, the opt-in PC and cloud recognisers (from 8b), matrices and vectors, physics with units, complex numbers, differential equations, probability and statistics, and word problems (stages 4 to 7 of 14) | **done**: [reading](docs/milestones/M8b-handwritten-maths-reading.md#6-stages), [checking](docs/milestones/M14-ai-features-plan.md#42-stages) |
| 14c | **Galaxy Watch**: looking at chosen notes on the wrist | **done**, and works on a real watch - [how to use and install it](docs/WATCH.md), [plan](docs/milestones/M14c-watch-plan.md) |
| 15 | **Google Play**: one app, free with ads and some features switched off, and a one-time purchase that unlocks everything | planned |

## Design priorities

In this order, and the order is load-bearing when they conflict:

1. **Pen feel and latency.** Nothing goes on the pen input path that does not have to be there.
2. **Never lose data.** Every committed change is on disk before the call returns.
3. **Performance on large notes.** 10 000 strokes or 200 pages must open in under two seconds and
   pan at 60 fps or better.
4. **Feature breadth.**

## Privacy

No NoteApp account or server, no analytics of ours, and today no ads and no paywalls (the
Google Play version will have both). Notes leave the device only if
you export them or sign in to sync, and then they go to your own Google Drive, OneDrive or NAS. The app
encrypts only locked notes there; Google or Microsoft could read the others, and the titles of all. The app can see only the files it made there itself. Google's handwriting
library fetches its language models when you ask for them. Checking and solving maths is worked out on the device. The [AI helper](docs/AI-HELPER.md) is off
until you set it up, shows exactly what would be sent and where to, and sends it when you press a button.

## Licence

The source is available, under the [Noncommercial Shared Source License](LICENSE): build it, change it and share your
version, all of it, for free, and publish the code of what you share. A changed version needs its own name and icon and says
"Based on NoteApp". App stores need the author's agreement, also for a free version. The author may use the
changes you share, also in the versions that are sold. It is not open source, because that
would allow selling it. To earn money with it - by selling it, with ads, or in any other way - you need an [agreement](COMMERCIAL.md).

Note for packagers: ML Kit Digital Ink Recognition (milestone 8) is proprietary, and isolated behind a
`HandwritingRecognizer` interface in one file (`MlKitRecognizer`), so a build can do without it. Three parts of Google Play
services are not open source either: signing in to Google Drive, scanning a QR code, and the connection to a watch. See
[docs/DEPENDENCIES.md](docs/DEPENDENCIES.md).
