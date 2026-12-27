# Sync Implementation Plan (milestone 9, part 1)

> Carried out task by task, tests first. Steps use checkboxes for tracking.

**Goal:** the same notes, folders and trash on every device, through Google Drive or OneDrive.

**Architecture:** every device writes its own immutable *segments* to a storage that can only list,
read, write and delete; merging uses the document's existing last-writer-wins registers. All of it is
in `core/sync` and tested with in-memory storages and simulated devices; Android adds sign-in,
network state, scheduling and screens.

**Tech stack:** Kotlin Multiplatform, Okio, Ktor client 3.3.3 (Apache-2.0; OkHttp engine on Android,
MockEngine in tests), play-services-auth 22.0.0 (Google's terms, Drive sign-in only), AppAuth 0.11.1
(Apache-2.0, OneDrive), WorkManager 2.11.2 (Apache-2.0).

**Spec:** [M9-sync-history-lock-design.md](M9-sync-history-lock-design.md)

## Global constraints

- minSdk 29. The library database's schema does not change. FORMAT.md's note format does not change.
- No keys, client ids or account names in the repository or in logs.
- Nothing merges into an open note within 1.5 s of the pen touching.
- Everything read from a storage is untrusted: names validated before becoming paths, sizes bounded.
- Strings in English and Czech.

## Review focus

1. A copied library folder gives two devices one identity → the second takes a new one. (Task 1)
2. The app is killed between any two steps of a sync → the next run finishes with nothing lost. (Task 5)
3. The cloud folder is emptied by hand → everything is sent again, nothing deleted here. (Task 5)
4. The library folder is unreadable for a while → no deletions are sent. (Task 6)
5. A picture arrives after the note that shows it → the note opens, and fills in later. (Task 5)

## Files

| File (`core/.../core/`) | Holds |
|---|---|
| `oplog/VersionVector.kt` | what a copy has seen, per device |
| `oplog/DocumentState.kt` | `versions()`, `operationsBetween()` |
| `settings/DeviceIdentity.kt` | whether this install may use the stored identity |
| `sync/Segment.kt` | a segment's file form and its name |
| `sync/SyncStorage.kt` | the interface every storage implements; `SyncProblem` |
| `sync/SyncMemory.kt` | what is remembered between runs |
| `sync/NoteSync.kt` | one note: send, fetch, merge, fold |
| `sync/LibrarySync.kt` | folders, favourites, trash, icons |
| `sync/TextConflicts.kt` | paragraphs typed twice |
| `sync/SyncEngine.kt` | one whole run, in order, with its report |
| `sync/DriveStorage.kt`, `sync/OneDriveStorage.kt` | the two web services |

| File (`androidApp/.../noteapp/sync/`) | Holds |
|---|---|
| `SyncService.kt` | when to run, state for the screens |
| `NetworkRule.kt` | the three network choices |
| `GoogleAccess.kt`, `OneDriveAccess.kt` | sign-in and tokens |
| `SyncWorker.kt` | the run after leaving the app |
| `../ui/settings/SyncSection.kt` | the settings page |

## Tasks

### Task 1: What a copy has seen, and who is writing
**Produces:** `class VersionVector(Map<ActorId, Long>)` with `covers(OpId)`, `plus`, `isEmpty`, serialisable;
`DocumentState.versions(): VersionVector`; `DocumentState.operationsBetween(after, upTo: VersionVector?): List<Operation>`;
`DeviceIdentity(fileSystem, path).confirm(SettingsStore)`; `NoteStore(clockFloor: (NoteId) -> Long)`;
`OpenNote.merge(ops, modifiedAtMillis)`; `NoteStore.openOrCreateEmpty(id, actor)`.
- [x] Tests: applying `operationsBetween(∅)` to an empty state gives the same `contentHash`; for random
  histories split at a random point, old copy + delta == new copy; unsupported operations travel;
  a stored identity without the private file, or with another, is replaced; a matching one is kept;
  a note reopened with a floor of 90 stamps its next change 91; merging bumps `revision`, survives
  reopening, does not enter undo, and leaves `modifiedAt` at the newer of the two times.
- [x] Implement; run; commit.

### Task 2: Segments
**Produces:** `SegmentName(scope, actor, first, last)` with `path` and `parse(String): SegmentName?`;
`Segment(noteId?, actor, before, after, modifiedAtMillis, operations, strokes: Map<String, ByteArray>, sessions)`;
`SegmentCodec.write(Segment): ByteArray`, `read(ByteArray): Segment`.
- [x] Tests: round trip; names with `..`, slashes, a bad range or a foreign suffix parse to null; damaged
  bytes throw `MalformedSegmentException`; a newer format version throws `NewerSegmentException`; an
  unsafe stroke id is refused.
- [x] Implement over `ZipWriter`/`ZipReader`; run; commit.

### Task 3: Storage and memory
**Produces:** `interface SyncStorage { suspend fun changes(cursor: String?): StorageChanges; read(path): ByteArray;
write(path, bytes); delete(path) }`, `StorageChanges(files, removed, cursor, isEverything)`,
`sealed class SyncProblem` (`Offline`, `SignInNeeded`, `StorageFull`, `TryLater(seconds)`, `Gone`, `Refused`),
`SyncMemory` (load, save, forget) and a test `FakeStorage` with faults on demand.
- [x] Tests: memory survives a reload; a damaged or foreign-account memory file reads as empty.
- [x] Implement; run; commit.

### Task 4: One note
**Produces:** `NoteSync.fetch(id)`, `send(id)`, `fold(id)`; `NetworkAllowance(maxBytes: Long?)`.
- [x] Tests with two and three simulated devices: a new note arrives whole; both edit offline and both
  see both; strokes erased on one side stay erased; nothing is sent when nothing changed; a gap in a
  device's segments waits; sixteen segments fold into one and a device joining later gets the same
  note; time sessions arrive once.
- [x] Implement; run; commit.

### Task 5: A whole run
**Produces:** `SyncEngine.run(allowance): SyncReport(sent, fetched, waitingForWifi, problems, conflicts)`.
- [x] Tests: random edits on three devices with random syncs end identical; a failure at every single
  storage call, then a clean run, ends identical; an emptied storage is refilled and nothing local goes;
  a picture over the allowance is skipped, reported, and arrives when allowed; one unreadable note does
  not stop the others; a sign-in problem stops the run at once.
- [x] Implement; run; commit.

### Task 6: The library
**Produces:** `LibrarySync.localChanges()`, `merge()`, `PurgeLog.record(note/folder)`.
- [x] Tests: folder made, renamed, moved, coloured, given an icon; favourite; trash and restore; purge
  on one removes on the other and from the storage; purge against a later edit keeps the note; rows
  missing without a purge come back; two folders moved into each other do not vanish.
- [x] Implement; run; commit.

### Task 7: The same paragraph twice
**Produces:** `TextConflict(note, paragraph, otherText, atMillis)`, `TextConflicts` store.
- [x] Tests: concurrent typing in one paragraph keeps the newer and records the other; typing in two
  paragraphs, or one after the other, records nothing; using the other text is an ordinary undoable edit.
- [x] Implement; run; commit.

### Task 8: Google Drive
**Produces:** `DriveStorage(client: HttpClient, token: suspend (refresh: Boolean) -> String)`.
- [x] Tests against MockEngine: finds or makes the `NoteApp` folder once; pages through listings; uses the
  change feed after the first; uploads in one request under 5 MB and resumably above; 401 asks for a new
  token once; 403 rate limit and 429 become `TryLater`; storage quota becomes `StorageFull`; two files
  of one name are one path.
- [x] Implement; run; commit.

### Task 9: On the device
**Produces:** `SyncService(state: StateFlow<SyncStatus>)`, `NetworkRule`, `GoogleAccess`, `SyncWorker`;
`AppSettings.sync: SyncSettings(service, network)`; Settings ▸ Sync; a mark per note; the conflict notice;
"waiting for Wi-Fi" in place of a picture.
- [x] Tests (Robolectric): the three network choices against Wi-Fi, metered and none; runs do not overlap
  and a request during a run causes one more; the settings page in both languages; sign-out keeps notes.
- [x] Implement; run; commit.

### Task 10: OneDrive
**Produces:** `OneDriveStorage(client, token)`, `OneDriveAccess` over AppAuth; hidden without a client id.
- [x] Tests against MockEngine as in task 8, with `/special/approot` and its change feed, and upload
  sessions over 4 MB.
- [x] Implement; run; commit.

### Task 11: Finish
- [x] `docs/SYNC-SETUP.md`: registering with Google and Microsoft, step by step. README, KNOWN_ISSUES,
  ARCHITECTURE, DEPENDENCIES. Mutation checks on the guards. Full run. Push.
