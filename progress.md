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

Started 29 December 2026. Seven steps, each with its own pull request: algebra, calculus, matrices, complex numbers, differential equations, statistics, physics. Not planned: proofs, abstract algebra, tensors, integrals with no elementary answer.

#### 1. Algebra (branch `claude/maths-algebra`)

**Done**

- Only the solutions between two numbers: `sin x = 1/2` with `0 ≤ x ≤ 2π` or `x ∈ [0, 2π]`, for other equations and inequalities too.
- Inequalities with a sine, cosine or tangent, with all their turns or in a range, in radians and degrees.
- Three unknowns with a curve, such as `x + y + z = 6, x - y = 1, x² + y² + z² = 14`.
- Checking: every line of a system with a curve is now called right or wrong, and a solution that was left out is named. So are ranges.

**Tested, by automatic tests on a computer**

- The maths checker's tests: 143 passed. Among them are 80 random inequalities whose answers are held against the numbers and whose lines all go through the checker.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the tests were not run for this step.

**Still to test**

- On a real device with handwriting: whether `≤` and `π` in a range are read well.

**Not working, or not there**

- Two curves where no letter can stand alone without a root, such as `x² + y² = 25, x² - y² = 7`.
- Lines of a system with no solution are "not certain".

#### 2. Calculus (branch `claude/maths-calculus`)

**Done**

- Integrals with `x = sin t` and its relatives, such as `∫ √(1 - x²) dx`. Your own `x = sin t`, `x = t²` or `x = eᵗ` is checked too.
- Slopes of a function of several letters, first and second, solved and checked.
- Double and triple integrals, also with bounds that hold the other letter.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 284 passed. New among them are 72 made-up problems whose every shown line goes through the checker.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: whether `∬` and `∂` are read well.

**Not working, or not there**

- A double integral over a region that only has a name, and polar coordinates.
- Lowest and highest points of a function of two letters.

#### 3. Matrices, lines and planes (branch `claude/maths-matrices`)

**Done**

- Systems written as a table with a bar, solved row by row and checked. Systems with no solution or with endless ones are solved too.
- The rank of a matrix, and eigenvalues with their eigenvectors.
- Points, lines and planes: what they have in common, distances, angles, a line or a plane through points.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 297. Two failed at first, in new tests; after the fix the new tests were run again and passed. Made-up problems (over 200) go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: the long line in a table, `∩`, `∥` and a name with a colon.

**Not working, or not there**

- Letters inside a table that is turned row by row.
- Eigenvectors of three rows and more when the eigenvalues have roots in them.
- Circles, spheres and conics.

#### 4. Complex numbers (branch `claude/maths-complex`)

**Done**

- All roots of `z^n = w`, and equations of the third and fourth degree that come apart into factors.
- Powers by de Moivre, `e^z`, ln, sin and cos of complex numbers, `e^z = w`, and functions `f(z)` with a number put in.
- Sets of points: circles, discs, rings, lines and half planes.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 302 passed. Over 115 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `Re`, `Im`, the bar over z, and bars around a length.

**Not working, or not there**

- Ellipses are checked but not solved. No integrals along a path.

#### 5. Differential equations (branch `claude/maths-differential`)

**Done**

- Letters before y: `x'' + ω² x = 0`, with a force on the right and with `x(0) = A`.
- Up to the fifth order, with values at the start.
- Constants that change (variation of constants), `u = y/x`, and equations with a power of y (Bernoulli).
- Two equations that hold together, such as `x' = x + 2y, y' = 3x + 2y`.
- Integrals of `1/cos x` and `1/sin x`, which these needed.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 308 passed. About 110 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `y'''`, dots over a letter, `C₁'`.

**Not working, or not there**

- Damping with letters only (`x'' + 2δ x' + ω² x = 0`), because the app cannot know which letter is greater. With numbers it works.
- Equations written with dx and dy from the start, three or more functions, the Laplace transform.

#### 6. Statistics (branch `claude/maths-statistics`)

**Done**

- Normal, Poisson, hypergeometric, exponential and uniform distributions, and `P(X < k) = 0.9` solved for k.
- Tables of how often or how likely each number is.
- The line that fits points best, and the correlation.
- Tests of a mean (t and z), confidence intervals, and the χ² test.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 316 passed. Over 135 made-up problems go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `~`, `Φ`, `χ²`, `Po`, `Exp`, and rows of numbers with commas.

**Not working, or not there**

- One-sided tests, tests of two samples, classes such as 10–20, curves other than a line.

#### 7. Physics (branch `claude/maths-physics`)

**Done**

- About 70 school formulas. With `v = ?` or `v =` the app finds the one that fits, or two one after the other.
- Degrees Celsius: as a temperature (293.15 K) and as a difference (20 K).
- Angles as results: `cos α = 0.5`, so `α = 60°`.
- Letters that cancel: `m` in `m g h = 1/2 m v²`.
- `E_k = m v²` is called a formula that goes otherwise, and a gas law worked out with degrees Celsius is called so.
- Asking for heat with `ΔT` given crashed the solver before. That is fixed.

**Tested, by automatic tests on a computer**

- All tests of the maths part: 326 passed. 59 made-up problems without a formula go through the checker line by line.
- The app's tests of the maths panel and of the languages: 28 passed. The rest of the app's tests were not run for this step.

**Still to test**

- On a real device with handwriting: `v =`, `v = ?`, `°C`, `ΔT`, and letters with an index such as `E_k`.

**Not working, or not there**

- A question mark may not be read from handwriting. `v =` does the same.
- More than two unwritten formulas in a row, vectors with units, areas and volumes of shapes.
