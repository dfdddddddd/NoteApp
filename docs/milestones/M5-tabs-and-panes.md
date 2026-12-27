# Milestone 5 — Tabs and split panes

**Scope from the spec:** browser-style tabs, split screen, and a session that comes back where you
left it.

**Delivered:** all of it, with tab *dragging* left for later and the keyboard's number chords
deliberately not bound — see [§6](#6-decisions-you-may-want-reversed).

| | |
|---|---|
| Tests | **1 154** at the end of M5; **1 194** now — 994 shared core, 200 Android |
| New shared-core files | 4 (`core/workspace`: the tree, the edits, the limits, the session file) |
| New Android files | 7 (workspace view model, pane tree, split layout, tab strip, tab dragging, the window's toolbar, per-tab editors) |
| Build | `./gradlew :core:jvmTest :androidApp:testDebugUnitTest :androidApp:assembleDebug` |

---

## 1. What you can do now that you could not before

- **Keep several notes open.** A strip of tabs per pane, up to twenty-four of them, labelled with
  the note's title. Opening a note you already have open goes back to it rather than opening a
  second copy.
- **Split the screen.** Beside or below, up to four panes, nested however you like — a horizontal
  split inside a vertical one is the same code as a single split. Drag the divider to reapportion;
  the proportion survives a rotation because it is stored as a fraction rather than a width.
- **See two parts of one note at once.** Splitting *copies* the tab, so page one can be read while
  page ten is written. Both views share one document, so a stroke drawn in either appears in both.
- **Move a tab between panes**, or along its own strip, from the tab's menu.
- **Close a tab and get it back.** Ctrl-Shift-T, ten deep, and it returns to the pane and the
  position it was closed from.
- **Come back to where you were.** The tabs, the panes, the divider positions, which pane had the
  keyboard, and *where in each note you were looking* are all restored on the next launch.
- **Work from the keyboard.** Ctrl-T, Ctrl-W, Ctrl-Shift-T, Ctrl-Tab, Ctrl-PageUp/Down,
  Ctrl-\ to split, Ctrl-Shift-W to close a pane, Ctrl-Alt-arrow to change pane.

## 2. Files

| | |
|---|---|
| The tree | `core/workspace/Workspace.kt` — `Tab`, `Pane.Leaf`, `Pane.Split`, `Workspace`, `ViewAnchor`, and `normalised()` |
| The edits | `core/workspace/WorkspaceEdits.kt` — every structural change, as pure functions |
| The limits | `core/workspace/WorkspacePolicy.kt` — pane count, tab count, divider range, how narrow a pane may be |
| The session | `core/workspace/WorkspaceStore.kt` — `session.json`, atomic rename, explicit flush |
| Keyboard | `core/tools/KeyBindings.kt` — ten new commands, and `isWorkspaceCommand` |
| Repaint | `core/doc/NoteDocument.kt` — `revision`, so a second view of one note knows to look again |
| The screen | `ui/workspace/WorkspaceScreen.kt` — the recursive pane tree and the note picker |
| The divider | `ui/workspace/SplitPaneLayout.kt` — two children, a fraction, and a drag |
| The strip | `ui/workspace/TabStrip.kt` |
| The state | `ui/workspace/WorkspaceViewModel.kt` |
| The editors | `ui/workspace/TabEditors.kt` — one per tab, disposed with its tab |

`ui/AppRoot.kt` shrank to what genuinely sits above the workspace: settings, and an import arriving
from outside the app.

## 3. Decisions worth reviewing

### 3.1 A tree, not a left pane and a right pane

A flat pair models what one screenshot of the feature looks like rather than the feature. The tree
costs a recursive walk and gives nesting, three panes, and - the part that actually earns it - *one*
closing rule that works everywhere: a leaf that loses its last tab is replaced by its sibling,
whatever depth it is at. That rule is four lines in `normalised()` and it is what makes closing a
tab, closing a pane, dragging the last tab out of a pane and deleting a note from the library all
end up correct without any of them knowing about panes.

### 3.2 Every structural rule is a pure function, and the UI holds none of it

A tab strip is the kind of interface that accumulates state: an index here, a "last closed" there,
a boolean for whether the right pane exists. Each one is reasonable and together they are
untestable. `WorkspaceEdits` takes a workspace and returns a workspace, every function ends by
restoring the invariants, and the Android layer owns no structural state at all - which is also why
session restore is one value read from a file rather than a reconstruction.

### 3.3 Splitting moves the tab

It copied it at first, on the reasoning that splitting is for reading two parts of one note, which
is what the editors that have this feature do. A device disagreed, twice: splitting is mostly for
two *different* notes, and a copy leaves you closing a duplicate every time. It moves.

Moving the only tab in a pane leaves that pane showing the library rather than collapsing the split
that was just asked for - see [§9](#9-fixes-after-the-second-device-report) for why that is one rule
rather than a special case. Two views of one note are still reachable deliberately: open the note
again in the other pane, which is what the library's "open beside this one" does.

### 3.4 A tab is a note, so the new-tab button asks which one

A browser's new tab is a blank page. A blank tab here would mean a nullable note id running through
the whole model, every query over it, and every editor keyed by it, to represent a page that exists
for one tap. The button opens a picker instead; an *empty pane* shows the library, which is the same
idea without the nullable.

### 3.5 Refusals are explicit, and the UI asks first

`openNote` past the tab cap, `splitFocused` past the pane cap and a tab dragged onto a strip that
already shows that note all return the workspace unchanged. The alternatives are worse: evicting a
tab the user cannot see, or silently discarding the dragged one along with its scroll position. The
app asks (`canOpenIn`, `canSplit`, `hasRoomForAnotherPane`) so a button is disabled or absent rather
than tapped and ignored - and says so when a keystroke hits the cap.

### 3.6 A pane too small has no split to offer

A pane holds a page of paper and a tab strip, so below some size it stops being a view of a note.
`WorkspacePolicy.splitFits` refuses there rather than producing two unusable columns, and that one
refusal is shared code, so the menu's enabled state, the drop zones and the keyboard shortcut cannot
disagree about it.

The question it asks is about *that pane*, and the number is 180 dp - about half a phone in
portrait. Both of those were corrected after a device report; §10 has the reasoning.

### 3.7 The session is written on structural edits, and panning is not one

A pan changes a tab's view anchor, and a pan is continuous: a store that wrote on every change would
write a file per frame. `set` is memory only, `flush` writes if anything changed, structural edits
flush immediately because the user would notice losing one, and the view anchors ride along on the
next flush or when the app stops. Nothing is at risk either way - the worst case is reopening the
tab you had rather than the tab you had scrolled.

The anchor is a canvas-space centre and a zoom rather than a viewport, because a viewport carries a
pixel offset, which means "the top left of a window of this exact size". Restoring that into a
rotated phone or a resized pane would put the note somewhere else.

### 3.8 One editor per tab, with a disposal point

`viewModel(key = tabId)` would hand out an editor per tab happily and tie every one of them to the
activity's store, with no way to clear one - so a closed tab would hold its note open for the life
of the process. `TabEditors` gives each tab a `ViewModelStore`, and `clear()` runs `onCleared`,
which is what releases the note and writes its snapshot. Background tabs keep their editor up to a
limit of four, because re-opening a large note is the slowest thing the app does and flicking
between two tabs should not do it.

Trimming happens after the frame rather than on creation: editors are created pane by pane during
composition, before this class can know which tabs the frame will show, so trimming then could
dispose the editor the next pane is about to draw with.

## 4. What the tests found

**A second pane on the same note did not repaint.** Both panes share one document, so the stroke
*was* there - but a pane's page list, stroke count and canvas extent are derived state, computed
when that pane edits something, and nothing told the other one to look. `NoteDocument` now carries
a `revision` as a `StateFlow`: an editor refreshes when it changes, and skips when it caused the
change itself, because by the time the collector is dispatched its own refresh has already recorded
that revision. That keeps the cost off the pen path entirely.

It also has to be read *inside the canvas's draw block*. A stroke drawn in the other pane leaves
the page list and the layout identical, so nothing the draw lambda captures would change and the
memoised lambda would never be invalidated - which is exactly the fault milestone 4 found with the
text layer, reached by a different route.

**A full-width drag of the divider crashed the app.** A Compose weight of zero throws, and
dragging the divider to the end of its container reaches zero. The workspace clamps a divider to a
fifth of the pane, far short of that - so the layout was correct only because of a clamp two layers
away, and any path that set a fraction without going through the model would have taken the app
down. `SplitPaneLayout` now refuses zero itself, which is not a policy: how small a pane may
actually be is still the model's decision. Found by extracting the divider into its own composable
so that its one piece of arithmetic could be tested, which was worth doing for that alone.

**The divider's gain, and a test that would have passed while it lagged.** The divider is not
stateful: it reports `fraction + delta / extent` and the model stores the result, so a drag
accumulates only because each report comes back as the next composition's fraction. The first
version of the test did not feed it back, so it measured one pointer event rather than a gesture -
and would have passed with the divider moving at a fraction of the finger's speed.

**Reopening a closed tab into a pane that no longer exists.** The remembered index belonged to a
pane that has gone, so honouring it drops the tab at an arbitrary position in whichever strip takes
it. It now goes to the end there, and keeps its index only when its own pane is still open.

**Four of my own test expectations were wrong before the code was**, all in the same way: I wrote
the test from what I thought the model did rather than from the rule. Splitting a pane whose tab is
then closed collapses the split, so a test that then asked the pane for its "single tab" was asking
a pane that no longer existed; reopening a tab whose note is already open in the target pane
focuses it rather than adding a duplicate, which is the invariant doing its job.

## 5. Verification

| Property | Test |
|---|---|
| A new tab lands after the active one, as a browser does | `WorkspaceTest` |
| Opening a note already open in the pane activates its tab | `WorkspaceTest` |
| Closing a tab activates the one to its right, and falls back left at the end | `WorkspaceTest` |
| A pane that loses its last tab is replaced by its sibling, at any depth | `WorkspaceTest` |
| The focus follows the sibling rather than jumping to the first pane | `WorkspaceTest` |
| Splitting leaves the original tab in place and carries the view across | `WorkspaceTest` |
| The same note is allowed in two panes and not twice in one strip | `WorkspaceTest` |
| A tab dragged onto a pane that already shows that note is refused | `WorkspaceTest` |
| A divider cannot be dragged far enough to hide a pane | `WorkspaceTest` |
| A closed tab comes back where it was, and the list is bounded | `WorkspaceTest` |
| A workspace that disagrees with itself is repaired rather than rejected | `WorkspaceTest` |
| Tabs for notes that no longer exist are dropped | `WorkspaceTest`, `WorkspaceStoreTest` |
| A session comes back with its tabs, panes, focus and views | `WorkspaceStoreTest` |
| An unreadable or newer session file does not stop the app starting | `WorkspaceStoreTest` |
| A pan does not write the session; a flush does | `WorkspaceStoreTest`, `WorkspaceViewModelTest` |
| The browser's chords mean what a browser means, and work while typing | `KeyBindingsTest` |
| Workspace commands are marked as such, and never also text commands | `KeyBindingsTest` |
| A committed transaction bumps the document revision; an empty one does not | `NoteDocumentTest` |
| A tab is labelled from the library index, and relabelled on restore | `WorkspaceViewModelTest` |
| A window too narrow refuses to split, and one unmeasured refuses too | `WorkspaceViewModelTest` |
| An empty pane has nothing to split but still has room beside it | `WorkspaceViewModelTest` |
| Trashing a note closes its tabs | `WorkspaceViewModelTest` |
| An editor is cleared when its tab closes, and kept while it is in the background | `TabEditorsTest` |
| A visible tab keeps its editor whatever the limit says | `TabEditorsTest` |
| The strip lists its tabs, labels an untitled note, and reports the right tap | `TabStripTest` |
| Each pane gets its share of the width, or of the height | `SplitPaneLayoutTest` |
| Dragging the divider right widens the first pane, and left narrows it | `SplitPaneLayoutTest` |
| A drag past the end stops at the edge rather than throwing | `SplitPaneLayoutTest` |

### What the test infrastructure can now do

`WorkspaceViewModelTest` is the first view model in this project built **without Koin**: an
in-memory SQLite index, Okio's fake filesystem, and the IO dispatcher as a constructor parameter so
a test knows when the work has finished. That is the piece milestone 4 recorded as missing, and it
is what makes the Android half of this milestone testable at all.

## 6. Decisions you may want reversed

1. **Ctrl-1 to Ctrl-9 do not switch tabs.** Those keys were already the heading styles and the zoom
   commands, which a note app reaches for far more often. Making them mean one thing while typing
   and another on the canvas would be worse than not binding them. `activateTabAt` exists, so a
   remap can have them later.
2. **Ctrl-T is the new tab; inserting a table moved to Ctrl-Alt-T.** The browser's chord is what a
   user will try first after being told these are browser-style tabs. Say so if you would rather
   keep Ctrl-T for tables.
3. **Four panes and twenty-four tabs per pane.** Both are one number in `WorkspacePolicy`.
4. **The strip is always there once a note is open.** 44 dp, even with one tab, because it is how
   the new-tab and split buttons are reachable. The alternative is hiding it until there are two
   tabs and putting those actions in the editor's overflow menu.
5. **An empty pane shows the whole library**, including its search and its folders. It is the most
   useful thing a pane with no note could show; it is also a second full screen's worth of UI in
   half a window.

## 7. Suggested review order

1. `core/workspace/Workspace.kt` — the tree and `normalised()`, which is where the rules live.
2. `core/workspace/WorkspaceEdits.kt` with `WorkspaceTest` — whether the behaviours match what you
   would expect from a browser.
3. [§3.3](#33-splitting-copies-the-tab) and [§4](#4-what-the-tests-found) — two views of one note,
   and what it took to make the second one repaint.
4. `ui/workspace/TabEditors.kt` — one editor per tab, and why disposal matters more than memory.
5. [§6](#6-decisions-you-may-want-reversed) — the four defaults most likely to be wrong for you.

---

## 8. Fixes after the first device report

Four things, reported together. The first made tabs unusable.

### The canvas went blank on a tab switch

With two tabs open, switching from one to the other showed no canvas, and nothing could be drawn.
Both halves of that are one symptom: with no viewport there is no transform, so
`drawCanvas` returns before drawing anything and the input handler drops every pointer event.

A first viewport is computed in `onSized`, from Compose's `onSizeChanged` - which fires when the
size *changes*. A pane's canvas does not change size when its tab does. Opening a note calls
`reset()`, which left the view with no transform, and then nothing ever told it the size again.
Before tabs this was unreachable: a different note meant a different screen and therefore a first
layout pass.

Two changes, because the second is the one that generalises:

* `reconcile` - which already ran on every layout change, and which a note's layout always reaches
  after a reset - now *establishes* a viewport when there is none and a size is known, instead of
  returning early. `CanvasViewportStateTest` pins it, and fails against the old version.
* Each tab's content is wrapped in `key(tab.id)`, so a tab gets its own composition state: its own
  viewport, its own open sheets, its own focus. Without it the editor for tab B inherits whatever
  tab A had remembered at that slot, which is a class of bug rather than one bug. The blank canvas
  was its first instance; the next would have been a sheet opened for the wrong note.

### One toolbar for the window, not one per pane

With two panes open there were two pen toolbars, each half a window wide: a row of pens, colours,
an eraser, a lasso, a ruler and undo squeezed into a column of paper. The toolbar is now the
window's, whole, however many panes are open, and acts on whichever pane has the keyboard
(`ui/note/tools/EditorToolbar.kt`). Each pane keeps its own *title* bar, which is per-note by
nature - it carries that note's name, its page count and its own menu.

Moving it meant moving the three sheets it opens with it, which is where they belonged anyway: a
pen's settings are settings of the pen. The one that stayed behind is the colour picker for
*recolouring a selection*, which is a different action and belongs with the selection bar that
offers it. "Clear this page" needed one new thing - the editor now reports which page the view is
on (`UiState.currentPageId`), because the toolbar is no longer inside the pane that knows.

### Back goes to the library and leaves the tabs alone

The back arrow should not close the tab but go to the main screen, and a note opened there should be
added to the tab bar.

A pane can now show the library *with its tabs still open*: `Pane.Leaf.activeTabId` being null
means the library rather than "no tabs". Back - the arrow and the system gesture - puts the focused
pane there and closes nothing; one tap on a tab goes back to it; a note opened from the library
joins the end of the strip. Nothing closes a tab but the tab's own close button.

That also tidied a repair: a stored active tab whose note has been deleted now shows the library
rather than some other tab nobody chose.

### Tabs can be dragged

Long-press a tab and it follows your finger: along the strip to reorder it, onto another pane to
move it there. The strip stops scrolling while a tab is in the air, because the two gestures are
the same gesture.

The arithmetic is in `TabDragState`/`TabDragMath` as functions of numbers, and tested: which index
a tab takes is "how many middles has it passed", a wobble under twelve pixels writes nothing, and
the dragged tab's *own* position is frozen while it is in the air - its offset is a layout change,
so it is reported again every frame, and taking those reports would count the drag twice and make
the tab run away from the finger at double speed. `PaneBoundsRegistry` answers which pane a drop
landed on; a drop on the divider belongs to neither and is not a move.

The menu entries for moving and reordering stay, because a drag is not reachable from a keyboard
or a screen reader.

### And splitting copied the tab, which the next report overturned

Confirmed rather than changed at this point - and reversed in
[§9](#9-fixes-after-the-second-device-report) a report later, which is worth leaving visible: the
reasoning for copying was sound and the usage was the other way round.

---

## 9. Fixes after the second device report

### Splitting moves the tab now

Splitting should move the tab, not copy it. Reversed from [§3.3](#33-splitting-moves-the-tab), and
the reasoning for copying was sound - it was the usage that was the other way round: splitting is
mostly for two different notes, and a copy leaves a duplicate to close every time.

The interesting part is what moving a pane's *only* tab should do, because the source pane is then
empty and the old rules collapsed any split with an empty half - so the gesture would have undone
itself. It leaves the pane showing the library instead, and that is not a special case: an empty
pane is already a state the model allows, because the back arrow put one there two reports ago.

So the collapsing rule moved. `normalised` - the invariants, applied on every edit and every load -
no longer prunes empty panes; the edits that *empty* one do (`prunedIfEmpty`, naming the pane they
emptied). The distinction has to be that sharp, because otherwise closing a tab in one pane would
silently remove an empty pane somewhere else. What `normalised` still collapses is a split with
*both* halves empty, which no gesture produces and only a stale file can hold.

### A tab can be dragged to an edge to split

Grab a tab and drop it against the left, right, top or bottom of any pane, and it becomes a pane of
its own on that side. Three tenths of each side is its edge band; a corner belongs to whichever band
it is *deeper* into, measured as a fraction of the band rather than in pixels - otherwise a drop
near the top left corner of a wide pane would always read as "left", because the pane is wide.

While the tab is held there, the half of the pane it would take is washed over in the accent colour.
That is the whole of what makes the gesture discoverable, and it is the one piece of this that is
pure guesswork without a screen.

A drop that lands on nothing - the divider, or off the window - falls back to reordering where the
tab lies, so a missed gesture cannot lose a tab.

### Tapping the divider flips the panes

The divider is the only thing on screen that belongs to *both* panes, so a gesture about their
arrangement belongs there, and a tap is free because its other gesture is a drag. The fraction is
mirrored as well as the children exchanged, so each pane keeps the size it had and simply changes
side; swapping the children alone would move the content *and* resize both panes at once.

### What the tests found

**The drag was invisible.** All three fields of the drag state - which tab, how far, where the
pointer is - are read while *drawing*: the chip's offset follows the finger and the window shades
the half of a pane the tab would land in. They were plain properties, which is perfectly correct and
perfectly invisible: the drop would have done the right thing while nothing moved on screen, because
nothing had subscribed to them. They are snapshot state now, and `TabStripTest` has the cheapest
thing that fails if that is ever undone.

**Ten tests encoded the old copy behaviour**, which is what updating them was for - but four of
them were using `splitFocused` merely as a convenient way to *get two populated panes*, and with
moving they no longer did. They now say what they mean (`twoPanes()`, `twoViewsOfOneNote()`), which
is how they should have read in the first place.

## 10. Splitting a pane that is already a half

A third device report: *split the window into a top and a bottom half, then try to split the bottom
half into two side by side, and the app says there is not enough room.*

It was right to say so, by its own rule, and the rule was wrong in two ways.

### 10.1 The question was about the window

`splitFits(availableDp, currentPanesOnAxis)` asked whether the *window* could hold
`currentPanesOnAxis + 1` panes of the minimum along the split's axis. That is the right question
only while every pane is a full-height column of the window. The moment there is a horizontal split,
it is not: the bottom half is **as wide as the whole window** and half as tall, so splitting it
sideways needs two minimum widths *of that pane*, not three of the window.

Worse, `currentPanesOnAxis` was the whole leaf count, deliberately over-estimating "because
over-estimating is the safe direction". It is not a safe direction when it makes a correct gesture
impossible: with a 320 dp minimum, a third pane needed 960 dp of window and a fourth needed 1 280 dp
*on the axis being split*, so a 2x2 was unreachable on every device the app runs on, and the third
pane only appeared on a large tablet in landscape.

The fix is to ask the pane. `splitFits(paneExtentDp)` is `paneExtentDp >= minPaneDp * 2`, and a
pane's measured size already has every ancestor split accounted for in it, which is why nothing
counts panes any more. The measurement comes from the one place that has it: `LeafPane` already
reported its bounds in window coordinates for the tab drag, and now also reports its size in dp
(`WorkspaceViewModel.setPaneExtent`, forgotten on dispose so a reused id cannot inherit a size).
Before a pane's first layout pass there is an even share of the window to fall back on, which is
exact for one pane and for a uniform split; an unmeasured window still refuses everything rather
than guessing.

### 10.2 The minimum was a phone, not a pane

320 dp was justified as "the narrowest phone Android ships", which sounds defensible until you
notice what it means: a phone is exactly as wide as the minimum, so a side-by-side split was
impossible on the very device this app is built for, and a quarter of a tablet (320 dp) could not be
halved either. The constant was describing a *window* while being used to size a *pane*.

It is 180 dp now - about half a phone in portrait, and still wide enough for a column of a page at a
readable zoom. What that allows: two columns on a phone, a 2x2 on a tablet, quarters from halves in
either direction. What it still refuses: halving a 320 dp quarter into two 160 dp slivers.

### 10.3 Saying which thing was too small

"Not enough room to split" was true and useless - window, pane, pane count or tab count, the user
had to guess. It now names what refused: *this pane is too narrow to split*, *this pane is too short
to split*, or *4 panes is the limit*, which also says what to do about it (split the other way, or
close a pane).

### 10.4 What is covered

Core: `splitFits` at and either side of the boundary, and `canSplit(paneId)` asked of a pane that is
not the focused one, including one showing the library and one that does not exist. Android: a
full-width half split into two columns (the reported bug, as the report describes it), a measured
quarter refusing what the window would have allowed, a forgotten pane falling back to the window,
nothing assumed before the first layout, and both refusal messages.

## 11. Fullscreen is the window's, so the activity owns it

A fourth device report: the app is fullscreen while a note is open, and then the library and the
settings screen put the status and navigation bars back.

That was exactly what the code said. The effect that hid the bars lived in the note editor and
restored them on dispose, so every trip back to the library undid it - and two panes made the
ownership question unanswerable, which is why it had grown a `mayHideSystemBars` parameter passed
`focused`: whichever editor had the keyboard drove the window, and the one that lost it put the
bars back on the way out.

The window belongs to the activity, so the decision does too. `ui/system/FullscreenEffect` applies
it once in `MainActivity`, above the theme and above everything the app draws, and no screen below
knows the window exists any more. The editor's effect and its parameter are gone with it.

Two details that make it safe to apply everywhere rather than only while writing:
`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` means a swipe from either edge brings the bars back over
the content for a few seconds, so the clock and the back gesture are one swipe from any screen; and
it is re-applied on `ON_RESUME`, because returning from another app or leaving split-screen can
leave the system showing the bars again and nothing else would re-run the effect.

The preference is `AppSettings.fullscreen` now rather than `fullscreenEditor`, and keeps its stored
key (`@SerialName`) so that turning it off survives the rename - a preference that quietly resets
itself on an update is indistinguishable from a bug. `SettingsStoreTest` holds that key in place
from both directions.
