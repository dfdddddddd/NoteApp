# Milestone 12 — Windows and Linux

> **Status: runs on both; not yet tried on a real Windows computer or with a real pen on either.**
> The Linux app was driven by hand on a virtual screen. The Windows app was started under Wine, where a note
> was made, drawn in, closed and opened again.

## 1. What was decided

* **The same screens, not a second app.** The Compose screens moved from Android's source set to
  `androidApp/src/commonMain`. A computer adds a window, files, a folder for the notes and a PDF reader. What is
  put right in a screen is put right everywhere, and the iPad version starts from the same place.
* **The same notes.** A note made on one system opens on the other: `.inknote` files are written and read
  by the shared core.
* **What a system cannot do is not shown.** `platform/Screen.kt` has a list, `Features`; menus and settings ask it.

## 2. Where things are

| | |
|---|---|
| `commonMain` | every screen, the texts and the icons (`composeResources`), `appModule` |
| `androidMain` | S Pen, ML Kit, recorder, Android's PDF writer, sign-in, biometrics |
| `skikoMain` | what every system without Android shares: back, notices, typing into the page |
| `desktopMain` | the window, file windows, folders, one app at a time, PDFBox, language |

Notes are in `Documents/NoteApp`. Settings and the library's list are in `%APPDATA%\NoteApp` on Windows and in
`~/.local/share/noteapp` on Linux. Starting the app a second time brings the first window forward.

## 3. Mouse and keyboard

| | |
|---|---|
| Wheel | scrolls; with Shift sideways, with Ctrl zooms at the pointer |
| Middle button held | moves the page |
| F11 | full screen and back |
| Esc | closes the menu or sheet on top; it does not leave a note |

## 4. Not in it

* **Reading handwriting.** Google's library is for phones only, so new writing is not found by the search. What a
  tablet has read travels with the note and is found.
* **Recording sound.** Recordings made on a tablet are not played either.
* **Fingerprint** for locked notes. The password and the twelve words work.
* **Lines in an exported PDF.** Pages are pictures of 300 dots an inch, so they are sharp on paper but larger, and
  the text in them cannot be selected. An imported PDF keeps its own page underneath.

## 5. Sync

The same sync as on a tablet, with Google Drive or OneDrive ([setting it up](../SYNC-SETUP.md#a-computer-windows-or-linux)).
Only signing in is a computer's own (`desktopMain/sync`):

* The browser opens and comes back to an address on this computer that exists only while signing in
  (`BrowserAnswer`), as Google and Microsoft ask of desktop apps, with PKCE and a random `state`. No password passes through the app.
* What is kept is the lasting token. On Windows it is encrypted for this Windows user (DPAPI). **On Linux it is a file only
  its owner can read, not encrypted:** the keyrings differ from desktop to desktop, and some systems have none.
* What the app is known by comes from the build or from a file the person puts into `sync-setup`.
* Signing out forgets the token on this computer. It is not withdrawn at Google, because that could sign out the tablet too.
* Closing the window hides it, and the app lives on for at most 30 seconds for a last run; started again
  meanwhile, its window comes back. On Linux it then ends with `_exit`, because the graphics library's own tidying up
  sometimes waited for ever after a hidden window and left the app running unseen (seen under Xvfb).

## 6. Packages

```bash
./gradlew :androidApp:run            # try it
```

```bash
./gradlew :androidApp:packageDeb     # Linux, on Linux (needs fakeroot)
```

```bash
./gradlew :androidApp:packageMsi     # Windows installer, on Windows
```

The `.deb` uses the libraries of the system it was made on: made on Ubuntu 24.04, it installs on that and newer and on
what is built on them, such as Mint 22, and not on Debian or Fedora. There, `:androidApp:run` works.

`scripts/windows-zip.sh` puts together a Windows folder on Linux, from a Windows JDK given to it: unzip and
start `NoteApp.exe`. It is for trying out. It is not signed, so Windows warns the first time. 

**The installer** is made by GitHub on a Windows computer, whenever the number in `androidApp/windows/BUILD-REQUEST` is changed
(`.github/workflows/windows.yml`). That run also installs it, starts the app, takes a picture of it and removes it again. It is under *Artifacts* of
the run as `windows`. It installs for one person without an administrator, adds NoteApp to the Start menu, and opens `.inknote` files.
It is not signed, so Windows warns: *More info*, then *Run anyway*. It knows no OneDrive or Google registration; that goes into
`%APPDATA%\NoteApp\sync-setup` ([how](../SYNC-SETUP.md#a-computer-windows-or-linux)). Notes stay when the app is removed.

## 7. What was checked

* 42 tests of its own (`:androidApp:desktopTest`), and all those of the core and of Android's side, which go through the
  same screens.
* On Linux by hand: drawing, typing, wheel, zoom, moving, settings, Czech, exporting a PDF, bringing one in; installing the `.deb`,
  starting it from there and removing it.
* On Windows under Wine 9: starting, a new note, drawing, closing, opening again. Wine lacked a network function
  Java uses for random numbers and had no fonts; both were got round **in that test copy only**.

* Sync: signing in against a pretended Google and Microsoft, two computers sharing a note through a cloud in memory,
  and, from the running Linux app, a made-up registration that the real Google refused. Windows' encryption under Wine.

**Not checked:** sync with a real account, a real Windows computer, pen pressure (whether Windows and Linux pass it on to the app is not
known), screens with different scaling, screen readers.
