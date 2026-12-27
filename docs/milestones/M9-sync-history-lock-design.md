# Milestone 9 — Sync, version history, note lock: design

> **Status: approved and built.** Three pieces, in this order, each finished (working build, tests,
> README, KNOWN_ISSUES) before the next: **sync**, **version history**, **note lock**.
> The steps are in [the sync plan](M9-sync-plan.md), [the history plan](M9-history-plan.md) and
> [the lock plan](M9-lock-plan.md). The fingerprint was added after it: see
> [ARCHITECTURE](../ARCHITECTURE.md) §3j.

## What was asked

> *Continue with milestone 9. I want OneDrive and Google Drive first, but the ability to add Synology
> or any other NAS later. The locked note first with a password, but later if possible the biometrics.*

> *Go with recovery code (preferably like bitcoin wallets use) that will show the user when locking the
> first note, with the ability to copy, download as PDF, image. For sync, in settings put options:
> Wi-Fi only, Wi-Fi only for big files, and mobile services + Wi-Fi for all.*

Why: the same notes on the tablet and the phone, and a copy that is not on the tablet.

**Goals.** Notes, folders, colours, icons, favourites and the trash are the same on every device. Work
offline is never lost and never blocked. A new kind of storage is one small class.
**Not goals.** Watching each other write (milestone 13). Opening the synced files by hand: the
`.inknote` copies are for that. iPhone (milestone 11). Work or school OneDrive accounts.
**Failure, even if it works.** Losing or silently replacing something written; the pen waiting for sync.

## Approaches

1. **Send whole notes, newest wins.** Simple, and the last device to save destroys the other's work.
2. **One shared file per note, merged and rewritten.** Needs "only if unchanged" writes, which every
   storage does differently and a plain folder does not do at all.
3. **Each device writes its own files, once, and never touches another's.** *Chosen.* Two devices can
   never write the same file, so there is nothing to conflict in the storage; merging happens on the
   device, by the rules the document already has. It asks a storage only to list, read, write and
   delete, which is what makes a NAS cheap to add.

## 1. Sync

**What is sent.** A note is already a set of stamped changes that merge the same way in any order
(ARCHITECTURE §2). A device sends the changes the storage has not got, packed with the strokes they
name, as a **segment**. Pictures, PDFs and recordings go separately, once each, under the name that is
the hash of their content.

    n/<noteId>/<device>.<first>-<last>.seg     changes and strokes; never rewritten
    a/<noteId>/<sha256>.<ext>                  a picture, PDF or recording
    l/<device>.<first>-<last>.seg              folders, favourites, trash, colours, icons
    i/<iconId>.png                             the person's own folder icons

- **What the storage has** is worked out from the segments that are there, not remembered. Files that
  disappear are therefore sent again: the storage repairs itself.
- Many small segments are folded into one now and then, by the device that wrote them.
- **Order on disk:** a note is folded to storage (`fsync`) before its changes are sent, so a power cut
  can never take back something another device has seen. A note's clock never restarts below what it
  has sent, whatever is imported over it.
- **One identity per device.** The identity that stamps changes lives in `settings.json`, in the
  visible library folder. Copying that folder to a phone would make two devices one, and two different
  changes with one stamp cannot be merged. It is now believed only when a private file on the device
  agrees; otherwise the device takes a new one, which costs nothing.
- **Deleting for good** is sent only when the person (or the trash's 30 days) did it, never inferred
  from something being missing. A note edited elsewhere since comes back: an edit beats a deletion.
- **The same paragraph typed on two devices:** the newer wins, and the other text is kept, with a
  notice on the note to copy it, use it instead, or drop it.
- **The library database's shape does not change** - an older build could not open it. What sync has to
  remember is in its own files in the app's private storage, and losing them costs a full comparison.

**When.** On opening the app, on leaving a note, every few minutes while writing, on *Sync now*, and
once more in the background after leaving the app. Merging into an open note waits for the pen to rest.

**Network.** *Wi-Fi only*; *Wi-Fi only for big files* (default; big is over 5 MB); *Wi-Fi and mobile
data for everything*. A phone's hotspot counts as mobile data, because it is. A picture not fetched yet
shows its place, and says it is waiting for Wi-Fi.

**Accounts.** Google Drive: Google's own sign-in on the device, permission `drive.file` - only files
this app made. OneDrive: a browser sign-in, permission `Files.ReadWrite.AppFolder` - only the app's own
folder, personal accounts. Nothing secret is in the repository: Google recognises the app by its
signature; the OneDrive id comes from `local.properties`, and the choice is absent without it.
Signing out stops syncing and leaves the notes on both sides.

## 2. Version history

A version is kept when you finish editing a note, and when you name one. Old automatic versions thin
out (all of today, then one a day, then one a week); named ones stay. Look at any version, restore it
or copy it out as a new note. Restoring is itself a change, so the newer state stays in the history and
undoing it works across devices.

## 3. Note lock

- **One password** for all locked notes. A random key encrypts the notes (AES-256-GCM); the password
  and the recovery code each wrap that key, so either opens them and the password can be changed
  without rewriting notes. The password is stretched with PBKDF2-HMAC-SHA256, 600 000 rounds.
- Encrypted on the tablet, in the `.inknote` copy and in the cloud. The title stays readable; the
  preview, search and handwriting index do not hold a locked note.
- Locks again on leaving the app. Fingerprint can later unwrap the same key.
- **The recovery code is 12 words, made the way Bitcoin wallets make them** (BIP-39: 128 random bits
  and a checksum), from the standard English or Czech list to match the app's language. It is shown
  when the first note is locked, with **Copy**, **Save as PDF** and **Save as picture**, and two of the
  words are asked for before going on. A copied code is marked sensitive, so the keyboard does not show
  it. It is not a wallet and the screen says so: a wallet's own words must not be used here.
- **Said plainly in the app:** without the password and the code, a locked note cannot be opened by
  anyone; and copies made before locking (an exported PDF, an old version in Drive's bin) are not
  locked by it.

## Calls made without asking

Big means over 5 MB. Drive is visible as a `NoteApp` folder rather than hidden, so it can be seen and
removed. Settings, tools and open tabs stay each device's own. Two words are checked, not twelve.
