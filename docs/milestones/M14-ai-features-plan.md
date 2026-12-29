# Milestone 14 — AI features: plan (started)

> **Status: all seven stages are built** (see [§8](#8-what-is-built)): checking your
> working line by line, a hint, and a worked solution, for school algebra, calculus, matrices and vectors, physics with units, complex numbers, differential equations, and probability and statistics. No language model is
> used for that and nothing leaves the device. The AI helper (§9) is the part that does, and it is off by default. It has been tested on
> written-out workings and on simulated handwriting, **not yet on a person's own pages**. Whatever will send anything anywhere stays off by default.

## 1. What was asked

> *A function for maths and physics. A button that reads an equation - or an equation written in
> words - and solves it, then checks your answers and highlights what is wrong, when there is just a
> mistake in a plus or minus or in your algebra.*

Three things, in the order a person would use them:

1. **Read** a problem: handwritten equation on the page, or a problem stated in words.
2. **Solve** it, and show the steps.
3. **Check your working**: take the lines you wrote, find where they stop being true, and mark that
   spot on the page - with *why* (a sign flipped, a term dropped, a bracket not distributed).

The third is the valuable one. Plenty of tools solve; few tell you which line of *your* working is
wrong and leave the rest alone.

## 2. The design this points to: the model reads, a computer algebra system judges

The tempting version - hand the page to a language model and ask "is this right?" - is the wrong
one for this feature. A model can be confidently wrong about arithmetic and algebra, and a checker
that wrongly marks correct working as an error, or passes a mistake, is worse than none. So the work
is split by what each part is trustworthy at:

| Step | Done by | Why |
|---|---|---|
| Ink to symbols ("this is `3x + 5 = 20`") | Handwritten-maths reading ([milestone 8b](M8b-handwritten-maths-reading.md)) | Reading is a perception task; a model is the right tool, and it returns positions. |
| Words to an equation ("a ball is thrown at 12 m/s...") | A language model, **optional** | The only step that really needs one. Typed or written equations do not. |
| Is line *n+1* equal to line *n*? | **A symbolic engine in the shared core** | Deterministic, offline, and provable: either the two expressions are equivalent or they are not. |
| What kind of mistake? | The same engine, by trying likely repairs | See below. |
| Where on the page? | The recogniser's bounding boxes | Highlights go on the ink, not on a re-typed copy. |

The checking rule is simple and does not need a model: take consecutive lines of working; if the
second is not equivalent to the first, the first line that is not is where the mistake is.

**Naming the mistake** is a search over small, common repairs of the faulty line, and the first one
that makes it equivalent is the diagnosis: flip one sign; drop or add a term; distribute a bracket
properly; apply an operation to one side only; slip in a factor of 2; swap a numerator and
denominator. "You changed `-` to `+` when moving 5 across" falls out of that directly, which is
exactly the kind of mistake the request names.

## 3. Physics adds units, and units catch things algebra cannot

For physics the same engine carries **units**: `m/s` times `s` is `m`, and a line whose two sides
have different units is wrong before any number is checked. That catches the commonest physics
mistakes (using cm with m, forgetting a square) and gives a second, independent way to say "this
line is wrong".

## 4. Scope: school and university level, handwritten first

Decided: **school and university level, mainly handwritten.** Two consequences shape everything
below, and one of them is uncomfortable.

### 4.1 Checking is far easier than solving - so build the checker first

To *solve* a university integral you need a large symbolic-integration engine. To *check* one you
need almost nothing: differentiate the person's answer and see whether it equals the integrand. The
same asymmetry runs through most of the syllabus:

| The person wrote | To check it, the engine only has to |
|---|---|
| An algebra step | Evaluate both lines at many random values and compare (and simplify, when it can) |
| A solution to an equation | Substitute it back |
| An integral's answer | **Differentiate** it and compare with the integrand (a constant of integration is allowed to differ) |
| A derivative | Compare with a numerical derivative at random points |
| A limit, a series sum | Evaluate near the point, or sum enough terms, and compare |
| A matrix product or inverse | Multiply back |
| A differential equation's solution | Substitute it into the equation |
| A physics step | All of the above, plus units on every line |

So **the checking engine is a parser, an evaluator, a differentiator and a unit system** - a real
piece of work but a bounded one - and it can check work in areas it could never *solve*. "Check my
working" therefore reaches university level early; the full **Solve** button is the expensive part,
and for hard problems it can work the other way round: a language model *proposes* a solution and
the engine *verifies* it, so the person is never shown an answer the engine has not confirmed.

Numerical comparison has traps the engine has to respect, and says "cannot tell" about rather than
guess: division by zero and values outside a function's domain, an answer correct only up to a
constant (`+ C`), steps that are valid only if something is not zero, and equal-looking expressions
that differ on a branch of a square root or logarithm.

### 4.2 Stages

1. **Algebra**: simplify, expand, factor, linear and quadratic equations; step checking; naming the
   slip; highlight on the ink.
2. **Fractions, powers, roots, exponentials, logarithms, trigonometry; systems of equations.**
3. **Calculus**: derivatives, integrals (checked by differentiating), limits, series.
4. **Linear algebra and vectors**: matrices, determinants, inverses, dot and cross products.
5. **Physics with units**: dimensional analysis on every line, kinematics, energy, circuits, then
   calculus-based mechanics, electromagnetism and thermodynamics.
6. **Differential equations, complex numbers, probability and statistics.**
7. **Word problems** (a model turns the words into an equation; the engine does the rest).

Each stage ships on its own. University topics beyond these (proofs, abstract algebra, tensors) are
not promised; a proof is not something numerical checking can judge.

### 4.3 The uncomfortable part: reading handwritten maths is the hard problem

A handwritten equation is two-dimensional - fractions stacked, powers raised, roots with a bar over
them, integral limits above and below, matrices - and **reading that structure is a separate, hard
recognition problem from reading handwriting.** The recogniser planned for milestone 8 (ML Kit
Digital Ink Recognition) reads text and shapes; it is not built for maths layout, and no open,
on-device, cross-platform maths recogniser is known to exist. So handwritten-first has a cost the
typed-first version does not, and it is the **long pole of this milestone**. The honest options to
evaluate, each with a real trade-off (none verified here, all to be tested on real handwriting):

* **A maths-specific recogniser SDK** (the kind MyScript sells): good, but proprietary and licensed.
* **A cloud maths-OCR service**: accurate, but the ink leaves the device, costs money per use, and
  needs a network - against the off-by-default, privacy-first stance, so it would be opt-in and said
  plainly.
* **Our own model**: possible, and the only fully free and offline answer, but a research project in
  itself and needs a large handwriting dataset.

This is why it is **its own milestone, [8b](M8b-handwritten-maths-reading.md)**, placed right after
milestone 8 and before this one: everything handwritten depends on it, and it is the thing most
likely to disappoint. It starts by *measuring* candidates on the person's own handwriting rather than
choosing one by reputation.

### 4.4 A misreading must never look like a mistake

If the recogniser reads a `+` as a `-`, the checker would flag a correct line as wrong, and the person
would be told they made an error they did not make. For handwritten-first this is the failure that
matters most. So:

* **Show what was read, and let it be corrected** - the recognised line appears beside the ink and
  a tap fixes a symbol - before anything is checked.
* **Carry the recogniser's confidence through.** A line flagged wrong that contains a low-confidence
  symbol is shown as "this may be a misreading", not as an error.
* **Prefer silence to a false accusation.** When it cannot tell whether it read or you slipped, it
  asks.

## 5. Dependencies and constraints

* **Depends on milestone 8b** (reading handwritten maths), which provides *maths-structure*
  recognition with positions and confidences (§4.3), and the expression type this engine is built on. Positions are what let the
  mistake be highlighted on the ink; confidences are what keep misreadings from becoming accusations.
* **Off by default**, with the setting stating plainly what, if anything, leaves the device. The same
  four-way choice as [milestone 8b](M8b-handwritten-maths-reading.md#43-what-leaves-the-device-when-and-what-is-kept-out-of-the-code)
  (off / on this tablet / your own server / a cloud service) applies to anything that needs a model, so a
  language model for word problems or for proposing solutions can run on *your own PC* too. The
  checking engine is on-device and offline. Anything that sends ink or text to a network service
  (a cloud recogniser, a language model for word problems or for proposing solutions) is separately
  switched on and says so.
* **The checking engine is ours, in the shared core**, for the reasons the scanner is: Apache-2.0, runs
  on every target (Android, iOS, desktop), testable exhaustively. The mainstream symbolic libraries are
  Python or JVM-only and none runs in a Kotlin Multiplatform core. Because §4.1 means it needs to
  *check* rather than *solve* most things, a focused engine is realistic for stages 1-6.
* **It must be able to say "I cannot tell".** An expression it cannot parse or compare is shown as
  unchecked - never as correct, never as wrong.

## 6. The reference behaviour (decided)

The idea came from a reel for an app then called Scribbly, since renamed **Piora**
(piora.ai). It is not necessary to match that app exactly: the decision is that behaving like
**Goodnotes' Math Assist** or **Solvify** is good enough. From their public descriptions (not from
using them, and not from Piora's own page, which could not be read from here):

* **Goodnotes Math Assist** - recognises a handwritten problem, works out the answer, and *compares
  your lines with the correct answer and with the lines you wrote before them*, flagging
  inconsistencies and where in the steps they begin. That is the "check my working" behaviour in §1,
  and it is the same line-to-line rule as §2.
* **Solvify** - separate modes: **Solve**, **Guide**, **Mistake analysis**, plus practice and
  quick answers, across algebra, trigonometry, calculus, word problems, physics and chemistry.

So the feature offers three actions, as separate buttons, because "tell me" and "let me try" are
different things:

| Action | Does | Does not |
|---|---|---|
| **Check my working** (the default) | Finds the first line that stops being true, marks it on the ink, says what kind of slip it looks like | Show the answer |
| **Hint** | Says what the next step could be, or what to look at | Solve it for you |
| **Solve** | Shows a full worked solution | Overwrite your working - it is shown beside it, never over it |

Practice problems and chemistry are not in the first stages.

## 7. Questions still open

* **Which maths recogniser?** The decision in §4.3, and the one that decides cost, privacy and how
  good the handwritten experience is. Best settled by trying candidates on real handwriting early.
* **Which university subjects first?** Calculus and linear algebra are the plan's order (stages 3-4);
  say if physics, or statistics, matters more to you.

## 8. What is built

Select the working with the lasso, then ⋮ → *Read maths*. Under what was read are three buttons, as in §6:
**Check my working**, **Hint** and **Solve**.

| Part | Where (`core/math/check`) |
|---|---|
| Exact fractions, polynomials and their roots | `Rational`, `Polynomial` |
| What an expression means, or that it is not clear | `Calc`, `Meaning` |
| Equations, inequalities, "or", "and", intervals | `Statement` |
| Do two lines say the same? | `Comparison`, `RootFinder` |
| What kind of mistake is it? | `Slips` |
| Line by line through a working | `WorkingChecker`, `LinearSystem` |
| From strokes to a verdict and back to strokes | `ReadWorking` |
| Worked solutions and hints | `MathSolver`, `WorkingHelp` |
| Calculus: line by line | `Calculus` |
| Calculus: areas, limits and endless sums by numbers | `Numerics` |
| Calculus: worked solutions | `CalculusSolver`, `Integrals`, `Form` |

### 8.1 How lines are compared

Polynomials and fractions of them are compared **exactly**. For the rest the solutions of both lines are
looked for by trying about 2,300 numbers and closing in, and the lines are compared at each place where one
of them changes from true to false and between those places. Every value carries how far off it may be, so
"equal" is never said of numbers that only cannot be told apart, and what cannot be decided is *not certain*.

Not everything that differs is a mistake:

| Said of a line | When | Example |
|---|---|---|
| **Right** | the same solutions, or rounded ones | `3x = 1`, `x = 0.33` |
| **Wrong** | it does not follow | `2x + 3 = 11`, `2x = 14` |
| **Have a look**: a solution is lost | true, but not all of it | `x(x - 3) = 0`, `x = 3` |
| **Have a look**: one came in | allowed, to be thrown out later | `√(x + 1) = x - 1`, then squared, and `x = 0` kept |
| **Have a look**: positive only | true where the letters are | `√(x²) = x` |
| **Have a look**: not always equal | fine in an equation, not in a rewriting | `x³ · x⁴ = x¹²` |
| **Have a look**: no constant | right but for the `+ C` | `∫ 2x dx = x²` |
| **Not certain** | the app cannot tell | a line with a complex number |

After a wrong line the next is compared **with the wrong one**, so one slip is not counted again in every line
below it.

### 8.2 Mistakes that have a name

A sign the other way round; an inequality not turned; a bracket multiplied in one term only; a minus before a
bracket; the square and the root of a sum; cancelling in a sum; adding fractions top and bottom; a fraction upside
down; a term forgotten when multiplying; one side only; one wrong number; the wrong discriminant. A name is given
only where putting that one thing right makes the line follow. Otherwise it is said that the line does not follow,
and no more. The right line is not shown: that is what *Hint* and *Solve* are for.

### 8.3 A misreading is not a mistake

As §4.4 asks. Where another likely reading of one sign makes the line right, the app **asks** ("You may have
written 7 where the app read 1") and a tap puts it right and checks again. Where a sign in the line was read with doubt, the
line gets a dashed box and is said to be perhaps the app's own mistake.

### 8.4 How it was tested

* **80 workings as they are written at school**, right and wrong, each line's verdict gone through by hand
  (`CommonWorkingsTest`). They found a dozen right lines that were called wrong, which were put right: conditions
  such as `x ≠ -2`, substitutions, notes at the end of a line, logarithms at the edge of where they exist.
* **400 random equations**: every step of the solver is passed by the checker, which works in another way.
* **600 random lines** against plain arithmetic, and 4,000 of nonsense that must not stop the app.

### 8.5 Stage 3: calculus

**Checking.** Derivatives (`f'(x)`, `(…)'`, `dy/dx`), integrals with and without bounds, limits and sums, in chains
or one line under another, with the notes people write beside them: `t = x²`, `dt = 2x dx`, `u = x, v' = eˣ`.

* Two integrals without bounds are the same when their **derivatives** are, so any correct form is accepted.
* A definite integral, a limit or an endless sum is worked out **by numbers, each with how far off it may be**. Where the
  numbers do not settle there is no value and the line is *not certain*. No line is called wrong because of a guess.
* Angles are in radians in calculus unless degrees are chosen (§8.6).
* **Named slips**: the product, quotient, chain and power rule; the derivative where the integral was asked for and the
  other way round; a number missing before the integral; the bounds put in wrongly.

**Solving.** The rules of differentiation, one shown at a time; for integrals the table, substitution, parts, partial
fractions, powers and products of sines and cosines; for limits putting in, cancelling, dividing by the highest power
and L'Hôpital; for sums adding up and the usual formulas. **Every line of a solution goes through the checker**, which works in
another way, before it is shown. If the last one does not pass, the app says it cannot solve it. Where no exact way is found, an
integral with bounds is given as a decimal number, and it is said that it is one.

**The other way round.** A root of `a² - x²`, `x² + a²` or `x² - a²` goes with `x = a sin t`, `a sinh t` or `a cosh t`, and a power of
`x² + a²` under a line with `x = a tan t`. `x = sin t`, `x = t²` or `x = eᵗ` in somebody's own working is turned round and then checked as any other.

**Several letters.** `f(x, y) = x²y + y³` gets its first and second slopes along each letter. They are read as `∂f/∂x`, `∂²f/∂x∂y`
and `f_x`, also at a point: `f_x(1, 2)`. An integral inside another is solved from the inside out, also where the inner bounds hold the outer letter.
`∬` over `[0, 1] × [0, 2]` is first written as one integral in another, the ranges going to the letters in their alphabetical order.

**Hints** go on from the last line that is right.

**How it was tested**: over 200 workings with each line's verdict gone through by hand (`CalculusWorkingsTest`), known limits,
integrals and sums (`NumericsTest`), and solutions of over 200 made-up problems put through the checker (`CalculusSolverTest`),
and 72 more with several letters or `x = sin t` (`SeveralLettersTest`).

### 8.6 Degrees, radians and unfinished equations

**Angles.** There are two choices, in the maths sheet where there is something for them and in Settings → Handwriting: one for calculus
(radians or degrees) and one for the rest (automatic, degrees or radians). They are apart because whoever has triangles in degrees still has
`(sin x)' = cos x`. With degrees chosen, `sin x` is read as the sine of `x°` and `x = 30°`, `x = π/6` both as "x is 30" (`Degrees`), so
the checker and the solver need to know nothing of it; what they say is written back the way it came. In calculus the solver first writes
the angle in radians, as the rules hold only for those, and gives the result in degrees again.

A letter is an angle when something has the sine of it, or when it is added to one or to degrees: `beta = 90° - alpha`.
An angle with pi in it is in radians whatever was chosen, and an integral or a limit to pi is so as a whole: nobody means pi degrees.

**Nothing after the `=`** (`Unfinished`). `3 + 4 =` and `2x + 3x =` are worked out. A sum with one unknown that cannot be made shorter, as
`e^(x+2) - 3 =`, is an equation and is taken as `= 0`, which the sheet says. The line under it decides first: `= (x-2)(x+2)` goes on with
a term, `x + 2 = 2` with an equation.

### 8.7 Mistakes marked on the page

*Show on page* in the maths sheet checks the working if that has not been done, puts the sheet away and marks each mistake over the
writing, as a highlighter would or with a line under it, in one of five colours (`MathsMarkSettings`, kept for the next time). What may be
the app's own misreading is dashed and counted apart as *to check*. A bar says how many there are and leads back to what is wrong
with them; it goes to the bottom of the screen when it would lie on a mark. With no mistake the sheet stays open and says so.

**The marks are an overlay, not ink** (`MathsMarksOnPage`), so they can never end up in the note, its copies or an export. They are drawn
the way the search marks what it has found: where the page is, is read in the drawing alone, so moving the page composes nothing again.
They are worked out from the strokes themselves after each change of the note, so one goes when what it marks is erased.

### 8.8 Matrices and vectors

Stage 4, in `Matrices.kt` (checking) and `MatrixSolver.kt` (solving). A line `A = (...)` or `a→ = (1, 2, 2)` gives the letter its
meaning for all lines below; every table is a grid of the same `Calc` numbers as everything else, so letters may stand in it.

| Asked | Checked | Solved |
|---|---|---|
| `A + 2B`, `AB`, `A^3`, `A^T`, `A^{-1}`, a number times or under it | yes | one operation at a time, written out and then added up |
| `det A`, `\|A\|` | any size up to 5 | two rows: `ad - bc`; three and four along the first row |
| dot and cross product, length | yes, also the angle as `cos φ = ...` | yes |
| `(2 1; 1 3)(x; y) = (3; 5)` | turned into equations, then like any system | yes, with the steps of a system |
| `det(A - λE) = 0` | yes; `E` or `I` is the matrix that changes nothing | yes |

What has a name of its own: sizes that do not fit, multiplied number by number, the two in the wrong order, `ad + bc`, an inverse
that is not divided by the determinant, the middle sign of a cross product, a length without its root.

- `(1, 2, 2)` is a vector where an arrow, a name or a second one beside it says so. Elsewhere it stays a list or an interval.
- Two numbers in brackets one above the other look the same as "5 over 2". Beside other tables they are a vector.
- Letters stand for numbers unless a line said that they are tables: `A B = B A` alone is no mistake.
- A test solves random tables and lets the checker look at every line of it.

**Turned row by row** (`Elimination.kt`). `(1 2 | 3; 4 5 | 6)` is a system written as a table; the long line between the columns is read from
handwriting too. It is solved with zeros below the first number of each row and then from the last row up. A system written as equations goes
this way as well when it has no solution, or endless ones: `x = 6 - t, y = t`. After `~` the checker compares what can be made of the rows,
so any order of steps is fine. `h(A)` and `rank A` are the rank. `A v = λ v` finds the eigenvalues and then the eigenvectors of each;
`v_1 = (1; -1)` below such a line is checked by multiplying.

**Points, lines and planes** (`Geometry.kt`). `A = [1; 2; 3]`, `p: x = 1 + t, y = 2 - t, z = 3t`, `ρ: 2x - y + 3z = 5`, `p: AB` and
`ρ = ABC` give a name to something. Asked are `p ∩ ρ`, a distance (`|Aρ|`, `d(A, p)`, `v(A, p)`) and an angle (`∠(p, q)`). Two or three
lines or planes with nothing asked are taken to ask for what they have in common. Statements such as `p ∥ q`, `p ⟂ ρ` and `A ∈ p` are checked.

**Not built:** eigenvectors for eigenvalues that are not fractions, where there are more than two rows; letters inside a table that is turned
row by row; circles, spheres and conics as named things.

### 8.9 Physics with units

Stage 5, in `Units.kt` (what a unit is), `Quantities.kt` (checking) and `QuantitySolver.kt` (solving). A number with its unit is kept in
metres, kilograms, seconds, amperes, kelvins, moles and candelas, together with how often each of those is in it.

**When something is measured.** `y = 2m` is algebra and `m = 5 kg` is not. A working is taken as physics when a letter is given something in
a unit people use that letter for (`v` in m/s, `t` in min), or when there is a unit nobody takes for letters (`km/h`, `kg`, `Hz`). `g h` side by
side is never "gram hour": only pairs that are units, such as N m and kW h, are read as one. A unit of one letter that is also the name of
something in the lines (`s`) is a unit only where no other letter stands beside it.

**What a line is.**

| Line | What the app does |
|---|---|
| `s = 100 m` | takes it as given; given once more, it is the next exercise, and what followed from the first is forgotten |
| `v = s/t` | a law, taken as it stands; its units have to fit |
| `t = s/v` | compared with the laws above: another way to write one, or wrong |
| `v = 10.2 m/s` | worked out from any law above that has all the rest, and compared |
| `v = s/t = 100/9.8 = 10.2 m/s` | from one `=` to the next; numbers without units in between are not held against anyone, at the end they are |

**Degrees Celsius** (`Warmth.kt`). `20 °C` is 293.15 K where it says how warm something is, and 20 K where it says how much warmer. The letter
and what is beside it in a sum decide: `T = 20 °C` is the first, `Delta T = 20 °C` the second, and in `T_1 + 5 °C` the 5 are a step. `T = t + 273` is
read as the same temperature on the other scale. A gas law that is worked out with degrees Celsius is called so (`Slip.CELSIUS`).

**Angles.** A letter that stands only behind sine, cosine or tangent is an angle. The solver leaves `cos α` alone on one side and gives the angle
that a triangle has: below 90°, up to 180° where only the cosine is used. The checker takes the other one (150° for 30°) as well.

**Letters that cancel.** `m` in `m g h = 1/2 m v^2` need not be known: if two values for it give the same result, any does. The solver then
divides every term by it as a step of its own.

**Formulas** (`Formulas.kt`). There are about 70 that everybody learns at school, with what each letter is measured in. They are used only where
something is asked for (`v = ?` or `v =`) and the formulas in the note do not lead there: one formula, or two one after the other. When two formulas
use as many of the given numbers and say different things, the app gives no answer. A result is never called wrong because of a formula that
nobody wrote. A few with a number in them (`E_k = 1/2 m v^2`) are known well enough to say that `E_k = m v^2` goes otherwise (`Slip.FORMULA`).
The constants `R`, `c`, `h` and `G` are known where the other letters show that they are meant.

**Not built:** more than two unwritten formulas in a row; vectors with units; directions of forces; areas and volumes of shapes from this list.

### 8.10 Complex numbers

In `ComplexNumbers.kt` (checking) and `ComplexSolver.kt` (solving). `i` is the root of -1 as soon as it stands in a line, unless a sum goes
by it, something is given to it (`i = 2`), or it is an index.

* **Checked:** products, quotients, powers, `|z|`, `z` with a bar, Re, Im and arg, `r (cos φ + i sin φ)`, `r e^(iφ)`; equations by their complex
  solutions, with ± and one by one. `i²` taken for 1 has a sentence of its own.
* **Solved:** one operation a line, exactly, with fractions; a quotient by way of the conjugate; powers by squares; `z = 3 + 4i` into its
  length and angle; equations of the first and second degree, with `i` in the coefficients too when the root of D comes out. An equation
  for an unknown called `z` is solved in complex numbers, one for `x` is not.
* **All n roots** of `z^n = w` by length and angle, and cubic or quartic equations with real numbers that come apart into factors.
* **Powers and functions:** de Moivre, `e^(a + bi)`, ln, sin, cos of a complex number, `e^z = w` with its endless solutions, `f(z) = …` with a number put in.
* **Sets of points:** `|z - a| = r`, discs, rings, `|z - a| = |z - b|`, `Re` and `Im` become a circle, a line or a half plane in x and y. The checker
  compares two descriptions of a set by where their borders lie, so any way of writing it counts.
* **Not built:** ellipses (`|z - a| + |z - b| = r`), sets in polar form, residues and integrals along a path.

### 8.11 Differential equations

In `DifferentialEquations.kt` (checking) and `DifferentialSolver.kt` (solving). A working is one when it begins with an equation in which both a
function and its slope stand, or its second slope, written as `y'`, `dy/dx` or with dots.

| Line | How it is judged |
|---|---|
| `y' = 4 - 2y` | gives the same highest slope as the equation at points tried |
| `dy/y = 2x dx`, `∫dy/y = ∫2x dx` | the slope that follows from how both sides change |
| `ln\|y\| = x² + C` | the same, at points of the curve |
| `y = C e^(x²)` | put into the equation. Without a constant it is one solution and not all: *a constant is missing* |
| `C = 3`, `y(0) = C e^0 = 2` | what the given values make it |
| `λ² - 3λ + 2 = 0` and its roots | from the numbers before `y''`, `y'` and `y`, then as any equation |

**Solved:** `y' = f(x)`, separable ones, those of the first order with y to the first power (by an integrating factor), `y'' = f(x)`, and
those of the second with numbers before y; there the right side may be made of powers of x, e^(kx), sines and cosines. Values that are
given decide the constants. Only what the checker has nothing against is shown.

Also solved, up to the fifth order: letters before y (`x'' + ω² x = 0`; letters count as positive), roots of the characteristic equation by
factors, and by letting the constants change with x where the right side is something like `1/cos x`. `u = y/x` and `z = y^(1 - n)` are put in
where that helps. Two equations that hold together (`DifferentialSystems.kt`) become one of the second order for one of the functions.

The checker takes any `u = …` or `y = u x` as a new letter, and holds the lines with it against points of the plane, where the first equation
says what the slope is. `C_1' = …` is held against what the constants have to do.

**Not built:** letters whose sizes decide whether it swings (`x'' + 2δ x' + ω² x = 0`), an equation written with dx and dy from the start,
letters before x' and y' in a system, three and more functions, series and the Laplace transform.

### 8.12 Probability and statistics

In `Statistics.kt` (checking) and `StatisticsSolver.kt` (solving).

* **Probability.** Every `P(...) = ...` says something about the sum of some of all the cases there can be. From that the app knows whether what is
  given decides another one, and so the rules for the opposite, for "or", for conditions and Bayes' are not a list but follow. A rule with no numbers
  is tried with many. `P(A ∩ B) = P(A) P(B)` is so only when neither depends on the other: that is taken as given, not called right.
  A probability below 0 or above 1 is wrong at once.
* **So often in n tries.** `X ~ Bi(5, 0.3)`, then `P(X = 2)`, `P(X ≥ 1)`, `E(X)`, `D(X)`. `n` over `k` works everywhere; two lines of
  numbers in a bracket that only add up as vectors are *not certain*.
* **Rows of numbers.** A first line `2, 4, 4, 6` is data, and `x` with a bar, a wave or a hat is its mean, median or mode, `s` and `σ` its
  standard deviation. Dividing by n or by n - 1 is both accepted, and has to be kept to. The solver divides by n for σ and by n - 1 for s.
* **Other distributions** (`Distributions.kt`). `X ~ N(100, 15²)` with the variance behind the mean, `Po(3)`, `Hg(N, K, n)`, `Exp(λ)`, `U(a, b)`. `Φ` and the
  quantiles `t_{0.975}`, `z_{0.975}`, `χ²_{0.95}` are worked out, not looked up. An edge rounded to two places, as for a table, is accepted.
  `P(X < k) = 0.9` is solved for k.
* **Two rows.** `x = 1, 2, 3` with `n = 4, 5, 6` is how often each is there, with `p = 0.2, 0.5, 0.3` how likely, with `y = …` pairs for the line of best
  fit and the correlation. Either letter may be the slope of the line.
* **Tests.** `x̄ = 52, s = 4, n = 16` (or the numbers themselves) with `μ_0 = 50` gives t, or z when σ is given; with `α = 0.05` the critical value of a
  two-sided test and what follows from it. Without `μ_0` it is the confidence interval. Rows `O` and `E` give χ².
* **Not built:** one-sided tests, tests of two samples or of a variance, classes such as 10–20, curves other than a line.

### 8.13 Inequalities and conditions

* **A condition** is `x ≠ 5`, `x > 0` and the like: one letter, one sign, one number. Written beside a task it says which numbers are meant.
  The solver (`MathSolver.withConditions`) takes it into account from the first line to the answer, and so does the checker. It may come before
  the task or, for `≠`, under it. Two lines that are each a condition and nothing else are only put together.
* **What is solved:** one power, logarithm or root on one side (undone step by step, the sign turning for a base below 1 and for a negative
  number), and what quotients of polynomials can say. Where a logarithm or a root means anything is worked out first and shown as a step of its own.
  A root beside an unknown is not squared, since that would not say the same where the other side is negative: the app looks where both
  are equal and tries between.
* **Anything else** is found by trying, up to a fixed number of ends, and says so. With a sine in it nothing is claimed.
* **Rounded ends:** `x > 0.08` for `x > ln 8 − 2` is right, when it is right to as many places as are written.
* **Reading:** `≥` with its line far below the corner was read as `>` and a minus. `PlainLines.compared` puts them together when the corner is
  straight on both sides and the line is about as wide.

### 8.14 More that is solved

| What | Example | How |
|---|---|---|
| Absolute values, also in inequalities | `|x - 4| = 2x + 1` | each case by itself, then those that do not fit are thrown out |
| Sine, cosine, tangent, with all solutions | `2cos²x - cos x - 1 = 0`, `sin x + cos x = 1` | a new letter for the function, `sin²x + cos²x = 1`, `sin 2x`, dividing by the cosine, or one shifted sine |
| Powers and logarithms | `4^x - 5·2^x + 4 = 0`, `log₂x + log₂(x - 2) = 3` | equal exponents, a new letter, logarithms put together |
| Even powers | `x⁴ - 5x² + 6 = 0` | by way of x² |
| Exact values | `√72 = 6√2`, `1/(√3 - 1)`, `sin π/3` | roots taken out, the root under the line removed |
| Several letters | `(a² - b²)/(a - b) = a + b` | multiplied out, made a product, cancelled with what must not be zero |
| Letters as coefficients, formulas | `ax + b = 0`, `S = πr²` | solved for x, or turned round for each letter |
| Two or three unknowns with a curve | `x² + y² = 25, x + y = 7` | one put into the others until one is left, answers in pairs or threes |
| Only the solutions between two numbers | `sin x = 1/2`, `0 ≤ x ≤ 2π` | all solutions first, then those in the range; also `x ∈ [0, 2π]`, above or below, or in one brace |
| Inequalities with a sine, cosine or tangent | `sin x > 1/2` | where both sides are equal, then the stretches between that fit: `π/6 + 2πk < x < 5π/6 + 2πk` |
| Whole numbers | `360`, `gcd(84, 36)` | primes |
| Polynomials divided with a rest | `(x³ + 2x² - 5)/(x + 1)` | long division |
| What a function looks like | `f(x) = x³ - 3x` | zeros, slope, highest and lowest points, inflection |

`MoreWays` holds the equations, `MoreTasks` the rest, `Periodic` the check of `x = π/6 + 2kπ`. An answer to an equation is given only
if it holds in the first line and covers every solution that trying numbers finds; one with letters only if it is worth the
same for numbers put in. About 300 random equations are solved in the tests, and the checker accepts first line and answer.

The stretches of an inequality are held against about a thousand numbers before they are shown. In a system with a curve the checker finds
where the curves meet, and a line is right when it is so at every one of those points; a point that is missing at the end is named.

One mistake that was there before: `|x| = x` was answered with single large numbers. It is now `x ≥ 0`.

### 8.15 Not built

Within calculus: a double integral over a region that only has a name (`∬_D`), and changing to polar coordinates, are *not certain*. Within
stages 1 and 2: a system with a curve is solved only where a letter can be got to stand alone without a root (`x² + y² = 25, x² - y² = 7`
is not), and its lines are *not certain* where the app cannot solve it or it has no solution. An inequality with a sine is solved where the
equation is. More than 24 solutions between two numbers are not written down.

## 9. The AI helper

Off by default. *Settings, AI helper* chooses who answers: nobody, the person's own computer (any program with the interface of OpenAI's
chat completions, such as Ollama), Claude with their own key, or a provider they add: from a list, or by its address. How to set it up: [AI-HELPER.md](../AI-HELPER.md).

| Part | Where |
|---|---|
| What was chosen, and the two ways of asking | `core/assistant`: `AssistantPlan`, `HttpAssistant` (answers arrive piece by piece) |
| What is asked for each button | `AssistantTasks` |
| Words and formulas in an answer, answers kept back until asked for | `AnswerText` |
| Word problems (stage 7) | `WordProblem` |
| Reading handwritten maths | `MathsByAssistant` |
| Keys in the system's safe store, the questions of one note | `assistant/AssistantService`, `assistant/NoteAssistant` |
| The sheet and the settings | `ui/assistant` |
| The help for one's own computer: steps, and pictures drawn by the app | `OwnComputerHelp`, `HelpPictures` |

**Decisions.**

* **What is sent is shown first**, the picture itself and the name of the computer it goes to. Nothing is sent by opening the sheet.
* **Locked notes are never sent**, and there the buttons are not offered.
* **No model is named in the app.** It asks the service which there are, and suggests the first. Models come and go faster than versions of an app.
* **A provider is an address and one of two ways of asking** (`OpenAiAssistant`, `ClaudeAssistant`), not code of its own. `apiOf` takes the
  address in whatever form the provider writes it, and only encrypted. Which model can see is for a person to choose: none is suggested unless there is only one.
* **A redirect is not followed.** What is asked, and the key, are for the address that was entered and no other.
* **The model turns words into equations and the app solves them** (§2). An answer that is no set of equations the app can read is
  not shown as one.
* **An answer changes nothing by itself.** It goes into the note as a text box when asked to, and is one step to undo.

**Tested** with a stand-in for the model: what is sent and when, each kind of trouble, an answer that breaks off, the way into the note and
back, both languages, large text and TalkBack names. **Not tested**: a real model, neither Ollama nor Claude. How well handwriting is read
depends on the model.
