# Milestone 4 — typed text

> Flowing rich text, text boxes, tables, keyboard shortcuts, mouse and trackpad support.

**936 tests pass** — 848 in the shared core, 88 driving real pointer events, real
`InputConnection` calls and a real font through the Android layer on the JVM. The APK builds.

---

## 1. The shape of it

Everything except turning glyphs into pixels is in the shared core.

| In the core | On Android |
|---|---|
| the rich-text model and style runs | measuring glyphs (`android.graphics.Paint`) |
| line breaking, alignment, justification, lists | drawing them |
| the cursor, word and line navigation | the soft keyboard's `InputConnection` |
| the editing session and undo coalescing | the formatting bar |
| tables: geometry, spans, cell navigation | the layout cache's lifetime |
| the keyboard table and the mouse rules | translating a key event into a key name |

That split put roughly 2 500 lines of this milestone under the JVM test suite. It is the same
judgement as milestone 2's ink data path and milestone 3's canvas geometry, and for the same
reason: the parts that are wrong in ways nobody notices until they matter are *decisions*, and a
decision with its inputs named is a test.

## 2. The one new seam

The core cannot measure text. It has no fonts, no rasteriser and — deliberately — no
`expect`/`actual` declarations. So `GlyphMetrics` joins the clock, the filesystem, the DEFLATE
codec and the SQL driver as something the platform hands in:

```kotlin
interface GlyphMetrics {
    fun advances(text: String, from: Int, to: Int, style: MetricsKey, into: FloatArray)
    fun lineMetrics(style: MetricsKey): LineMetrics
}
```

Three things about it earn their keep.

**It fills an array rather than returning a width.** Measuring a 2 000-character paragraph one
character at a time across a platform boundary is two thousand calls instead of one, and layout
happens on every reflow.

**One advance per UTF-16 code unit, with zero for a trailing surrogate and a combining mark.** That
makes a prefix sum over any range the correct width of that range, which is what turns caret
positioning from a re-measure into a lookup.

**`MetricsKey` is only the part that changes a glyph's width** — family, size, bold, italic. Colour,
underline and links change what is drawn, not how wide it is, so two runs differing only in colour
share one cache entry. On a page of multi-coloured text that is a handful of entries rather than
hundreds.

`FixedGlyphMetrics` is the deterministic implementation: every glyph the same fraction of the point
size. Tests use it, so a test can assert that a line holds precisely eleven characters rather than
something vague about a real font. It is also the production fallback, so a platform that has not
implemented the seam still paginates.

## 3. Why text is stored a paragraph at a time

The operation log has exactly two operations — create an object, set a field — and neither is a
character-level edit. A text body held in one field would therefore be rewritten in full on every
keystroke: a forty-page chapter would put 80 kB in the journal per letter typed.

So a paragraph is an object. A keystroke rewrites one paragraph's `text` field and nothing else;
splitting one is a create plus a fractional index; deleting one is a tombstone. The three
structural fields the reducer already interprets — `parent`, `order`, `deleted` — do all of the
work, and the reducer is untouched by this milestone.

```
page → textBlock → paragraph*          flowing body
page → textBox   → paragraph*          floating box
page → table → tableCell → paragraph*  tables
```

A test asserts the consequence directly: typing into the last of twenty paragraphs writes **one
operation, to one object**.

### What this costs, and when the bill arrives

Two people typing in the **same paragraph** at the same time resolve last-writer-wins over the
whole paragraph rather than merging letter by letter. That is a real limit and it is not fixable by
anything above the format: genuine concurrent text editing needs a sequence CRDT (RGA, or Yjs-style
YATA), which changes what a text object *is*.

For one person across several devices — which is what milestone 9's sync actually needs —
paragraph granularity converges correctly, because two devices editing different paragraphs are
editing different objects. Milestone 13 is where the bill falls, and **this is the thing to argue
with me about now rather than then.**

## 4. Flowing across pages: linked frames

A paged note's body overflows onto the next page. The obvious implementation — move the paragraph
that no longer fits to the next page's block — is the wrong one: it turns a keystroke into a
reparenting operation, and a paragraph typed near a page break would bounce between two parents as
it grew.

Instead the chain's **head owns every paragraph** and each continuation frame renders a later slice
of the same list, linked by a `continuesFrom` reference. Typing is one field write however near a
page boundary it happens. This is how page-layout software has always done it.

A frame usually begins mid-paragraph. Rather than teaching the layout engine to start at an offset,
the first paragraph of a continuation is *sliced* at that offset and the shift recorded on the
frame, which is the operation `RichParagraph.substring` already provides. `FlowFrame.toDocument`
and `fromDocument` are the only places that shift is applied, which is what stops a caret on page
three being recorded as a caret on page one.

A continued paragraph drops its space-before and its list marker, because both already appeared on
the page it started on.

**Overflow past the last page is reported, not handled.** `textOverflows` is in the UI state and
nothing adds a page behind the user's back. A note that grows itself while you type is worse than
one that says it needs another page.

## 5. The guarantees the rest of the app leans on

The layout engine promises three things, each asserted:

* **Every paragraph produces at least one line**, including an empty one. A blank line is a real
  thing in a document and the caret has to have somewhere to sit.
* **A bounded frame places at least one line** even when that line is taller than the frame. Without
  it, a chain of continuation frames loops forever on a page too short for its own first line.
* **Line ranges tile the paragraph**: the first starts at 0, each starts where the previous ended,
  the last ends at the length. Caret arithmetic depends on there being no gaps.

## 6. Typing bursts, and why durability is unaffected

Every keystroke is its own transaction. The journal is flushed per transaction, so a crash loses at
most the letter in flight — that is milestone 1's promise and this milestone does not weaken it.

But one undo per letter would make undo useless for text. So `RecordedTransaction` gained a
`coalesceKey`, and `UndoManager` folds consecutive transactions that share one into a single undo
step. Coalescing changes **only how far one press of undo goes back.**

Where a burst ends is the *caller's* decision, not the undo stack's, which keeps the clock out of
the undo stack. `TextEditor` ends one on a pause longer than 1.5 s, a caret move, a selection, a
style change, a paragraph split, or any edit that is not a plain insertion.

Typing over a selection, pasting over one and pressing Return over one are each a **single**
transaction, so each takes one press of undo to get back. They share one newline-aware insert
primitive rather than being a delete followed by an insert.

## 7. The keyboard as a table

Shortcuts are wrong in ways nobody notices until they matter: Ctrl-B typing a letter B into the
document, Tab indenting instead of moving to the next table cell, a bare P selecting the pen while
the user is typing the word "page".

So keys are **named** rather than numbered (`KeyName.P`, not `0x29`), commands are named by
**intent** rather than by key (`KeyCommand.BOLD`), and the mapping between them is a table in shared
code. Each platform's translation is one `when` with no logic in it; a desktop target writes one and
inherits every shortcut. Naming commands by intent is also what will make remapping possible without
touching a call site.

Two properties are asserted over the **whole table** rather than per binding:

1. **No two shortcuts collide within a context.** The property a hand-written table loses first.
2. **Nothing that would type a character is also a command.** The rule the table exists to protect.

Context decides what a bare key means: on the canvas P, E, L, T, H and R pick tools; in a text
frame they type letters. A modifier makes a chord context-independent, so Ctrl-C copies wherever
the focus is and Ctrl-= zooms whether or not the caret is in a paragraph. Tab belongs to the
innermost thing that wants it — next cell in a table, indent in text, unbound on the canvas.

The help sheet is **derived from the table** rather than written beside it, because a list that can
drift from the bindings teaches the wrong thing.

## 8. A mouse is not a one-finger touch

The spec asks for mouse and trackpad support, and the tempting shortcut is to treat a mouse as a
finger. That is wrong in four specific ways, and each is a rule:

* **No palm to reject and no pinch to confuse a drag with**, so a mouse drag always does the active
  tool's job rather than being second-guessed.
* **A right button**, which always means a context menu. A menu that sometimes drew a line instead
  would be unusable.
* **A wheel**, which scrolls; Ctrl zooms, Shift scrolls sideways. The other way round means a user
  reading a long note zooms it by accident on every flick.
* **Hovering**, so the cursor can say what a click will do before it happens — an I-beam over text,
  a resize cursor over a column border, a rotate cursor over a handle. There is nowhere to put that
  on a touch screen.

Wheel zoom is multiplicative: two equal flicks change the scale by the same *ratio*, not the same
number of percentage points, so zooming out does not get slower and slower while zooming in runs
away. A single large trackpad delta is capped, or one flick would reach the zoom limit.

## 9. The soft keyboard on a canvas

Android's input method framework talks to a `View`: `onCreateInputConnection` is a view method,
`showSoftInput` takes a view, `updateSelection` takes a view. The text here is drawn on a canvas,
which in the Compose path is not a view. So the keyboard is given a **view of zero size** in the
tree to talk to, which forwards everything to the shared editor. That is a well-worn trick rather
than a clever one, and it is why both canvas surfaces get the keyboard from one piece of code.

**Composing text goes into the document as ordinary characters.** The alternative — holding it aside
until the keyboard commits — means the layout cannot show it, a crash mid-word loses it, and the
editor's idea of the composing region can drift from the keyboard's, which is the mechanism behind
"autocorrect ate my sentence". The cost is that an abandoned composition is a real edit for undo to
unwind, which is the right trade.

The connection sees one flat string with newlines between paragraphs; `flatOffsetOf` and
`positionOf` are the mapping, and a test walks every position of a three-paragraph frame to check
they are inverses.

## 10. What the tests found

**A palm could put the caret somewhere and raise the keyboard.** The text branch runs before
`InputRouter.decide`, which is where palm rejection lives, so the rule had to be restated there. A
palm that raises a keyboard is worse than a stray mark.

**No compound property could ever be set back to its default value** — a bug reachable since
milestone 1, found while adding tables. Compound fields are written by *merging* over what is
stored, which is what keeps a newer build's unknown properties alive; but the JSON writer omitted
properties equal to their default, and an absent key means "leave it alone" to a merge. So a page
background changed from lined back to blank stayed lined, and a graph paper's major-line interval
changed from four back to five stayed four. The update side of a merge now writes every property it
knows about, which fixes it without losing the unknown ones. Four regression tests, one of which
holds the merge's actual purpose in place.

**Turning formatting off left litter in the file.** `bold = false` on body text is a run that then
stops following the body style. Off now means *no override at all*, except inside a heading, where
the role is already bold and an explicit `false` is the only way to say "not this word".

**The toolbar's `isBold` read the overrides rather than the resolved style**, so the Bold button
showed as off while the caret sat in a heading — which is bold, by its role, with no override
anywhere.

**A run of spaces offered a break opportunity between each pair of them**, so a line could wrap in
the middle of a gap. UAX #14's rule LB7 says never break before a space.

**Double-clicking the apostrophe in "don't" selected only the apostrophe.** One character cannot
tell an interior apostrophe from a trailing one; every entry point now classifies its starting
character through a rule that looks at both sides.

**Robolectric's default `Paint` reports every glyph as zero wide and every font metric as zero.**
Four tests failed for that one reason. `@GraphicsMode(NATIVE)` gives real Skia measurement and
works offline, which makes the metrics seam, the layout and the hit-testing testable here rather
than only on a device. It also means milestone 3's claim that this layer "cannot see anything about
appearance" is weaker than I stated: rendering could be tested this way too.

## 11. Decisions you may want to reverse

1. **Paragraph granularity, not a CRDT.** §3. The one with a long tail.
2. **Flowing means linked frames per page**, not one note-wide body paginated across pages. §4. The
   other reading is more Word-like but makes page-local ink drift relative to the text it annotates.
3. **Overflow is reported, not absorbed.** §4. The app will not add pages for you.
4. **A stylus inside a text frame draws rather than moving the caret**, unless the text tool is
   chosen. Writing on top of your own typing is a real thing to want, and handwriting-to-text is
   milestone 8.
5. **The formatting bar replaces the drawing bar** rather than joining it. Two toolbars take a third
   of a phone's screen.
6. **Tab in the last cell of a table adds a row.** Without it, extending a table means reaching for
   a menu mid-typing.
7. **Tab into a cell selects its contents**, as a spreadsheet does, so typing replaces.
8. **Merging cells keeps the text of every cell it swallows**, appended as extra paragraphs. A merge
   that silently discarded typing would be a data loss nobody asked for.
9. **Unstyled text follows the paper into dark mode; coloured text does not.** Ink is left alone
   either way. Black body text on inverted paper is unreadable and was never a deliberate choice;
   a red annotation was.
10. **Bold, italic, underline and strikethrough are letterforms, not icons.** It is what a word
    processor uses, it needs no legend, and it keeps the app off the extended Material icon set — a
    megabyte of vectors for nine buttons.

## 12. Scoped out, and said plainly

**No bidirectional text and no complex-script shaping.** Arabic, Hebrew and Thaana lay out left to
right, which is *wrong* rather than merely plain. Thai, Lao and Khmer need a dictionary to break
lines at all and will wrap only at punctuation. Indic scripts will break between code points that
should stay together. Latin, Greek, Cyrillic and CJK are correct. Half-implemented bidi is worse
than none: it looks as though it works until a document matters.

**No ligatures or kerning pairs.** `getTextWidths` reports per-code-unit advances without shaping.
Costs a little typographic quality in Latin text and nothing in correctness.

**A table does not split across a page break.** It is placed on one page and stays there.

**No find and replace.** Search arrives with milestone 8, where it joins handwriting recognition.

**No footnotes, columns, or styles panel.** Not in the spec for this milestone.

**No spell check.** The platform's keyboard provides its own; a document-wide checker is a
milestone 10 concern.

## 13. What has not been verified

Nothing about appearance or feel. Specifically:

* Whether typing latency is acceptable. Every keystroke is a journal flush, which is correct and
  which has never been measured on a device.
* Whether a real keyboard's sequence of `InputConnection` calls matches what the bridge expects.
  Gesture typing is undocumented and every vendor's IME differs.
* Whether the formatting bar is usable one-handed on a phone.
* Whether a table is editable with a finger at a sensible zoom.
* Whether the caret is easy to place precisely with a pen.

The known-issues list carries all of this.

---

## Fixes after the first device report

### Typing did not work at all

The whole text layer was unreachable on a device: Samsung's keyboard never appeared, and a
connected hardware keyboard produced a letter or two and then nothing. None of it was in the text
engine, the editing session or the `InputConnection` accounting - all of which the tests cover and
all of which were fine. It was four faults in the forty lines that connect them to Android, and
each one alone is enough to produce exactly what was reported.

**The host view had no size.** The view that owns the keyboard's connection was zero by zero,
which is the obvious way to make an invisible view. From target SDK 28 onwards `View.canTakeFocus`
requires a size, and the input method framework asks only the *focused* view for an
`InputConnection` - so there was never anything for the keyboard to attach to. It measures itself
to one pixel now, and deliberately ignores what the parent offers: a plain `View` under
`AndroidView` takes the parent's offer, which here is the entire canvas, and that is the opposite
mistake rather than a safe default.

**It claimed to be a text editor with nothing to type into.** `onCheckIsTextEditor` returned true
whenever a bridge existed, so the framework could bind to it at startup - taking an `EditorInfo`
that described nothing - and `restartInput` was never called afterwards, so the keyboard kept that
dead state for the life of the screen. It is gated on a frame actually being edited now, and
`show()` restarts the input so the framework comes back for a fresh description.

**The request was implicit.** `showSoftInput` was called with `SHOW_IMPLICIT`, which the system is
free to decline, and declines when a hardware keyboard is attached. Having chosen the text tool
and tapped the paper, the user has made an explicit request, so it is sent as one.

**Hardware keys had two owners and no handover.** The composition claimed them through
`onPreviewKeyEvent`; the host view handled none. Only one of the two can hold focus, so whether a
key typed or vanished depended on which of them had it - a letter or two, sometimes, which is
exactly the report. Focus is now handed over explicitly in both directions, the host view forwards
whatever the IME did not swallow into the same table-driven handler, and starting a canvas gesture
takes focus back so the tool shortcuts work again afterwards.

There is a lesson in the shape of this. Milestone 4 put every *decision* into shared code and
tested it thoroughly, which was right - but it left the platform wiring as the one untested piece
and then described it as "the riskiest part" and moved on. Saying a thing is risky is not the same
as covering it. `TextInputHostTest` now covers what can be covered here: the size, the editor
gating, the `EditorInfo`'s selection, key forwarding, and that asking for the keyboard takes focus
first. What remains uncoverable is the framework itself, so `show()` reports whether its request
was accepted and the editor says so when it was not - a silent keyboard is the hardest possible
bug report, and this one did not have to be silent.

### Infinite scroll could be drawn in from the wrong side

The clip added for milestone 3 left *both* ends of the growth axis open, so ink could go above the
top of a downward scroll or left of the start of a sideways one. The paper grows away from its
origin and never behind it, so only the far edge should be open - the far one because the paper
extends past the lowest stroke only once that stroke is committed, and clipping there would cut the
line off under the pen.

The test that was meant to cover this asserted that the axis was open without saying at which end,
which is how it passed while being wrong. It now names the edge for each direction.

### Typed text was invisible until something else recomposed

With the keyboard reaching the canvas, the next report was that typing worked but the letters only
appeared when a toolbar button was toggled - either direction, which is what gives the mechanism
away.

Nothing was wrong with the typing, the document, the layout or the painter. The canvas had no way
of hearing that the text had changed. `NoteTextController` is deliberately not observable, because
a keystroke must reach the document without a trip through recomposition - the same reason pointer
samples do not go through it. The ink layer pays for that with an invalidation counter which the
surface bumps from the pointer handler. A text edit does not come through the pointer handler, so
it bumped nothing; and since every argument the two surfaces take was unchanged on a keystroke,
Compose skipped both of them. Toggling any toolbar button changes `settings` or `ruler`, which
*are* arguments, so it recomposed them and every letter typed since appeared at once.

`textRevision` is now threaded from the view model's state through `NoteCanvas` into both
surfaces, and the front-buffered one commits its scene when it changes, because a preserved buffer
cannot express a change to what is already in it.

Worth naming the pattern: this is the second report in a row whose cause was in the forty lines
between the tested core and Android, and the second that no test here could see. The core has 854
tests and the Android layer has 101, and none of them compose anything. The missing piece of
infrastructure is Compose UI testing under Robolectric - which would have caught both of these -
and it is the next thing worth building before the layer grows further.

### Correction: how the invisible text actually failed

The entry above said Compose skipped both canvas surfaces on a keystroke. Compose UI tests written
immediately afterwards show that it does not: the canvas composes again whenever its parent does,
and the parent recomposes on every keystroke. Composition was never what stopped.

What stopped is the *drawing*. `Canvas { ... }` is a draw lambda hung on the modifier chain, and
Compose memoises a lambda whose captures have not changed, which leaves the draw node untouched.
The surfaces recomposed, captured nothing new, and drew nothing. A toolbar toggle changed
`settings` or `ruler` - both captured by that lambda - so it was rebuilt and every letter typed
since appeared at once.

So the load-bearing part of the fix is that `textRevision` is read **inside** the draw block, which
makes it a capture; the parameter is only how it gets there. That read was written as
belt-and-braces and is the part that works. Worth remembering as a general point about this
codebase: in Compose, "did it recompose" and "did it redraw" are different questions, and for a
canvas-drawn app the second one is the one that matters.

### What the test infrastructure can now do

Two capabilities that did not exist before, both prompted by the fact that every fault reported
from a device so far has been in the wiring rather than in the tested core:

* **`CanvasRepaintTest`** drives the real `NoteCanvas` under Robolectric, through
  `ui-test-junit4`. It pins that a text change reaches the canvas's composition, and - the
  correction above - that a parent recomposition reaches it too.
* **`TextLayerDrawTest`** points a `DrawScope` at an `ImageBitmap` and counts marks on the paper.
  No Compose, no window, no device: with native graphics it is real Skia rasterising real text on
  the JVM. It is the first test in this project to look at a pixel, and it answers questions that
  were arguments until now - that typed text comes out of the painter at all, that more text draws
  more of it, and that handwriting covers the glyphs it crosses rather than hiding under them,
  which was a change made blind.

The gap that remains is the join: Robolectric runs composition and layout but never the draw
phase, so no test here can say "this edit caused that pixel to change". A screen-level test, where
the revision is *supplied* rather than passed in by the test itself, needs a view model that can be
built without its Koin graph. That is the next piece worth building.

### Two more from the same report

**A format could not be turned off.** Turn bold on, type a word, press bold again: the button went
dark and the next letter came out bold anyway. At a caret there is nothing to rewrite, so the
toggle stores an override on what gets typed next - and "off" was stored as null, which means
*inherit*. What it inherited from was the bold word just typed.

Every existing test covered the selection case, where clearing an override is right because the
run itself is being rewritten and what it falls back to is the paragraph's own style. The caret
case is different and had none. "Off" is now an explicit `false` when the text the caret sits
against is on, and an absence of an override where nothing is inherited - so overrides are written
where they are load-bearing and nowhere else. Two of the three tests I wrote for it had wrong
expectations before the code did: pressing bold inside a heading correctly turns it *off*, and the
`true` written after an explicit `false` is genuinely needed. Worth saying because the temptation
in both cases was to change the code to match the test.

**A dismissed keyboard would not come back.** Android has no callback for "the keyboard went
away", and a dismissed keyboard leaves the host view focused and the session editing - so
everything here looked exactly as it had when the keyboard was up. The focus-loss repair added
earlier could not help, because no focus was lost.

A tap in the text is now the signal, which is both what was asked for and the right answer: a
caret-movement signal would fire on every letter typed, and a timer would fight a user who wanted
the keyboard gone. The pointer path already had its own channel - the binding's `onChanged`, as
distinct from the editor's - so the two kinds of caret movement were already distinguishable;
`keyboardRequest` is bumped only on the pointer one. It calls a lighter `reveal()` rather than
`show()`: no `restartInput`, so tapping mid-word keeps the keyboard's composing state.

That one is covered end to end - the real composable, Robolectric's input-method shadow, up then
dismissed then tapped then up again - and the mutation check confirms it: removing the fix fails
the test. The first test written with the new infrastructure that has real teeth on a real report.

### And one from the ink engine

The same report carried a fault in milestone 2's code - white spots where the pen turned sharply or
paused - whose record belongs with the engine it is in:
[M2 section 8](M2-ink-engine.md#8-fixes-after-a-later-device-report). It is worth reading for one
thing in particular: the pixel-level test capability built here is what caught two wrong fixes
before they shipped, including a fault in the silhouette that predated the report and that nothing
had ever noticed.

## Fixes after the second device report: boxes and tables you can actually arrange

Three asks, and the model already had all of them - what was missing was a way to say so with a
finger. `setObjectTransform`, `TableSpec.withColumnWidth` and `TableSpec.withRowMinHeight` were
written in milestone 4 and reachable from nothing.

### A table is asked for its shape before it is made

Inserting a table produced a 3x3 and left the user to add rows one at a time from the caret's menu.
`TableInsertSheet` asks first, with a stepper for each and a preview of the shape. Its limits are
the *sheet's* - 50 by 12 - not the model's thousand by sixty-four, which is a sensible ceiling for
a document and a silly range for a pair of steppers; more rows than that are still added from the
caret menu, where someone who wants a hundred already is.

### Handles that move and resize

A box or table being edited now carries a move handle above its top-left corner, a resize handle on
its bottom-right, and - for a table - a chip per column border above it and per row border down its
left side. Dragging a column chip sets that column's width; dragging a row chip sets that row's
least height, which is the stored number (a row's actual height is measured from what is in it, so
storing one would be rewriting it on every keystroke).

Three decisions worth disagreeing with:

**The handles are an overlay, not part of the canvas.** The canvas is drawn by two interchangeable
surfaces and its pointer events go through one handler whose job is deciding between drawing,
erasing, selecting and panning. Dragging a box is none of those - it is a control, like the zoom
buttons - and it has to be *visible* to be discovered at all. So it is ordinary Compose above the
canvas, and the layer below is untouched.

**The border chips sit outside the table, not on the borders.** On the borders they would compete
with putting the caret in a cell, and a cell is what a tap on a table is nearly always aiming at.

**The viewport is read in the layout phase, not in composition.** Every position here comes from the
viewport, which changes on every frame of a pan; read during composition it would recompose the
overlay sixty times a second, which is the regression milestone 3 fixed for the page counter.
`Modifier.offset {}` takes a lambda that runs during layout, so a pan moves the handles without
recomposing anything.

### What the drag arithmetic gets right, and where it is tested

`ObjectDrag` (core, pure) takes the transform the object had when the drag *began* and the total
movement since. Accumulating per event instead drifts, and the clamp at the edge of the page makes
that permanent: dragging a box out into the margin and back would not return it to where it came
from, because the clamp had already eaten the part of the movement that went past the edge. There
is a test that drags to the edge and back and asserts the round trip.

It also keeps at least a corner of the object on the paper. Nothing stops a label from hanging into
the margin, but an object dragged entirely off the page would be invisible, unselectable and still
in the note, which is a way of losing work.

A drag reports a new transform several times a frame. Each is its own transaction - that is what
makes it durable at every moment - but they share a coalesce key, so the undo stack sees one move;
the key is new per drag, so two moves stay two steps. There is a test for that, because a hundred
undo steps per drag is the kind of thing nobody notices until they press undo.

### Not covered

How any of it feels. Whether a 32 dp chip is the right size for a thumb, whether the move handle
sitting above the top-left corner is where a hand expects it, whether the row chips are too close
together on a tight table, and whether the outline reads as "this is selected" or as a border
someone drew. All one constant each.

## Fixes after the third device report: a selection that is not a caret

Six asks, and five of them turned out to be the same missing idea.

> *Make the table an editable object even after I click off it. When I select it with the lasso,
> make it that only a part of it I need to select, not the whole table. The text box, make movable
> and editable by selecting it with the lasso. Add an option for more colours and a lock on table,
> and only lock on the text box. Also if possible add an option for the table to export as PNG and
> Excel.*

### 1. The missing idea: a selected object

Before this, handles existed only while a frame was being *edited*. There was no such thing as a
selected table - only a caret that happened to be inside one - so tapping away took the handles
with it, and the only pointer that could get back in was the text tool's. A table you had clicked
off was furniture.

`NoteTextController.selectedObjectId` is now a separate thing from the caret. It survives the caret
leaving, a lasso can make one, a tap can make one, and it is what the handles, the lock and the
style sheet all act on. That one addition answers the first three asks.

### 2. A finger on a box or a table belongs to it

The rule was: text gets the pointer if the text tool is chosen, or if a finger or mouse taps inside
the frame *being edited*. The second half is now "inside any box or table", which is what makes one
reachable again. A tap only ever *selects*; it used to be that a second tap on the selected object
put the caret in, which was replaced in the fifth round by an explicit Edit toggle (below), because
it left no way to *not* be editing.

A stylus is deliberately untouched: it still draws straight across a table, because annotating your
own typed notes with the pen is a real thing to want and was the reason for the narrow rule in the
first place.

### 3. A lasso only has to touch

`LassoPath.touches(rect)` is a different question from the one strokes are picked by, on purpose. A
stroke is a line, so "did the loop go round it" is meaningful, and `SelectionCoverage.CONTAINS` is
the right default for ink. A table is a block the size of half a page: requiring the loop to enclose
all of it means circling a table selects nothing, which is exactly what the report said. Clipping a
corner is unambiguous about which object was meant.

Picking is `ObjectPick`, pure and tested: **the smallest candidate wins**, so a box dropped on a
table selects the box. Z-order would be the other candidate and it answers the wrong question -
"which was added last", not "which am I pointing at".

One loop still does both jobs. The handler reads the lasso before committing it, offers it to the
text layer, and then commits it to the stroke selection as before.

### 4. The lock, and what it locks

A `locked` field on the object - not inside either spec, because it applies to a box and a table
alike and neither of their specs is the other's. Absent means unlocked, so every note written
before this reads back unchanged.

It is enforced in `setObjectTransform`, `setTableSpec` and the four row/column edits, and in
`NoteTextController.enter`. That is the point: a lock honoured by the handles and forgotten by a
keyboard shortcut is not a lock, and those are the doors every route goes through. Locked means
cannot be moved, resized, reshaped **or typed into**.

(The padlock was a chip on the object when this was written; it is now the menu's Lock item - see
"The menu over a selection" below. The reasoning is unchanged.) The lock stays reachable when the
object is locked and every handle goes away. Without that
there would be no way to unlock from the object itself, and a lock you cannot undo is a trap. The
text box gets the padlock and nothing else, which is what "only lock on the text box" asked for -
there is nothing else about a box to set.

### 5. More colours

`ToolPalette.fullSwatches()`: the twelve hues at five lightnesses plus a seven-step greyscale, 67 in
all, generated from the base hues rather than written out so the shades of red and of blue are the
same five steps of the same curve. The colour picker shows it *under* the original fourteen rather
than instead of them - hunting for black in a wall of seventy swatches would be a worse picker -
and the table sheet uses it as a scrolling row.

### 6. Exporting a table

Two routes, both through the share sheet the note exporter already uses, so "save to Files", "send
to Drive" and "paste into a message" are one mechanism rather than three.

**PNG** is rendered by `drawTableForExport`, which is the canvas's *own* painter. A second renderer
for export is the classic way for a picture to stop matching the thing it is a picture of: the first
time a border width changes, one of the two gets updated. It draws at three pixels to the point
(about 216 dpi), and a table too large for that is rendered softer rather than refused - a cap on
the bitmap, because 60 rows at three pixels a point is an allocation that would take the app down.

**XLSX** is written by hand, which is against this project's own "prefer a library" rule and is
explained where it lives: an `.xlsx` is a zip of five XML parts, the usual library for it is tens of
megabytes and not multiplatform, and what is needed here is one sheet of inline strings. The zip
entries are *stored* rather than deflated, because deflate is the one part of a zip that genuinely
wants a library and every reader has accepted stored entries since the format existed. It is checked
by `java.util.zip` in a JVM test rather than by a hand-written reader in a common one - the point is
to be read back by code that is not mine.

Every cell is an inline string, so `3/4` stays `3/4` and a leading `=` stays text. That is the
single most common way a spreadsheet export loses data, and the choice is one line in the writer.

### What is not covered

The feel of all of it. Whether tapping to select and then pressing Edit reads as two steps too many; whether the options chip is easy to tell from the move handle; whether 67
swatches in a scrolling row is better than a grid; and whether the PNG's margin and resolution are
right for pasting into a message. Each is one constant or one line.

## Fixes after the fourth device report: a menu over the selection, and a table that stays on the page

> *Make a menu above the table once I select it, with four options: edit, lock, export, delete -
> in the style of Samsung Notes. Also make the table confined to the page, so I can't expand the
> last or first column outside of the page.*

### The menu over a selection

A dark, fully rounded pill floating above the selected object, with plain text items and hairline
dividers. That is what Samsung Notes puts over a selection, and it reads as *something floating over
the page* rather than part of it. It takes the theme's inverse surface, so it is dark in the light
theme and light in the dark one and is never lost against the paper.

| Item | What it does | Locked | Text box |
|---|---|---|---|
| **Edit** / **Done** | a toggle: typing on (caret into the first cell, or the end of the box's text) or off | inert | yes |
| **Lock** / **Unlock** | pins it - see above | works | yes |
| **Export** | opens *Picture* and *Spreadsheet* | works | not offered |
| **Delete** | removes it; one undo step | inert | yes |

It sits centred above the object and drops *below* it when there is no room above, because a menu
off the top of the screen is no menu. It is positioned in the layout phase by a custom `Layout`
rather than an offset, because centring needs the menu's own width and nothing else knows it.

**It replaces the padlock chip.** A device asked for four options and Lock is one of them, so
having a separate padlock as well would be two ways to do one thing. The text box gets the same
menu without Export, which was not asked for - a box would otherwise have lost its only lock
control, and a second, different way of locking depending on the object would be worse.

**Export opens a second pill, not a popup.** A popup is composed into a separate window that
Robolectric does not put up, which is why the options sheets could only be tested by their
contents. A menu that cannot be tested is one that breaks without anyone knowing.

**Edit means typing, and is a toggle.** (The first version only ever turned it on; see "The fifth
round" below.) The table's settings - header row, grid lines, colours - are not Edit; they stay on
the ⋮ chip at the table's corner.

Delete is refused for a locked object *in the document*, not only in the menu: a lock that stopped
you nudging a table but let you remove it would be protecting the wrong half.

### A table is held entirely on its page

`TableConfinement` (core, pure). A table is not like a text box, which is why this is separate from
`ObjectDrag`: a box may hang a little into the margin - a label half off the edge is a real thing to
want - but a table's *every column matters*. One that runs off is cut off in print and export, and
the last column of a table that has slid off the right edge cannot be reached to drag back.

Every route a table could leave by goes through it:

* **Moving** - held inside on all four sides. A table larger than the page is pinned to the near
  edge, so its first column and row stay visible.
* **Dragging a column border** - capped so the right edge stays on the page. The columns beside it
  keep their widths; the dragged border is the only thing that moves. This is the "last column"
  and, because widening *any* column pushes the rest right, the "first column" too.
* **The corner handle** - which widens the last column, so it is the same cap.
* **A row border** - capped at the page's bottom, against the rows' *measured* heights (the stored
  number is only a floor).
* **Inserting a column** - the columns scale down *together*, so the ratios the user set are kept,
  and the table slides back from the edge if it would still overhang. It happens in the same
  transaction as the insert, so it is one undo step rather than an insert and a correction.

The rule is applied in `NoteTextController`, on the proposed value, not in the handles - so it holds
however a transform is arrived at, and the handles never need to know about the page. It is
deliberately *not* in the document's `setObjectTransform`: confinement is about layout and the
document does not know whether a page is bounded, whereas a lock is a property of the object.

**A table already too wide may shrink but not grow.** A note written before this rule can hold one,
and snapping it shut the moment it is touched would be a surprise.

On an unbounded canvas there is no page and so no edge; nothing is confined there.

### A bug found on the way: a second drag started over

Every drag handle used the object it had been *first composed* with. The gesture lives in a
`pointerInput` block that is not restarted, so the lambda it held was from the first composition: a
second drag of a box measured from its original position and the box jumped back. Last round's tests
all fed the handles one fixed object, which is why none of them could see it - the real editor
re-reads the object after every write.

A drag now asks for its anchor *when it starts*, through the latest composition
(`rememberUpdatedState`), and a test applies each reported transform to the object it then shows, as
the editor does. It fails without the fix.

### Not covered

How the menu feels: whether it is large enough to hit, whether it covers the column chips when the
table is near the top of the view, whether "Edit" is what people reach for first. And whether a
table pinned against the page's edge when its handles are dragged reads as *stopping* or as *stuck*.

## The fifth round: Edit is a mode, and an export that matches what is on the page

> *First of all the edit function doesn't work: I want to be able to edit the table only after
> toggling the edit function. The other is that I want to export the table with the keyboard text
> and also my drawings in it.*

### Edit is a toggle, and typing happens only while it is on

I could not find a defect in the old Edit: the tests showed the caret going in, and the keyboard
request is the same call a tap makes. What I *could* see was that it was a one-way button. It turned
typing on and then went grey, with nothing to say it was on and nothing to turn it off, while a
second tap on the table *also* started typing - so there was no way to be on a table and not be
typing in it, and a pen could not draw on a table you had tapped twice. If something more specific
was wrong on the device, that is the thing I cannot see from here.

So the model is now explicit:

* **Tapping a table or box only selects it.** Never types, however many times.
* **Edit switches typing on** for that object - caret in the first cell (or the end of a box's text),
  keyboard up - and the item reads **Done** and is lit. **Done** switches it off again.
* **While Edit is on, every pointer on that object types, the pen included.** A pen tap that drew a
  dot while you were typing into a table would be the wrong half of the choice. Move to another cell
  with a finger or the pen.
* **While it is off, the pen draws over the table** - which is what puts handwriting in it at all.
* The mode is visible on the object itself: a heavier outline and a faint wash, so it never lives
  only in a menu that might be off to one side.
* It ends when you tap bare paper, lock the object, delete it, put the caret in some other object,
  or draw with the pen *away from* the table. A locked object cannot be switched on.

`NoteTextController.editModeObjectId` is a separate thing from "the caret is somewhere": the text
tool puts a caret in a box without anyone having chosen to *edit* it, and in that case a pen stroke
across it should still draw, as it always has. The text tool itself is unchanged and still types
into a table directly.

### The picture has the text and the drawings

The typed text was already in the PNG - measured, not assumed: a table with text in a cell has
about a thousand more dark pixels than the same table without. What was missing was the pen.

`TablePngRenderer` now draws the page's strokes that touch the table, **over** the text, in the
canvas's own order (ink over type is the whole point of having both), through the same
`drawInkLayer` the editor uses. A stroke crossing the table's edge is cut at the picture's edge; one
nowhere near it is not pulled in. The tests draw red strokes through the real input handler and read
the pixels back, including that the stroke is red where it crosses a glyph and not black.

### The spreadsheet carries the drawing too, as a picture

A cell cannot hold a pen stroke, so when there is ink over the table it goes into the `.xlsx` as a
transparent picture laid over the cells - the same strokes, on a clear background, exactly the
table's size, anchored at the first cell. It is the strokes *only*: the cells already hold the
borders and the text, and a picture that repeated them would double everything.

For it to line up, the sheet's columns and rows are now the table's own widths and heights. That is
a change to the spreadsheet generally, not only for tables with ink: a table exported with default
widths looked nothing like the table, so this applies always. Excel measures columns in characters
and quantises to pixels, so the picture sits on its cells to within a pixel or two, not exactly.

A table with no ink exports exactly the package it did before - no drawing part, no extra
namespace. That is deliberate: the plain file is the one least likely to be refused, and the risk of
the drawing parts is confined to tables that have drawings.

**Checked, not just written.** Every XML part is parsed by the JVM's XML parser; every relationship
target is resolved against the archive's real entries (the commonest way a hand-written package is
refused is a target one directory off - and breaking one on purpose fails that test); the image is
carried byte-for-byte; and sizes are checked in English Metric Units.

**Still not opened in Excel.** Nothing here has opened one of these in Excel, LibreOffice or Numbers.
The drawing structure is the standard one, and it is the part most likely to be "repaired" by a
reader if it is wrong; the plain text-only file is unaffected.

### Not covered

Whether Edit/Done reads as a mode; whether the pen *typing* while Edit is on surprises someone who
meant to draw (it is switched off with Done, but only if you notice it is on); and what the
exported picture's drawings look like against the table on a device, as opposed to in a test.

## The sixth round: gestures on text, behind a setting

> *Add settings for gestures: what to do on a scribble over text (remove, select), and something like
> a double click, with the same options.*

A **Gestures** section in settings with two choices: *Scribble to erase* and *Double-tap*. (As first
built, both were Off / Select / Remove; the seventh round, below, changed that.) **Both are Off by
default.** Adding a setting must not change what
the app does until it is used, and a double-tap still resets the zoom while it is Off. A
scribble-to-delete is also the one gesture most likely to misfire on ordinary handwriting, so it has
to be an informed opt-in - the settings text says what each costs, not only what it offers.

### What "text" means

Both kinds. A scribble over a word of handwriting and a scribble over a word of typing are the same
gesture to the person making it. **Handwriting is tried first**, because it is what the pen was
already drawing on and the more precise answer; typed text second.

*Select* on typed text puts the editor in editing with the words selected (so the keyboard comes up);
*Select* on handwriting selects the strokes with the usual handles. *Remove* is one undo step either
way. (Select now applies to double-tap only; a scribble erases.) Neither touches a locked table - removal goes through the same `enter()` door as typing, and the
scribble is then kept as an ordinary stroke rather than lost.

### Recognising a scribble

`ScribbleDetector` (core, pure). The stroke is projected onto its **principal axis** and the turns of
that projection counted with a hysteresis threshold, so a wobble inside a sweep is not a turn. That
one move rejects most of what a pen does without meaning to strike anything out: a wavy underline or a
sawtooth border *travels* along its axis, so its projection only ever goes one way. It then asks for
at least **four reversals**, a **median sweep of 18 points** (about 6 mm - the line between a
scribble and the zigzags inside "mmm" and "www"), a **path at least three times its bounding
diagonal**, and that most of the reversals are **sharp in two dimensions**.

That last condition came from a test failing. The first version accepted a **spiral**: projected on
one axis a spiral swings back and forth exactly as a scribble does, only through gentle arcs. A
scribble doubles back on itself; a spiral does not. The fix compares the direction of travel just
before each turn with the direction just after, and a scribble with *rounded* ends (a hand never
makes a corner) has its own test so the stricter rule does not refuse real ones.

A highlighter scribble is never a gesture - that is shading - and neither is a stroke held to the
ruler or settled into a shape.

**What it cannot tell.** Scribbling something out and shading it in with hatching are the same
motion. With *Remove* chosen, hatching over a drawing removes what it covers. That is the price of
the gesture, and the reason it is opt-in and one undo step. Scribbles too small to be sure of (a
short word) are left as strokes.

**A consumed scribble is not stored.** The session decides at the end of the stroke, *before*
committing: if the handler acted, nothing is written, so a struck-out word does not keep the scrawl
that struck it out. If there was nothing under it, it is an ordinary stroke.

### What a scribble covers

Handwriting: a stroke is covered when most of it (60%) lies inside the scribbled area - the lasso's
own idea, so an underline running past a word is not taken with the word. Typed text:
`TextTargets` (core) - the lines the scribble reaches, as one contiguous range, **widened to whole
words** and **trimmed of spaces at the ends**, because deleting "ello wor" would be worse than either
reading and striking a word out should not leave it glued to its neighbour. A scribble that merely
clips the descenders of the line above is not scribbling over it.

### Double-tap

* **Finger:** on a handwritten stroke or a typed word. On bare paper, unchanged: it resets the zoom.
* **Pen: typed text only** *(as first built - the seventh round extended it to handwriting, with a
  much tighter reach).* A pen tap is how a full stop and an i-dot are made, and writing beside
  existing strokes puts a dot within reach of a stroke all the time; "double-tap that letter" would
  be exactly the surprise this must not be.
* **Mouse: not covered.** A mouse draws with the active tool, so it has no "click" to hang this on.
* *Not* the S Pen's **button** double-click, which is a separate existing setting with button actions.

"On" a word, not nearest one: the layout's own lookup clamps, so a tap in the margin below the text
would otherwise act on the last word. Fine for putting a caret down; wrong for something that
deletes.

**The pen's first tap has already been committed as a dot** by the time the second one shows the
pair was a gesture. So the dot is *taken back* (an undo, but only if nothing else has been written
since - the document's own operation count is the check), then the action runs. If nothing is under
the tap the dot is put back and both are stored, so **an ellipsis written with double-tap on is still
three dots** - tested, with the tap slop deliberately tight (3 mm by default, a slider since the
eighth round) for that reason. Because the
dot is removed *before* the action, a removal leaves one clean undo step; and a selection does not
leave a Redo that would bring the dot back.

**A finger that is drawing** (no pen has ever been used) leaves a dot with every tap, so its
double-tap is the pen's tap logic. It is treated as handled, so the zoom is *not* reset on top of the
selection. The cost: while the setting is on, on a device where only a finger has ever been used, a
double-tap on bare paper makes two dots and no longer resets the zoom.

### Not verified, and what to watch

**The thresholds are reasoned, not tuned.** Four reversals, 18-point sweeps, a ratio of three and
110-degree turns are checked against shapes a pen makes (a straight line, circle, spiral, wavy
underline, sawtooth, "mmm", "www", a "W", a rounded scribble), built as dense jittery samples the way
a digitiser reports them. Nobody has watched a real hand. The two failure modes are a scribble that
is ignored (a short or timid one) and handwriting that is taken for one; the second is worse, which is
why the numbers lean strict. They are one record, `ScribbleSettings`.

Whether the pen double-tap window (350 ms) and slop (3 mm by default) suit how fast people actually tap, and
whether leaving a keyboard up after *Select* on typed text is what anyone wants.

## The seventh round: scribble like GoodNotes, and the pen's double-tap

> *Change it so the scribble behaves like in GoodNotes, and the double-tap can be done with the
> pencil - add an option for toggling the eraser.*

I cannot run GoodNotes, so "like GoodNotes" is what I know of how its scribble-to-erase behaves:
scribbling over your own handwriting erases it, there is no "select" version, the scribble is not
left behind, and - the part that made mine feel unlike it - it fires readily, because it only acts
on what is *there*. Where I could not match it, below says so.

### Scribble is Erase or Off

**There is no Select for a scribble any more.** Scribbling something out has no select reading. A
settings file written when it could select still says so, and that now reads as **off**
(`GestureSettings.effectiveScribble`) - the one reading of an unknown choice that cannot delete
anything the user did not ask to delete. The settings screen shows it as Off rather than showing a
choice that is not on the list. Typed text is still erased by a scribble, because you asked for text
originally; GoodNotes itself is about handwriting, and if you would rather it left typing alone that
is a one-line change.

### Why a small quick scribble over a short word was ignored

The thresholds from the sixth round (four turns, sweeps of about 6 mm) exist to stop *writing* being
taken for a scribble - and a short word scribbled out quickly sits below them. But that strictness
only matters when there is **nothing underneath to act on**. A zigzag lying over strokes already on
the page is the user doing something to those strokes, and writing does not do that: a new word goes
*beside* the old ones. So the stroke is read twice:

| | Turns | Sweep | Path / size | Turn angle |
|---|---|---|---|---|
| **Over handwriting** (lenient, `ScribbleSettings.OVER_INK`) | 3 | 8 pt (~3 mm) | 2.5 | 100° |
| **Anywhere else** (strict, `DEFAULT`) | 4 | 18 pt (~6 mm) | 3 | 110° |

Handwriting under it decides which reading applies; typed text, which is not evidence of the user's
own strokes, still gets the strict one. A test fails if the two readings are made the same.

Strokes are also **covered more readily**: half of a stroke inside the scribbled area now counts (it
was 60%), with 4 points of slack. A hurried scribble misses the strokes at its edges - the first and
last letters - and an underline running well past the word is still safely under half. Zigzag writing
*beside* existing handwriting is tested not to count.

The cost is the same as before, and larger: shading over a drawing is the same motion, so it erases
what it covers. One undo step brings it back.

### Double-tap with the pen reaches handwriting

Last round the pen's double-tap acted on typed text only, on purpose: a pen tap is how a full stop is
made, and a full stop sits within reach of a letter all the time. That is why it did nothing when
tapped on handwriting. It now reaches handwriting, with the safeguard moved from *where* to *how
close*: the tip has to land **within about 1.4 mm of the stroke itself** (the finger's reach is 3 mm).
A full stop beside a word does not land on a stroke; a deliberate double-tap on one does. There is a
test with the taps 8 points beside a stroke - they stay two dots, and it fails if the pen is given
the finger's reach.

### Toggle eraser

A new double-tap option, **pen only**: two taps switch between the pen and the eraser, with nothing
needed under the tip. It is the S Pen button's double-click command (`TOGGLE_PEN_ERASER`) fired from
the tip, so there is one implementation of "toggle the eraser". The two taps leave no dots: the
first is taken back, as for the other double-tap actions.

* A finger's double-tap does **not** toggle the eraser - a finger is not where the eraser lives - so
  it keeps resetting the zoom on bare paper.
* **It cannot tell an ellipsis from a double-tap.** With Select or Remove, two quick dots with
  nothing under them stay two dots. Toggle eraser has no "nothing under it", so two quick dots
  within the double-tap distance (3 mm by default) switch the tool. That is the price of needing no
  target, it is in the settings text,
  and it is why the tap slop is tight.
* The S Pen button's own double-click setting is separate and still exists.

### Not verified

Whether the lenient numbers are lenient *enough* to feel like GoodNotes, or too much so: three turns
of 3 mm is a guess at the other side of the same line as before, checked against synthetic shapes and
never a real hand. Whether the scribble should erase as you scribble, which I believe GoodNotes
does, rather than when the pen lifts - mine is on lift. And how often two dots within 3 mm are an
ellipsis rather than a double-tap, which only use will say.

## The eighth round: the distance and the time are sliders, and the eraser could not switch back

> *The 3 mm - make it a slider setting. And when I toggle to the eraser it doesn't want to go back
> using double-click.*

### The bug: a double-tap that switched to the eraser could not switch back

Reported as the eraser "not wanting" to go back, and the cause was structural, not a threshold. A
touch with the eraser on is an *erase gesture*, a different path through the input session from a
*stroke*, and I had built the double-tap detection into the stroke path only. With the eraser in the
hand nothing was watching for a second tap. It switched to the eraser fine - that is a pen tap - and
then there was no way for it to notice the next pair.

It is recognised on the erase path now, and the two paths share one decision (`resolveDoubleTap`)
so they cannot drift apart again. Only *Toggle eraser* means anything with the eraser in the hand: a
tap there is an erase, and select-the-word or remove-the-word would be an erase that also does
something else.

**The trap that fix had to avoid.** A double-tap takes back what its first tap did, so that two taps
that were really a gesture leave no mark. With the pen that is a dot, which is always committed, and
undoing it is safe. With the eraser, the first tap may have erased **nothing** - a tap on empty
paper - and then there is no transaction of its own to undo, and an undo would reverse something
unrelated: the stroke drawn a moment earlier. So the first tap records whether it wrote anything,
and the retraction only happens if it did. The redo stack is protected the same way: it belongs to
the user, and a double-tap clears it only when it took something out of it. Three tests cover this,
and each of the three guards fails a different one of them when removed.

If the first eraser tap *did* erase a stroke, the double-tap puts it back.

### The distance is a slider

*Settings > Gestures > Double-tap*, **1 to 15 mm in half-millimetre steps, 3 mm by default** (what the
fixed 8 points was, so nothing moves for anyone who does not touch it). It was a constant because I
thought of it as an implementation detail, and it is the number everyone's hand disagrees about:
too small and a double-tap that wanders is two dots; too large and two quick dots become one
double-tap. Stored in millimetres - what a person can judge - and converted to points in one place.

It is disabled rather than hidden while double-tap is off, so it does not come and go as the choice
above it changes. It governs the **pen** only: a finger's double-tap has its own reach, in screen
pixels, which is not affected.

**The trade-off moves with it.** A wider distance forgives a wandering double-tap and makes an
ellipsis more likely to be mistaken for one. With Select or Remove that is mostly harmless - two dots
with nothing under them stay two dots whatever the distance - but with **Toggle eraser** there is no
"nothing under it", so a wide distance means more accidental tool switches. The settings text says so.

### The time between the taps is a slider too

*Settings > Gestures > Double-tap*, directly under the distance: **150 to 800 ms in 50 ms steps, 350 ms
by default** (what the fixed window was). Measured from the *end* of the first tap to the *start* of
the second. It is the other half of the same question - the distance is how steady the hand is, this
is how fast it taps - and it moves the trade-off the same way: a longer gap forgives a slow
double-tap, a shorter one stops two dots written one after the other from counting as one.

It has the same shape and the same rules as the distance: disabled rather than hidden while
double-tap is off, **pen only** (the finger's 300 ms is separate and unchanged), and shared by the
stroke path and the eraser path through `resolveDoubleTap`, so toggling to the eraser and back use
the same gap. A stored value is held to the range, so a negative or absurd number in a settings file
means "the shortest", never "never matches". A settings file from before the slider has no time and
loads the 350 default.

Tested at four levels: the setting's own rules (default, clamping), the store (survives a restart,
old record loads the default), the session (500 ms apart is two dots at 350 and a double-tap at 700;
150 refuses a 250 ms gap; the eraser path obeys it too), and the real handler (the setting reaches
the pen). Deleting the one line that pushes it into the session fails the handler tests.

### Not verified

All of this is under test and none of it has been done with a real pen. In particular how a wide
distance or a long gap feels against fast handwriting with dots in it, and whether 350 ms is right
as a default - the sliders exist because I cannot tell.

