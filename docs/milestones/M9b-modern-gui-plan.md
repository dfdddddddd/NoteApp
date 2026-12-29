# Milestone 9b — A modern look, and lists that are organised and compact: plan

> **Status: built** - see [the record](M9b-modern-gui.md), which is where it differs. Placed after sync (milestone 9) and before the
> performance, accessibility and release work (milestone 10), so the look is settled before the
> release is signed. It is "9b" so that milestones 10 to 14 keep their numbers.

## 1. What was asked

The app should look more modern, and its lists should be tidier and take less room.

Two things, and the second is the more concrete: **lists** - of notes, of settings, of menu items,
of templates, of pages - that are grouped sensibly and take less room.

## 2. Where the app is now

An honest baseline, because "more modern" starts from what is there:

* **Material 3**, with dynamic colour from Android 12, a light, dark and follow-system theme, and a
  two-step density setting (compact or comfortable). The pieces of a modern look are present; they
  have not been designed *together*.
* **Built feature by feature, never reviewed as a whole.** Every screen since milestone 3 has been
  tested for behaviour and none has been looked at by a person on the tablet. Spacing, type sizes,
  icon style and the weight of buttons were each decided where they were needed.
* **Long, flat lists.** The editor's ⋮ menu runs to about ten items in no particular order; the
  picture's menu has a second row behind "More"; Settings is one long scroll with the gesture
  options (three choices, two sliders and their explanations) as one block; the Insert menu is a
  plain list of nine items; the template picker lists ten built-ins and the person's own one under
  another with no grouping.
* **Chrome from three eras.** Some controls are text buttons, some outlined, some icon-only, and the
  object menu is a custom dark pill - each right for its moment, together not a family.

## 3. What "modern" means here, concretely

A design language applied *consistently*, not a coat of paint:

* **One set of design tokens**: colours, a type scale, spacing steps, corner radii, elevation and
  icon sizes, defined once and used everywhere. Today these are scattered across screens; the
  density setting already shows the right idea (a small set of named sizes) and is extended to cover
  everything.
* **One icon family** at one weight and size, instead of a mixture.
* **Calmer surfaces**: fewer borders and dividers, more use of spacing and tone to group things;
  rounded, consistent shapes; motion that explains (a sheet rising, a list item sliding away) and
  never decorates.
* **The canvas first.** The note is the product; toolbars, bars and handles stay small, stay out of
  the way, and can be hidden. Nothing in this milestone adds chrome to the writing surface.
* **Current Material 3 guidance** as the base, kept to what the platform's own components do well
  rather than rebuilt by hand - which is also what keeps the look current as Android's does.

## 4. Lists: better organised and compacted

The heart of the request. Three tools, applied to each list:

1. **Group, with a short heading.** A list of ten that has three kinds of thing in it is three short
   lists. Related actions sit together; destructive ones sit last and apart.
2. **Compact rows.** A row is one line where one line is enough, two where a second line earns its
   place; tighter vertical spacing but never below a comfortable touch target (this app is used with
   a finger and a pen, so a row is not squeezed below about 40 dp). Icons at the left do the work
   words would do.
3. **Hide what is rare.** Frequent things are on the surface; occasional things are one tap deeper
   - a submenu, a "more" row, a collapsed section - and the deeper things are *labelled well enough
   to be found*.

Applied to each list in the app:

| List | Today | Plan |
|---|---|---|
| **Library** (notes, folders, tags, trash) | One list | A **list/grid toggle** with a compact list mode (title, a small preview, date on one row); sort and filter as chips along the top; folders and tags as a collapsible side or top strip; multi-select by long-press with a bar of actions; swipe actions for the common ones |
| **Editor ⋮ menu** | About ten items, flat | **Grouped**: Note (rename, canvas, export, share) / Page (add, duplicate, clear, delete, setup); a submenu for the rest; destructive items last |
| **Insert menu** | Nine items, flat | Grouped as **Draw & write** (text box, sticky note, table), **Bring in** (image, PDF, scan, template page), with paste on top when there is something to paste |
| **Picture / object menus** | A pill of four, a second row behind "More" | One consistent object bar for every kind of object, with the same slots (edit, arrange, lock, delete) in the same places |
| **Settings** | One long scroll | **Sections that collapse**, a search box at the top, and each section's options as compact rows; the gesture settings become three short groups instead of one block; sliders show their value inline |
| **Templates** | Built-ins then the person's own, one list | **Grouped** (paper types, planners, layouts, mine) with a small preview of each, in a compact grid |
| **Page sidebar** | Thumbnails, one per row | Unchanged in idea; spacing and selection styling brought into the new language |
| **Tabs, panes** | Strip of titled tabs | Same, restyled; overflowing tabs collect in one menu rather than scrolling off |
| **Tool and pen sheets** | Several bottom sheets, each laid out on its own | One sheet pattern - a handle, a short title, grouped controls - used by all |

## 4b. Decided: the four things asked for

A compact list in the manner of Samsung Notes, tabs in the manner of Goodnotes, folders, and a choice of
how page previews look.

These replace the guesses in the table above wherever they differ. The two apps are named as
references for *behaviour and density*, described from how they are generally known, not copied.

### 4b.1 Library: a compact list, Samsung Notes style, is the default

* **The default view is a list**, not a grid (the grid stays as a toggle). One row per note: a small
  page preview at the left, the title, then a quieter second line (date, page count, folder when
  searching or in "All"), and icons for pinned/favourite/locked at the right edge. Rows are about
  56 to 64 dp, so roughly twice as many notes are visible as in the current layout, and never below
  a finger-sized target.
* **Grouped by date or by folder** under short headings (Pinned, Today, This week, Earlier...) when
  sorted by date - the way Samsung Notes breaks a long list up - with the heading collapsible.
* **Long-press selects**, a bar of actions appears (move, favourite, export, delete), and the rest of
  the list stays where it is.
* **Swipe** for the two most common actions (favourite, delete to trash), with undo.
* A search field and one row of sort/filter chips along the top; nothing else above the list.

### 4b.2 Tabs like Goodnotes

Open notes are tabs along the top of the editor, as in Goodnotes:

* A tab per open note, titled, with a close button; the active one is highlighted; tabs can be
  **reordered by dragging**, closed with a swipe or middle press, and **reopened** from a "recently
  closed" entry.
* A **new-tab "+"** at the end that opens the library (or a new note), and an overflow menu when the
  tabs do not fit (a list of all open notes), instead of scrolling off the edge.
* Tabs keep their own place (page, zoom, tool) so switching is instant and loses nothing.
* The library itself is the first, always-present tab ("home"), so going back to the list never closes
  a note.

Tabs already exist in the app in a basic form (a strip of titled tabs); this brings them to that
behaviour and look.

### 4b.3 Folders

Nested folders already exist. What is planned is to make them *easy to use* in the compact list:

* A **folder strip or tree** beside or above the list (tree on a tablet, a breadcrumb plus a folder
  sheet on a phone), with note counts and a collapsible hierarchy.
* **Drag a note onto a folder** (or "Move to..." from the selection bar) and **create a folder from
  the selection** ("move these three into a new folder").
* A **folder colour and icon**, so a folder is recognised at a glance; folders listed first or mixed
  in with notes, as a setting.
* Folders and their order keep syncing as they do now (milestone 9); nothing about the stored format
  changes except the colour/icon fields on a folder, which are additive.

### 4b.4 Page previews, customisable

"Previews" means the small picture of a note in the library and of each page in the sidebar. Both
already render the real content ([page thumbnails](M6-objects-and-pdf.md)). The customisation:

| Setting | Choices |
|---|---|
| **Preview shown in the list** | Off (title only) / small / large |
| **Which page** | First page / last page I was on / a page I choose as the cover |
| **Preview size in the sidebar** | Small / medium / large, and one or two columns |
| **Page numbers** | Show / hide |
| **Shape** | Page proportions / square crop |
| **Paper in dark mode** | Show as on screen / always the light paper |

Choices are per-device settings (they are about how *this* screen looks), except a **chosen cover
page**, which belongs to the note and syncs with it. The renderer already makes thumbnails at a few
sizes from a stamp of the page's contents, so a different size is a re-render, not new machinery; the
cost to watch is the library with a preview on every row, which is measured on real notes before the
default is fixed (**preview on by default only if scrolling stays smooth**).

## 5. Phones, as well as tablets

The app is built around a tablet. A phone-sized layout is needed for the iPhone in
[milestone 11](../../README.md) and is worth having on Android too, and it is a **layout**
problem this milestone is the right place to solve for both: a window-size-aware layout (compact,
medium, expanded) where the sidebar and panes collapse into sheets and menus on a narrow screen,
rather than one fixed arrangement. The compact lists above are what make that possible.

## 6. How it is done, and how it is checked

* **Design first, on the tablet.** The first deliverable is a short design: the tokens, the type
  scale, the icon family, and each list in §4 drawn - reviewed by you, on your tablet, before the app
  is rebuilt to match. A look is a judgement; it should be made by looking.
* **A shared set of components.** Menus, rows, sheets, chips and the object bar become a small
  component library inside the app, and every screen is moved onto it. That is the work: not
  repainting, but removing the screen-by-screen variations.
* **Existing behaviour is fixed in place by the existing tests**, which drive the real controls by
  their tags and will be updated where a control moves. Nothing in this milestone changes what the
  app does; only how it is arranged and how it looks.
* **Looked at, on the device, as the finish.** Every screen photographed in light and dark, compact
  and comfortable, tablet and phone widths, and the differences reviewed. Visual appearance is the
  one thing the automated tests cannot judge, which is why it is the last step and done by eye.

## 7. Not in this milestone

New features. A dark-mode redesign beyond making the existing dark theme consistent. Custom
illustration or branding artwork. A user-selectable set of themes beyond light, dark, follow-system
and the existing colour options. Changes to how the ink looks or feels to write with - that is a
different question from how the app's controls look.

## 8. Decisions and open questions

Decided (see §4b):

* **References:** Samsung Notes for the library list (compact rows, grouped by date), Goodnotes for
  the tabs.
* **Compact:** noticeably more on screen at once, never below a comfortable touch target.
* **Library default:** a compact list; the grid remains a toggle.
* **Folders** and **page-preview customisation** as in §4b.3 and §4b.4.

Also decided:

* **The library is the first, always-present tab** (§4b.2).
* **Previews are on by default** in the list. The measurement in §4b.4 still applies: if scrolling
  on a library of real notes is not smooth, the default drops to small previews or off, and that is
  recorded rather than hidden.
