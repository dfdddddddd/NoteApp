# Milestone 8 — Recognition, search, audio synced to writing, time tracking

**Scope from the spec:** handwriting recognition, search, audio recording synced to the writing,
and time tracking. Your choices: **ML Kit** for recognition, **English, Czech, German and Slovak**,
and **time totals plus a statistics screen**.

## 1. What you can do

| | |
|---|---|
| **Search** | The library's search icon searches the titles, typed text (body, boxes, sticky notes, tables) and recognised handwriting of every note, as you type. Accents and case are ignored: `cesky` finds `český`, `uber` finds `Über`, `strasse` finds `Straße`. Every word must match; a word at the start of a word, a whole word, and a match in the title all rank higher. Each result shows the words around the match. |
| **Handwriting recognition** | Read on the device, in the background, a moment after the pen rests - the note does not have to be closed. Settings → Handwriting recognition: choose English / Czech / German / Slovak, or **Read handwriting only when I ask**, which leaves it to the editor's ⋮ → **Read handwriting now** (that also says what was read). A language's model is downloaded once (the only network use). Only what changed is read again. See §7. |
| **Audio synced to writing** | ⋮ → **Record audio** (the microphone permission is asked for then). Everything written while recording is tied to the moment it was written. Afterwards a bar offers **play / seek**, **Replay writing** (the note writes itself again as the recording plays) and **Tap writing to listen** (tap a word, hear what was said as you wrote it). |
| **Time tracking** | Each note records time open and time spent writing, shown on the note in the library, as a sort, and on **Settings → Time spent on notes**: totals, a bar per day, and rankings per note and per folder, for 7 days, 30 days or all time. |

## 2. How each is built

### Time (core `stats`, `NoteStore`, Android `stats`)
A **session** is one stretch of a note open in the foreground: start, end, and how much of it had
writing in it. Each stroke or keystroke is credited with the time since the one before, **at most 30
seconds** - thinking between two lines counts, a coffee does not. Sessions are appended to the
note's own `sessions.jsonl`, so they travel with a `.inknote` and **merge across devices without
counting a minute twice** (a session is identified by device and start). Totals are recomputed from
the log into the library's existing columns; statistics read the logs. A note open in two panes is
one session; the app going to the background ends every session, so a tablet left on a note in a
drawer is not time spent. A session crossing midnight is split there for the per-day bars, in the
person's time zone.

### Search (core `search`, Android `LibrarySearch`)
The text of all notes is held folded in memory, so a query never opens a note. Each note's text is
stored in its own `index/search.txt` (stamped with the note's modified time) so start-up loads small
files rather than opening every note; notes whose text is missing or older are rebuilt one at a
time, 150 ms apart, in the background, and meanwhile are still found by title and by what they said
last time. The accent fold is a table of the Latin letters of the supported languages and their
neighbours, with a map back to the original so a snippet shows the original spelling.

### Recognition (core `recognition`, Android `recognition`)
`HandwritingRecognizer` is the one seam; **ML Kit Digital Ink Recognition is behind it** in
`MlKitRecognizer`, the only place the app touches Google's library. Around it, in the shared core and
tested without an engine:

* **`StrokeGrouper`** gathers strokes into the blocks to read - letters into words into lines into a
  paragraph, a sketch kept apart. Closeness is relative to the *median stroke size on the page*, so
  the same words large on a canvas and small on a ruled page group the same way; a stroke far
  larger than the writing (a frame, a diagram's long line) is left out.
* **`HandwritingIndexer`** remembers each reading with a stamp of its strokes, their sample counts,
  where they start and the language, and sends the recogniser only what changed. A group that cannot
  be read, or makes the recogniser throw, costs that group and nothing else.
* Readings are kept with the strokes behind them in `index/recognised.json` (so they can later be
  shown where they were written), and `NoteRecognition.text()` reads them top to bottom, left to
  right.

### Audio (core `doc/AudioTracks`, `AudioSync`; Android `audio`)
**A stroke carries a mark: which recording was running, and how far into it the stroke began.** Not a
clock: a stroke's own timestamps come from the touch screen, which restarts at every boot, so
comparing them with a recording's start would be right until the tablet restarts and quietly wrong
afterwards. The recorder instead tells the ink committer where in the recording it is (minus how
long the stroke took, so the *start* of the word is the target). Tapping writing seeks to a second
before that. Replay hides, on screen only, the strokes whose mark is later than the playhead; nothing
in the note changes. The recording is Opus in Ogg (about 32 kbit/s - an hour is under 15 MB) stored
as a content-addressed asset like a picture, written **before** the operation that names it, so a
track never points at a missing file. Starting and finishing a recording are kept off the **undo
stack** - undo after stopping a recording undoes the last stroke, not the recording; deleting one is
undoable.

## 3. Decisions worth knowing
* **Recognition is off until chosen.** It is the one thing that uses the network (the model
  download) and the one proprietary component; it is on-device afterwards and sends nothing.
* **One recognition language at a time**, chosen in Settings; a note written in two languages is read
  in the chosen one. (ML Kit gives no dependable confidence to pick between languages with.)
* **The library stays disposable.** Time totals, search text and recognition are all derived from or
  kept inside the notes; the database holds nothing that cannot be rebuilt.
* **No database migration.** Time statistics read each note's log instead of a new table.

## 4. What was checked
| Check | Result |
|---|---|
| 1604 core tests, 624 Android tests | pass; 197 are new |
| Real strokes through the real service | strokes drawn with real pointer events are grouped, read by a fake recogniser, stored, and re-read only when changed |
| Audio | a recording made against a fake recorder tags the strokes written during it, replay hides the right ones, tap-to-listen finds the right stroke, a failed start or save leaves no half-made track in the note |
| Guards, by breaking them | each rule above was broken on purpose and a test failed - the idle cap, session merge, midnight split, the accent fold, ranking, staleness, stamp changes, mark position, undo exclusion, hidden-stroke drawing and more. Equivalent mutants (an optimisation, a belt-and-braces guard) are noted in the tests. |

## 5. NOT verified, and not built

**Never run on a device, and the three platform pieces cannot run here at all:**
* **ML Kit** is compiled against the library's real API and has never recognised a word. Whether it
  reads *your* handwriting, how well, in Czech and Slovak in particular, and how long a page takes
  are unknown. The thresholds for gathering strokes into lines are reasoned, not tuned on
  real handwriting.
* **`MediaRecorder`** (Opus/Ogg) and **`MediaPlayer`** are the framework's own, driven in the
  documented order; they have not run. Everything around them is tested against fakes.
* The **microphone permission** flow, the **model download** (and its "failed" state when there is
  no network or no Google Play services), and the audio bar's layout over the canvas have never been
  seen.

**Not built:**
* **Converting a selection of handwriting to typed text** (recognition is used for search only).
* **Showing a recognised word over the ink, or searching within a note** (the readings keep the
  strokes behind them so this can come; the UI does not).
* **A stats screen per day drill-down or export**; the screen shows the last 30 days at most.
* **Audio**: one recording at a time, no pause/resume, no editing, no speed control; replay and
  tap-to-listen cover **ink only**, not typed text; while "tap writing to listen" is on, drawing is
  paused.
* **Search does not read a note's PDF text, images or scans** (there is no text there to read).
* Tablet **time zone changes** mid-session are not special-cased beyond the per-day split.

**Cost:** ML Kit adds an 11.9 MB library to the app, and each language is a download of about 20
MB (Google's figure; not measured here).

## 6. A recording as part of the note (after the first device run)

> Replaced by §7: a recording on a page is now handled as a picture is.

*Asked for:* the recording can be **folded**, **added to the note**, **locked in place**, and
**coloured**.

* **Fold.** The floating player folds to a small pill (time and play state) and opens again with a
  tap; on screen only, not kept in the note.
* **Add to note.** The player's **Add to note** puts the recording on the page you are looking at, at
  the top-left of what is visible, and it then lives *on the page*: it moves with the page when you
  pan or zoom (its screen size stays constant, like a control). **Off page** takes it back to the
  floating player; the recording itself stays in the note either way. A recording on a page that is
  deleted is simply off the page, not lost.
* **Fold, placed.** A placed recording folds to a coloured chip (▶ / ❚❚, the time, a 🔒 when locked);
  tapping the chip opens the full player. The fold is kept in the note.
* **Lock in place.** Locked is *the document's*, not the screen's: a locked recording takes no drag
  at all (the gesture is not attached), and the move operation refuses it, so no other pane can shift
  it either. Unlock to move again.
* **Colour.** Six swatches (the sticky-note palette) and a "default" swatch to take a colour back
  off. The colour tints the floating player and the placed one alike.
* **Moving** follows the finger and is written **once**, when the finger lifts.
* **Undo:** adding to the page, moving, locking and colouring are undoable; folding is not (it is
  bookkeeping, like starting a recording).

Stored as fields on the `audioTrack` object (`audioPage`, `transform`, `locked`, `audioColor`,
`audioCollapsed`) - see FORMAT.md. 8 new core tests and 17 Android tests.

**Not done / not verified:** the recording does **not appear in exports** (a PDF or picture of the
page does not show the chip); the layout of the chip over the canvas has never been seen on a
device; and a placed recording scrolls with the page but does not scale with zoom.

## 7. After the second device run

*Reported:* treat a recording as an image - move it, lock it and so on; read handwriting in the
background, with a setting for by-hand only; and searching for handwriting finds nothing (a page
with *Hi* written on it four times, at 800%).

### Why handwriting was never found

**Nothing was ever read.** ML Kit's `RecognitionContext` must be given a pre-context, even an empty
one; without it the builder throws. Every request threw, the indexer took each throw for a scribble
nobody could read, and nothing said so. That was enough on its own. Behind it were five more, each
of which would have hidden some handwriting:

| Cause | Now |
|---|---|
| Recognition was off until found in Settings, and said nothing when its model was missing | On; the search screen says when handwriting cannot be searched, why, and offers the download |
| A note was read only when it was *left*; one in an open tab, never | Read once the pen has rested for 2.5 s |
| Text stored before recognition worked counted as up to date for ever, because the note had not changed | How handwriting was read is stored with the text; when that changes - the model arrives, another language - it is read again |
| Lines written under one another went to the recogniser as one block; it reads **one line** | `StrokeGrouper` gathers strokes into lines, then gives each dot and accent to its line |
| Every stroke of a word claimed to start at the same moment | One clock runs through the line |
| Only the best reading was searched: *Hi* read as *H i* or *Ai* was lost | The other likely readings are searched too, ranked last and never shown as what was written |

A failure is now told apart from an unreadable scribble, reported, and tried again.

### Reading while somebody is writing

Pen feel comes first. The document is held only to list a page or to load sixteen strokes; a page
whose ink has not changed is not loaded at all; the ink of a note on screen comes from what the
editor already has in memory; and before every line the reader waits until the pen has been still.

### A recording is a picture that can be played

A placed recording is a child of its page, so everything the pictures have applies to it: handles,
any size, lock, forward and backward, copy and paste (also between notes), colour, anchoring to text,
undo. When a recording is stopped it lands in the middle of what is on
screen, selected. Its play button works with any tool; the full player appears while it is selected
or in use. Clearing or deleting a page puts its recordings back beside the note, never away with it.
Recordings placed by the version before are moved over when their note is opened.

### Also found

Two refreshes of the library could finish in the wrong order, and the older one put back a list
without the note just made. Only the latest counts now.

**Not verified:** any of it on a device - above all, what ML Kit makes of real writing.
