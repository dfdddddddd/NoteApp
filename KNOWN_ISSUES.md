# Known issues and limitations

State in January 2027, with milestones 1 to 14 built except for 11b. Grouped by whether something is a gap, a
deliberate deferral, or simply not measured.

**What has been used on real devices:** the app on an Android tablet, an iPad and a Windows computer, the watch app, Google Drive
sync, and the AI helper with a real model. That it was used does not mean that every part was looked at. Where a section below says
that something is untried or unmeasured, nobody has reported on that point yet. Nothing in this repository's own tests runs on a device.

**From the review, fixed but not seen working on a device:** a photograph taken for a scan surviving
Android ending the app while the camera is open; recording on Android 10 and 11, which need an older
constructor; a file opened from another app not being imported twice when the screen is rebuilt; and
the low-latency canvas using the current pages after the tablet is turned. The rest have tests.

---

## The headline gap: low-latency rendering

Drawing goes through Compose's render pipeline by default, so pen latency is two or three frames
rather than the spec's 4 ms. Written on a tablet, the first builds were reported to **lag behind the
pen**. What was found and changed is in
[the record](docs/milestones/M2b-front-buffered-ink.md#7-the-lag-behind-the-pen); whether it is
enough is for the tablet to say, because nothing here can measure it.

* **The APKs handed out were debug builds**, which Android runs largely uncompiled. Build
  `assembleTablet` for use; `assembleDebug` is for development and its pen will always be slower.
* **Ink is not drawn ahead of the pen** unless *Draw slightly ahead of the pen* is turned on, and
  then by 10 ms. It used to be always on, by 20 ms and then up to 30, and was turned
  off by request. Without it, the whole of the pipeline's delay is visible.
* **The fastest display mode is asked for while a note is open.** The tablet may refuse - in
  Samsung's settings, *Motion smoothness: Standard* holds it at 60 Hz - and it costs some battery.

A front-buffered path using `androidx.graphics:graphics-core` and our own renderer is built and
merged, behind the *Low-latency drawing* setting, which **defaults off**: see
[the branch record](docs/milestones/M2b-front-buffered-ink.md). The only thing that can settle
whether it should be the default is a device.

What remains open:

* **The latency win is unmeasured.** No device here. The number may be excellent or may be swamped
  by Samsung's own composition path; nobody knows yet.
* **Stabilisation and front-buffering fight each other.** A preserved front buffer can only take
  geometry that will not move again, and centred smoothing keeps moving a sample until it has both
  neighbours — so the stroke tip is held back by the filter radius (~8 ms at the default, ~25 ms at
  maximum stabilisation, nothing with stabilisation off). At maximum stabilisation the low-latency
  path is probably *worse* than Compose. This needs hardware to tune, and may end up as a per-pen
  rather than global choice.
* **The front buffer itself has no automated tests.** What is drawn into it does, and so does when
  the page is drawn afresh (`LowLatencyRendererTest`): the renderer is handed two bitmaps in place of
  the page and the buffer.
* **With this setting on, everything but new ink was invisible until the note was reopened** -
  erasing, moving a selection, undo, scrolling. Reported from the tablet, seen on the emulator, and
  fixed by drawing the page as an ordinary view with only the wet stroke in the front buffer: see
  [the record](docs/milestones/M2b-front-buffered-ink.md#8-only-new-ink-was-shown). Not yet confirmed
  on the tablet, and whether the wet stroke hands over to the page without a flicker can only be
  judged there.
* **It did not work the first time it ran on a device.** The page appeared and took no ink: the
  surface has no intrinsic height and collapsed to zero pixels, and pointer input was dropped while
  the viewport was still unset; a third cause, the page under the pen not being known until the
  first stroke had ended, was found later. All are fixed, and on an emulator (Android 11, emulated
  pen hardware) the first stroke of a freshly opened note now shows while the pen is down. The path is **opt-in** rather than the default, with
  a watchdog that falls back to Compose if the surface has not asked for its content within 1.5 s; the surface is now added
  with explicit match-parent layout parameters; and "there is no transform until a real size has
  been measured" is now a tested rule (`CanvasViewportStateTest`). Still unconfirmed on a tablet.
  `adb logcat -s NoteAppInk` reports how far the path gets.
* **Milestone 3 reworked it for the canvas.** It now draws a whole note rather than one page, and
  shares its input handler with the Compose surface, so the two cannot drift apart.
* **Wet ink can run over what floats above the page** on this path - the zoom bar, for one - until
  the pen lifts. The front buffer is a surface above the app's own, and that is the price of it.
* **The hover cursor repaints the whole page** on this path, once a frame at most. Nobody has seen
  what that costs on a very full page.
* **The fallback is written but unexercised.** No device here fails to create the view.
* `androidx.ink` is still **not** adopted, and `androidx.input` motion prediction is not used —
  prediction is our own shared implementation. The library was read: it aims one frame ahead of now,
  about 10 ms, which is what ours does when it is turned on.

**This is a priority-one item in the spec's own ordering and still needs a decision on hardware.**

---

## Not built yet (later milestones)

| Missing | Arrives in |
|---|---|
| Reading handwriting on the iPad | 11b |
| A version for Google Play: ads, a purchase, and notes without "All files access" | 15 |

---

## Windows and Linux (milestone 12)

* Used on a real Windows computer. Linux has only been tried on a virtual screen, and neither with a real pen or touch screen.
  Whether pressure reaches the app is not known; without it every line has an even width.
* No reading of handwriting, no recording or playing of sound, no fingerprint.
* **Sync is confirmed between real devices with Google Drive, but not separately for a computer.** That a computer sees the tablet's notes in Google Drive rests on both
  being registered in the same Google project.
* On every system: while a note is open in a tab, the library shows its old time and preview. Both are brought up to date when
  the tab is closed. Nothing is lost, and sync does not go by them.
* On Linux the sign-in is kept in a file only its owner can read, but not encrypted. On Windows it is encrypted.
* A PDF exported there has its pages as pictures (300 dots an inch): larger, and without selectable text.
* The Windows installer is not signed, so Windows shows a warning at the first start. It was tried on a Windows computer at GitHub, not on a
  real one. It knows no OneDrive or Google registration until that is [put in](docs/SYNC-SETUP.md).
* Nothing has been checked with a screen reader.

More in the [record](docs/milestones/M12-desktop.md).

---

## iPad and iPhone (milestone 11)

* In use on a real iPad, but not gone through there point by point. In a simulated one nearly every button has been pressed, by a
  script and with a finger. The Pencil's finer points, speed with a long PDF, the camera, the microphone, Face ID and signing in
  to a cloud are not confirmed. See [docs/IPAD.md](docs/IPAD.md).
* **Whether a Pencil Pro can write while it is squeezed** is for the hand to say: Apple describes the squeeze as a gesture in
  the air. If "Erase while squeezed" is awkward, "Toggle eraser" does the same in two squeezes.
* **It does not read handwriting.** What an Android tablet has read can be searched, and handwritten maths is read here
  too, by the app's own model. Reading on the iPad itself is [planned](docs/milestones/M11b-ipad-handwriting-plan.md).
* Exported PDFs have the writing as a sharp picture on each page, as on a computer, not as lines. When the marks are laid
  over an original PDF, links in the original stop working.
* A file is saved by choosing its folder; the name is given by the app. iOS offers nothing else for a file still to be written.
* The locked notes' switch says *fingerprint* also on an iPad that looks at the face.
* Dragging the toolbar up from the bottom edge made the app's window small in the simulator, which takes it for the system's own
  swipe. Moving it by its menu works, and dragging it from a side. Whether a real iPad does the same is to be tried.
* Partly erasing a dotted or dashed line moves the dots of the part behind the gap: each part begins its pattern anew.
* When the app is left, iOS gives it half a minute for syncing. A big file may have to wait until it is opened again.
* Android and iPad may show a different thickness for the same pressure. The two are matched by calculation, not by eye.
* Signed with a free Apple account it runs for seven days, then has to be signed again.
- **On an iPad held upright, *Undo* and *Redo* are past the end of the toolbar.** Since the pens got more buttons, the bar is wider than the
  screen and has to be pushed along to reach them.

## Strokes stored in the app first

* With the notes in Documents, a new stroke is in the app's own storage for about half a second and then in Documents. If the app crashes in
  between, it is taken over when the app or the note is next opened. It is lost only if the app is uninstalled, or its data cleared, right after
  such a crash. Locked notes are stored in Documents at once, as before.
* How much it saves on the tablet has not been measured since; before, it was 13 ms at each lift of the pen, and up to 57.

## Buttons that react late

* Reported once from a tablet: now and then a button did nothing for a moment. Where taps waited for the storage, they no longer do (opening,
  stars, new notes, tabs, switches, writing in a note while its copy is made). Which button it was is not known, so it may have been another.
* Still waiting for the storage by design: undo, redo, and adding, moving or deleting pages show once the change is safely written.
* While sync writes a change into a note that is open, buttons in that note may wait for as long as that takes.
* A tab, a sort order or a switch changed in the last moment before the app is killed may be forgotten. Notes are not affected.

## The movable toolbar

* Dragging it was tried in tests and in a simulated iPad. How it feels in the hand has not been reported.
* Two open notes share one bar, at an edge of both or floating over them. Its place is one for all notes.
* While text is typed its own bar is at the bottom, above the keyboard, wherever the pens are.

## The speed test counted some frames twice - fixed

On one tablet the speed test under *Settings → About* (seven taps on the version) counted frames twice. Some Android devices
report a frame twice; Google's own JankStats library guards against the same. Reports with the same starting time now count as
one frame, the longer of them. **Not confirmed on that tablet:** that its reports are of this kind is the likely cause, but was not
seen happening. If the rate is still doubled there, the cause is another. Frames a second from older results on such a device are about
twice too high; the times of single frames are hardly affected.

## Typed text (milestone 4)

### The page could not be moved while typing — fixed

Reported from a phone, and the same on a tablet: with the text tool every finger belonged to the text, so dragging selected and
nothing scrolled. Nor did anything keep the caret above the keyboard. Now a finger that moves, moves the page; a tap puts the caret
there; a finger held still for a moment first selects. A pen and a mouse select at once, as before. What is typed is kept in view when
the caret moves and when the keyboard comes up, but not while the page is being moved, so that one can look something up
elsewhere. With a pen chosen, moving the page beside a box no longer ends typing in it; a tap there does. **Tested** with a view as
small as the keyboard leaves it, not with a real keyboard.

### Replacing words

Only typed text can be replaced: what is found in handwriting and PDFs stays as it is, and is passed over by *Replace all*. A phrase
that goes over from one page to the next is not found, and so not replaced. Capitals are not carried over: `Law` becomes `rule`.
Tested in the editor on a computer, not on a device.

### Groups are moved, not turned or resized

A group of ink alone can be turned and resized like any selection. One with a picture, a box or a table in it can only be
moved. Copy, Cut, Duplicate and the colour act on the ink of a group; a picture in it stays. There are no groups in groups:
grouping a group with something else makes one group of all. Something locked is not grouped, and stays where it is when its
group is moved. A group with a picture anchored to the text cannot be dragged to another page. Tested on a computer, not on
a device.

### Turning handwriting into typed text is for Android only

It uses Google's recogniser, which is built in on Android only. On Windows, Linux and the iPad the button is not shown. Google has one
for the iPad too: see [the plan](docs/milestones/M11b-ipad-handwriting-plan.md). There is none for Windows and Linux. The
recogniser reads a line at a time, in the language chosen in Settings, and each line becomes a paragraph. What it can make nothing
of stays as ink, but a drawing inside the loop may be read as letters: that is why the text is shown first. The text takes the usual
colour, not that of the pen, and its size is worked out from the height of the writing. Text made from ink on a sticky note lies on the note
but does not move with it. Tested with a stand-in for the recogniser, never with the real one.

### Writing together has not been between two real devices

It is tested with a real server and two libraries on one computer. A wireless network that comes and goes, a tablet that is
put to sleep and how it feels are not. A line appears for the others when it is finished, not while it is drawn. An
invitation cannot be taken back from one person: stop, start again and send the others the new one. On an iPad it has
only been compiled. Android and the iPad now allow connections without a certificate, for the server at home; everything
sent there is sealed by the app, and the clouds are still asked over https only.

### A tablet or phone as the meeting place has not been between two real devices

Tested with several copies of the app on one computer over real connections, and the server by itself on a simulated Android 14. Not
seen: a real Wi-Fi and hotspot, scanning with a real camera, how soon Android stops an app that is left while it hosts, the battery.
An iPad and a computer can host as well, which is as untried: what Windows' firewall says, and how soon an iPad cuts the others off when
the app is left, is not known. That an iPad's camera opens an invitation in the app is untried. Scanning on Android needs Google Play services, and the internet the first time. Someone who scans again after the host's
address has changed goes on with the same note.

### Remembered devices have not found each other on a real network

Inviting by name, the typed code, looking through another device's notes and the two settings for it are tested between copies of the app
on one computer. How devices find each other on a real Wi-Fi is written but was never run there; where a network does not pass it on,
the last address is tried. In a note of
another device one sees what the others write, but not their pens as they move. A note that may only be read is drawn anew a moment
after each change. Forgetting a device discards changes that had not reached it.

### The server on the internet is not running

Its button says *Coming soon* and does nothing. What is built and what is missing is in [INTERNET-SERVER.md](docs/INTERNET-SERVER.md).

### Eight languages have not been read by a native speaker

German, Spanish, Polish, Italian, French, Chinese, Japanese and Ukrainian were translated by Claude. Some words may be odd, and a long one may not
fit everywhere: only some screens were looked at, in German, French and Japanese on a computer. A tablet set to traditional Chinese gets
English or simplified Chinese. Handwriting is still read in English, Czech, German and Slovak only. On Linux, Chinese and Japanese need a font such as
`fonts-noto-cjk`.

### Help and the tour

The pictures in the help are drawings, not the real screens. The tour is also shown once to those who had the app before.

### Concurrent editing of the same paragraph will not merge letter by letter

Text is stored a paragraph per object, because the operation log has no character-level operation
and a body in one field would be rewritten whole on every keystroke. The consequence is that two
people typing in the **same paragraph** at the same time resolve last-writer-wins over the whole
paragraph.

Two people in *different* paragraphs merge correctly, which is what single-user multi-device sync
(milestone 9) needs, and what writing together (milestone 13) lives with too: the text that lost is
kept in the note and offered, so nothing is gone, but two people should not type in one paragraph at
the same moment. Character-level merging needs a sequence CRDT, which is a change to the file format
rather than a layer above it. See
[§3 of the milestone record](docs/milestones/M4-text.md#3-why-text-is-stored-a-paragraph-at-a-time).

### No bidirectional text and no complex-script shaping

Arabic, Hebrew and Thaana will lay out **left to right**, which is wrong rather than merely plain.
Thai, Lao and Khmer need a dictionary to break lines at all and will wrap only at punctuation.
Indic scripts will break between code points that should stay together. Latin, Greek, Cyrillic and
CJK are correct.

This is scoped out rather than half-done on purpose: partial bidi looks as though it works until a
document matters. There are also no ligatures or kerning pairs, which costs a little typographic
quality in Latin text and nothing in correctness.

### The keyboard did not reach the canvas at all — fixed

Reported from a device: Samsung's soft keyboard never appeared, and a connected hardware keyboard
typed a letter or two and then nothing. Four mechanisms were found in the wiring, each of which is
on its own enough to produce exactly that, and all four are fixed:

1. **The host view had no size.** The view that owns the keyboard's `InputConnection` was zero by
   zero, and from target SDK 28 `View.canTakeFocus` requires a size. The input method framework
   only ever asks the **focused** view for a connection, so an unfocusable host means there is
   nothing for the keyboard to attach to. It now measures itself to exactly one pixel — and
   ignores what the parent offers, which for a plain `View` under `AndroidView` is the whole
   canvas, the opposite failure.
2. **It claimed to be a text editor even with nothing to type into.** `onCheckIsTextEditor`
   returned true whenever a bridge existed, so the view could be bound by the framework at startup
   with an `EditorInfo` describing nothing — and because `restartInput` was never called, the
   keyboard kept that dead state afterwards. It is now gated on a frame actually being edited, and
   `show()` restarts the input so the framework asks again.
3. **The request was implicit.** `showSoftInput` was called with `SHOW_IMPLICIT`, which the system
   is free to decline — and does decline when a hardware keyboard is attached. Choosing the text
   tool and tapping the paper is an explicit request, so it is made as one.
4. **Hardware keys had two owners and no handover.** The composition handled them through
   `onPreviewKeyEvent`; the host view handled none. Whichever held focus at the time decided
   whether a key typed or vanished, and nothing managed the handover — which is precisely "a
   letter or two, sometimes". Focus is now passed deliberately in both directions, the host
   forwards what the IME did not swallow into the same table-driven handler, and a canvas gesture
   takes focus back.

`TextInputHostTest` pins the parts that are testable here: the size, the editor gating, the
`EditorInfo`'s selection, key forwarding, and that asking for the keyboard takes focus first.

Typing was reported to work after this. Robolectric has no input method, so no test here exercises the framework itself. If the
keyboard fails to appear, `show()` reports that the request was not accepted and the editor shows a message. That message is the thing
to report.

### Typed text was invisible until something else recomposed

Reported after the keyboard was fixed: typing worked, and the letters only appeared the moment a
toolbar button was toggled - in either direction, which is the tell. Nothing was wrong with the
typing, the document or the painter. The canvas simply had no way of hearing that the text had
changed.

The text controller is deliberately **not** observable: a keystroke must reach the document without
going through recomposition, which is the same decision that keeps pointer samples off that path.
The ink layer pays for that with an invalidation counter the surface bumps from the pointer
handler. Text edits do not come through the pointer handler, so they bumped nothing.

**Correction to the first explanation given here.** It said Compose *skipped* both canvas surfaces
on a keystroke, every argument they take being unchanged. Compose UI tests written afterwards show
that is wrong: the canvas composes again whenever its parent does, and the parent recomposes on
every keystroke. Composition was never what stopped.

What stopped is one level further in. `Canvas { ... }` is a draw lambda hung on the modifier chain,
and Compose memoises a lambda whose captures have not changed - which leaves the draw node
untouched and the drawing never invalidated. The surfaces recomposed, captured nothing new, and
drew nothing. A toolbar toggle changes `settings` or `ruler`, both captured by that lambda, so it
was rebuilt and the whole backlog of letters arrived at once - either direction, which was the tell.

So the load-bearing part of the fix is that `textRevision` is **read inside the draw block**, which
makes it a capture. The parameter on `NoteCanvas` and the surfaces is what delivers it there, and
the front-buffered surface has its page drawn again after every composition. The part written as belt-and-braces turned out to be the part
that works.

Both halves are now tested, which is new: `CanvasRepaintTest` drives the real composables under
Robolectric, and `TextLayerDrawTest` points a `DrawScope` at an `ImageBitmap` and counts marks on
the paper - the first test in this project to look at a pixel. What neither can do is join them up:
Robolectric runs composition and layout but never the draw phase, and forcing `View.draw` would
redraw everything regardless of invalidation, which is precisely the distinction that matters.

### A format could not be turned off again

Reported from a device: turn bold on, type a word, press bold again - the button went dark and the
next letter came out bold anyway.

At a caret there is nothing to rewrite, so a character toggle stores an override on whatever is
typed next. "Off" was stored as null, and null means *inherit* - so what it inherited from was the
bold word just typed. The toolbar was telling the truth about the override and the override was
saying the wrong thing. Nothing was wrong with the button, the document, or the formatting code
over a selection, which is what every existing test covered.

"Off" is now an explicit `false` whenever the text the caret sits against is on, and still a plain
absence of an override where nothing is inherited, so changing one's mind twice in ordinary text
costs the file nothing. Both directions are tested, for all four of bold, italic, underline and
strikethrough - they share one code path and shared the one bug.

### A dismissed keyboard would not come back

Once Samsung's keyboard went away - the back gesture, or its own hide key - the only way to get it
back was to turn the text tool off and on again.

Nothing was broken. A dismissed keyboard leaves the host view focused and the session still
editing, and Android offers no callback that says the keyboard has gone, so everything on this side
looked exactly as it had when the keyboard was up and nothing asked for it again. The self-healing
check added with the focus fix only fires when focus has been *lost*, which this does not do.

A tap in the text now asks for it again - which is what was asked for, and the right signal anyway:
asking on every caret movement would mean asking on every letter typed, and asking on a timer would
fight a user who wanted it gone. It uses a lighter call than entering a frame does: no
`restartInput`, so tapping to reposition the caret mid-word does not throw away the keyboard's
composing state.

`KeyboardRequestTest` covers it through the real composable and Robolectric's input-method shadow -
up, dismissed, tapped, up again - and removing the fix fails it.

### The soft keyboard's real behaviour is unverified

The canvas is not a text field, so it implements `InputConnection` itself — composing regions,
autocorrect, the suggestion bar. The *contract* is tested: Robolectric gives a real connection and
21 tests drive it. What no test here can establish is the **sequence** a real keyboard uses.
Gesture typing is undocumented, and whether a given vendor's IME composes a whole word or commits
each letter is something only a device will say. This is the riskiest part of the milestone.

### Typing latency is unmeasured

Every keystroke is a journal flush, which is what makes a crash lose at most one letter. Whether
that is fast enough to keep up with a hardware keyboard or a fast thumb typist has never been
measured on a device.

### Text overflow is reported, not absorbed

When a flowing body has more text than its pages can hold, the app says so and stops. It does not
add pages for you. That is deliberate — a note that grows itself while you type is worse than one
that asks — but it means a long paste can leave text that exists in the file and is not visible
until a page is added.

### A table does not split across a page break

It is placed on one page and stays there, however tall it becomes.

### Smaller things

* **Text frames cannot be rotated.** A text box has a transform but the layout ignores its rotation.
* **No vertical text**, so CJK is laid out horizontally only.
* **No spell check.** The platform keyboard provides its own; a document-wide checker is not scheduled.
* **Pasting from another app drops formatting.** Rich text on the Android clipboard is HTML, and
  reading it needs an HTML parser, which is not built.

---

## Tabs and split panes (milestone 5)

### The first device report is in, and the headline fault was fatal to the feature

Switching between two tabs left a blank canvas that took no ink. A first viewport is computed from
Compose's `onSizeChanged`, which fires when the size *changes* - and a pane's canvas does not change
size when its tab does, so after a reset nothing ever gave it a transform. Fixed in two places (see
[the record](docs/milestones/M5-tabs-and-panes.md#8-fixes-after-the-first-device-report)), and the
one that generalises is the lesson: each tab's content is now wrapped in `key(tab.id)`, so a tab
cannot inherit what another tab remembered at the same slot. The blank canvas was the first
instance of that class; a bottom sheet opened for the wrong note would have been the next.

Worth stating plainly: *every* fault reported from a device for three milestones running has been
in the Android layer rather than in the tested core, and three of the four in this report were in
code that no test here could reach.

### How it looks and feels has not been judged point by point

Tabs and panes have been used on a tablet, and two reports from there were put right. The
tree, the edits, the session file, the drag arithmetic and the view model are covered by 123 tests;
what no test here can say is whether a split looks right, whether 44 dp of tab strip is the right
height, whether the divider is easy to grab with a finger, whether an edge band of three tenths is
what a thumb expects, or whether two panes of A4 on a Galaxy Tab are usable at all. The numbers behind those - `WorkspacePolicy.minPaneDp`, the strip height, the divider
thickness - are all one constant each, so they are cheap to change once someone has looked.

`minPaneDp` has since been looked at from a device, and is 180 dp rather than 320: see
M5 §10. What that leaves open is the other end of it - whether a 180 dp pane is actually
worth having, or whether the honest floor is somewhere above it. A pane that narrow has
not been seen either.

### Scribble and double-tap: reasoned, never watched

**The scribble thresholds are guesses, in two readings.** Over handwriting: three turns, 3 mm
sweeps. Anywhere else: four turns, 6 mm sweeps. Checked against shapes a pen makes, never against a
real hand. The lenient one is meant to make a small quick scribble over a short word work, as in
GoodNotes; whether it is lenient enough is only answerable by using it. It erases **on lift**, where
GoodNotes may erase as you scribble. All in `ScribbleSettings`.

**Shading looks like striking out.** Hatching over a drawing is the same motion as scribbling it
out, so with *Remove* chosen it removes what it covers. One undo step; a highlighter is exempt.

**The pen double-tap reaches handwriting only if the tip lands on the stroke** (within about
1.4 mm; a finger has 3 mm), because a full stop beside a word must stay a full stop. A mouse is not
covered.

**Toggle eraser cannot tell an ellipsis from a double-tap.** It needs nothing under the tip, so two
quick dots within the double-tap distance (a slider, 3 mm by default) switch the tool - unlike Select
and Remove, where two dots with nothing under
them stay dots. It is pen-only, and a finger's double-tap on paper still resets the zoom.

**A drawing finger loses the zoom reset while double-tap is on** (any choice but Toggle eraser,
which a finger ignores). If nothing but a finger has ever
been used on the device, its taps are dots, so a double-tap on bare paper makes two dots and no
longer resets the zoom. Using the pen once ends this.

**Select on typed text brings the keyboard up**, because the selection lives in the text editor. If
that is unwelcome after a scribble, the alternative is a selection with no editor, which does not
exist yet.

**The double-tap distance and the time between the taps are both sliders, for the pen only.** The
distance (1-15 mm, 3 by default) and the gap (150-800 ms, 350 by default) are the numbers hands
disagree about; defaults are what they were, so nothing moves until touched. A wide distance or a
long gap makes two quick dots more likely to be taken for a double-tap, which costs most with Toggle
eraser. A finger's double-tap keeps its own fixed 300 ms and reach, and is not affected. Neither
slider has been tried with a real pen against fast handwriting.

### Selecting, locking and exporting a table: untried on a screen

**Select, then Edit.** A tap only selects; typing happens only after the menu's Edit, which then
reads Done. Whether that reads as a clear mode or as two steps too many is a question only a finger
can answer. One thing deserves saying plainly: the previous Edit was reported as not working and I
could not find a fault in it - the caret went in under test. If the new one still misbehaves on the
device, what it does there is the missing information.

**The pen types while Edit is on.** By design - a pen tap that drew a dot instead of moving the
caret would be worse - but it means a pen stroke on a table you forgot to press Done on moves the
caret instead of drawing. The outline and the lit "Done" are the only warning.

**The chips.** A selected object now carries up to five handles: move, resize, options, and
a chip per column and row border. On a small table at low zoom they will be close together. No
thumb has tried them.

**The lock blocks typing as well as moving.** That is what the word means in most note apps and it
is enforceable in one place, but it is a decision rather than a certainty - if locking a table
should still let you fix a typo in it, the change is two lines (`NoteTextController.enter` and the
label in the options sheet).

**The spreadsheet has never been opened.** It is read back by `java.util.zip` in a test, which is
the same question Excel asks of the archive, but nothing here has opened one in Excel, LibreOffice
or Numbers. If one of them refuses it, the likely culprits are the stored (uncompressed) entries or
a missing part, both in `XlsxWriter`.

**The spreadsheet's drawing has never been opened either.** A table with ink over it exports the
strokes as a transparent picture on its cells, which means a drawing part, two more relationship
files and a media entry - the part of the package a reader is most likely to object to. The
structure is checked (every part parses, every relationship resolves) but not opened in anything. A
table *without* ink exports the plain file it always did, so the risk is confined to drawings. The
picture also aligns to its cells to within a pixel or two, since a spreadsheet measures columns in
characters.

**The picture\'s resolution and margin** are 3x and 8 points. Those are guesses at "sharp enough to
paste, small enough to send".

### The object menu and the page edge: untried on a screen

**The menu.** Edit, Lock, Export, Delete in a dark pill above the selection. Whether it is big
enough for a thumb, whether it covers the column chips on a table near the top of the view (it
drops below when there is no room above, but "no room" is measured, not felt), and whether *Edit*
means what people expect. It toggles typing; the table's settings are on the corner chip.

**Pinned at the page edge.** A table dragged against the edge now stops. Whether that reads as
"stopped" or as "stuck" is a feel question, and so is whether the stop should have any feedback.
Boxes are deliberately *not* confined (a label half in the margin is a real thing to want), so the
two behave differently at the same edge.

**Confinement is applied in the controller, not the document.** A second writer - a future sync
peer, say - could still make a table wider than its page. That is a layout rule and the document
does not know whether a page is bounded; if sync makes it matter, the rule belongs in a normalising
pass on load.

### The new gestures have not been felt either

Three of them, all added from a device report and none of them tried on a screen.

**Pulling past the last page to add one.** The threshold is 96 dp of refused pan, which is a little
over two centimetres. Whether that is "I meant that" or "why did a page appear" is the whole
question, and it is one constant (`ScrollPastEnd.DEFAULT_THRESHOLD_DP`). One drag adds one page by
design; if that turns out to feel stingy when you want three, the rule to relax is in the same
file.

**Moving and resizing a text box or table.** The handles are 32 dp chips outside the object's
corners, and the table's column and row chips sit above and to the left of it. Unknown: whether a
thumb finds them, whether they get in the way of the text under them at low zoom, and whether row
chips on a ten-row table are too close together to hit the one you want.

**Shape snapping.** The hold radius is 2 mm and the escape radius 8 mm. Those numbers come from
what a hand does on glass in principle rather than from watching one, and the gap between them is
the difference between a shape that sticks and a shape you cannot get rid of without lifting the
pen.

### Fullscreen everywhere: only partly reported on

The status and navigation bars are now hidden for the whole app rather than only while a note is
open (M5 §11). What no test here can say is how it reads on a device: whether the library's top bar
sits comfortably against the top edge with no status bar above it, whether a swipe-to-show feels
like a way back to the clock or like an accident, and whether anything that was relying on the
window being inset now sits where a transient bar covers it. The preference turns it off in one
tap if it is wrong.

Opening a sheet, a dialog or a menu used to bring the bars back, as reported from the tablet: each is a window
of its own, and Android asks the one with the focus. Each now asks for them to stay hidden. The tests
check what is asked for; that the tablet does it without a flicker has not been seen. Android's own
screens (the file picker, the share sheet) are not the app's and still show the bars.

### Tab dragging works but has never been felt

Long-press a tab and it follows your finger: along the strip to reorder, onto another pane to move
it there. The arithmetic is tested (`TabDragTest`) - which index a tab takes, that a wobble writes
nothing, that the dragged tab's own position is frozen so the drag is not counted twice, which pane
a drop landed on - but a drag is a *feel*, and none of this has been felt. The long-press delay,
whether the strip fights the drag, whether a tab dropped between panes lands where it looked like
it would: all unverified.

The tab's menu still offers "move left", "move right" and "move to pane n", because a drag is not
reachable from a keyboard or a screen reader.

### Ctrl-1 to Ctrl-9 do not switch tabs

They are the heading styles and the zoom commands, which a note app uses far more often than "the
sixth tab", and one key meaning different things depending on whether the caret happens to be in a
paragraph would be worse than not binding it. `Workspace.activateTabAt` exists, so a stored key map
can have them when remapping lands.

### This is in-app split screen, not Android multi-window

Two panes here are two panes of one app window. Running two *instances* of the app side by side
through Android's own split screen is a different feature - it needs `documentLaunchMode`, a second
activity task and a decision about which instance owns a note's writer - and it is not built. The
layout is responsive, so the app resizes properly inside a system split-screen window; it just
cannot be two windows.

### Two views of one note repaint, but have not been watched doing it

Splitting copies the tab, so a note can be open twice, and the two views share one document. The
second pane now learns about a change through `NoteDocument.revision` and refreshes. What is tested
is that the revision moves and that an editor skips its own changes; what is *not* tested is the
thing a device would show - whether a stroke drawn in one pane appears in the other promptly and
without flicker, and whether the refresh (which recomputes the page list) is cheap enough to do
while someone is writing in the other pane. A full refresh is used deliberately rather than a
targeted invalidation, because getting a targeted one wrong shows as missing ink.

Undo is also per document rather than per pane, which is correct - there is one document - but it
means an undo in one pane reverts a stroke drawn in the other. That is the same behaviour two
windows on one file have anywhere, and it may still surprise.

### A background tab is cheap but not free

Four editors are kept alive at once (`TabEditors.DEFAULT_MAX_LIVE`), each holding its note open and
its page geometry cached, so flicking between tabs does not re-read a note from disk. Beyond four,
the least recently used is disposed and that tab re-opens its note when it is next shown. Nothing
here measures what four editors cost on a real device, or how long re-opening a large note takes
when a tab is switched back to.

### The session file is written on every structural edit

Opening, closing, moving or splitting writes `session.json`. It is small and the write is atomic,
but it is a write per gesture, and a user who closes twelve tabs in a row writes twelve files.
Panning does not write - view anchors wait for the next flush or for the app to stop - which is the
case that would actually have been a problem.

### A pane showing the library shows the whole library

Including its search, its folders and its floating action button, in half a window. It is the most
useful thing a pane with no note on screen could show, and it is also a lot of interface for the
space. Since the back arrow now goes here rather than closing the tab, it is also somewhere a user
will be often.

### The window's toolbar acts on the pane with the keyboard, and that is all there is to say so

One pen toolbar for the window, acting on the focused pane - which means the same row of buttons
changes what it does when the focus moves, and the only thing on screen saying which pane that is
is the tint of its tab strip. On a device that may well not be enough. A per-pane outline, or the
note's name on the toolbar, are both one change away; neither has been tried.

---

## Objects, scanning and PDF (milestone 6)

### The camera is unconfirmed, and the PDF renderer has no test here

Images, sticky notes, the scan screen, PDF pages and the template picker are tested through real
Skia pixels and real pointer events on the JVM, which is a great deal more than "compiles" and a
great deal less than "looked at". PDF pages have been seen on a tablet since. Two pieces cannot run in this environment at all:

- **The camera.** Scanning with the camera hands off to the device's camera app through a
  `FileProvider` file. Everything after the photograph exists is tested; the hand-off is not.
- **Android's PDF renderer.** `PdfRenderer` is native. It sits behind a three-method interface, and
  the cache, resolution choice, drawing and importer are tested against a fake. The adapter itself
  has no test, and nobody has reported on a real password-protected or damaged PDF: the importer
  relies on `PdfRenderer` throwing `SecurityException` for a locked file, which is its documented
  behaviour but has not been seen.

### The scanner has only met synthetic photographs

It was rewritten after a report that it did not find paper well. It now looks for the page's
**edges** - long straight lines, combined into outlines and scored by how much of each side lies on
a real edge facing one way - rather than only for the biggest bright area, and the corners are then
re-fitted to the edge pixels. On 104 synthetic photographs made to look like a phone's (wood,
laminate, stone, a white table and dark cloth; uneven light, glare, noise, soft edges, text that
follows the page, a bright phone or a second sheet beside it, a page running off the frame) it finds
every page with its corners within 3 px at its working size, and finds nothing on 18 empty desks.
The previous finder, on the same scenes, found 68 of 100 and none on a light or white desk.

They are still synthetic. Real photographs will have things these do not, and ways it is expected
to fail - all of which fall back to "adjust the four corners yourself":

- **No visible edge at all**: a white sheet on a white table under flat light, or a photo out of
  focus at the page's edge. A dozen grey levels of difference is enough; much less is not.
- **A page that is not four straight sides**: torn, folded, a spiral binding's teeth, rounded
  corners on a card - the outline is the best four straight lines, which may cut a little in.
- **Two sheets touching**, or a page on a book whose edge lines up with it: the finder may take the
  pair. Five pixels of desk between them, at the finder's working size, is enough to tell them apart
  in the tests.
- **Glossy paper with a hard reflection** across an edge breaks that side.
- **A curled or bent page** is straightened as a flat quadrilateral, not dewarped; the lines of text
  stay curved.
- **Shadow and tint removal is an estimate.** A page that is mostly ink or mostly a dark picture has
  little paper to estimate the light from, and the *Document* finish can wash it out. *Original* is
  always there.
- **The black-and-white threshold is fixed** (62 %), not adaptive; faint pencil can vanish.

A single scan is placed as a **picture on the current page**. With *Insert, and scan the next* every scan gets a page of
its own, the first of them the current page if that is empty; in an endless note or a canvas they go one below the other.
Each is in the note before the next photograph is taken, so nothing is lost if Android ends the app behind the camera. The
way from one photograph to the next has only been read through, not run: it needs a real camera or picker.

### Excel files: values, not formulas

`.xlsx` and `.xlsm` files, read by our own code in `core/office` and tried with files written by LibreOffice and
openpyxl. **None saved by Excel itself has been tried yet.**

- A sheet becomes a table if it has at most 1 000 cells and 64 columns and fits on a page of 2 400 points a
  side. That page is the note's own paper if it fits, then the paper on its side, then a larger one, for **a table
  does not split across pages**. Anything larger is drawn on pages, which cannot be edited but written on.
- In an endless note a table is made smaller to fit the paper, down to half its size; below that it comes as pages.
- **Formulas arrive as their last result** and do not work anything out in the note. A file from a program
  that never worked them out shows the formula itself.
- What is hidden stays out: sheets, rows and columns, also those a filter hides. Three or more empty rows or
  columns in a row are cut down to one.
- **Left out**: charts, pictures and comments (for charts and pictures the app says so), borders of single cells, colours that
  come from a rule or from a table style, slanted text.
- Dates that follow the computer's own format are shown as `2026-12-29`, in Czech as `29.12.2026`. Names of
  months and days are in English in every language.
- `.xls`, from before 2007, and files with a password are refused with a message.
- At most 200 000 filled cells a sheet and 1 000 pages an import. Drawn pages are vectors on Android and
  pictures on computers and iPads, as in [exported PDFs](#windows-and-linux-milestone-12).

### PowerPoint files: drawn, and not by PowerPoint

`.pptx`, `.ppsx`, `.potx` and `.pptm` files, read by our own code in `core/office` and compared by eye with how LibreOffice shows
the same files. Some of those were saved by PowerPoint, though only simple ones; **no large presentation of real work has been
tried yet.**

- Slides are drawn once, when they are brought in. Their text cannot be edited or found in the note.
- **Letters are the app's own**, so lines can break elsewhere. Text that would run out of its box is made up to a fifth
  smaller, or up to a half where PowerPoint shrinks text itself.
- **Charts are drawn from their numbers**, not copied from PowerPoint. Bars, lines, areas, pies, rings, points, bubbles,
  radars and prices have the right numbers, colours and names, but steps of the scale and places of words can differ. 3D
  charts are flat. Trend lines, error bars, a table under the chart and the second pie of a "pie of pie" are missing, without
  the app saying so.
- A surface chart, the kinds that came with Office 2016 (waterfall, tree map, funnel and the like, unless the file has a
  picture of them) and a chart without saved numbers are an empty frame. Pictures in EMF or WMF, as old files have, are left
  out. The app says so for both. Saving as PDF in PowerPoint and importing that shows everything.
- SmartArt is drawn from the drawing PowerPoint keeps in the file. Without one it is an empty frame too.
- Shadows, glows, reflections, 3D and recoloured pictures look plain, patterns are one colour, and formulas are only the
  letters in them. The usual shapes have their own outline; a rarer one becomes a rectangle.
- No animations or films, no speaker notes, and everything that appears on a click is there at once. Hidden slides come too.
- "As pages" or "as pictures" is asked in a note of pages. An endless note or a canvas always takes slides as pictures.
- At most 1 000 slides. Drawn as vectors on Android and as pictures on computers and iPads, as in
  [exported PDFs](#windows-and-linux-milestone-12).

### PDF pages are pictures: no links, no forms, no selecting text

`PdfRenderer` draws a page and nothing else. You cannot select or copy a PDF's own text,
its links do nothing and its form fields are not interactive. Searching inside a note does find a PDF's
words, which are read separately; the library's search does not. (Your handwriting and typing over it
are all normal objects, and milestone 8's recognition will read *those*.) Other limits:

- In a **paged** note, importing **appends** pages; a note made in the library with *New
  note from a PDF* has the PDF's pages and no blank one.
- In an **endless note or on the infinite canvas**, PDF pages are placed as objects on the one
  page: stacked below everything already there (an endless note), or where you are looking (the
  canvas). With the canvas's top left corner or most of the canvas in view, a PDF goes in that
  corner, and a second one beside the first. Pages of one PDF are always in one column, so a long
  PDF makes a tall canvas. "Below everything" is measured from the bounds of ink, text, boxes, tables, pictures and
  earlier PDF pages - a stroke's bounds include its pen width, so the gap can look a little larger
  than 24 pt. A placed page keeps its own shape, so an A4 page in a wide endless note is fitted to
  the width and comes out tall.
- **An annotated PDF is exported** (milestone 7) with the original page under your marks. A PDF placed
  as an *object* on an endless note or a canvas is exported as a picture instead.
- A PDF page of the wrong size for the paper is *not* reflowed: the page takes the PDF's size, so a
  mixed document has mixed page sizes.
- Pages are rendered 1 536 or, zoomed in, 3 072 px on the long side. Zooming far into a
  large-format drawing shows a soft render; the tiles
  milestone 10 brought are for ink, not for PDF pages.
- **Many pages in view at once are all rendered a little smaller**, so that they fit in memory
  together (160 MB for a note's pages, 96 MB on a device with 5 GB or less). Four sharp A4 pages fit in
  the larger amount. The same goes for pictures, within 64 MB. Before this, pages that did not fit
  pushed each other out and flickered; that was seen on a tablet and reproduced and fixed in tests
  here, and has not been looked at on the tablet since.
- At most 1 000 pages per import and 256 MB per file. A file over either is refused with a message.
- The PDF is stored **once, whole** inside the note, so a 100 MB PDF makes every pack, backup and
  future sync of that note 100 MB larger.

### Pictures

- **Decoded at up to 2 048 px** on the long side. Zoomed far in, a large photograph looks soft; the
  original is untouched in the note.
- **Turned by quarters only**, clockwise, about the middle; there is no handle for other angles.
- **What is cut off a picture is still in the note**, so that it can be brought back, and goes along when the note itself
  is shared. A picture copied to another app goes without it. A small part of a large photo looks soft, because the
  whole photo is read at up to 2 048 px. A version from before this one shows the whole picture pressed into the
  smaller box.
- **Copy and paste with other apps has not been tried with another app.** A copy goes onto
  Android's clipboard as a `content://` URI to a file in the app's cache (only the latest copy is
  kept); whether a given browser, gallery or chat app accepts a pasted picture that way is up to
  that app. Pasting *from* another app reads whatever image URI it put on the clipboard; an app that
  puts only a web link there gives nothing to paste. Within this app both directions are tested.
- **Anchor to text is "move with text", not "in line with text".** A anchored picture follows its
  paragraph up and down the page, but the text does not make room for it - it can sit over the
  words. It follows the page's own flowing text only, not a text box. If its paragraph is deleted,
  or flows onto another page, the picture stays where it was last explicitly placed (dragging it
  re-pins it to the paragraph it is then beside).
- **Forward and Backward are offered on pictures only.** The stacking order is shared - pictures,
  text boxes, sticky notes, tables and placed PDF pages - so sending a picture back brings a note in
  front of it; a note's own menu has no such item yet. Circled with the lasso together with something
  else, a note, box or table can be brought to the front or sent to the back. The page's own flowing
  text is beneath all of them.
- **Ink is on top unless it was sent to the back.** *Send to back* puts what is selected behind everything on
  the page, typed text included, and *Bring to front* makes it ordinary ink again. There is nothing in between for
  ink, but *Forward* and *Backward* take a picture past a drawing that lies there. A picture cannot be
  brought over ink that was never sent back: send the ink back instead. A cover tape stays on top.
  An older version of the app shows such ink on top, as before, and loses nothing.
- **Ink sent to the back is drawn stroke by stroke**, without the stored pictures a crowded page is
  otherwise drawn from. A drawing is no trouble; a page with thousands of strokes sent back may move less
  smoothly. Not measured on a device.
- **A photo with an EXIF turn is re-encoded** as a JPEG (long side at most 4 096) so it is stored
  upright. An upright picture is stored byte for byte, at any size up to 64 MB. Every picture is
  carried in full by every pack, so a note of photographs is as large as its photographs.
- Animated GIFs show their first frame.
- A picture with a corrupt file shows a crossed-out placeholder rather than failing the page.

### Sidebar thumbnails, the finger toggle and the Insert button

- **Thumbnails are drawn on the main thread**, each when it first appears and again when its page
  changes. A page with a few thousand strokes is drawn through the far-zoom level of detail and
  should be cheap; how cheap on a mid-range tablet has not been measured. A thumbnail drawn while a
  picture or PDF page was still loading is redrawn a few times over three seconds; a picture that
  takes longer stays a placeholder in the thumbnail until the page next changes.
- **The finger toggle stores an explicit choice.** Before it is first touched it shows the automatic
  behaviour (a finger draws until a pen is seen); once touched, a pen appearing no longer changes it.
- **The Insert button's "Page from template" is paged-only**, because an endless note or an infinite
  canvas has one page. Templates cannot be applied in those modes yet.

### Sticky notes

- **They are text boxes with a fill colour.** A build from before this one opens such a note and
  shows plain boxes with the text intact; the colour is simply not drawn.
- Fixed at a 160 pt square to start, growing downward only; six colours; the shadow is purely
  cosmetic. No tearing off, pinning across pages or folding.
- **Ink drawn on a note is attached to it** (moves and is deleted with it - see the milestone record,
  §10). Known edges: ink drawn *before* this existed is not attached; the deciding point is the
  centre of the stroke, so a long stroke that starts on a note and mostly runs off it is not on the
  note, and one that is mostly on it is, even if it started outside; **deleting a note deletes its ink
  as one undoable step**; ink on a note *under* another note is attached to whichever is higher where
  its centre falls; and a note's ink is not scaled when the note is resized (the corner handle keeps
  the top-left fixed, so nothing moves).
- **Text anchoring is called Anchor to text** (it used to be "Lock to text"). The padlock lock is a
  separate thing.

### Coloured paper

- **Black ink hardly shows on dark paper.** Ink keeps the colour it was written in, on white paper in
  the dark theme too. The colour choice says so when the paper is dark, but a colour someone picked is not changed.
- **The first pen, until it is given a colour, goes by the paper**: black on light paper, light on dark paper, and blue on
  white paper that the dark theme only shows dark, because there the ink has to be seen on white too.
- **Text given a colour by hand keeps it**, so it can be hard to read after the paper is changed.
- The colours were chosen on a computer screen and have not been seen on a tablet.

### Templates

- **A template keeps text as plain text with its paragraph style.** Bold, colour and size *inside* a
  paragraph are not kept. Ink, pictures, tables and PDF pages are never kept — deliberately.
- **Built-ins with starter text set A4 paper**, because their positions are in points on an A4
  page. Applying one to an A5 page makes the page A4.
- The built-in layouts were checked for being inside the page and not overlapping each other, by
  arithmetic. Nobody has looked at them.
- Saved templates are per device: they are not part of any note and will not follow a note to
  another device. Sync does not carry them.

### Erased ink now stays on disk

Fixing a real bug (below) means a deleted stroke's points are no longer collected. They are small,
and nothing purges tombstones anyway, so the note's size grows only by what was erased.

### An earlier bug was found and fixed — and some notes may already have been hurt by it

From milestone 1 until this one, autosave's garbage collection treated a *deleted* stroke as
unreferenced. **Erase a stroke, let autosave run, then undo** brought the stroke back with no points.
Fixed, with a test of exactly that sequence. A note in which that already happened cannot be
repaired — the points were deleted. Worth knowing if an old note has strokes that undo "restored"
invisibly.

---

## Handwritten maths (milestone 8b)

* **It has read one person's equations, and was tuned on them.** Of 43 samples written on a tablet, 36 come out fully right
  and 98 % of the signs. When first tried on them it was 6 and 70 %. The rules were changed with these samples in
  view, so new equations by the same person will likely come out somewhat worse, and other people's more so. Nobody else's
  writing has been tried. On equations put together from single drawings of many people it is still about five in six.
* **Some signs are read wrong often**: q and g (as 9), n (as η), r (as γ), s and S (as 5), N, y, c, e, z. Size, place and how common a sign
  is settle many of these, not all. The two dots of a `:` can become one, a decimal point can be
  lost; 9 and α, q and g look the same in some hands. `=` was learned from made-up samples only.
  A capital L was not in the training at all: it is taken for the angle sign, which is read as an L (∠ is the other choice).
* **A capital or a small letter** of the same shape (c C, v V, u U, s S) is told by its size beside the others, which is wrong now and then:
  in `a² + b² = c²` a large c becomes a C.
* **A limit right on the end of the integral sign**, a 1 above all, can be taken for a part of it. A little space helps.
* Doubtful signs are outlined. In the same test this marked a sign in about 9 of 10 readings that were wrong, and about one in nine signs
  that were right.
* **Only what is selected with the lasso is read**, and only while the sheet is open. For the search, the app
  reads what looks like maths by itself in the background, on Android only. An equation with a sign read wrong is found by its other parts,
  or by the whole of it once the sign was put right in *Read maths*. One letter alone is not looked for in equations.
* What was put right stays with the note on this device, and goes along in a `.inknote` copy. **It is not synced.**
* **What the rules cannot tell**: a column of two numbers in round brackets is read as a binomial coefficient, with the
  vector as the other choice; signs written into each other are not cut apart (a sign may be several strokes, but a stroke is never several
  signs, so joined-up *sin* or *lim* is not read); crossed-out ink is read as if it were a sign.
* **The licence of the training data (ODbL) asks for credit and for sharing changes to the data.** Whether it says anything about a
  network trained on the data is not settled in law. Ask somebody who knows before selling the app with it.
* **The writing screen has not been tried with a real pen.** It draws with ordinary Compose, not with
  the low-latency surface notes have, so the line may trail the pen a little more than in a note.
* **Signs are drawn with the device's own serif letters.** On a device whose fonts lack one (∮ or ⋂, say)
  it would show as an empty box. It was looked at only with the fonts of the test environment.
* **An integral over a region that only has a name** (`\iint_D x\,dx\,dy`) is read and shown, but not solved or checked: the app does not
  know what D is. Write the bounds, or a range such as `[0,1] \times [0,2]`.

## Limitations of what is built

### Nothing has run on a device here — but the Android layer is no longer untested

There is still no emulator or device in this environment (no `/dev/kvm`, no system images), so no
part of the drawing path has been exercised here by a real pen, and **nothing about appearance or
timing is verified**: whether ink lands in the right place on a real screen, whether the front
buffer beats Compose, whether a gesture feels right.

What *has* changed is the excuse. Four of the five defects reported against milestone 2 were in the
Android input and layout code, which had no tests on the grounds that it was untestable without a
device. That was the wrong conclusion. None of those bugs were about pixels — a pen that drew
nothing, a pen that scrolled the page, a stroke cancelled halfway were all decisions about pointer
events, and Robolectric gives real pointer events on the JVM. Milestone 3 added **38 Android
tests** that drive real `MotionEvent`s through the real input handler against a real note, and they
found a bug on the first run (a selection drag committed the previous sample's position rather than
where the finger lifted).

The round of defects that prompted this, kept for the record:

1. The front-buffered surface had no intrinsic height and dropped input before its first layout
   pass. Fixed, and now covered by `CanvasViewportStateTest`.
2. The page list read a vertical pen stroke as a scroll, took the pointer, and the half-drawn
   stroke was cancelled — a stroke that vanished as it was being drawn. Patched in milestone 2b
   with disallow-intercept; **properly fixed in milestone 3**, which removed the scroll container
   altogether. Covered by `aVerticalStylusDragDrawsAndDoesNotMoveTheView`.
3. The toolbar had no window-insets padding, so with edge-to-edge drawing it sat under the
   navigation bar. Fixed, and the editor now hides the system bars while a note is open.
4. The colour picker recorded a recent colour on every movement, so hunting for a colour filled the
   recents with everything the finger passed over. Fixed: a colour is recorded when a stroke is
   drawn with it.

A fifth, reported at the same time, was **not** in the Android layer: a calligraphy stroke crossing
itself turned white. That one was in tested shared geometry — the silhouette was a single closed
ribbon, and a ribbon that doubles back has its two passes wound oppositely, so the winding cancels
and the non-zero fill leaves a hole. The lesson there is different and worth separating: the
outline had tests for area, width, taper and corners, but none for *what gets filled*. It now has
`windingNumberAt` and tests asserting no interior point of a self-crossing stroke ever reaches zero
winding, checked against the old geometry to confirm they would have caught it.

Since then whole screens, the editor among them, are composed in tests with `createAndroidComposeRule`, so a surface measured to zero or
a control that is cut off can be caught. How things look and feel on glass still cannot.

### What the tests of the canvas do not say

Milestone 3 replaced the page list with a single zoomable canvas. It has been used on real devices since, and what was reported from
there is fixed or named here. The input decisions are tested; much of the drawing is not. Nobody has reported on these: where the overlays sit relative to the
toolbar and the system bars, whether the thumbnail sidebar is a sensible width on a phone, and
whether the ruler's grab area feels right under a finger.

### With "simplify distant ink" off, thin ink can vanish when zoomed far out

With it on, as it is unless changed, a line is never drawn thinner than a pixel. Since 0.9.5 that goes for
the stroke under the pen and for what an eraser is leaving as well, which used to be all but invisible until
the pen was lifted. With the setting off, finished ink is still filled exactly as thin as it is: at 5% a
2.4 pt line covers an eighth of a pixel.

### A zoomed-out infinite canvas is bounded by the stroke count, not by the screen

Reported from a device: an infinite canvas gets laggy as it fills up. Three causes were found and
fixed, and one remains, which is the structural one.

**Fixed.** The whole editor screen recomposed on every pointer sample of a pan or a pinch, because
the "which page am I looking at" derivation read the viewport during composition; it is now a
`derivedStateOf`, so it wakes its readers only when the answer changes. Music-staff ruling walked
from the top of the page to the bottom instead of working out which systems reach the clip, so a
long note asked for every system in the document on every frame - every other pattern already did
this properly. And the ink path cache held one pool of 4 096 entries for all levels of detail,
which a zoomed-out canvas of more than about four thousand strokes exceeds in a single frame; past
that point every frame rebuilt every path on screen. The pools are now split - 2 048 silhouettes,
32 768 hairlines - and sized for their populations.

**Since milestone 10**, a crowded view is drawn from stored pictures of the finished ink, with the live
stroke on top, so the frame no longer depends on how many strokes there are
([how](docs/milestones/M10-performance-accessibility-release.md#12-finished-ink-is-kept-as-pictures)).
On a large tablet that took a typical frame with 12 000 strokes in view from 244 ms to 20. With version 0.12.0
it kept 60 frames a second while moving, zooming and scrolling, with at most 1 % of them late
([measured](docs/milestones/M10-performance-accessibility-release.md#15-measured-on-a-tablet)). Known limits: ink can look soft during a pinch with more than 300 strokes
in view, and what is on screen for the first moment after opening a note is still drawn stroke by stroke.

**Reported again after 0.9.11, and found in ordinary canvases**, which the test did not try: the pictures
began at 1 500 strokes in view, so 300 to 1 500 were drawn one by one in every frame, and dotted paper was
drawn dot by dot, up to 185 000 zoomed out. Both are fixed
([how](docs/milestones/M10-performance-accessibility-release.md#19-an-ordinary-canvas-was-slower-than-a-huge-one))
and the test now begins with an ordinary note on dotted paper. On a tablet that note kept 60 frames a second with version 0.12.0.

### Strokes showed white spots where the pen turned or paused — fixed, and a second fault found with it

Reported from a device: with the ballpoint, white spots appear where the pen rests or
turns quickly. Two separate faults in the same few lines, both now fixed.

The silhouette is one quad per segment, and each sample's offset was **shared** by the two quads
meeting there so that they join seamlessly — the offset being half a width along the bisector of
the turn. That sharing is right, and it is what keeps a curve from cracking along its outside edge,
but it was used at every turn however sharp:

* **It inverts.** At a reversal the averaged direction collapses, so the offset that should lie
  across the line lies along it, the quad self-intersects, and a bowtie's two lobes wind
  oppositely — under the non-zero rule the second **subtracts** the first. That is the white spot.
  A pen held still jitters a tenth of a point in every direction, so nearly every one of its quads
  bowtied: hence the spots when pausing as well as when turning.
* **It pinches.** Found while testing the first fix, and not in the report: an offset along the
  bisector puts the edge `halfWidth * cos(turn / 2)` from the centre line rather than a half width
  from it, so every bend narrowed the stroke — a fifth of its width at seventy degrees. Every
  stroke this app had ever drawn was thinner wherever the hand turned a corner.

A sample is now a *corner* rather than a bend when sharing would pinch it by more than a fiftieth
of a point, or when the turn passes 75 degrees whatever the width. At a corner the two quads each
use their own segment's normal — always across that segment, so full width to the butt end and no
bowtie possible — and a round join covers the wedge between them. Round caps close the two ends.
Everywhere else nothing changed: the offsets are still shared, still seamless, still four points
per segment. Ordinary handwriting turns a few degrees per sample and pays nothing.

Verified twice over. In the geometry, `StrokeOutlineTest` probes rings of points through every
turn from 5 to 175 degrees in both senses, and through a held pen's jitter, asserting a non-zero
winding number — which *is* the fill rule the rasteriser will apply. In pixels, `InkDrawTest` draws
a hairpin, a zigzag and a held pen with a real stylus gesture through the real input handler and
counts paper where the nib passed. Both suites were run against the old geometry and fail on it.

What is **not** covered:

* **The front-buffered surface**, as ever: it draws through `android.graphics` into a hardware
  buffer that does not exist on the JVM. The geometry it uses is the same, and shared.
* **A sharp turn at a seam between two pieces of translucent ink.** Where a stroke is drawn in
  parts — a pencil's opacity bands, or a slice handed to the front buffer — a join at the seam
  would be laid down twice and show as a darker spot, so the opaque pens get one and the pencil and
  highlighter keep the exact abutment they have always had. A pencil can therefore still notch at a
  corner that happens to fall on a band boundary. Fixing that properly means compositing a
  translucent stroke as one layer rather than as several fills, which is not scheduled.
* **How a join looks.** Its polygon is drawn slightly *outside* the true circle, so that it cannot
  leave the sliver it exists to cover; that makes a corner a twelfth to a sixth of a point rounder
  than the ideal silhouette. Sub-pixel at every zoom the editor offers, and nothing here can look
  at it.

### Typed text was being drawn over the ink

Found while merging the milestone 3 fixes in: both renderers drew the text layer last, so a note
handwritten across typed text had the handwriting hidden by the glyphs. The comment above the code
said the opposite - "text goes over the ruling and under the ink" - which is the behaviour that
was wanted, and annotating your own typing is the whole point of having both layers. Text is now
drawn before the ink in both surfaces, inside the paper clip.

This was changed with no way to look at the result, and is now verified:
`handwritingCoversTypedTextRatherThanHidingUnderIt` draws a red stroke through a row of glyphs in a
bitmap and checks the crossing pixels are the stroke's colour. It covers the Compose surface only;
the front-buffered one draws through `android.graphics` into a hardware buffer and remains
unverified.

### Ink is clipped to the paper, and the clip has not been seen

The first attempt at this got infinite scroll wrong in a way a device found immediately: both ends
of the growth axis were left open, so ink could be drawn above the top of a downward scroll and
left of the start of a sideways one — space that never becomes paper, because the paper grows away
from its origin and never behind it. Only the far edge is open now, and the tests say which edge
that is for each axis rather than asserting "one of them".

A stroke carried off the edge of the sheet is now drawn only as far as the sheet - that was the
report, and a line crossing the gap onto the next page was the symptom. The samples are kept in
full: the clip is in the renderer, not in the data, so widening the paper later brings the rest of
the mark back, and a test pins that. What is **not** verified is how the clip looks: whether the
cut edge reads as the paper ending or as the ink having been eaten, and whether an infinite-scroll
note's open bottom edge behaves while a stroke is in flight. Both need a screen.

### Only ink can be dragged onto another page

A lassoed drawing goes to the page it is let go of on. Put down across two pages it slides wholly onto the one
that has more of it. Pictures, text boxes, tables and sticky notes stay with their page: dragged past its edge
they are cut off there. Cut and paste moves them, and so does dragging a group they belong to.

### The selection's menu covers what is beside the selection

It is above what the lasso caught, clear of the handle that turns it, and below where there is no room or where that
handle is far up because the page is zoomed in. It goes along when the page is scrolled, stays at the edge of the
screen when the selection is scrolled away, and is gone while something is dragged or a new loop is drawn. What is
under it cannot be written on until the selection is let go of (✕). How it feels under a real hand has not been tried.

### Shape snapping has met only made-up hands

Shapes are fitted to the ink now, not guessed from the number of corners, and the tests draw
hundreds of wobbly, rounded, overlapping and gaping ones and count how many come out right (93 to
100 in 100, by shape). Those hands are generated; a real one may miss in ways they do not. An
octagon can still come out as a circle: eight hand-drawn sides genuinely read as round. Shapes
snapped by an earlier version keep the corners they were drawn with.

### "Fit screen" paper width is not offered

An infinite-scroll note can be A4, A5 or Letter wide. The spec also lists "fit screen", which
depends on the view size - something the document model does not know about. Needs a small amount
of plumbing from the canvas back to the note.

### The pencil's grain was matched to a picture

It was compared by eye with one screenshot of another app's pencil, on renders made here. How coarse it
looks at the tablet's own pixel size is for the tablet to say. The grain belongs to the paper: moving a
pencil stroke moves the writing through it, so the specks change a little.

### Highlighter self-overlap darkens across strokes, and across alpha bands

Within one stroke, overlap is handled — it is a single filled path, so the union is filled once at
one alpha. Two cases still darken: two separate highlighter strokes crossing each other, and a
single stroke crossing itself *where its pressure changed enough to split it into two alpha bands*,
since each band is its own fill. Fixing either needs the highlighter layer composited through an
offscreen buffer.

### The document model does not merge concurrent text editing

Last-writer-wins registers converge for everything the app has — strokes, pages, backgrounds,
ordering, and now paragraphs. They do not merge two people typing in *one* paragraph. Milestone 4
chose paragraph granularity knowing this, which bounds the damage to one paragraph rather than a
whole document, but character-level merging still needs a sequence CRDT and therefore a format
change. Milestone 13 was built without it and offers the text that lost. See
[ARCHITECTURE.md §2.5](docs/ARCHITECTURE.md) and
[the milestone 4 record](docs/milestones/M4-text.md#3-why-text-is-stored-a-paragraph-at-a-time).

### Durability stops short of power loss

A committed transaction is flushed to the operating system before the call returns, which survives
the app being force-closed — the case the acceptance criteria name. It is not `fsync`'d, so sudden
power loss can lose the last few transactions. `fsync` costs milliseconds per stroke on flash, so
this is deliberately unpaid-for. The snapshot *is* `fsync`'d, before the journal it replaces is
deleted, so what power loss can cost is the writing since the last snapshot and never the note.

### Keyboard shortcuts are not yet remappable

The table itself is now complete for everything the app does: undo and redo, five zoom shortcuts,
the clipboard, selection, formatting, paragraph styles, lists, indent, movement by character, word,
line, paragraph and page, the bare letters for tools, and - since milestone 5 - the tab and pane
chords, and Ctrl+F and Ctrl+H for finding and replacing.

What is missing is **remapping**, which the spec asks for. Commands are named by intent rather than
by key precisely so that a stored key-to-command map can be added without touching a call site, and
`KeyStroke`/`KeyCommand` are both serialisable — but nothing reads a user's map yet. Unhandled keys
pass through rather than being swallowed.

### Zip64 is not supported

A package above 4 GiB, or with more than 65 535 files, cannot be packed; the writer fails loudly
rather than producing a broken archive. Only a note with a great deal of audio or many large PDFs
gets there. Not scheduled.

### Undo history is per session

Unlimited within a session, as the spec requires, but not persisted across restarts. Version
history is what goes back further.

### No Android auto-backup

`allowBackup="false"`: a note library quickly exceeds the 25 MB quota, so auto-backup would
silently protect only part of it. Sync, or exporting `.inknote` files, is the off-device copy. Notes kept in `Documents/NoteApp` (below) can be copied off with the Files app
or over USB, which is a backup of a kind - and survives uninstalling the app.

### Where the notes live, and the permission that costs

The library is kept in `Documents/NoteApp` when the app has "All files access" (Android 11 and later),
so it can be browsed and copied with the Files app or over USB. That is a special permission the
person grants on a settings page, and it is broad - it lets the app read and write all shared
storage, not just that folder - which is the price of using ordinary file paths for a journalled
note format. Nothing has been run on a device; the things most worth checking:

- **Android 10 cannot use it.** The permission does not exist there, so the library stays in the
  app's own folder (`Android/data/<package>/files/library`), and Settings says to use Export.
- **Declining moves nothing.** A person who says "Not now" keeps notes exactly where they were -
  private storage for an existing install, the app's own shared folder for a new one. Settings has
  a button to change their mind; the move happens the next time the app starts.
- **Taking the permission away later** asks rather than starting empty: the app says the notes are in
  Documents/NoteApp and cannot be read, and offers "Allow access" or a separate empty library. The
  notes are not touched either way, and move into the library when access returns. The library
  *index* is a database in the app's private storage and is not cleared, so after choosing the empty
  library the list may still show notes it cannot open until access is back.
- **The move is copy, compare byte for byte, rename into place, then delete the original**, one note
  at a time. A note whose id already exists in the destination, or any note that fails to copy and
  verify, is left where it was and reported; nothing is overwritten. An interrupted move is finished
  by opening the app again. Moving a library of many large PDFs takes as long as copying them, with
  the app showing progress and asking to be kept open - it is not paused if the app is closed.
- **Other apps can see and change the folder.** A file manager, a sync tool or a person with a
  computer can edit `journal.oplog` or delete a note while the app is closed, and nothing here
  stops them. Editing files in a note's folder by hand is not supported.
- **Uninstalling no longer deletes the notes** when they are in Documents. That is the point, and
  also means a reinstall finds them (and asks for the permission again), with their folders, favourites and
  trash if the app removed was 0.9.11 or later. Sign-ins, fingerprint unlock and the app's language are not kept.
- **A file that could not be moved because the new place has one of the same name** stays in the old folder as
  `<name>.kept`, and is reported once.

### The library index is rebuilt eagerly at launch

Any note on disk that is not in the index is read and indexed at startup. That is a deliberate
safety property, but it is O(notes) in manifest reads on every launch. Fine for hundreds of notes;
it needs a watermark or a filesystem watch before thousands.

### Holding the S Pen's button is written from reports, not from a pen

Many Samsung devices report a touch made with the side button held as actions of their own (211 to
214) that Android does not document. They are translated as they enter the app. The numbers come from
Samsung's Chromium port and other apps' reports; no S Pen was available to check them. A dialog or
bottom sheet has a window of its own and does not get the translation, so there the pen works only
with the button let go. The button has to be down before the pen touches: pressing it halfway through
a stroke changes nothing. It erases exactly as the eraser in the toolbar is set: whole strokes, only
what it passes over or by circling, its size, and "erase highlighter only" or "erase cover tape only".

### Not every setting has UI

The S Pen button mapping (an Apple Pencil has its own settings), trash retention and the autosave cadence are honoured but can only be
changed by editing `settings.json`.

---

## Not measured

Acceptance criteria that **cannot be verified in this environment** — it has no device and no
emulator. Listed as unverified rather than met.

| Criterion | Status |
|---|---|
| Pen-to-ink latency comparable to Samsung Notes on a Galaxy Tab S | **Not met, and not measurable here.** See the headline gap above. The front-buffered pipeline is built and opt-in. |
| A note with 10 000+ strokes or 200 pages opens in under 2 s and pans at 60 fps | **Partly measured**: panning 12 000 strokes takes 20 ms a frame on a large tablet, opening has not been timed. A snapshot bounds load time; stroke geometry costs ~4.3 bytes per sample; order keys stay short; the spatial index keeps eraser queries off the page scan; paths are cached in page space and culled by bounds; the ink cache answers an unchanged document without walking it; and `LevelOfDetail` stops a zoomed-out canvas rendering two-pixel strokes as two-hundred-point silhouettes. For a paged note the criterion holds structurally - only a page or two is ever in view. A zoomed-out infinite canvas is drawn from stored pictures since milestone 10; *Settings → About*, seven taps on the version, times it on the tablet. |
| Every export opens correctly in Acrobat, Chrome, Word, LibreOffice | **Partly.** Word files open in LibreOffice and python-docx (`scripts/verify-exports.sh`); **not tried in Microsoft Word**. The merged PDF is read by poppler and matches the original when rendered. **No PDF written by the app on a device has been opened** - Android's `PdfDocument` does not run here. The `.inknote` container is verified against `unzip` and Python's `zipfile` (`scripts/verify-package.sh`). |
| A `.inknote` exported on one device opens identically on another | **Verified by test, not across devices.** Pack, unpack and content-hash comparison, plus byte-deterministic packaging. |
| Force-closing mid-stroke loses at most that stroke | **Verified by test.** An abrupt kill and a torn journal tail both lose exactly one transaction. Not yet verified on hardware under a real kill. |

## Environment notes

* Developed on Linux with JDK 21, Android SDK 36, build-tools 36.0.0. No emulator or device.
* Apple targets are off unless asked for (`-Pnoteapp.enableIosTargets=true`). With them on, the shared code compiles for the iPad on
  Linux too; making and running the iPad app needs a Mac, which GitHub lends ([how](docs/IPAD.md)).
* `./gradlew` is sensitive to Maven Central rate limiting; retry a failed download before assuming
  the build is broken.
* Two tests have failed once without a cause in the change being tested, and passed when run again.
  `NoteLockingTest.aNoteThatIsNotHereYetIsFetchedOnceThePasswordIsGiven` is not explained; it says now how far it had got.
  `HostingTest.theCodeOnTheScreenIsTheInvitation` draws a QR code of a new random invitation each time, and once the test's reader did not
  find the code. Whether a real camera could have trouble with such a code is not known.

---

## Milestone 7: export

Fuller list, with reasons, in [the record](docs/milestones/M7-export.md#5-what-is-not-verified-and-what-is-not-built).

* **No PDF this app writes has been opened.** Every PDF page goes through Android's `PdfDocument`,
  which needs a real graphics stack. What goes on which page is tested against a fake writer. Open
  questions for the first device run: does the highlighter (which composites beneath ink) survive on
  a PDF canvas; is typed text real text or shapes; does PdfBox-Android behave on ART as it did on
  the JVM.
* **Word files were opened in LibreOffice and python-docx, not Word.** Typed text and handwriting on
  the *same* page can drift apart in Word, which re-flows text with its own fonts.
* **Not in a Word file:** the paper's ruling, a sticky note's shadow, handwriting as text.
* **Not in a PDF:** a text layer for handwriting (milestone 8), bookmarks, links.
* **A canvas wider or taller than 200 inches is scaled down** to fit one PDF page; an endless note is
  cut into several sheets instead.
* **Export blocks editing** while it runs and cannot be cancelled. Its duration is unmeasured.
* **The wait for a picture that is still loading** is a poll the tests cannot exercise (the fixtures
  load pictures at once); if it times out the picture is missing and the person is told.
* **PdfBox-Android adds about 3.2 MB** (the library) to the app; BouncyCastle (about 11 MB, for
  encrypted PDFs this app cannot open anyway) is excluded. That is the unshrunk figure; a release build
  leaves unused code out, a tablet build does not.
* **A transparent PNG viewed on a dark background hides black ink** - that is how transparency
  works, not a fault in the file. Black ink on a black sheet cannot be seen. A choice of ink colour
  for a transparent export is not built.
* **The `.inknote` file beside each note is a copy, not the live note.** Edits made to *that file*
  elsewhere are not picked up; opening a newer file adds it as a separate note. It is refreshed when
  a note is left, so after a crash it can be one session behind the folder (which is never behind).
  Never run on a device. See [the record](docs/milestones/M7-export.md#6-a-inknote-file-you-can-open-beside-every-note-after-the-first-device-run).
* **"Jump to content" now counts typed text, boxes, tables, pictures and PDF pages**, not only ink
  (it appeared while looking at typed text). It is offered only in the endless modes; a paged note
  cannot be lost in. Never run on a device. The minimap still draws the ink alone.

---

## Milestone 8: recognition, search, audio, time

Fuller list, with reasons, in [the record](docs/milestones/M8-recognition-search-audio-time.md#5-not-verified-and-not-built).

* **ML Kit has not been seen to recognise a word.** The first version tried on a device could not
  have: every request to the library threw for want of an (empty) pre-context, and the failure was
  counted as an unreadable scribble. What is handed over is now tested against the library's real
  classes, but the reading itself needs a device and a model. How well it reads your handwriting -
  Czech and Slovak especially - is unknown, and the thresholds for gathering strokes into lines were
  set on synthetic strokes and one traced screenshot. **Read handwriting now** says what it read,
  which is the thing to look at when a word is not found.
* **The language model** (about 20 MB) is fetched by itself only over an unmetered connection; on
  mobile data the search screen and Settings offer a button instead.
* **Lines closer together than about half a letter's height, or overlapping, can still be read as
  one**, and a line written on a steep slope can be cut into pieces.
* **MediaRecorder / MediaPlayer**: a recording has been made on a tablet; the rest of the recording
  screens - playing on the page, the permission refused, a call coming in - are unseen.
* **A recording that cannot be stored** (a full disk) is kept and tried again when the next one
  starts or the note is closed. It is held by the running app: if Android ends the app first, it
  is lost.
* **One recognition language at a time**; a note written in two is read in the chosen one.
* **Readings are not shown over the ink.** They are used for the search, and for
  [turning handwriting into typed text](#turning-handwriting-into-typed-text-is-for-android-only).
* **Audio:** one recording at a time, no pause; replay and tap-to-listen cover ink, not typed text;
  drawing is paused while "tap writing to listen" is on.
* **A first run over a big library** rebuilds each note's search text in the background, one note at
  a time and only while the pen is resting; when the model first arrives, or the language is changed,
  that means reading every note's handwriting. Until then a note is found by title and what it said
  before, and the search screen says that reading is going on. The cost on a real library is
  unmeasured.
* **Time:** a session is credited at most 30 s between pieces of writing; reading without writing
  counts as open time, not writing time. Active time across midnight is shared by open time.
* **A stroke's own `startTimeMillis` is not a wall clock** (it is the touch screen's, restarting at
  boot) despite an older comment saying it would place strokes in a recording. Audio sync uses a mark
  on the stroke instead, so recordings made before milestone 8 have nothing to sync.
* **A recording on a page is not in exports** - a PDF or picture of the page leaves it out, since it
  could not be played there. It is drawn on the page and in the page previews.

---

## Milestone 9: sync

How to set it up is in [docs/SYNC-SETUP.md](docs/SYNC-SETUP.md).

**Google Drive has worked between real devices. OneDrive has not met a real account yet**, and neither has keeping its sign-in
encrypted with the Android Keystore. Merging, retrying and both storages are tested against stand-ins written from the services'
documentation. Try OneDrive first with notes you also have elsewhere.

* **Until the app is registered with Google, signing in cannot work**, and OneDrive is not offered in a
  build without a client id.
* **Notes in your cloud are not encrypted by the app**, except locked ones.
* **Sync is not a backup.** Deleting for good deletes everywhere. A note edited elsewhere in the meantime
  comes back.
* **It is not live.** Changes travel when the app is opened, a note is left, or every three minutes
  while it is on screen. After the app is left there is one more try, whose time Android chooses, and
  some manufacturers' battery saving stops it.
* **Sync this note** still exchanges the list of folders, notes and the trash, which is small. Asked for
  while everything is being synced, it comes after that.
* **A big upload starts from the beginning** if the app is ended in the middle of it. A connection that
  only breaks costs one piece.
* **A picture or PDF page that has not arrived yet is a grey box**; a missing recording just does not play.
  A preview in the library can stay without a picture that arrived after it was drawn, until the note
  is next changed.
* **A note open on one device while it is deleted for good on another stays open** until you close it.
* **The same typed paragraph changed on two devices** keeps the newer text and shows the other for you to
  choose. The newer is judged by the notes' own counters, not by the clock.
* **One service at a time.** Changing to the other sends everything there, and leaves the old copy be.
* **Some accounts may refuse OneDrive uploads in pieces**; a file up to 250 MB is then sent whole, and a
  larger one cannot be sent.
* **Every device needs this version or later.** An older one does not sync at all.

### On your own NAS

* **No real NAS has been tried**, only Apache, nginx, an https server in front of Apache, and WsgiDAV, all on one computer. How
  to set it up, and what to try, is in [docs/SYNC-SETUP.md](docs/SYNC-SETUP.md#a-nas-or-a-server-of-your-own).
* **On an iPad the connection has never run**, only been compiled; above all not the question about a certificate.
* **WebDAV cannot say what is new**, so the whole list of files is fetched when something changed: about half a megabyte for
  a thousand files. Over mobile data that adds up. While the folder's own date says that nothing changed it is spared,
  for up to 15 minutes, on servers where that date has been seen to be right.
* **A big file starts from the beginning** when the connection breaks in the middle of it.
* **A server that cannot rename files, or that wants the password in another way than *Basic*, is refused.**
* **After a wrong password the NAS is asked only every 15 minutes**, so that it does not shut the device out. Signing in again is not held up.
* **On Linux the password is in a file that only its owner can read**, not encrypted. The other systems encrypt it.
* **Android 17 asks for a permission for the home network** once the app is built for it (target 37). Now it is built for 36, and is not asked.

---

## Milestone 9: version history

Not run on a device. Keeping a version of a note with 20,000 strokes took 0.4 s on a computer, in the
background, and held the note for less than 0.05 s of it; a tablet is slower. It happens when a note is
opened, left or hidden, not after each stroke.

* **Each device has its own history.** Versions are not synced. Restoring one is an edit, so that does reach
  the other devices.
* **Notes from before this version start with one**: how they are when first opened.
* **Versions are not in an exported `.inknote`** or the copy beside the note, so they are gone with the
  device. What was erased from a note is still in its file, as before, so that undo and sync work.
* **History takes space.** A stroke or picture stays on the device as long as a version needs it. Deleting a
  version frees it the next time the note is opened and changed.
* **A version cannot be zoomed or searched** while looking at it. Save it as a new note for that.
* **Restoring brings back the whole note**, not one page of it. Copy the version out to take a part.
* **A recording being made is left alone** by a restore. A finished one that the version did not have goes.

---

## Milestone 9: locked notes

Not run on a device: how long the password takes to check (about a second on a phone is expected), saving the
code as a PDF, and hiding from screenshots and recent apps have only been tested on a computer.

* **A lost password and a lost code cannot be helped.** There is no back door.
* **The strength is the password's.** The notes' key, sealed with it, is in the cloud and in every `.inknote`
  copy, so whoever has those files can try passwords for as long as they like, slowed down but not stopped.
  The app says when a password is weak, and accepts it from 6 characters.
* **What can be read without the password:** the title, dates, number of pages and strokes, the time spent on it,
  its folder, and how many files it has and how big they are. A picture's file name on the device is a
  fingerprint of the picture: somebody who has the same picture can tell that it is in the note.
* **Copies made before locking stay readable:** exports, `.inknote` files you sent, the cloud's bin. The
  unlocked files on the device are deleted, not wiped, so special tools might bring back pieces of them.
* **Exports of a locked note:** PDF, pictures, Word and text can be read by anyone. An `.inknote` stays locked.
* **Locking again on leaving the app** waits for what was written to be saved and sent, a minute at most. The
  notes themselves close at once. Choosing a picture or a place to save does not count as leaving for two minutes.
* **An open PDF or recording of a locked note** is unpacked into the app's private storage, and removed when
  the note is closed or, after a crash, at the next start.
* **A lock made on another device** hides the note here once this device has synced. Its files here are encrypted
  only after the password has been typed on this device too.
* **Locked before the first sync on two devices**, the notes keep each device's password until you change it
  while both are open.
* **The fingerprint has never been read by a real reader.** The window for it is Android's own, and here a test
  stood in for it and for the device's secure hardware.
* **Any finger added to the device opens the notes.** When one is added, Android destroys the key, so the
  password has to be typed once and the fingerprint turned on again in Settings. A device that also counts its
  face unlock as strong may offer the face instead. The PIN of the device never opens them.
* **The fingerprint is for the notes that were open with the password when it was turned on.** A note locked
  with a different password, from another device, says so; turn it off and on again then.
* **Changing the password and making a new recovery code** always take the password.
* **Search finds a locked note by its title only**, even while it is open. Search inside the note works.
* **Moving a locked note to the trash and deleting it takes no password.**
* **Older versions of the app cannot open or sync locked notes.**

## Milestone 9b: the modern look

What was built and why is in [the record](docs/milestones/M9b-modern-gui.md).

* **Used on real devices, but not reviewed screen by screen there.** How it sits with your wallpaper's colours is for the tablet to say.
* **Scrolling a library with a preview on every row is unmeasured.** The pictures are stored, so a row
  only loads a small file, but the first visit to a large library draws each note as it comes into
  view. If it is not smooth, *Settings, Library and previews, Preview in the list* turns them off.
* **A preview is drawn when the note is next seen in the library**, so for a moment after writing the
  old one is shown.
* **The page last looked at is kept on this device** and does not sync. Folder icons and a chosen
  cover page do.
  The pictures added as icons are in `folder-icons` beside the notes; deleting one there gives its
  folders the plain icon back.
* **Going back to an earlier version with the folder view or *Circle to erase* chosen** resets that
  version's settings, because it does not know them. Notes are not affected.
* **The search in Settings opens the section** a setting is in; it does not scroll to it.
* **The note picker behind a split** and the time screen have the new colours but not a new layout.

### Tape, line styles, wider pages and searching a note

None of these has been used on a device yet.

* **A tape is lifted only while the note is open.** Opened again, everything is covered. Exports, previews
  and thumbnails show it covered.
* **The eraser takes a covered tape and leaves a lifted one**, whose place shows writing to correct. *Erase cover
  tape only* takes both.
* **A closed shape of freehand tape is filled only when it was held still** and became a clean shape. Drawn without
  holding, it covers just what its line covers.
* **An earlier version of the app shows a filled tape as its outline**, so what it hides can be seen there. The mark is not lost.
* **A tape is not a lock.** The words under it are still found by a search, and an earlier version of the
  app, which does not know tape, draws it as an ordinary line.
* **Erasing part of a dashed line** starts the pattern afresh in each piece that is left.
* **A page can be widened by up to 210 mm on each side**, and only a page of a paged note: the other two
  kinds of note have a paper width or no edge at all. Paper is taken away again by moving the slider back;
  what was written there is kept, but hidden until the paper is back.
* **An earlier version of the app shows a widened page without its sides.** What is written there is kept.
* **The ruling of an endless canvas moved once**, on notes where something was written far up or to the
  left. It used to slide each time the paper grew that way, and now stays under the writing.
* **A match in handwriting is marked by whole words, and roughly**: the recogniser says what a line says,
  not where each word is. If only another likely reading matches, the whole line is marked.
* **Handwriting is found once it has been read**, some seconds after the pen rests, or when you ask if
  that is what Settings says.
* **A scanned PDF has no text to find**, and words broken across two lines are not joined. A long PDF is
  read page by page the first time, and matches are added as they turn up.

---

## Languages

How they work and how to add one is in [docs/LANGUAGES.md](docs/LANGUAGES.md).

* **The Czech was written along with the feature and nobody has proof-read it.** Wording is
  corrected in `values-cs/strings.xml` alone.
* **The reason inside an error message can still be English**: "Nelze exportovat: ..." is followed by
  whatever Android or a library said went wrong.
* **Changing the language rebuilds the screen**, as Android does for every app. Notes are saved first,
  and the tabs come back; Settings opens again where it was.
* **An untitled note is found in search by the name it had when it was last indexed** ("Untitled note"
  or "Nepojmenovaná poznámka"), until the app is next started.

## Milestone 10: accessibility

Every screen is checked for names, touch targets, contrast and text at 200 %
([how](docs/milestones/M10-performance-accessibility-release.md#2-accessibility)). What remains:

- **Not tried with TalkBack on a device.** What TalkBack is given is tested; how it is to use is not. In
  particular, nobody has tried whether a pen still writes as usual while TalkBack is on.
- **The page is read as one text**: PDF text, typed text, then recognised handwriting. There is no going
  line by line, and drawings and pictures are not mentioned. Handwriting that has not been recognised yet
  is not read, and more than 20 000 letters on a page are cut off.
- **Some things need a pen or a finger**: writing, the lasso, resizing and moving by the handles, and the
  corners of a scan.
- The **line between two panes** is thin to touch with a finger. TalkBack reaches it by swiping from one thing
  to the next, and can resize and swap the panes from there.
- Colours are named by a rule, not by a person: some near the border between two names may sound odd.
- The checks open the screens in a usual state. A rare message or a very long name could still be cut off.

## Milestone 10: the signed release

- **No release build has run on a device.** Unused code is left out of it, and only of it. The shrunk app was run
  here on a simulated Android ([what was tried](docs/milestones/M10-performance-accessibility-release.md#34-how-it-was-checked));
  handwriting recognition, signing in, the camera and the microphone could not be.
- **Two NoteApps on one device take turns** with the notes in Documents, and each asks before it takes them. Builds
  up to 0.9.10 do not take part: with one of those open beside a newer one, changes to a note could be lost.
- The app id `com.example.noteapp` is a placeholder. Changing it makes another app of it, with the same moving over.

## Milestone 14: checking and solving maths

What is built and how lines are compared: [the record](docs/milestones/M14-ai-features-plan.md#8-what-is-built).

- **Not tried on a person's own pages.** It has been tested on workings written out as text and on simulated ink.
- **It can only check what was read right.** A sign read wrong with great certainty makes a right line look
  wrong. Tap the sign to put it right and the lines are checked again.
- **Two exercises one under the other may be taken for one working** when both use the same letter. Select one at a time.
- **Matrices and vectors:** up to five rows. A table is turned row by row only when it holds numbers and no letters. Eigenvectors of three rows and
  more need eigenvalues that are fractions. Two tables written so close that their brackets
  cross are misread. A name that the lines read together never explain is taken as a number, so *select the line `A = ...` as well*.
- **Lines and planes** need a name and a colon (`p: 2x + y = 3`) and numbers that are fractions. In space a z has to be written somewhere.
  `h(A)` is read as the rank only where A is a matrix.
- **Physics with units:**
  - The app knows about 70 school formulas. It looks for one only when you ask, with `v = ?` or `v =`. If two fit and disagree, it gives no answer: write the one you mean.
  - The law has to be among the lines that were selected, and so do the numbers. A mistake is only found where both are there.
  - A line that is close to right counts as rounded: within 0.6 %, or half of the last digit written. `g` may be 9.8, 9.81 or 10 where no value is given.
  - Whether `20 °C` is a temperature or a difference is told by the letter: write `ΔT` for a difference. `Q = m c t` with `t = 20 °C` is worked out with 293.15 K.
  - A handwritten `s` that looks like a 5 is put right in `m/s`, but not right behind a number: `9.8 s` may be read as 9.85. Tap the sign.
  - Of the two angles with the same sine the app gives the one below 90°.
- **Complex numbers:** a root or an angle that does not come out is rounded. Ellipses (`|z - a| + |z - b| = r`) are checked, but not solved.
  `Re` and `Im` in handwriting may be read as two letters; tap the sign or type them. An `i` that is a current is taken for the root of -1 unless something is given to it (`i = 2`).
- **Differential equations:** letters before y count as positive. With `x'' + 2δ x' + ω² x = 0` the app cannot know which of them is greater, so it
  does not solve it; write numbers. It has to be written with a derivative: `(x + y) dx = x dy` alone is not taken for one. Two equations that hold
  together need numbers before the functions. A solution that is one of many is marked for its missing constant, not as wrong.
- **Probability:** the app cannot know that two events do not depend on each other. Write `P(A ∩ B) = P(A) P(B)` and it goes on from there.
  Distributions are written `Bi(n, p)`, `N(μ, σ²)`, `Po(λ)`, `Hg(N, K, n)`, `Exp(λ)` and `U(a, b)`. The second number of N is the variance: `N(100, 15^2)`.
- **Tables and tests:** the two rows have to be the first two lines, `x = 1, 2, 3` and `n = 4, 5, 6` (or `p`, or `y`), three numbers or more. Tests are
  two-sided. The app does not check whether a test may be used at all.
- **Rows of numbers:** the first line has to be the numbers with commas, three or more. `s` is divided by n - 1 and `σ` by n when the app solves;
  when it checks, both are right for either.
- **`n` over `k` looks like a vector** and is taken for one only beside others that are clearly vectors.
- **Solutions with a period** (`x = π/6 + 2kπ`, in degrees `x = 30° + k·360°`) are found and checked when the angle is a multiple of x
  plus a number, and the letter is k, n, m or l. A range such as `0 ≤ x ≤ 2π` has to
  stand right above or below the equation, before the first step.
- **Two curves** (`x² + y² = 25, x² - y² = 7`): solved only where one letter can stand alone without a root. Where it is not, or where
  there is no solution, the lines in between are *not certain*.
- **An equation that is so for a whole stretch and has several absolute values** (`|x + 1| + |x - 2| = 3`) is not solved.
- **Several letters:** products are found by a common factor, `a² - b²`, and terms of one degree in two letters. `x + y = 3` alone is
  not solved for either letter. A formula is turned round for at most five letters; an even root there means the positive one.
- **A function is described** (zeros, slope, highest and lowest points, inflection) only when it is made of powers, `+`, `·` and `:`.
  Not `x·e^x`, and no limits at its edges.
- **Degrees or radians is chosen for all notes**, not for each one: once for calculus and once for the rest. On *Automatic*, `sin 30` without
  a degree sign is not guessed at. Where pi is part of an angle it is in radians even when degrees are chosen.
- **Minutes and seconds of an angle are not understood**: write `36.87°` rather than `36° 52′`.
- **An equation with nothing after its `=` is taken as `= 0`** when what stands there is a sum that cannot be made shorter (`e^(x+2) - 3 =`);
  the sheet says so. `2(x + 1) - 6 =` is simplified instead. Write the `= 0` if you want it solved.
- **Not every integral can be solved.** The app knows the ways taught at school and in a first university course. For one
  with bounds it then gives a decimal number and says so; for one without it says that it cannot. It can still check your steps.
- **Some ways of writing calculus are *not certain***: `d/dx` before a sum without brackets, polar coordinates in a double integral,
  `dy/y = 2 dx` without the equation it comes from.
- **Lowest and highest points of a function of two letters** are not looked for; only its slopes are given.
- **A solution may look different from the one in the book**: `ln|x| - ln|x + 1|` where the book has one logarithm. Both are right,
  and the checker accepts either.
- **What is found by trying numbers may miss a solution** that is very far from zero (beyond 100,000) or very
  close to another. The solver says so where it did.
- **A solution lost or gained is no mistake here**, but something to look at. A teacher may well be stricter.
- **The marks of *Show on page* are no part of the note**: they are not saved, synced or exported, and are gone when you close them,
  leave the note or erase what they mark. They are not renewed by themselves either: after you have corrected a step, select the
  working and check it again.
- **Only mistakes are marked on the page.** A line that is merely worth a look (a lost solution, a missing `+ C`) is named in the sheet alone.
- **The colour of the marks is one of five**, not any you like.

## Milestone 14: the AI helper

- **The steps in the help for one's own computer were not tried on a computer.** They follow what Tailscale, Ollama, LM Studio and OpenClaw
  write in their own instructions (December 2026). The pictures are drawings, and what those programs call their buttons may change.
- **It has worked with one real model.** The other providers were only tested against a stand-in that answers the way they document.
- **What a model says can be wrong.** Only word problems are partly checked: the app solves the equations itself, but whether they fit the
  problem is for you to see.
- **Marks on the page after *Read with AI* may be a sign off**, as the model does not say where it saw what. Signs put right in such a
  reading are not kept with the note, and it is gone when the sheet is closed.
- **A provider has to be asked the way OpenAI or Claude is.** Those with a way of their own only, such as Amazon Bedrock, cannot be added.
- **The list of a provider's models is shown as it sends it**, with those that draw or speak in between, and the app cannot tell which
  can see pictures.
- **Each question stands alone**: the model does not remember the one before.
- **What is asked of your own computer goes there unencrypted** within your network, as Ollama and the others speak plain HTTP. An address
  that starts with `https://` is used as such.
- **A note without pages is sent as you see it on the screen**, not whole: shrunk to one picture nobody could read it.
- **A selection is sent as the rectangle around it**, with whatever else is in that rectangle. The sheet shows it.
- **A very long note cannot be sent whole** (over 200,000 characters). Ask about a page or a part. A small model on your own computer
  forgets the beginning much sooner than that and does not say so.
