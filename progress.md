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

- Nothing reaches a watch yet: that is stages 2 and 3.
- A device with an app from before this ignores the choice. It does not lose it.
