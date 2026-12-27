# Milestone 9b — A modern look, and lists that are organised and compact

> **Status: built, tested on the JVM, not yet seen on a tablet.** [The plan](M9b-modern-gui-plan.md)
> has what was asked and why. This is what was decided and what was made. It was built before sync
> (milestone 9) by request.

## 1. The look that was chosen

Three looks were drawn - quiet, cards, and colour - for the library, and one of them for every other
screen. **Cards** was picked: white rounded cards on a grey ground, close to Samsung's own apps.

* **Colours** come from the Material scheme (`ui/theme`, `appColors`: ground, card, field, strip,
  selected, line), so they still follow the wallpaper. With that off, blue is the fallback.
* **Icons** are one family, Material Symbols Rounded, all through the app.
* **Controls** - cards, menu rows, pills, setting rows, sliders, sheets - are in
  `ui/components/Controls.kt` and every screen uses those.

## 2. What was built

| Part | What it does |
|---|---|
| **Library** | A compact list with a small picture of a page on each row, under date headings that collapse; favourites on top; folder tree beside it, with colours, icons and counts. The grid is one tap away. Hold to select several, swipe to favourite or delete, drag onto a folder, or make a folder from the selection. |
| **Tabs** | The library is always the first tab. A list of every open note, and of the ones closed lately, at the end of the strip. Drag to reorder, pull out of the strip or middle-press to close, hold for a menu. |
| **Editor** | A title bar with the page number; the ⋮ and + menus grouped, with icons, deleting last; one bar for every kind of object; the pen and other sheets share one layout; the page sidebar in three sizes and one or two columns; templates in groups, with pictures. |
| **Settings** | Nine sections with a search box, and *Library and previews* with a sample that shows what each choice does. |
| **Phones** | One column: the folder tree is a drawer, open notes are behind a counted button, the rarer tools are behind a ⋮, and a settings section opens over the list of sections. |

## 3. Decisions worth knowing

* **Favourites stand in for pinning.** Both would have put a note at the top, for the same reason.
* **The pen toolbar stayed at the bottom**, where the hand is.
* **Pictures of notes are stored, not drawn as you scroll.** One is drawn once for each version of a
  note, as WEBP, in the cache folder; Android may clear it and it is drawn again. The old picture stays on
  the row until the new one is there (`previews/NotePreviews.kt`).
* **A cover page belongs to the note** (a field of the document, so it will sync); it is chosen in the
  note's own menu. Folder icons and the page last looked at are about this device's library, and are
  in `library-look.json`. The library's database is unchanged.
* **Nothing about how ink is drawn or notes are saved changed.**

## 4. Found on the way

* **Typed text was missing when a note was opened, until something redrew it.** Opening worked the
  text out, then setting its colour threw it away. The colour is set first now, in both canvas
  surfaces.
* **Typed text was black on dark paper in the pictures**, where the note shows it light. Fixed.
* **The table and canvas sheets could not be scrolled**, so on a phone held sideways their last buttons
  were out of reach. They scroll now.

## 5. Added after: the colour of the paper

Asked for once the rest was done: a paper colour besides white and dark, when making a note and inside it.

* **Where:** the new-note dialog, *Page setup* in a note (this page, or *Use for the whole note*), and
  *Settings → New notes* for the usual colour.
* **What:** fifteen named colours, and a picker for any other.
* **A colour stays as picked in the dark theme.** White goes dark, as before. *Darken in dark theme* in Page
  setup still changes that for one page.
* **Dragging in the picker is one change**, not one for each place the finger passed, so one undo
  takes it back.
* **The note's file is unchanged**: it always had a place for the colour.

Found on the way: *Use for the whole note* skipped every page whose paper had been changed on its
own; a heading row's text was pale on its pale fill in the dark theme; and the colour picker,
for pens too, went back to the shade it was opened with when the hue strip was moved, and kept its old
hue after a colour was typed in.

## 6. Added after: folders as folders

* **A third view beside list and grid**, not the one you start with: folders drawn as folders in
  their own colour, with the number of notes on them, and the notes of the same place beside them as
  sheets. It shows one place at a time, so at the top only notes in no folder are listed. The first
  tile makes a note or a folder, or imports one; a note can be dropped on a folder.
* **Any colour for a folder**, from the picker that paper uses, which now takes red, green and blue
  as numbers too.
* **Icons of one's own** from a PNG, JPG or WebP. They are scaled into a 256-pixel square, never
  stretched, and shown in their own colours. Any folder can use them; deleting one gives the folders
  that had it the plain icon.

Found on the way: moving the library to another folder left the folder icons behind.

## 7. Added after: tape, dashes, grain, wider pages, search in a note

* **Cover tape** is an ordinary stroke of its own kind, so the lasso, undo, copying and the file needed
  nothing new. A rectangle is stored as its middle line and a thickness. Which tapes are lifted is not
  stored: the point is to be asked again next time.
* **A tap decides.** Whatever tool is chosen, a tap on a covered tape lifts it. On a lifted one a finger, the lasso
  and the tape tool cover it again, while a pen writes. The eraser takes a covered tape whole and leaves
  what is hidden alone; over a lifted one it erases the writing and leaves the tape.
* **Line styles** belong to the pen and are measured along the stroke, so the spacing is even however fast the
  pen went.
* **Pencil grain** is a texture fixed to the paper, in three passes from the ragged edge to the dense
  core, drawn alike by the canvas, the pictures and the PDF.
* **A snapped shape can be resized and turned** before the pen is lifted, as asked; the setting is on.
* **Wider pages** keep the page's own corner at zero and let only the paper reach past it, so nothing that
  is stored moves. An exported PDF still has the original page as it was, between the spaces.
* **Search in a note** goes through typed text, the stored readings of handwriting and the PDF's own text
  (by PdfBox, already here for exporting).

Found on the way: the library's selection bar was squeezed to a letter per line on a narrow screen; the
lasso's menu stayed after its drawing was erased; the eraser missed a rectangular tape, and a straightened
line, except near its ends and its middle; two changes to an editor's state at the same moment
could lose one of them; and the grid of an endless canvas slid under the writing as the paper grew.

## 8. Checked, and not checked

The library, the editor, its menus and settings were drawn to pictures in light, and some in dark and at phone width, and compared with the
drawings by eye. The tests drive the new controls, and the search in Settings is tested against the settings that
are really there, so that one that is renamed cannot be lost from it.

**Not checked:** anything on a device. In particular:

* **Scrolling a real library.** The plan said that previews stay on by default only if scrolling is
  smooth. Storing them is meant to make it so; it has not been measured.
* **Opening the library for the first time** draws a picture of every note that comes into view.
* **Your wallpaper's colours** on the new cards.
