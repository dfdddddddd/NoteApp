# Progress

What each piece of work has done, what was tested, what still has to be, and what does not work. Every thread keeps its own section.

## Maths and graphs

_Last updated 29 December 2026. Branch `claude/project-thread-8jm3d5`._

### Part A: graphs in notes

**Done**

- Insert → Graph asks for an equation, shows a preview, and adds a live graph or a plain picture of it.
- Under a live graph is a slider for every letter that is not on an axis. Moving one redraws the curve. A whole drag is one undo step.
- Edit in the graph's menu changes the equation and how far the axes and sliders go.
- It draws `y = …`, `f(x) = …` (also with other letters, `s(t) = …`), `x = …`, and equations with both letters such as `x^2 + y^2 = r^2`. It leaves a gap where there is one, as in `1/x`.
- A graph moves, resizes, stacks, locks, copies, anchors to text and is deleted like a picture. It is in page thumbnails and in exports.
- It is a new kind of object in the note (FORMAT.md §4.6). Notes made before this open as they did.
- English and Czech wording. When an equation cannot be drawn, the app says why. Nothing goes over the network.

**Tested, by automatic tests on a computer**

- The core's tests: 2401 passed. Eleven of them first failed only because they were run from the wrong folder, and passed from the right one.
- The Android app's editor, export and language tests: 676 passed, and then 3 new runs for the sliders. The rest of the app's tests were not run.
- The desktop version compiles. Its own tests were not run.

**Still to test**

- Everything on a real device: Galaxy tablet, iPad, Windows. No finger or pen has touched a slider yet.
- How smooth a slider is on a tablet, above all for circles and other equations with both x and y, which take the most work.
- A graph going to a second device by Google Drive, and two people changing one at the same time. The later change wins for the whole graph, so two sliders moved at once on two devices may keep only one of them.
- The iPad version was not compiled.
- How an exported PDF and Word file with a graph look.

**Not working, or not there**

- One equation in a graph, not several. No inequalities.
- Angles are in radians only.
- The numbers beside a slider have a decimal point in Czech too. A decimal comma can be typed.
- An app from before this shows an empty place where a graph is. It does not lose the graph.
- Searching in notes does not find a graph by its equation.

### Part B: maths that cannot be solved yet

Not started. It waits for Adam.
