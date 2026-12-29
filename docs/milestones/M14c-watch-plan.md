# Milestone 14c: notes on a Galaxy Watch (plan)

Built, not yet tried on a real watch: [how to use, install and try it](../WATCH.md). To look at chosen notes on the wrist, and nothing else.

## What it does

* **Choosing:** *Show on watch* in a note's menu. Nothing goes to the watch without it. The choice travels with sync, so it can be made on a tablet.
* **On the watch:** a list of the chosen notes, most recently changed first. A tap opens one.
* **Reading:** a page opens whole. A tap on a part of it zooms in there, a drag moves, a double tap shows the whole page again. The bezel or
  crown goes from page to page, and moves up and down while zoomed in. An endless note opens showing all that is on it.
* **Kept on the watch**, so it can be read with the phone away. Switched off, trashed or locked, a note is taken off the watch when the phone next reaches it.
* **Locked notes** are never sent, and cannot be chosen.

Not in it: writing, changing, deleting, checklists, recordings, tiles, showing the text by itself.

## How

* A watch is paired with a phone, not with a tablet. Notes from a tablet come to the phone by sync, and from there to the watch.
* The phone draws each page as a picture, sharp enough for zooming in, and sends it by the Wearable Data Layer, again only when the page has changed.
  The other way, the whole note engine on the watch, would be sharper when zoomed in, but bigger, slower and harder on the battery.
* A module of its own, `watchApp`, for Wear OS 3 and later: Galaxy Watch 4 and newer. Older ones have Tizen. The Data Layer needs
  the same application id and the same signing key as the phone app.
* New libraries: Compose for Wear OS (Apache 2.0) and `play-services-wearable` (Google's own terms, free of charge). To be entered in DEPENDENCIES.md.

## Done when

* Tests: choosing, choosing by sync, what is sent and when, a changed page, taking a note off, a locked note, the list and the zooming on a round screen.
* Steps for installing it over Wi-Fi are written down.
* On a real watch, by the owner: how it reads, scrolls and what it does to the battery.
