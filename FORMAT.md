# The `.inknote` format, version 1

This is the normative description of NoteApp's native document format. Everything the app can
export — PDF, DOCX, TXT, images — is generated *from* this; nothing is generated into it.

The format is designed around three commitments, in this order of priority:

1. **A note must never be silently damaged.** Not by a crash, not by a half-finished write, and not
   by being opened on a build that is older than the one that wrote it.
2. **Strokes must re-render perfectly on any device and any future ink engine.** That rules out
   storing rendered paths.
3. **Saving must be cheap enough to do on every pen lift.** That rules out rewriting a container
   file as the unit of save.

---

## 1. Two representations

A note exists in two forms, and the difference matters.

### 1.1 The working directory (what the app edits)

While a note is in the library it lives unpacked:

```
<library>/notes/<noteId>/
  manifest.json              small header: title, counts, timestamps
  document.json              materialised snapshot, one timestamp per field
  journal.oplog              append-only transactions since that snapshot
  strokes/<dataId>.stroke    immutable stroke geometry, binary
  assets/                    images, imported PDFs, audio
  index/                     derived text: search.txt, recognised.json (milestone 8)
  lock.json                  only in a note that is or was locked (§1.5)
  sessions.jsonl             time spent: one JSON session per line (milestone 8)
  thumbnails/
  versions/<id>.version      how the note was earlier, on this device only (§1.4)
```

Saving a stroke appends a few hundred bytes to `journal.oplog` and flushes. Nothing already written
is touched. That is the entire save path.

### 1.2 The package (what `.inknote` is)

For export, import, sync and backup the same directory is packed into a ZIP named `*.inknote`:

```
manifest.json
document.json
strokes/<dataId>.stroke
assets/...
index/...
thumbnails/...
ops/journal.oplog            present only if the journal was non-empty when packed
```

The app snapshots before packing, so in a package produced by this app `document.json` is current
and `ops/` is usually absent. A reader must nevertheless apply `ops/journal.oplog` after
`document.json` if it is present — see §5.3.

**Why not edit the ZIP directly?** Appending one stroke to a ZIP means rewriting the archive. For a
200-page note that is tens of megabytes of I/O per pen lift, which is incompatible with
commitments 1 and 3 at once. The ZIP is an interchange format; the working directory is the
editing format.

### 1.3 Container details

* ZIP32. Entry names are relative, use `/` separators, and are stored as UTF-8 with the
  language-encoding flag (bit 11) set.
* Entries are `STORED` or `DEFLATE`d (method 0 or 8). The writer deflates only when the result is
  actually smaller, which means already-compressed assets stay stored.
* Every entry's CRC-32 is written and is verified on read.
* **Packing is deterministic.** Entry order follows the sorted path list and every timestamp is
  pinned to 1980-01-01, so packing the same note content twice yields byte-identical output. Real
  timestamps live in `manifest.json`, where they are unambiguous and timezone-safe. This is what
  lets sync treat a package hash as an identity and skip re-uploading an untouched note.
* Zip64 is **not** written or read in version 1. A note holding more than 4 GiB, or more than
  65 535 files, cannot currently be packed; the writer fails loudly rather than producing a broken
  archive.

### 1.4 Earlier versions

Each `versions/<id>.version` is a ZIP of two JSON files. They are left out of packages and of sync: a
package is the note, not its past.

* `version.json`: `editedAtMillis`, `keptAtMillis`, `title`, `pageCount`, `strokeCount`, `digest`
  (SHA-256 of `content.json`) and, if a person gave it one, `name`.
* `content.json`: what was in the note and not deleted, as `{ "<objectId>": { "ty": type, "f": { field:
  value } } }` with values as in the document. There are no stamps: going back to a version writes new
  operations.

A version names strokes and assets of the note rather than holding copies, so a file in `strokes/` or
`assets/` may be deleted only when neither the document nor any version names it. A version that cannot
be read counts as naming all of them.

### 1.5 Locked notes

A note is locked when it has a `lock.json` whose `state` is not `REMOVED`:

* `state`: `SEALING` (locked, some files may still be plain), `SEALED`, `OPENING` (the lock was taken off, some
  files may still be sealed) or `REMOVED`.
* `keys`: newest first, each `{ "vault": …, "salt": base64 }`. A file's key is HMAC-SHA256 of the salt with the
  vault's key, so every note, and every lock of it, has its own.
* `vault`: `id`, `revision`, `changedAtMillis`, `salt`, `rounds`, and the vault's 256-bit key sealed twice:
  * `byPassword`, with PBKDF2-HMAC-SHA256 (`salt`, `rounds`) of the base64 of the SHA-256 of the password in
    UTF-8, normalised to NFKC;
  * `byCode`, with HMAC-SHA256 of the recovery code's 16 bytes, keyed with `NoteApp recovery code`. The code is
    written as 12 words by BIP-39. The 16 bytes are used as they are, not BIP-39's wallet seed.

  What is sealed along with them is `NoteApp vault <id> by password`, or `by code`.

`manifest.json`, `lock.json`, `sync.json` and `sessions.jsonl` stay plain. Every other file is sealed, in the
folder and in a package alike:

```
"NOTESEAL"  version = 1  kind  key name (8)  random (16)          the header, 34 bytes
then pieces: length of the plain text (uint32, big-endian), nonce (12), text, tag (16)
```

Each piece is AES-256-GCM. Sealed along with it are the header, the piece's number (uint64, big-endian) and one
byte that is 1 for the last. The key name is the first 8 bytes of the SHA-256 of the key's salt. `kind` 0 is
a file written in one go: pieces of 64 KiB and a last one, without which the file is damaged. `kind` 1 is the
journal: a piece for each flush and no last one, and what is broken at its end is dropped as in §5.2.

A reader that has no password can show the title and must leave the files as they are.

---

## 2. The document model is an operation log

A document is not a tree that gets mutated. It is a **log of operations**, and the tree is what you
get by replaying them.

This is a requirement rather than a preference, because real-time collaboration (milestone 13) and
automatic conflict resolution (milestone 11) both need it, and retrofitting it later would mean
rewriting every feature built on top.

### 2.1 Exactly two operations

```
create  — brings an object into existence with a type and optional initial fields
set     — writes one field, last-writer-wins
```

That is all. Deletion is `set deleted = true`. Parenting is `set parent = <id>`. Ordering is
`set order = <key>`. Moving, recolouring, resizing, erasing and restoring are all `set`.

The document is therefore a **map of objects, each a map of last-writer-wins registers** — a
structure whose convergence is well understood. Two devices holding the same set of operations
materialise the same document regardless of the order they arrived in.

### 2.2 Stamps and ordering

Every operation carries an `OpId`: a Lamport counter plus an actor id.

```
"id": "<lamport>@<actorId>"
```

* **Unique.** An actor never reuses a counter, so an `OpId` names exactly one operation forever.
  This is what makes replay idempotent.
* **Totally ordered.** Compare counter, then actor id. Every device computes the same order.
* **Not wall-clock time.** Two tablets disagree about the time; a user who travels or whose clock
  resets must not be able to make an older edit win.

A `set` lands only if its `OpId` is strictly greater than the one already in the register.

### 2.3 Ordering within a parent

Siblings are ordered by a **fractional index**: a base62 digit string read as the fraction
`0.<digits>`, so plain string comparison is numeric comparison. Inserting between two neighbours
writes a key to *one* object and never touches the others.

Two schemes produce keys, and a single sibling set uses only one of them:

* **Appending** uses the operation's own Lamport counter, encoded as a base62 integer behind a
  digit-count prefix (`"15"`, `"210V"`, `"3100V"`). The prefix is what keeps string comparison
  numeric across lengths. Keys grow logarithmically, so the 10 000th stroke on a page still has a
  5-character key. A key never ends in `'0'`, because `"21"` and `"210"` are lexicographic
  neighbours with nothing between them and such a key could never be subdivided.
* **Inserting at a position** takes the digit-wise midpoint of its neighbours, computed with one
  digit more precision than the longer of the two, which guarantees the result lands strictly
  between them. With no left neighbour the key is `'0'`-prefixed, which sorts below every ordinal.

Ties break on object id. Two devices inserting at the same position offline produce the *same*
key by design; the id tie-break means they still agree on the final order.

### 2.4 Stroke geometry never conflicts

A stroke's samples are written once, at creation, and never mutated. Erasing tombstones the stroke;
partial erasing tombstones it and creates fragments; recolouring writes a field. So the large and
interesting data is append-only and inherently conflict-free.

### 2.5 What the model does not solve

Last-writer-wins registers converge for everything above, but **not** for two people typing in the
same paragraph at once — that needs a sequence CRDT, which arrives with the rich-text work. The
operation schema has room for it: a new operation kind is additive, and §6 explains why an older
build meeting one does not lose data.

---

## 3. `manifest.json`

A small header, readable without touching the document, so the library can list a thousand notes
cheaply.

```json
{
  "formatVersion": 1,
  "writerApp": "NoteApp",
  "writerVersion": "0.1.0-m1",
  "noteId": "sample0000000001",
  "title": "Sample note",
  "canvasMode": "PAGED",
  "createdAt": 1700000000000,
  "modifiedAt": 1700000003500,
  "pageCount": 2,
  "strokeCount": 40,
  "lastWriterActor": "actorAAAAAAA"
}
```

| Field | Meaning |
|---|---|
| `formatVersion` | Version of *this* file layout. See §6. |
| `noteId` | Stable identity. Also the working directory's name. |
| `canvasMode` | `PAGED`, `INFINITE_SCROLL` or `INFINITE_CANVAS`. An unrecognised value degrades to `PAGED`. |
| `createdAt` / `modifiedAt` | Milliseconds since the Unix epoch. **For humans and for sorting only** — never for ordering edits. |
| `pageCount` / `strokeCount` | Cached from the document, for the library list. |

Unrecognised keys are preserved; see §6.

---

## 4. `document.json`

The materialised document at a point in the log, with the stamp that set each field.

```json
{
  "formatVersion": 1,
  "noteId": "sample0000000001",
  "watermark": "169@actorAAAAAAA",
  "objects": {
    "ROOT000000000000": {
      "ty": "note",
      "tys": "1@actorAAAAAAA",
      "f": {
        "title":      { "s": "2@actorAAAAAAA", "v": { "t": "str",  "v": "Sample note" } },
        "canvasMode": { "s": "3@actorAAAAAAA", "v": { "t": "str",  "v": "PAGED" } }
      }
    },
    "aV31Kd8QpL02mXsa": {
      "ty": "page",
      "tys": "7@actorAAAAAAA",
      "f": {
        "parent": { "s": "7@actorAAAAAAA", "v": { "t": "ref", "v": "ROOT000000000000" } },
        "order":  { "s": "7@actorAAAAAAA", "v": { "t": "ord", "v": "17" } }
      }
    }
  },
  "unsupportedOps": []
}
```

* `objects` — object id → `{ ty: type, tys: type stamp, f: { field → { s: stamp, v: value } } }`.
* `watermark` — greatest `OpId` folded into this snapshot. Diagnostics and sync.
* `unsupportedOps` — operations this writer did not understand, carried verbatim. See §6.

### 4.1 The document object

`ROOT000000000000` is a reserved object id of type `note`. It holds note-wide properties and is the
parent of top-level content. Giving the document a real object id removes every special case from
the reducer: note properties are fields, pages are children.

### 4.2 Object types

| Type | Notes |
|---|---|
| `note` | The document object. Exactly one, at `ROOT000000000000`. |
| `page` | Every note has **at least one**, including the two infinite modes, which simply have exactly one with unbounded extent. This keeps `note → page → content` uniform for renderers and exporters. |
| `stroke` | References geometry in `strokes/`. |
| `textBlock` | A flowing text body, or one frame of one. See §4.5. |
| `textBox` | A floating, movable text container. |
| `paragraph` | One paragraph of text. Child of a `textBlock`, `textBox` or `tableCell`. See §4.5. |
| `table` | A table. Holds `tableCell` children. |
| `tableCell` | One cell, which holds `paragraph` children — so a cell is a small text frame. |
| `image`, `pdfPage` | Pictures and imported PDF pages (milestone 6). A picture's fields: `asset` (the file), `transform`, `altText` (what it is of, in the person's words), `locked`, the text anchor, and `crop`: `left`, `top`, `right` and `bottom` of what is shown, as parts from 0 to 1 of the file's width and height before any turn. No `crop` is the whole picture, and so is one that makes no sense. `transform` is the box of the part that is shown, before the turn, with `rotationDegrees` clockwise about its middle. A version from before `crop` shows the whole picture pressed into that box, and keeps the field. |
| `graph` | The graph of an equation, a child of its page in order with the pictures and text boxes there. Fields: `graph` (see §4.6), `transform`, `locked` and the text anchor, all as for a picture. |
| `group` | Things on a page that are moved as one. A child of the page, with no fields of its own: each member, a stroke or anything that floats, names it in its field `group` (a `ref`) and stays a child of the page in its own place in the order. A member whose `group` is deleted, or is on another page, is in none. A group has no groups in it. A version that does not know the type keeps it, shows every member as before, and moves only what was dragged. |
| `audioTrack` | A recording (milestone 8). Child of the note, or, once placed, of its page, in order with the pictures and text boxes there. Fields: `asset` (the file, Opus in Ogg), `audioDuration` (ms), `audioStartedAt` (wall clock), `audioColor`; and, when placed, `transform` (position and size in page points, as for a picture), `locked` and `anchor`. A track with no `asset` was never finished and is ignored. Written by earlier versions: `audioPage` (a reference to the page, with the track still a child of the note), which is turned into a child of that page when the note is opened, and `audioCollapsed`, which is ignored. |

A **stroke** written while a recording ran also carries `audioTrack` (a reference to that track) and
`audioAt` (ms into it at which the stroke began). These are marks, not clock times: a stroke's own
timestamps restart at every boot and cannot be compared with a recording.

A **stroke** that was sent to the back carries `stacked` (a `bool`). With `true` it is drawn at its own place in the
order of the page's children, among the pictures, boxes, tables and the like, and beneath the page's flowing text when
it comes before all of those. Without it, or with `false`, a stroke is drawn over everything that floats, whatever its
place in the order: highlighters first, then other ink, then cover tapes. A cover tape is never `stacked`. A version
that does not know the field keeps it and draws the stroke on top.

**Derived files under `index/`** are rebuildable from the note and may be ignored or deleted by a
reader: `search.txt` (first line `#<modified time it was made at>`, then a space and how the
handwriting was read - `<language>/<method>` - when it was; after it the note's typed and recognised
text and, after a U+001E, other likely readings of the handwriting, one to a line) and
`recognised.json` (what handwriting recognition read, line by line, with the stroke ids behind each
reading, and in `pageStamps` a fingerprint of each page's ink as it was when read). **`sessions.jsonl`** is *not* derived: it is the record of time spent, one JSON object
per line (`startMillis`, `endMillis`, `activeMillis`, `actor`), merged across devices by
`actor@startMillis`; a line that does not parse is skipped.

Types are strings, not an enum: an object of an unknown type is stored, persisted and skipped by
renderers rather than failing the load.

### 4.3 Field values

Values are tagged: `{"t": <tag>, "v": <payload>}`.

| Tag | Payload | Used for |
|---|---|---|
| `nil` | *(absent)* | explicitly cleared |
| `bool` | boolean | `deleted`, flags |
| `int` | number | timestamps, counts |
| `num` | number | measurements |
| `str` | string | titles, enum names, `strokeData` |
| `ref` | string | `parent` and other object references |
| `ord` | string | fractional index (§2.3) |
| `json` | any | compound values: brushes, page sizes, backgrounds, transforms |

Compound values are carried as raw JSON rather than being flattened into the operation schema. Two
payoffs: a new kind of object needs no schema change, and unknown properties *inside* a compound
value survive a round trip automatically because the raw JSON is what gets stored. Editing a
compound value **merges** over the stored JSON rather than replacing it, so changing the spacing of
a background on an old build cannot drop a pattern setting a newer build wrote.

Properties added inside compound values since the first version, all with a default that means "as before":

| Value | Property | Meaning |
|---|---|---|
| brush | `line` | dashes, dots or both in turn (`kind`), how long a dash is and the gap between marks (`dashPoints`, `gapPoints`) |
| brush | `kind: "TAPE"` | a cover tape. A stroke of exactly two samples is a rectangle with that line through its middle and `sizePoints` as its thickness |
| brush | `filled` | of a cover tape whose samples go round a closed shape: everything inside the shape is covered too. An app from before this keeps the mark but draws only the line, so what is inside can be seen there |
| page size | `spaceLeftPoints`, `spaceRightPoints` | paper added beside the page. Coordinates are still measured from the page's own corner, so what is in the space at the left has negative x |

### 4.4 Structural fields

| Field | Value | Meaning |
|---|---|---|
| `parent` | `ref` | Owning object. |
| `order` | `ord` | Position among siblings. |
| `deleted` | `bool` | Tombstone. Absent or `false` means live. |

These three are the only fields the reducer interprets. Everything else is opaque to it.

Coordinates in all other fields are **typographic points (1/72 inch)**. Not pixels: A4 must measure
210 mm when printed and when opened on a device of any density. Infinite-canvas objects are anchored
with a tile index plus a local offset (§7.3).

### 4.5 Text is stored a paragraph at a time

A `paragraph` object holds three fields: `text` (a `str`), `runs` (a `json` list of character-style
runs) and `paraStyle` (a `json` paragraph style). Its position among its siblings is the ordinary
`order` field.

This granularity is forced by §2.1. There are two operations and neither is a character-level edit,
so a text body held in **one** field would be rewritten in full on every keystroke — a forty-page
chapter would put 80 kB in the journal per letter typed. A paragraph per object makes a keystroke
rewrite one object, and paragraph insertion, reordering and deletion fall out of `parent`, `order`
and `deleted` with no new machinery.

The consequence is stated rather than hidden: **two writers editing the same paragraph concurrently
resolve last-writer-wins over the whole paragraph**, not letter by letter. Two writers editing
*different* paragraphs merge correctly, because they are editing different objects — which is what
single-user multi-device sync needs. Character-level merging requires a sequence CRDT and therefore
a change to this section, not a layer above it.

The three fields degrade independently when a reader cannot parse them. Unreadable `runs` give
unstyled text; an unreadable `paraStyle` gives body formatting. The `text` field is the thing worth
saving, so it is the thing that degrades last.

#### List markers

`paraStyle` carries `listKind` - the structural question, which is what an export maps onto `<ul>`
against `<ol>` or onto a DOCX `numFmt` - and, separately, `listMarker`, which says what the markers
are drawn from: filled or hollow circles, squares, dashes, decimals, letters, roman numerals, or
Unicode's enclosed numerals. Keeping them apart means a list can be restyled without the document
changing shape, and a reader that does not recognise a marker style still knows it is looking at an
ordered list.

`listMarker` defaults to `AUTO`, which follows `listLevel`: disc, circle, square for bullets and
decimal, letters, roman for numbers. That default is what makes indenting an item cost one field
write instead of rewriting every item's marker - and it is why almost every stored paragraph omits
the field entirely.

**The numbers themselves are never stored.** Writing "3." on the third item means inserting an item
above it leaves it saying three, and renumbering on insert would rewrite every item below. They are
computed at layout time from one counter per nesting level; `listRestartAt` is the single stored
exception, for an item that deliberately starts a new count.

#### Flowing text across pages

A `textBlock` with no `continuesFrom` is a **chain head** and owns the paragraphs. One *with* a
`continuesFrom` reference to a head is a **continuation frame**: it owns no paragraphs and renders a
later slice of the head's list.

Linked frames rather than moving paragraphs between parents, for the same reason the granularity is
what it is: moving one would turn a keystroke near a page boundary into a reparenting operation,
and a paragraph growing across the boundary would bounce between two parents. A reader that does
not understand `continuesFrom` will draw the head's text on every frame of the chain, which is
visibly wrong but not destructive.

A continuation points at the **head**, never at its predecessor. That keeps resolution O(1) and
means breaking a chain in the middle cannot orphan its tail.

#### Tables

A `table` carries a `tableSpec` holding the column widths and the row count. Row *heights* are not
stored: a row's height is a consequence of what is typed in it, so storing it would mean rewriting
it on every keystroke and it would go stale when the font changed. `rowMinHeightsPoints` is the
user's floor on it.

A merged region is stored **once**, as `cellRowSpan`/`cellColumnSpan` on its top-left cell, rather
than as a list of regions on the table. A span is then one field on one object, so merging is one
write and a cell always knows its own extent. A position inside a merge is resolved by finding the
cell that covers it; there is no placeholder object per covered position, which would otherwise
have to be rewritten on every span change.

Every cell exists from the moment the table is created. A cell that did not exist would have no
identity, so two devices typing into "the empty cell at row 2, column 3" would create two of them
and the table would gain a column.

### 4.6 Graphs are stored as what they are of

A `graph` object's `graph` field is a `json` value:

```json
{
  "equation": "y = a x + b",
  "sliders": { "a": { "value": 2.5, "from": -10, "to": 10 } },
  "left": -10, "right": 10, "bottom": -10, "top": 10
}
```

`equation` is what the person typed, not a parsed form of it: a reader that cannot read it shows the
text and leaves it alone. `sliders` is keyed by the letter's LaTeX name (`a`, `\alpha`, `x_1`). A
letter with no entry stands at 1, between -10 and 10; an entry whose letter is not in the equation is
kept and ignored. The other four say which part of the plane is shown.

No points and no picture are stored. An earlier version of the app does not know the type, so it draws
nothing there, and keeps the object (§6.2).

---

## 5. `journal.oplog`

Append-only transaction log. This is what makes autosave real.

### 5.1 Framing

```
"NOTEJRN1"                       8 bytes, magic
version                          4 bytes, big-endian (currently 1)
frame*                           [length:4 BE][crc32:4 BE][payload:length]
```

One frame holds one **transaction** as a JSON array of operations. A transaction is therefore atomic
on disk: a half-written frame fails its length or checksum test and is discarded whole, never
leaving a stroke with some of its fields applied.

Operations are JSON rather than a packed binary form because they are small — stroke geometry lives
in `strokes/` and is referenced, not inlined — so the journal stays compact regardless, and a
damaged note can be inspected and repaired with a text editor.

### 5.2 Reading a damaged journal

Replay stops at the first frame whose length overruns the file or whose CRC-32 does not match, and
reports how many bytes of damaged tail were found. Everything before that point is intact and is
applied. The reader then truncates the file to the last verified boundary so later appends do not
follow garbage.

A damaged tail is **expected, not exceptional**: it is exactly what force-closing the app mid-write
produces. The lost frame is the transaction that was in flight, which is the "at most one stroke"
the product's acceptance criteria allow.

### 5.3 Why a snapshot and a journal may overlap

Writing a snapshot and trimming the journal are two steps, deliberately not atomic. A crash between
them leaves a journal holding operations the snapshot already contains — and replaying those is a
no-op, because every register carries the stamp that set it and a write only lands if its stamp is
newer. A two-phase commit would buy nothing.

**A reader must therefore always apply `document.json` first and then replay the journal.**

### 5.4 Durability, precisely

`append` flushes to the operating system. That survives the app being killed, because the page
cache belongs to the kernel rather than the process — which is the case the acceptance criteria
name. It is deliberately **not** an `fsync`: that costs several milliseconds per stroke on flash.
The remaining gap is sudden power loss, which can lose recently flushed frames; closing it is a
hardening item, not something to pay for on the pen path.

### 5.5 Write ordering

Stroke geometry is written and flushed **before** the operation that references it. The reverse
order would let a crash leave a note holding a stroke whose points do not exist — a visible hole in
a drawing. This way a crash can only leave an unreferenced geometry file, which is invisible and is
reclaimed by garbage collection.

---

## 6. Compatibility

### 6.1 Versioning

`formatVersion` is bumped only for a change an older reader cannot tolerate. Additive changes — new
fields, new object types, new operation kinds — do **not** bump it, because of §6.2.

A file whose `formatVersion` is newer than the reader's is still opened. Refusing would be worse:
the user would lose access to their note over a property the reader merely did not recognise.

### 6.2 Nothing unknown is ever dropped

An older build must be able to open a note written by a newer one, edit it, save it, and give the
newer build back everything it wrote. Four mechanisms, one per layer:

| Layer | Mechanism |
|---|---|
| Operation kind | An unrecognised `k` decodes to an *unsupported operation* that is stored verbatim, contributes nothing to state, and is written back out — including into `document.json`'s `unsupportedOps`. An old build cannot act on an instruction it does not understand, but it will not destroy it. |
| Keys on a known operation | Collected into an extension bag and re-emitted. A newer build may add `confidence` to a `set`; that survives. |
| Field value type | An unrecognised `t` is kept as an opaque value and re-encoded byte-for-byte. |
| Envelope keys | `manifest.json` and `document.json` preserve unrecognised top-level keys. |

Compound values get this for free (§4.3). Degradation is explicit where it must be: an unknown
`canvasMode` reads as `PAGED`, an unknown object type is stored but not drawn.

Round-trip tests cover each mechanism; see `ForwardCompatibilityTest`.

### 6.3 Where the format refuses to guess

Stroke geometry is the exception. A `.stroke` file whose version is newer than the reader supports
is **rejected** rather than partially read. Unlike a document field, a half-understood stroke would
*draw wrongly*, and silently drawing the wrong thing is worse than declining to draw it.

---

## 7. Binary formats

### 7.1 `strokes/<dataId>.stroke`

One stroke's input samples. The file is named by an independently allocated `dataId`, not by the
stroke object's id, because **geometry is shared**: duplicating a page creates new stroke objects
pointing at the same immutable files, so copying a densely drawn page costs a few hundred bytes
rather than megabytes. A file may be collected only once no live object references it.

```
"INKS"                      4 bytes, magic
version                     varint (1)
flags                       varint   bit0 pressure, bit1 tilt, bit2 orientation, bit3 timestamps
pointCount                  varint
startTimeMillis             zig-zag varint
x[]                         zig-zag varint deltas of round(x * 32)
y[]                         same
pressure[]                  if bit0: deltas of round(p * 4095)
tilt[]                      if bit1: deltas of round(t / (PI/2) * 1023)
orientation[]               if bit2: deltas of round((o + PI) / (2 PI) * 2047)
timeOffsets[]               if bit3: unsigned varint deltas, milliseconds
crc32                       4 bytes big-endian over everything above
```

* **Raw samples, not a rendered path.** A rendered path bakes in one engine's idea of how pressure
  becomes width. Keeping the samples is what lets the same file re-render correctly on
  `androidx.ink`, on PencilKit or a Metal renderer, and on whatever replaces them — and it is what
  makes handwriting recognition, audio replay and pressure-curve editing possible after the fact.
* **Channel-major, not interleaved.** Deltas within one channel are small and regular, which both
  shrinks the varints and compresses better.
* **Absent channels are absent.** A finger reports no tilt; an S Pen does. Storing `null` rather
  than zeros keeps the file honest about what was measured.
* **Quantisation is lossy and bounded.** Positions land on a 1/32 pt grid, about 0.009 mm — two
  orders of magnitude finer than a digitiser resolves. Pressure gets 12 bits where hardware supplies
  8–10. Timestamps are exact, because audio sync depends on them.
* **Size.** Realistic pen input costs about 4–5 bytes per sample with all five channels present.

### 7.2 Varints

Unsigned LEB128. Signed values are zig-zag mapped first (`(v << 1) ^ (v >> 63)`) so that small
magnitudes — which is what deltas are — stay one byte.

### 7.3 Infinite-canvas coordinates

An object on an unbounded canvas is anchored as a packed tile index plus a local offset:

```json
{ "tile": 12884901890, "x": 311.5, "y": 1024.25 }
```

`tile` packs two signed 32-bit indices (x in the high half, y in the low half). Tiles are
2048 pt square, and local offsets are normalised into `[0, 2048)`.

A single `Float` cannot carry an infinite canvas: it has 24 bits of mantissa, so a few hundred
thousand points from the origin the coordinate step grows coarser than a pen sample and strokes
visibly quantise. Splitting into an integer tile and a local float keeps precision uniform however
far the user pans, and the tile index doubles as the spatial key for the tiled renderer.

---

## 8. Reading a note correctly

1. Read `manifest.json`. If `formatVersion` exceeds what you support, continue anyway, but preserve
   what you do not understand.
2. Read `document.json` and materialise the objects, keeping each field's stamp.
3. Replay `journal.oplog` (working directory) or `ops/journal.oplog` (package) if present, applying
   each operation. This is safe even if it overlaps the snapshot (§5.3).
4. Stop journal replay at the first frame that fails verification, and record the damaged tail.
5. Set the local Lamport counter to at least the greatest `OpId` seen, so new edits sort after
   everything already known.
6. Resolve a page's size and background from its own fields, falling back to the note's defaults.

## 9. Writing a note correctly

1. Write and flush any new geometry to `strokes/` **before** the operation referencing it (§5.5).
2. Append the transaction to `journal.oplog` and flush.
3. Occasionally: write `document.json` and `manifest.json` to temporary files, rename them into
   place, then reset the journal. Order matters; overlap is safe, a missing snapshot is not fatal.
4. Re-emit every unsupported operation and every preserved key (§6.2).
5. Collect geometry files no live object references.

---

## 10. `library.json` and `used-by.json`

Both lie beside `notes/`, not in a note. A reader of notes needs neither, and a missing or damaged one is no error.

`library.json` is what the library knows about notes and the notes do not: `folders` (id, name, parent, colour, place in
the order, times, when it went to the trash) and `notes`, by note id (folder, favourite, cover colour, when it was last opened,
when it went to the trash). `writer` is a random mark of the index that wrote it. The app that wrote it has the truth in its
own index and only writes. Any other takes it in once:

* a folder is taken when it is unknown, or changed later than the one it has;
* for a note, the file counts;
* a note changed after it was thrown away is not in the trash.

`used-by.json` holds `app`, the id of the app that uses the library. An app that finds another's id there, and that app installed,
asks before it opens anything, because [a note has one writer](#9-writing-a-note-correctly).

## 11. The files of a backup

A place that holds a backup has these files, all below `b/`. On a WebDAV server every `/` is a `~`. Each is written once and never changed.

* `b/<note id>/<time>.<changes>.<lock>.inknote`: a note as it was when last modified at `<time>`, in milliseconds. `<changes>` stands for
  which changes are in it. `<lock>` is `open`, or names the key a [locked note](#15-locked-notes) is sealed with.
* `b/<note id>/<hash>.<open or sealed>.part`: one file of the note of 1 MB or more, named by the SHA-256 of its bytes as they are stored.
* `b/<device id>.<number>.list`: JSON with the titles, folders and favourites of the notes that device copied. The highest number counts.

Such a package is the one of [1.2](#12-the-package-what-inknote-is) without its big files. `parts.json` in it is a JSON object that gives, for each file left out, its name
in the package and its hash. To make the whole note, put each part back under its name and remove `parts.json`. A package without `parts.json` is whole.
