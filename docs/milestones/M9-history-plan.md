# Version history: plan (milestone 9, part 2)

> Carried out task by task, tests first. Spec: [section 2 of the design](M9-sync-history-lock-design.md).

**Goal:** go back to how a note was: look at it, restore it, or copy it out as a new note.

## Decisions

- **A version is what was in the note, without its past**: the objects that were there and their fields, no
  stamps and nothing deleted. One small ZIP, `versions/<id>.version`, in the note's folder. Strokes and
  pictures are not copied; the note keeps every file a version names.
- **Kept when** a note is left, when the app is hidden with it open, when it is opened and is not as the
  last version says (changed by sync, or before there was history), when it is named, and before a restore.
  Not kept when nothing changed or the note is still empty.
- **Thinned** each time one is kept: all of today, the last of each day for 30 days, the last of each week
  after that. Named ones and the newest always stay.
- **Restoring is one ordinary edit**: undo takes it back, and sync carries it. A recording being made is left alone.
- **History is this device's own.** It is not synced and not in an exported `.inknote`: that is the note, not
  its past, and would grow with every version.
- **Looking at a version** uses the drawing of exports over a read-only note.

## Tasks

- [x] 1. `VersionContent`, `VersionFiles`, `VersionThinning`, `NoteHistory` in `core/format`; packages leave
  versions out; garbage collection asks versions, and undo, before it deletes. Tests.
- [x] 2. The app keeps versions (open, leave, hidden). The history screen: list, pages, restore, copy, name,
  delete; from the note's menu and the library's. English and Czech. Tests.
- [x] 3. Docs, a look at the screens, mutation checks, full run, push.
