# Milestone 13 — writing together over your own server

How to use it: [WRITE-TOGETHER.md](../WRITE-TOGETHER.md). Decided without asking, as asked for; what could have been
decided otherwise is in the last section.

## What is built

| Part | Where |
|---|---|
| The invitation, the messages and their sealing, one device's part in a meeting | `core/live` |
| The server: rooms, who may begin one, passing on | module `server`, a program of its own and part of the computers' app |
| Which notes are shared, while they are looked at; the sheet, joining, the others' pens | `together` and `ui/together` in the app |

### Why there is no new way of merging

A note is a log of changes, and sync already merges two of them in any order. Here the same changes go over a wire as
soon as they are made. Nothing in the file format is new, and a note that is written together also syncs to one's own
cloud: what a friend writes on the tablet is on one's own phone after the next sync.

### What keeps it from losing anything

* A message with changes says what they follow on from (`before`) and what the sender has after them (`after`). Whoever
  misses something before it **does not take it in**, but asks for all of it. Otherwise the note would claim to have what
  it has not, and nobody would ever send it again.
* A line's points come before the change that names them, in the same message. A picture comes after, is asked for by its
  name, and its name is the checksum of what is in it.
* Everybody says what they have when they meet. Whoever has less asks one of those who have more; if there is no answer in
  15 seconds, another.
* Two people typing in the **same paragraph at the same moment**: one text wins, the other is kept and offered, as with
  sync. Handwriting never comes to this. Letter by letter merging would need a new kind of text in the file format.
* The server says every 15 seconds that it is there. A device that hears nothing for 50 seconds connects again.

### What is measured

On one computer, with the real server in between: **12 ms** from a finished line to the line being in the other's note. A
line is sent when it is finished, not while it is drawn; the other's pen is shown meanwhile, about 15 times a second.
Nothing is looked at or sent while nobody else is there, so writing alone is as it was.

## Found on the way

**The last save of a closing note could come after the note was opened again**, on every device and long before this
milestone. It could write an older note over the newer one, delete the journal of what was written since, or delete lines
it did not know of. It needed a note to be closed and opened within the same few milliseconds. Closing is now one step
that nothing gets between, and a closed note deletes nothing (`LateSaveTest`).

## Tested

Two and three people; losing the connection, single messages and the network itself; 450 lines at once; pictures larger
than one message; undo; typing at once; locking a shared note; nonsense from somebody who has the invitation; together
with sync; guessing the password; a full server; a slow device. All with a stand-in for the server, and the main ones with
the real one. 15 of 15 deliberate mistakes in the code are noticed by the tests.

## Not tested

Two real devices. A real wireless network with its interruptions. iPad: the code compiles, nothing more. How it feels.

## Chosen, and could be otherwise

* A meeting lasts while the note is open, not in the background: it saves battery and nobody writes unseen.
* A line appears when it is finished. Showing it as it grows is possible, and costs twenty times the messages.
* Everyone who is invited may write. There are no spectators.
