# Progress

What each piece of work has done, what was tested, what still has to be, and what does not work. Every thread keeps its own section.

## Galaxy Watch

_Last updated 29 December 2026. Branch `claude/project-thread-u2kkmw`. The plan is [M14c](docs/milestones/M14c-watch-plan.md)._

### Stage 1: choosing a note

**Done**

- *Show on watch* is in a note's menu, in the library and in the open note, with a tick when it is chosen.
- The choice travels with sync, and is written beside the notes, so a reinstalled app still knows it.
- A locked note does not offer it. Locking a note takes the choice away on every device, and removing the lock does not bring it back.
- English and Czech wording.

**Tested, by automatic tests on a computer**

- Choosing and taking off, in both menus; two devices; locking; three devices doing anything in any order.

**Still to test**

- Choosing on a real tablet and seeing the tick on the phone after a sync.

**Not working, or not there**

- A device with an app from before this ignores the choice. It does not lose it.

### Stage 2: the phone sends the pages

**Done**

- The phone draws every page of a chosen note as a picture, an A4 page 1428 pixels across, and puts it into the Wearable Data Layer, which brings it to the watch when it can.
- It runs by itself a moment after something changes, whoever changed it, and also after the app was left. Only pages that look different are sent again. A new title sends no picture.
- Taken off, thrown away or locked, a note is taken out of the Data Layer. A locked note is never sent, not even one that is locked while it is being sent.
- Without a watch that has the app, nothing is drawn. When the watch app is opened it asks the phone to look.
- An endless note is one picture of all that is on it.
- A page with a photo that is still on its way from the cloud is sent without it and again when it has come.

**Tested, by automatic tests on a computer**

- All of the above up to the Data Layer, with a stand-in for it. That stand-in is the limit: Google's own part has not run.

**Still to test**

- That it arrives, on a real phone and watch, and how long a note of many pages takes.

**Not working, or not there**

- A very large endless note is less sharp: its picture is held to 8 million pixels, so that a phone has the memory to draw it.

### Stage 3: the app on the watch

**Done**

- A new app for Wear OS 3 and later, made first for the 480 pixel round screen of a Galaxy Watch Ultra: a list with the note changed last at the top, and the pages of a note.
- A page opens as large as fits in the circle with no corner cut off. A tap zooms in there, a drag moves, a double tap shows it whole again.
- The bezel or crown goes from page to page, and up and down while zoomed in. The Ultra has only the touch bezel, which can be switched off, so a swipe up or down changes the page too.
- Notes are kept as files on the watch. A page that has changed shows its old picture until the new one is there. What the phone took away is deleted, also while it is open.
- A phone refuses to install the watch app, which has the same id as the phone app and would replace it.
- English and Czech. How to use it, install it over Wi-Fi and what to try: [WATCH.md](docs/WATCH.md).

**Tested, by automatic tests on a computer**

- The list, zooming, dragging, bezel, swiping back, the Back button, a note that is taken off while it is open, pictures that are late, on a round screen of 480 pixels.
- Building the watch app as a test app and as a release.

**Still to test**

- Everything on a real watch: the list is at the end of [WATCH.md](docs/WATCH.md). The connection between a real phone and a real watch has never run.

**Not working, or not there**

- Both apps have to be built on the same computer, or the watch gets nothing: the system goes by the signing key.
- The screen goes dark when the watch decides, also while reading.
