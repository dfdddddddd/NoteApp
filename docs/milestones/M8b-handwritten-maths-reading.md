# Milestone 8b — Reading handwritten maths: plan (started)

> **Status: stages 1 to 5 are built (see [§10](#10-what-is-built)): an equation selected with the lasso is read on the
> device and can be put right. It has not read a person's own equations yet.** Search (stage 6) and the opt-in routes
> to one's own PC or a service come after milestone 14, as "14b" on the roadmap. A separate milestone because the maths checker in
> [milestone 14](M14-ai-features-plan.md) is mainly **handwritten**, and reading handwritten maths
> is a different and harder problem than reading handwriting. It sits right after milestone 8, which
> it builds on; the number "8b" is used so that milestones 9 to 14 keep their numbers.

## 1. What it delivers

Turn the ink on a page into **structured maths**: not "some characters", but an expression tree that
knows `3x + 5 = 20` is an equation with two sides, that a stack with a bar is a fraction, that a small
raised mark is a power. For every part of it, three things the later checker needs:

* **Which strokes it came from** - so a mistake can be highlighted *on the handwriting*.
* **How sure the reading is** - so a doubtful symbol is never presented as the person's mistake.
* **What else it could have been** - the next-best readings, so a wrong one is a tap to fix.

It does **not** check, solve or explain anything. That is milestone 14. Milestone 8b ends when a page
of handwritten maths can be read, shown back, and corrected; it is useful on its own for search and
for copying handwritten equations out as text.

## 2. What it must read

| Layout | Examples |
|---|---|
| A line of symbols | `2x + 3 = 11`, `v = u + at` |
| Superscripts and subscripts | `x^2`, `a_n`, `e^{-t}` |
| Fractions | a numerator over a bar over a denominator, nested |
| Roots | square and n-th roots, with the bar over the contents |
| Greek letters and operators | `θ`, `Δ`, `∑`, `∫`, `±`, `≤`, `≠`, `→` |
| Integrals, sums, limits | limits above and below, the variable beside `lim` |
| Brackets and absolute values | including ones spanning a tall fraction |
| Matrices and vectors | rows and columns, column vectors, hats and arrows |
| Several lines | one step under another, aligned on `=`, as in a worked solution |

School level is the first target; university notation follows the order in the milestone 14 plan.

## 3. The decision this milestone exists to make

No open, on-device, cross-platform recogniser for handwritten maths layout is known, and the one
planned for milestone 8 (ML Kit Digital Ink Recognition) reads text and shapes, not maths structure.
The routes below are what to *measure* (§5); **none has been verified here**.

| Route | Where it runs | For | Against |
|---|---|---|---|
| **A. A maths-recognition SDK** (the kind MyScript sells) | On the tablet | Built for this; likely the best accuracy; offline | Proprietary and licensed; a second non-free dependency beside ML Kit; platform support to confirm |
| **B. Our own model, on the tablet** | On the tablet | Free, offline, ours | A research project: needs a large handwriting dataset and training; the likeliest to fall short; a tablet limits the model's size |
| **C. A cloud service** (*opt-in*) | A company's servers | Accurate, nothing to ship | The ink leaves the device and your network; costs money per use; needs internet and an account |
| **D. Your own PC** (*opt-in*) | A small server **you run** on your PC or home server, which the tablet connects to | Ink never leaves your own network; free; offline from the internet; a PC can run a larger, more accurate model than a tablet | You have to run it; works only when the PC is on and reachable |

**Decided: C and D are offered, as opt-in settings.** A and B are the on-device routes and one of them is
the default when any is good enough. Which on-device route (if either), and which cloud service,
are chosen by measuring.

Route D makes route B much more attractive: a model we train does not have to fit on a tablet if it
can run on a PC with a graphics card, and the same server can carry it.

## 4. The design

* **An interface, as for handwriting recognition**: `MathRecognizer` in the shared core takes strokes
  (ids and points, which the core already holds) and returns lines of recognised maths. Each route
  above is one implementation behind it, so a build without a non-free or networked one is a
  configuration change - the same arrangement milestone 8 uses for `HandwritingRecognizer`.
* **One remote recogniser, two deployments.** Routes C and D are the same thing to the app: a
  `RemoteMathRecognizer` that sends strokes to an address and gets lines back, behind the same
  `MathRecognizer` interface. Route D is that address being *your* PC; route C is a vendor's. Each
  vendor needs a small adapter to this shape; the PC server speaks it natively.
* **The wire format is plain and small.** Request: the strokes of the lines to read (coordinates and
  timing, nothing else) and the writing's scale. Response: for each line, the recognised text in a
  LaTeX-style form, a confidence for each symbol, up to a few alternatives for each doubtful one, and
  which strokes each symbol came from. It is defined once, versioned, and tested against a fake
  server, so the app never depends on a particular implementation.

* **A shared expression type**: `MathExpr`, a tree (numbers, symbols, operators, fractions, powers,
  roots, sums, integrals, matrices), with a parser from LaTeX-style text (which recognisers return)
  and a printer back to it. Milestone 14's checking engine is built on this type, so it is defined
  here, once, and tested on its own.
* **Line segmentation**: deciding which strokes belong to which line of working, and which lines are
  one problem - done in the shared core from stroke geometry, since a recogniser given a whole page
  of strokes returns nonsense.
* **Provenance**: every node of a recognised tree carries the ids of the strokes it came from and a
  bounding box; this is what makes highlighting possible and what the "correct this symbol" tap
  targets.
* **Confirm and correct**: the recognised line is shown beside the ink; tapping a symbol offers the
  alternatives and a way to type it. Corrections are kept with the note, so the same page is not
  misread twice and, for a model we own, they are training data that never leaves the device unless
  exported.

### 4.1 Connecting the tablet to your own PC (route D)

* **The server** is a small program you run on a PC or home server - a single download, or a
  container for people who prefer one - that wraps whichever recogniser we end up with and speaks the
  wire format above. It is part of this project, Apache-2.0, and lives in its own folder of the
  repository. **It runs on Windows, Linux and macOS** from one codebase: that is a requirement on
  what it is written in (a runtime present on all three - the JVM, to share the core's types, or
  Python, for the machine-learning ecosystem - rather than something tied to one), left to the stage
  that builds it. Windows and Linux come first; macOS follows from the same code, with
  how well a Mac (Apple silicon included) runs a larger model to be measured rather than assumed.
* **Pairing, not passwords**: the server shows an address and a **pairing code** (and a QR code); the
  tablet scans or types it once. After that they share a secret and nothing is typed again.
* **Encrypted, and no cleartext**: Android refuses plain HTTP by default, and a home network is not
  trustworthy enough to want it. The server makes its own certificate; pairing records its
  **fingerprint** and the tablet connects only to a server presenting that one, so a stranger on the
  same Wi-Fi cannot impersonate it. No internet-facing certificate authority is needed.
* **Address, by hand**: the tablet is given the server's address (`192.168.1.20:8443` or a name).
  Automatic discovery on the network is possible later, but needs extra permissions, so it is not
  the first version.
* **Away from home** works if the PC is reachable from outside - a VPN into the home network is the
  usual, safe way - and is the person's own setup; the app does not expose anything to the internet
  and the server should not be opened to it.
* **When it is not there**: the PC is off, or the tablet is on other Wi-Fi. The app says so plainly
  ("your recogniser at 192.168.1.20 can't be reached"), keeps the ink as it is, and offers the on-device
  route if there is one - it never silently falls back to the cloud.
* **Related to milestone 13**, which already plans "your own server" for collaboration, and milestone 9's
  Synology and WebDAV sync. One program that does recognition, sync and (milestone 14) the language-model
  help would be less to run than three; whether it should be one is a decision for milestone 13, not
  settled here.

### 4.2 Which devices can use it: Android first, then iPhone, iPad and the desktop

The recogniser is reached through the same wire format from every client, so supporting a new
device is a client job, not a server one. Milestone 8b is built for **Android**; the others get it
with their milestone:

* **iPhone and iPad (milestone 11).** Milestone 11 is now explicitly **iOS and iPadOS including
  iPhone**, so the maths button works on a phone-sized screen as well as a tablet one. Three
  differences matter for the recogniser: iOS asks the person's permission before an app talks to
  devices on the local network (the app must explain why - "to reach your recogniser"), it requires
  encrypted connections by default (which §4.1 already insists on), and pinning the server's
  certificate is done with the platform's own trust APIs. Pairing by scanning the QR code uses the
  camera on both. The on-device reader (route A or B) is whichever has an iOS build; this is a
  constraint to check when choosing, not an assumption.
* **Windows desktop (milestone 12)** can talk to a server on the same PC, over the loopback address,
  with no network involved at all.
* **A phone is not a tablet for handwriting maths.** A phone screen holds a short equation, not a
  page of working, so the iPhone (and an Android phone) experience is *read one line, check one line*
  first, with the full page-of-working checking on the larger screens. That is a layout decision for
  milestone 11, noted here so the maths feature is designed for it from the start.

### 4.3 What leaves the device, when, and what is kept out of the code

* **Only when the person presses the maths button**, and only for the **lines they selected or that the
  button was pressed on** - never the whole note, never in the background, never the note's title or
  anything that names the person. A setting ("ask each time") shows what is about to be sent.
* **The setting is one choice with four honest labels**: *Off* (default) / *On this tablet* /
  *My own server* / *Cloud service*, and the last two state, in the setting itself, exactly what is sent
  and where.
* **No keys in the repository.** A cloud service's key, and the PC server's pairing secret, are entered
  by the person and stored in Android's encrypted storage, never in the source or the build.

## 5. Measure first: an evaluation set from your own handwriting

There is no handwriting here to test against, and a recogniser is only as good as it is on *the
person's own* writing. So the first piece of work is not a recogniser:

1. **A capture screen** that shows a list of expressions - from `x + 3 = 7` up to nested fractions and
   integrals - and records the ink of each written out, with the correct answer as its label.
2. **A harness** that runs any candidate recogniser over that set and reports, per route: symbol
   accuracy, whole-expression accuracy, whether the *structure* (fraction, power, root) was right
   even when a symbol was wrong, how often the right answer was in the top three, time per line
   (over a home network for route D, over the internet for route C), and what it costs and requires.
3. **A decision**, made on those numbers, and recorded here.

The set stays on the device. Proposed targets to confirm, not facts: school-level lines read fully
correctly most of the time, and the right reading within the top three nearly always - because a
reading the person can fix in one tap is acceptable where one they must retype is not.

## 6. Stages

1. **Capture screen and evaluation harness** (usable before any recogniser exists).
2. **`MathExpr`, its parser and printer**, with exhaustive tests; no handwriting involved.
3. **Line segmentation**, tested on the captured ink.
4. **Candidate recognisers behind the interface**, measured; **decision recorded**.
5. **Integration**: the chosen recogniser, the recognised line shown beside the ink, tap-to-correct,
   provenance (strokes and boxes) on every node.
6. **Search and copy-out**: handwritten equations findable and copyable as text (joins milestone 8's
   search).

## 7. Constraints

* **Depends on milestone 8**: the recognition interface, how ink is grouped, how recognised text is
  indexed.
* **Off by default and honest about the network.** Reading on the tablet is the default if any
  on-device route is good enough. Routes C and D are opt-in (§4.3) and the setting names what is sent.
* **A reading must expose its doubt.** Confidence and alternatives are part of the result type, not
  an optional extra, because milestone 14 must not accuse someone of a mistake that is the
  recogniser's.

* **It must be allowed in an app that is sold.** NoteApp is to go on Google Play with ads and a purchase
  (milestone 15), so no recogniser, and no training data, that is for non-commercial
  use only. That rules out models trained on MathWriting or CROHME. Detexify's strokes of single signs
  ([ODbL](https://github.com/kirel/detexify-data)) may be used commercially, with credit and share-alike for the
  data; equations could be put together from them with `MathLayout`. MyScript needs a paid licence.

## 8. Not in this milestone

Checking or solving (milestone 14); word problems; maths printed in a photograph or a PDF (a later
use of the same expression type, once reading handwriting works); chemistry notation.

## 9. Open questions

* **How much handwriting can you write for the evaluation set?** A few dozen expressions across a
  range of difficulty is enough to compare routes; more makes any model we train better.
* **Which cloud service, if any?** Chosen by measuring (§5) against cost, accuracy and terms - a service
  that keeps what it is sent, or trains on it, would be excluded.

## 10. What is built

**`MathExpr`, its reader and its writer** (`core/math`). The reader (`MathParser`) takes the LaTeX that
recognisers return: school to university notation, Czech function names (`tg`, `cotg`), brackets that do
not match (`(-1;5]`), a system of equations, several lines of working. What it cannot make out it
reports with the place, and it never throws. The writer (`MathPrinter`) gives one spelling for each
expression, and whatever it writes is read back as the same expression: tested with 60 000 random ones.
Every part knows which signs it was read from, which is how it will know its strokes.

**Drawing an equation** (`MathLayout`, `MathView`): set out by our own code in the shared core and drawn
with the device's serif letters, so it needs no library and will do for iOS and the desktop.

**The writing screen**: Settings ▸ Handwriting ▸ *Handwritten maths samples*. 48 things to write, one at a
time: 16 from school, 16 from upper secondary school, 12 from university, and 4 worked solutions of
three lines. Each is kept as soon as it is left. The strokes are kept with their timing, counted from the first
point, and nothing says who wrote them or when. They stay in the app's own storage, outside the notes, sync and
backup, until the person shares or saves them as one file (`NoteApp-maths-samples.json`).

**The comparison** (`MathEvaluation`): for each level, how many were read fully right, how many had
the right answer among the first three, how many had the right structure, the share of signs that was right, and the
time. What nobody could tell apart on paper counts as the same (the two ways to write φ or ε, an
upright or slanted d). A recogniser that runs in the app is behind `MathRecognizer`; one that runs
elsewhere writes its answers to a file, and `MathEvaluation.report(samples, readings)` scores it:

```json
{"readings": {"a01": {"latex": ["3x+5=20", "3x+5=2o"], "millis": 120}}}
```

**A recogniser of our own** (`InkMathRecognizer`, in `core/math/reading`), in four steps:

| Step | How | Where |
|---|---|---|
| Ink into lines of working | rules: place, order of writing, fraction bars, going on to the right | `InkLines` |
| Strokes into signs | strokes near each other are tried together, up to four, and the likeliest division of all is taken | `SignFinder` |
| **Which sign is it** | **a small trained network** (about 480 000 weights, 1.9 MB), run by our own code | `SymbolFeatures`, `SymbolModel` |
| Signs into an equation | rules: fractions, roots, limits, matrices, accents and function names first, then what stands on the line, above or below it | `SignReader` |

Only the third step is learned, because it is the only one there is free data for that may be used in an app that is sold.
The network tells signs apart by **shape**: x, X and × are one class, and so are 0, o and °. Which it is, `SignReader` decides
by size and neighbours. Each sign of the answer knows its strokes, how sure it is and what else it may be, and an answer that is no
equation gives way to the likeliest one that is.

**The network** was trained by another AI after the instructions in [`tools/maths-model`](../../tools/maths-model/README.md); its own
[report](../../tools/maths-model/REPORT.md) has the numbers for each sign. On single signs it did not learn from: 93.7 % right at first guess, 99.0 % within three.
The app computes the same as the training did, within 0.00001 on 150 drawings.

**What the network cannot see** is weighed in afterwards (`SignsInContext`): how common a sign is, its size, and where it stands.

**Signs of a few straight lines** (`PlainLines`): +, ±, =, ≡, −, x, → and % are told by how their lines lie, together with what the network says. It was shown
every sign by itself and equally large, and so took many a + for a t, and was surer of two minus signs than of an =. A 4, 5, ∈ or root in
separate strokes is put together in the same way. A line that was gone over, or a dot on top of a sign, goes with what it lies on.

**Measured** (`RealInkTest`), with equations put together from drawings by people, one for each sign, a little out of place and size:

| | Fully right | Within three | Structure | Signs |
|---|---|---|---|---|
| The 48 prompts, network alone | 61 % | 71 % | 71 % | 88 % |
| The 48 prompts, now | 85 % | 92 % | 93 % | 97 % |
| 44 other equations, now | 84 % | 91 % | 92 % | 94 % |
| **One person's 43 samples**, version 0.9.6 | 14 % | – | – | 70 % |
| **One person's 43 samples**, now | 84 % | 86 % | 95 % | 98 % |

About 0.2 s for an equation on a PC. **The last line is better than what to expect.** The samples showed what was wrong, and the rules were then
changed until most of them came out right. They are not in the repository, for they are somebody's handwriting; the tests for these
rules use made-up strokes. What it reads of equations it was not tuned on is only known once more are written.

What the samples showed: a + in an exponent read as something else, the upper limit of an integral lost when the lower one stood
below the sign, dots and lines gone over twice read as signs of their own, arrows and = in two strokes, long commas.

**In a note** (`MathsReader`, `MathsOfSelection`, `MathsSheet`): lasso ▸ ⋮ ▸ *Read maths*. The sheet has the ink, the equation as it would be
printed, and each sign; one that is less than 90 % sure is outlined. Tapping a sign, or the ink itself, lights its strokes and offers what else it may be,
every sign there is, and that it is several signs or one with the next. What is said is kept with the note by its strokes and counts
again whenever they are read. Copying is as LaTeX.

**The routes to a PC and to a service (C and D)** are the AI helper of milestone 14: *Read with AI* in the same sheet sends a picture of the
selected ink to the language model that was set up, on the person's own computer or Claude ([AI-HELPER.md](../AI-HELPER.md)). **No
recogniser server of our own was written**, unlike §4.1 planned: programs such as Ollama are that server already, and are kept up by
others. What it costs is that such a model says what it read and not where. The app lays its answer beside its own reading and gives
each sign the strokes of the one it matches (`MathsByAssistant`), so marks on the page can be a sign off, and the sheet says so.
What is put right in such a reading is not kept with the note.

**Search and copy-out (stage 6).** When the words of a page have been read in the background, the lines that do not look like words are read
once more as maths (`EquationFinder`: signs of maths in what was read, or something unreadable right beside such a line, which is what a
fraction looks like to a reader of words). Each line that is an equation is kept with the note's reading, written as it is typed
(`MathText`: `(x + 1)/2 = x^2`), and only read again when its strokes change or a sign in it is put right. In the library's search and
in a note's it is found however it was typed: `x²`, `x^2`, `x ^ 2`, `1,5` or `1.5`, `a·b` or `a*b`, `π` or `pi`. In the note the whole
equation is marked. Typed maths is found the same way. *Copy as text* is beside *Copy as LaTeX*. Measured on five equations between lines
of words, four hands each: at least 7 in 10 are found by typing the whole of them. **It needs the reader of
words**, so it works where that does: on Android, and in notes that came from there.
