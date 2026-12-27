# Milestone 7 — Export

**Scope from the spec:** PDF, image, TXT and DOCX export, and batch export; including exporting an
*annotated* PDF, which milestone 6 left for here.

## 1. What you can do

From a note's ⋮ menu, **Export as PDF, picture, Word, text…** opens one sheet:

| Format | What comes out |
|---|---|
| **PDF** | One page per page of the note. Ink, text and shapes are drawn as vector. A PDF you imported keeps its **own page underneath your marks** — its text still selectable, its lines still vector. |
| **PNG / JPEG** | One picture per page, named `Title-01.png`, `Title-02.png`… at 72, 150, 220 or 300 dpi. PNG can leave out the paper (transparent). |
| **Word (.docx)** | Typed text as real Word content: headings, lists that restart where they do on screen, tables with merges, borders and fills, links, character formatting. Ink, pictures and PDF pages come as pictures. |
| **Text (.txt)** | What was typed, in reading order, lists keeping their markers, tables as tab-separated rows. Handwriting is not in it — turning it into text is recognition (milestone 8). |

Pages: all, this page, or a range like `1-3, 5` (checked, with the reason when it is wrong). An
endless note or a canvas is one page and is cut to fit what is written on it.
Each export then goes to **Share…** (the system share sheet) or **Save to folder…** (any folder the
system picker offers; no storage permission).

**Batch.** In the library, **Select** (or press and hold a note) chooses notes; **Export…** puts the
same sheet over all of them. One note failing, or having nothing to put in the file, is named and the
rest carry on; two notes with the same title become `Lecture.pdf` and `Lecture (2).pdf`.

## 2. How it is built

```
note ──▶ ExportPlanner ──▶ sheets ──▶ PageSheetRenderer ──▶ PNG / JPEG   (bitmap)
         (core, pure)      (rects)    (the screen's own      PDF          (PdfDocument pages)
                                       painters)             └─▶ PdfOriginalMerger (PdfBox) ─▶ PDF over original
note ──▶ ReadingOrder ──▶ PlainTextExporter ─▶ .txt
              └────────▶ DocxExporter ──▶ .docx   (+ a picture of the drawing from PageSheetRenderer)
```

**In the shared core, with tests** (`core/export`): `ExportPlanner` (which rectangles of which pages,
at what scale — trims an endless note to its writing, cuts a very long one into sheets that tile
exactly, scales a huge canvas down to the 14 400 pt a PDF page may be), `ExportResolution`,
`PageRange`, `ExportNaming`, `ReadingOrder`, `PlainTextExporter`, `DocxExporter`/`DocxParts`/`Xml`.
`ListCounter` was lifted out of the layout engine so that a list is numbered *by the same code* on
screen, in Word and in a text file; the layout's own tests still pass over it.

**On Android** (`export/`): `PageSheetRenderer` draws a rectangle of a page with the editor's own
painters — paper, PDF, typed text, pictures, ink, in the editor's order — with always-light paper.
`NoteExportService` decides what to draw for each format; `NoteExportRunner` exports a note **by id**
with its own ink cache and text controller over `NoteSessions` (joining an editor's session, so every
committed edit is in it, without touching the editor's caches); `BatchExporter` loops over notes;
`ExportDelivery` writes into a chosen folder.

**Why a separate runner.** The editor's caches belong to the main thread and a pane; an export draws
on a worker. And a library batch has to export notes nobody has open.

## 3. The decisions

**An annotated PDF keeps the original page (your choice).** `PdfRenderer` can draw a page as a bitmap
but cannot put one inside another document, so the original has to be merged by something that reads
PDFs. That is **PdfBox-Android** (Apache-2.0), used for this one job: the note is drawn *without* the
PDF beneath it, and each marks page is laid over its original. If the merge fails — the file is gone,
or unreadable — the export is drawn again with the PDF as a picture, and the person is told. The cost
is size and a port with its quirks: see [DEPENDENCIES](../DEPENDENCIES.md).

**Rotation and cropping are done by us, not left to the library.** PdfBox's page import drew a rotated
page at the wrong scale and place on a rendered check, so pages are imported
plain and turned and cropped by a matrix worked out and tested; two further facts came from the same
check — the imported form's origin is the *media* box's corner, not the crop box's. All of that is
pinned by tests against rendered pages (original beside merged: rotated 90°, and cropped).

**Word: typed text stays typed, drawing becomes pictures (your choice).** Each list is its own Word
list definition. This was found by opening the file in LibreOffice, not by the tests that existed:
two numbered lists sharing a definition *continue* the count in Word ("again one" read **4**), where
they restart on screen. On a paged note the drawing is laid over the page at its true place; an
endless note or canvas has no pages, so its drawing follows the text as pictures cut to the page.
Word re-flows typed text with its own fonts, so typed text and handwriting can drift apart on a page
that has both; handwriting alone does not.

**A link is only a link if it is safe.** `http`, `https` and `mailto` become links in a Word file; a
`file:` link or anything else stays plain text.

**A transparent PNG is transparent *white*, not transparent black (found on a device).** A drawing
surface keeps colour premultiplied by alpha, so where nothing was drawn it holds (0, 0, 0, 0), and
that is what the first version wrote. Samsung Notes dropped the alpha channel on import and showed
black - a black sheet that the pen's black ink vanishes into. Now every fully transparent pixel is
stored as (255, 255, 255, 0): identical where transparency works, paper-coloured where it does not.
Ink pixels are untouched. A test reads the file's stored pixels with a small PNG reader of its own,
because Android's decoder premultiplies and would hide exactly this.

**Nothing is faked when there is nothing to export.** A text export of a handwritten note says so
instead of writing an empty file.

## 4. What was checked, and how

| Check | Result |
|---|---|
| 1471 core tests, 562 Android tests | all pass; 135 are new for this milestone |
| The Word files open | **python-docx** reads them (styles, tables with merges, sections) and **LibreOffice** converts them to PDF; the page images were looked at. `scripts/verify-exports.sh` repeats it. |
| The annotated-PDF merge | Real PDFs written with PdfBox, merged, and the result read with `pdftotext`/`pdfinfo` and rendered: the originals' text is still text, a rotated page and a cropped page match the originals exactly. |
| The pictures | Real Skia on the JVM: size at each dpi, where a stroke lands at 72 and 144 dpi, transparent versus paper, a JPEG's white. |
| Guards, by breaking them | The planner's trim and split, page-range clamp, name de-duplication, list restart, link filter, table spans, picture slicing, the layer choice for a PDF with an original, the fall-back, the batch's cancellation and staging — each was broken on purpose and a test failed. Two survived and were fixed (the planner's size limit; an `onWhite` step that turned out to be dead and was deleted). |

## 5. What is NOT verified, and what is not built

**Never run on a device.** Android's `PdfDocument` is the writer for every PDF here, and it needs a
real graphics stack — **no PDF this app writes has been opened**. Everything that decides what goes
on which page is tested against a fake writer; the writer itself is a 25-line adapter. Whether the
Compose painters behave on a PDF canvas is *expected*, not known, in particular:

* the highlighter (it composites beneath ink) on a PDF canvas;
* whether typed text lands as real, selectable text rather than as shapes;
* PdfBox-Android itself on a device (it ran on the JVM here).

**Word.** Opened with LibreOffice and python-docx, **not Microsoft Word**.

**Left out, by choice or for time:**

* A PDF **text layer** for handwriting (recognition, milestone 8) and bookmarks/links in the PDF.
* A PDF placed on an endless note or canvas (an *object*, not a page) is exported as a picture, not
  as the original.
* The paper's ruling is not in a Word file; a sticky note's shadow is not either.
* A canvas bigger than 200 inches is scaled down to fit one PDF page.
* Export is **modal** — the progress dialog holds editing still so a stroke cannot land half-way
  through. It is not cancellable.
* Time taken is unmeasured. An export draws one page at a time and releases it before the next.
* The library's Select mode is plain; milestone 9b redesigns the list.
* Waiting for a slow-loading picture is guarded by a poll that the tests cannot exercise (the test
  fixtures load pictures synchronously).
* BouncyCastle is **excluded** from PdfBox to save about 11 MB. It exists to open *encrypted* PDFs,
  which Android's `PdfRenderer` already refuses, so one never reaches a note.

## 6. A `.inknote` file you can open, beside every note (after the first device run)

*Reported:* in Documents/NoteApp each note is a **folder** of journal and `.stroke` files, which
cannot be opened, attached or tapped. A `.inknote` file existed only as an export.

*Why folders:* the working format is a journal plus stroke files because that is what makes a crash
lose at most one stroke; rewriting one zip on every save would be slower and riskier. That stays.

*What was added:* `NoteMirror` keeps **one `Title.inknote` per note next to `notes/`**, refreshed when
the note is left (and brought up to date at start-up, and when the setting is switched on). Tapping
it in Files opens the app on **that note**: opening a file whose note is already in the library, and
no newer, opens the note instead of making a duplicate (`PackageImport.decide`). A file that is
*newer* than the library's note (edited elsewhere) is still added as a separate note, so no edit is
lost; a file of a trashed note comes back as its own note.

*Safety:* the copy is derived, built in a temporary file and moved into place (a failed pack leaves
the previous copy whole). Which files it wrote is recorded in `mirrors.json`; it overwrites and
deletes **only those**. A `.inknote` you put in the same folder - even with the same title - is never
touched, and the copy takes another name (`Title (2).inknote`). Names recorded in a damaged or
tampered `mirrors.json` that are not plain file names are ignored (checked on a real file system,
where `..` means something). A trashed or deleted note loses its copy. Moving the library to
Documents removes the old folder's copies and writes new ones.

*Setting:* Settings → Storage → **Keep a .inknote file for each note** (on by default). It costs
extra space - a note with a large PDF is stored twice - which is why it can be turned off. Turning it
off leaves the existing files where they are.

*Not verified:* the Android side (when the copy is written on leaving a note, the tap in a file
manager) has never run on a device. 19 tests cover the copy logic and 5 the open-or-copy decision.
