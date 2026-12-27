# Note lock: plan (milestone 9, part 3)

> Carried out task by task, tests first. Spec: [section 3 of the design](M9-sync-history-lock-design.md).

**Goal:** a locked note can be read only by somebody who has the password or the twelve words: on the
tablet, in its `.inknote` copy and in the cloud.

## Decisions

**Keys.** A *vault* is a random 256-bit key and two ways to get at it: wrapped by the password
(PBKDF2-HMAC-SHA256, 600 000 rounds) and by the recovery code (whose 128 random bits need no stretching).
Changing the password wraps the key again and touches no note. Two devices that each locked something before
they first synced have two vaults; a password is tried on all of them, and notes stay with their own.

**Files.** Every file of a locked note is sealed (AES-256-GCM, in pieces of 64 KB, so a large PDF is never
whole in memory) except four that hold none of its contents: `manifest.json` (title, dates, counts), `lock.json`
(that it is locked, with the wrapped keys, so that an `.inknote` file can be opened anywhere), `sync.json`
and `sessions.jsonl`. A sealed file says so in its first bytes. Locking is therefore done file by file and can
be cut short anywhere: what was already sealed is known, and the rest is finished later. The journal seals
each entry, so writing costs what it did.

**Working copies.** Android's PDF and audio players need a real file. A sealed one is opened into the app's
private storage, which no other app can read, and removed when the note is closed and when the app starts.

**Not kept for a locked note:** the text for search, the library's picture. It is found by its title.
What handwriting recognition read is sealed with the note.

**Locking again.** The screens close at once when the app is left. The key stays in memory only until the
note is saved and what was written has been sent, a minute at most. Leaving to pick a picture or a place to
save is not leaving, for two minutes. A locked note is not in screenshots or the list of recent apps.

**Sync.** *That* a note is locked is in the library's own changes, readable without the password, so every
device hides it on hearing of it. Its contents are sent sealed; what was there unsealed is replaced and
removed. A device without the key in memory neither sends nor fetches the note's contents: it does so once the
password is entered. It shows a note it has never had by its title. When one device locks a note and another
removes its lock, the later of the two counts. An older app says it needs updating.

**A note locked elsewhere** while this device has no key is hidden here at once, and its files are sealed as
soon as the password is entered. The screen for its contents cannot be opened before that.

## Tasks

- [x] 1. `core/lock`: the crypto the platform supplies, sealed files, the twelve words, vaults and the book of
  them. Tests with the published BIP-39 and PBKDF2 examples.
- [x] 2. The note store: open, write, journal, versions, package, copy; sealing and unsealing a note, open or
  not, and going on after being cut short.
- [x] 3. Sync: the lock in the library's changes, sealed segments and files, replacing what was not sealed,
  notes seen before the password is known.
- [x] 4. The app: locking when left, the open note, search, previews, copies, exports.
- [x] 5. The screens: first lock with the code (copy, PDF, picture, two words asked), asking for the password,
  forgotten password, menus, settings. English and Czech.
- [x] 6. Docs, a look at the screens, mutation checks, full run, push.
