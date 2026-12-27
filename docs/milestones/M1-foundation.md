# Milestone 1 — Foundation

**Scope from the spec:** KMP project setup; document model as an operation log; the native
`.inknote` format with round-trip tests; library (folders, sort, trash); autosave; light/dark theme.

**Delivered:** all of it, plus procedural background rendering and `.inknote` import/export, which
were pulled forward because without them the foundation is invisible — see
[§5](#5-scope-i-pulled-forward-and-why).

| | |
|---|---|
| Tests | 184, all passing (`./gradlew :core:jvmTest`) |
| Shared core | 42 Kotlin files, 1 SQLDelight schema |
| Android app | 13 Kotlin files |
| Lines | ~7 700 main, ~3 400 test |
| Build | `./gradlew :androidApp:assembleDebug` against Android SDK 36 |

---

## 1. The plan, as executed

Six pieces, in dependency order:

1. **Project skeleton.** Kotlin Multiplatform `:core` targeting Android and the JVM (Apple targets
   behind a flag), `:androidApp` on Compose, a version catalog, a committed Gradle wrapper.
2. **The operation log.** `OpId` and Lamport clocks, `FieldValue`, two operations, fractional
   indexing, the `DocumentState` reducer, a typed mutation API, undo/redo by appending inverses.
3. **The file format.** Varints and CRC-32, the binary stroke codec, the framed append-only
   journal, snapshots, a portable ZIP reader/writer, the working-directory layout, `FORMAT.md`.
4. **The library.** A SQLDelight schema and repository for nested folders, notes, tags, five sort
   keys and a 30-day trash.
5. **Autosave.** Durability on the commit path; snapshot compaction on a timer.
6. **The app.** Material 3 theming with Material You, the library screen, note creation, an editor
   that exercises the model, and the `.inknote` file association.

## 2. Files created

<details>
<summary><strong>Shared core</strong> — <code>core/src/commonMain/kotlin/com/example/noteapp/core/</code></summary>

| Area | Files |
|---|---|
| Identity | `AppInfo.kt` |
| Primitives | `common/` — `Base62`, `Clock`, `Crc32`, `Deflate`, `Ids`, `NoteJson`, `Varint` |
| Operation log | `oplog/` — `OpId`, `Operation`, `OpCodec`, `FieldValue`, `FractionalIndex`, `StructuralFields`, `DocumentState` |
| Document | `doc/` — `Geometry`, `ArgbColor`, `Specs`, `Fields`, `BackgroundResolution`, `NoteDocument`, `NoteEditing`, `NoteViews` |
| Undo | `undo/` — `OpIntent`, `UndoManager` |
| Format | `format/` — `StrokePoints`, `StrokeCodec`, `Journal`, `NoteManifest`, `DocumentSnapshot`, `NoteStore`, `NoteSessions`, `zip/` (`ZipBasics`, `ZipReader`, `ZipWriter`) |
| Library | `library/` — `LibraryModels`, `LibraryRepository`, and `sqldelight/.../Library.sq` |
| Autosave | `autosave/AutosaveController.kt` |
| Settings | `settings/` — `AppSettings`, `SettingsStore` |
| DI | `di/CoreModule.kt` |
| Platform (shared JVM/Android) | `jvmSharedMain/.../platform/JavaDeflate.kt` |

</details>

<details>
<summary><strong>Tests</strong> — 17 files</summary>

`TestSupport`, `PrimitivesTest` (varint, CRC-32, base62), `FractionalIndexTest`,
`DocumentStateTest`, `DocumentConvergenceTest`, `UndoRedoTest`, `NoteDocumentTest`, `GeometryTest`,
`StrokeCodecTest`, `JournalTest`, `ZipTest`, `ForwardCompatibilityTest`, `NoteStoreTest`,
`SettingsStoreTest`, `AutosaveControllerTest`, `NoteSessionsTest`, plus `jvmTest/` — `LibraryRepositoryTest` (real
SQLite) and `ZipDeflateTest` (real DEFLATE, and it writes the package `scripts/verify-package.sh`
checks).

</details>

<details>
<summary><strong>Android app</strong> — <code>androidApp/src/main/kotlin/com/example/noteapp/</code></summary>

`NoteAppApplication`, `MainActivity`, `di/AndroidModule`, `ui/AppRoot`,
`ui/theme/` (`Color`, `Theme`, `Type`), `ui/library/` (`LibraryViewModel`, `LibraryScreen`,
`NewNoteDialog`), `ui/note/` (`NoteEditorViewModel`, `NoteEditorScreen`, `PageSurface`), plus the
manifest, strings, themes, locale config and an adaptive launcher icon.

</details>

<details>
<summary><strong>Docs and tooling</strong></summary>

`README.md`, `FORMAT.md`, `docs/ARCHITECTURE.md`, `docs/DEPENDENCIES.md`, `KNOWN_ISSUES.md`,
this file, `scripts/verify-package.sh`, `config/app-config.example.properties`,
`local.properties.example`, the version catalog and the Gradle wrapper.

</details>

---

## 3. Decisions worth reviewing

These are the ones that are expensive to reverse. Fuller reasoning is in
[ARCHITECTURE.md](../ARCHITECTURE.md) and [FORMAT.md](../../FORMAT.md).

### 3.1 The entire model is two operations

`create` and `set`, where `set` is last-writer-wins. Deletion, parenting and ordering are all
fields. That makes the document a map of objects of LWW registers — a provably convergent
structure, which is what milestone 13 needs. `DocumentStateConvergenceTest` replays thousands of
randomised histories in random permutations and asserts byte-identical results.

### 3.2 A note is not a ZIP while it is open

This is the biggest deviation from a literal reading of the spec, and it is deliberate. §9 of the
spec describes `.inknote` as a ZIP container, and [FORMAT.md](../../FORMAT.md) keeps that exactly
for export, import, sync and backup. But editing a ZIP means rewriting the archive on every pen
lift — tens of megabytes for a 200-page note — which cannot coexist with "never lose data" and "pen
feel" at once. So an open note lives unpacked in a working directory with an append-only journal,
and the ZIP is produced on demand. **If you would rather the on-disk form were always a ZIP, this is
the decision to push back on.**

### 3.3 Appending uses ordinal-derived order keys

A naive fractional index grows one character per ~60 appends. For the 10 000-stroke note in the
acceptance criteria that is 300-character order keys — megabytes of position data. Appends therefore
derive their key from the operation's Lamport counter, encoded behind a digit-count prefix, which
grows logarithmically: the 20 000th append still has a 5-character key. Midpoint keys are still used
for inserting at a position. *This was caught by a failing test, not by inspection.*

### 3.4 The library index is disposable

Every column is derived from a note's manifest, and the index is rebuilt from disk for any note it
does not know about. A lost or corrupt database costs a rescan, never a note — and sync never has to
merge database rows.

### 3.5 The ZIP container is hand-written

The one place the project's "prefer a maintained library" rule is knowingly broken, and
[DEPENDENCIES.md](../DEPENDENCIES.md) records why: a note exported on one device must open
*identically* on another, iOS and Windows are coming, and letting each platform's zip
implementation choose its own compression level, entry order and metadata would break the
deterministic packaging sync depends on. DEFLATE itself is `java.util.zip`, behind an interface.

### 3.6 No `expect`/`actual` in the shared core

Clock, filesystem and compression are injected. The whole core therefore tests against an in-memory
filesystem with no emulator, and milestones 11–12 supply four small things rather than a parallel
set of `actual` declarations.

### 3.7 One writer per note, enforced centrally

An open note owns a journal handle and a clock, so two handles on one note is corruption. I found
this in my own UI while wiring it up — renaming from the library would have opened a second writer
on a note the editor already had open. `NoteSessions` reference-counts holders so there is exactly
one writer and one autosave loop per note, and a rename reaches the live document instead. Milestone
5 needs this anyway, since the same note can be open in two panes.

### 3.8 Points, not pixels

Everything positional is stored in typographic points, with infinite-canvas objects anchored to a
tile index plus a local offset. A `Float` alone loses sub-pen precision a few hundred thousand
points from the origin.

---

## 4. Risky or ambiguous — flagged for your decision

| # | Concern | What I did | What I need |
|---|---|---|---|
| 1 | **The working directory vs. "a ZIP container"** (§3.2) | Unpacked while open, ZIP for interchange, both specified in FORMAT.md | Confirm this is acceptable. It is the one place I departed from the spec's letter. |
| 2 | **LWW does not merge concurrent text editing** | Built the convergent part now; reserved the operation space for a sequence CRDT | Nothing yet — but milestone 4 must budget for an RGA, and milestone 13 depends on it. Flagging early because "the model is a CRDT" is only true for non-text objects today. |
| 3 | **4 ms pen latency is not a software-only target** | Architecture avoids locks and allocation on the input path | Accept that this can only be *measured* on a Galaxy Tab S, in milestone 2/10. It is unverified, not met. |
| 4 | **`androidx.ink` is alpha** | Strokes stored engine-neutrally; `InkEngine` interface planned for milestone 2 | Awareness: its API may change under us. The file format will not. |
| 5 | **Flush, not fsync** | Flush per transaction — survives app kill, not power loss | Confirm this trade is right. Per-stroke `fsync` costs milliseconds. |
| 6 | **No device or emulator here** | JVM unit tests only; the APK compiles but has not been run | Someone with a Galaxy Tab should install the debug APK and sanity-check the library and editor. No instrumented tests exist yet. |
| 7 | **Spec says "Protobuf or CBOR" for strokes; the journal is JSON** | Strokes *are* a packed binary codec. The operation journal is JSON because operations are small (geometry is referenced, not inlined) and a damaged note stays repairable by hand | Confirm, or I will switch the journal to CBOR. |
| 8 | **Time-tracking columns exist but are unused** | Added to the schema now to avoid a migration in milestone 8 | None — just so the unused columns are not a surprise. |
| 9 | **Zip64 absent** | Writer fails loudly above 4 GiB | Fine until audio and PDFs exist; milestone 7. |
| 10 | **Android auto-backup disabled** | A note library exceeds the 25 MB quota, so it would protect only part | Confirm. Until sync lands, `.inknote` export is the only off-device copy. |

Two spec points I read as settled rather than ambiguous, but am stating in case I read them wrong:
every note has **at least one page object even in the infinite modes** (so renderers need no
per-mode special case), and `modifiedAt` is kept in the **manifest, not the operation log**
(wall-clock time must never decide which edit wins).

---

## 5. Scope I pulled forward, and why

Two things not strictly in milestone 1:

* **Procedural background rendering** (`PageSurface`). Milestone 1 would otherwise have no visible
  output at all, and this validates that the units, paper sizes and dark-mode inversion actually
  work. All eight patterns render.
* **`.inknote` import/export and the file association.** The format is milestone 1's deliverable;
  being unable to get a note in or out of the app made it untestable by hand.

Both are small and milestone 2 builds directly on them. Nothing else was pulled forward — in
particular there is deliberately **no ink**, no zoom and no typed text.

---

## 6. Verification

```bash
./gradlew :core:jvmTest                                  # 184 tests
./gradlew :androidApp:assembleDebug                      # debug APK
./gradlew :core:jvmTest --tests '*ZipDeflateTest*' && ./scripts/verify-package.sh
```

### What the tests actually cover

| Property | Test |
|---|---|
| Any permutation of a history converges | `DocumentConvergenceTest` — 30 random histories × 5 permutations, comparing full state and content hash |
| Partial histories converge after exchange | `DocumentConvergenceTest` |
| Replay is idempotent | `DocumentConvergenceTest`, `NoteStoreTest` |
| Out-of-order delivery loses nothing | `DocumentStateTest` |
| Order keys stay short and always subdivide | `FractionalIndexTest` — 20 000 appends, 120-insert fuzz |
| Stroke geometry round-trips within quantisation | `StrokeCodecTest` — fuzz over channel combinations and lengths |
| Realistic ink costs under 8 bytes per sample | `StrokeCodecTest` (measured: ~4.3) |
| A torn journal loses exactly one transaction | `JournalTest`, `NoteStoreTest` |
| A snapshot overlapping its journal does not duplicate work | `NoteStoreTest` |
| Shared geometry survives page duplication and erasure | `NoteStoreTest` |
| Packing is byte-deterministic | `ZipTest`, `NoteStoreTest` |
| Unknown operations, keys, value types and envelope keys all survive a save | `ForwardCompatibilityTest` |
| Trash expires at 30 days, not before | `LibraryRepositoryTest` |
| Re-indexing preserves folder, favourite and cover | `LibraryRepositoryTest` |
| Titles sort naturally ("Lecture 2" before "Lecture 10") | `LibraryRepositoryTest` |
| Redo after undo restores a stroke rather than silently doing nothing | `UndoRedoTest` |
| Two holders of one note share one live writer | `NoteSessionsTest` |

### External check

`scripts/verify-package.sh` runs the system `unzip` and Python's `zipfile` over a produced package,
then re-reads the JSON with a parser that knows nothing about this project. Current output:

```
entries: 42, all CRCs OK
manifest: version=1 note=sample0000000001 title='Sample note' mode=PAGED pages=2 strokes=40
document: 43 objects, watermark=169@actorAAAAAAA
every field carries a stamp
geometry: 40 stroke files, 10443 bytes uncompressed, magic OK
compressed payload: 5535 bytes
```

A 40-stroke, 2-page note is 11 KB packed.

---

## 7. Known issues

See [KNOWN_ISSUES.md](../../KNOWN_ISSUES.md). The summary: no pen input yet (milestone 2); LWW does
not merge concurrent text; durability covers app kill but not power loss; no Zip64; undo history is
per session; and the latency and large-note performance criteria are **unverified** because this
environment has no device.

## 8. Suggested order for review

1. [`FractionalIndex.kt`](../../core/src/commonMain/kotlin/com/example/noteapp/core/oplog/FractionalIndex.kt) and [`DocumentState.kt`](../../core/src/commonMain/kotlin/com/example/noteapp/core/oplog/DocumentState.kt) — the model everything rests on.
2. [`FORMAT.md`](../../FORMAT.md) §1 and §5 — the working-directory decision and the durability argument.
3. [`NoteStore.kt`](../../core/src/commonMain/kotlin/com/example/noteapp/core/format/NoteStore.kt) — write ordering and the snapshot/journal overlap.
4. [`DocumentConvergenceTest.kt`](../../core/src/commonTest/kotlin/com/example/noteapp/core/oplog/DocumentConvergenceTest.kt) — whether the convergence claim is actually tested.
5. §4 above — the ten flagged items.

---

## Where the library lives (changed after milestone 6)

Originally in the app's private `filesDir/library`, which only the app can see. It is now chosen at
startup by `StorageStartup` from three places: **`Documents/NoteApp`** (visible to the Files app and
over USB, needs "All files access", Android 11+), the app's own folder on shared storage, or private
storage. The folder's contents are exactly the layout described in [§2](#2-files-created) - `notes/`,
`settings.json`, `templates.json`, `workspace.json`, since then also `locks.json`, `library.json` and `used-by.json` - with nothing wrapped round them, so it can be
copied as it is. The rules are `LibraryPlacement` (shared, tested), the move is `LibraryMigration`
(shared, tested: copy, byte-for-byte compare, atomic rename, then delete; never overwrites), and the
dependency container is started only once the place is settled. See
[KNOWN_ISSUES](../../KNOWN_ISSUES.md#where-the-notes-live-and-the-permission-that-costs).

