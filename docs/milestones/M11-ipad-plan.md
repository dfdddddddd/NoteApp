# Milestone 11 — iPhone and iPad: what is decided

> **Status: built, and it writes in a simulated iPad.** A real iPad is next.

## Required: the same notes on both

A note made on Android opens on the iPad and the other way round, and both can be changed and brought
together again. This is a requirement of the milestone and not something for after it.

| What | How it stands |
|---|---|
| File format | `.inknote` is written and read by the shared core, which has no Android in it. Version numbers, unknown fields and merging are the same code. |
| Sync | The core does it. What each system has to bring is the sign-in, and when to run in the background. |
| Moving a note by hand | A `.inknote` file through Files, mail or AirDrop, opened from there. |
| Pen data | A stroke keeps position, time, pressure, tilt and the direction of the pen. The Pencil reports all of them, as altitude and azimuth, which have to be turned into the same units and zero. |
| How a stroke looks | The outline is worked out in the core. Only filling it is new. |
| Locked notes | The format is shared. The encryption itself comes from the system on Android and needs its counterpart. |
| Folders, favourites, trash | `library.json` and the sync file, both from the core. |

**Done when:** one set of test notes, with every pen, text, tables, pictures, PDF pages, recordings, cover
tape and a lock, is written by each app, opened by the other, changed there, and synced back, and nothing is
lost and nothing looks different.

## Different on the iPad

* There is no button on the Pencil to hold for erasing. A Pencil Pro can be squeezed instead, and what that and a
  double tap do is chosen in the settings.
* Handwriting recognition, reading text in pictures and PDF pages come from other libraries there, so words
  found on one device can differ from the other. What was recognised travels with the note.
* A free Apple account installs an app for seven days; a paid one is needed for longer, and for the App Store.

## Decided while building it

| Question | Choice | Why |
|---|---|---|
| Where the notes are | *On My iPad ▸ NoteApp ▸ Notes* in Files | The same as on Android: a folder one can see and copy. |
| Which iPads | iPadOS 16 and newer | Every iPad that takes a Pencil of the second kind has it. |
| Finger while the Pencil writes | Not there, and neither is a hand that stays afterwards | What Android does for the S Pen by itself. |
| Double tap, squeeze | Each has a setting of its own, under Gestures on an iPad; pen and eraser, unless changed. A squeeze can also erase for as long as it lasts | Holding to erase is what the S Pen's button does. |
| Vibration | A Pencil Pro is felt when a shape snaps, unless switched off | A squeeze and a double tap Apple answers by itself. |
| Thickness by pressure | The Pencil's force bent so that an ordinary touch is about 0.4, as on Android | A line should look the same on both. |
| Recordings made here | AAC in `.m4a` | Every Android and computer plays it. |
| Recordings from Android | The same sound, moved into Apple's kind of file as it is opened | Not every iPad opens Ogg. Nothing is encoded again. |
| Pictures from Photos in HEIC | Made into JPEG | Nothing else in the app could read them. |
| Exported PDF | A sharp picture of the writing on each page | As on a computer. Real lines can come later. |
| Locked notes by Face ID or Touch ID | The key is in the system's keychain and is gone when a finger or face is added | The same rule as on Android. |
| Signing in to a cloud | The system's own sign-in window | The app never sees the password. |
| AES-GCM | In Swift, handed to the core | Apple offers it to Swift only. |
| Reading handwriting | Left out at first, now [planned as 11b](M11b-ipad-handwriting-plan.md) | Google's ML Kit for iOS first, because it has Czech and Slovak; Apple's own as the backup. |
| The Xcode project | Made from `iosApp/project.yml` when building | Readable, and nothing to merge by hand. |
