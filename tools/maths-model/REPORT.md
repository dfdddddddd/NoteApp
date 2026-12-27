# Report: pen-stroke classifier for maths signs

All numbers are on the test part, which was scored once, after everything was fixed. Nothing was changed afterwards.
(The pictures of 20 random samples per class, looked at before training to check the data, were drawn from all three parts.)

| Number | Hoped for | Came out | |
|---|---|---|---|
| Right at first guess, all samples without junk | 92 % | **93.67 %** | reached |
| The same, averaged over the classes (macro) | 88 % | **91.08 %** | reached |
| Right within the first three guesses | 98.5 % | **98.96 %** | reached |
| Junk that is called junk | 90 % | **99.46 %** | reached |
| Real signs that are called junk | under 3 % | **0.49 %** | reached |
| Expected calibration error, 15 bins, everything | under 0.03 | **0.0120** | reached |

Test part: 22102 real samples and 3315 junk. Calibration error without junk: 0.0153. Temperature: 0.8156.


**All six targets were reached, but the averages hide weak signs.** These are below 80 %:
`q` 24 % (of 80), `N` 44 % (of 112), `n` 54 % (of 69), `y` 54 % (of 66), `c` 58 % (of 214), `g` 61 % (of 62), `\propto` 62 % (of 218), `e` 64 % (of 63), `Y` 65 % (of 63), `z` 67 % (of 135), `,` 67 % (of 12), `r` 70 % (of 71), `R` 70 % (of 88), `9` 72 % (of 88), `J` 72 % (of 111), `I` 73 % (of 107), `1` 73 % (of 115), `(` 75 % (of 12), `a` 76 % (of 80), `l` 76 % (of 194), `\pi` 78 % (of 206), `/` 79 % (of 180), `i` 80 % (of 64).

`+`: 100.0 % of 67. `=`: 100.0 %, but see below. The macro number without `=` is 91.01 %.

## What to know before relying on it

1. **`=` was trained and tested on made-up samples only.** No dataset has it. Its result says nothing about real handwriting.
2. **`+` had 21 real training samples.** Only HWRT has it (90 in all) and `synthetic()` cannot make it.
3. **Two rules for the split exclude each other in part.** 103 of the 118 users in HWRT's test part are also in its training
   part (one of them is user 16925, the anonymous Detexify import, which was split by sample). "Keep HWRT's test part" and "nobody in two parts" were both kept, so *everything* the known test writers drew
   went to the test part. HWRT's known writers are therefore not split 80 / 10 / 10, and digits and letters had
   only about 100 training samples each. Real samples of these signs are what would help most.
4. **Small test numbers.** `t`, `,`, `;`, `!`, `(`, `)` have 12 test samples each, all by 6 people: one sample is 8 points.
5. The anonymous Detexify drawings could only be split by sample, so the same person may be in several parts. That can make
   the numbers for Greek letters and operators look better than they are for a new writer.
6. Some pairs differ mostly in ways this input does not show well, or in how people write (`c` / `\subset`,
   `\propto` / `\alpha`, `q` / `9`, `I` / `|`). The app may have to settle these by context.

## Digits and Latin letters

| | UJI | HWRT |
|---|---|---|
| Digits | 91.0 % of 144 | 93.0 % of 1250 |
| Digits without the class `0` (it holds o, O, \circ, \degree too) | 89.8 % of 108 | 89.5 % of 761 |
| Latin letters | 92.9 % of 588 | 82.6 % of 4145 |

By source, all signs: detexify 94.8 % of 458, hwrt-test 96.3 % of 11407, hwrt-train 90.6 % of 9261, synthetic 100.0 % of 100, uji 90.9 % of 876. (`hwrt-train` is what the writers of HWRT's test part drew in its training part.)

## The twenty most common confusions

| Is | Taken for | Times | Of the test samples of that sign |
|---|---|---|---|
| `c` | `\subset` | 84 | 39.3 % |
| `\propto` | `\alpha` | 76 | 34.9 % |
| `N` | `\mathbb{N}` | 62 | 55.4 % |
| `q` | `9` | 53 | 66.2 % |
| `\pi` | `\Pi` | 45 | 21.8 % |
| `z` | `\mathbb{Z}` | 39 | 28.9 % |
| `n` | `\eta` | 28 | 40.6 % |
| `\phi` | `\emptyset` | 28 | 6.1 % |
| `I` | `|` | 25 | 23.4 % |
| `R` | `\mathbb{R}` | 25 | 28.4 % |
| `\alpha` | `\propto` | 23 | 5.9 % |
| `w` | `\omega` | 23 | 17.4 % |
| `l` | `|` | 22 | 11.3 % |
| `e` | `\rho` | 21 | 33.3 % |
| `y` | `Y` | 21 | 31.8 % |
| `g` | `9` | 20 | 32.3 % |
| `9` | `g` | 18 | 20.5 % |
| `\Pi` | `\pi` | 17 | 7.6 % |
| `\sqrt` | `v` | 16 | 8.9 % |
| `p` | `\rho` | 14 | 9.7 % |

## All classes

Training samples are those left after cleaning.

| Sign | Training real | Training synthetic | Dropped | Test | Right | Most often taken for |
|---|---|---|---|---|---|---|
| `0` | 1570 | 0 | 15 | 525 | 98.3 % | `\theta` (3) |
| `1` | 109 | 0 | 2 | 115 | 73.0 % | `\|` (10) |
| `2` | 116 | 0 | 0 | 116 | 96.6 % | `\alpha` (2) |
| `3` | 113 | 0 | 0 | 113 | 94.7 % | `\zeta` (2) |
| `4` | 105 | 0 | 0 | 64 | 92.2 % | `\forall` (1) |
| `5` | 105 | 0 | 0 | 81 | 92.6 % | `\zeta` (2) |
| `6` | 108 | 0 | 0 | 100 | 95.0 % | `\sigma` (4) |
| `7` | 107 | 0 | 0 | 76 | 93.4 % | `\eta` (1) |
| `8` | 112 | 0 | 0 | 116 | 96.6 % | `\delta` (3) |
| `9` | 110 | 0 | 0 | 88 | 71.6 % | `g` (18) |
| `a` | 112 | 0 | 0 | 80 | 76.2 % | `\partial` (6) |
| `A` | 125 | 0 | 0 | 141 | 98.6 % | `junk` (1) |
| `b` | 97 | 0 | 0 | 68 | 95.6 % | `G` (1) |
| `B` | 104 | 0 | 0 | 65 | 86.2 % | `\beta` (8) |
| `c` | 202 | 0 | 1 | 214 | 57.5 % | `\subset` (84) |
| `d` | 101 | 0 | 0 | 65 | 96.9 % | `\partial` (1) |
| `D` | 100 | 0 | 0 | 65 | 96.9 % | `0` (2) |
| `e` | 106 | 0 | 0 | 63 | 63.5 % | `\rho` (21) |
| `E` | 101 | 0 | 0 | 60 | 86.7 % | `\epsilon` (7) |
| `f` | 108 | 0 | 0 | 66 | 90.9 % | `\rho` (2) |
| `F` | 99 | 0 | 0 | 64 | 82.8 % | `\mp` (8) |
| `g` | 102 | 0 | 0 | 62 | 61.3 % | `9` (20) |
| `G` | 101 | 0 | 0 | 125 | 93.6 % | `junk` (5) |
| `h` | 101 | 0 | 0 | 65 | 98.5 % | `\hbar` (1) |
| `H` | 101 | 0 | 0 | 71 | 98.6 % | `junk` (1) |
| `i` | 103 | 0 | 0 | 64 | 79.7 % | `;` (7) |
| `I` | 100 | 0 | 1 | 107 | 72.9 % | `\|` (25) |
| `j` | 99 | 0 | 0 | 61 | 93.4 % | `/` (1) |
| `J` | 101 | 0 | 0 | 111 | 72.1 % | `\partial` (12) |
| `k` | 500 | 0 | 1 | 289 | 95.8 % | `junk` (6) |
| `l` | 789 | 0 | 6 | 194 | 76.3 % | `\|` (22) |
| `m` | 102 | 0 | 0 | 63 | 82.5 % | `M` (7) |
| `M` | 103 | 0 | 0 | 123 | 95.9 % | `\mu` (3) |
| `n` | 100 | 0 | 0 | 69 | 53.6 % | `\eta` (28) |
| `N` | 101 | 0 | 0 | 112 | 43.8 % | `\mathbb{N}` (62) |
| `p` | 198 | 0 | 0 | 145 | 87.6 % | `\rho` (14) |
| `q` | 97 | 0 | 0 | 80 | 23.8 % | `9` (53) |
| `Q` | 99 | 0 | 0 | 76 | 80.3 % | `\mathbb{Q}` (14) |
| `r` | 98 | 0 | 0 | 71 | 70.4 % | `\gamma` (9) |
| `R` | 102 | 0 | 0 | 88 | 70.5 % | `\mathbb{R}` (25) |
| `s` | 203 | 0 | 0 | 134 | 88.8 % | `\int` (7) |
| `t` | 96 | 0 | 0 | 12 | 100.0 % | - |
| `T` | 423 | 0 | 5 | 106 | 99.1 % | `\sigma` (1) |
| `u` | 877 | 0 | 1 | 301 | 95.0 % | `v` (5) |
| `v` | 1104 | 0 | 7 | 374 | 97.3 % | `u` (3) |
| `w` | 201 | 0 | 0 | 132 | 82.6 % | `\omega` (23) |
| `x` | 2059 | 0 | 13 | 496 | 98.8 % | `junk` (3) |
| `y` | 100 | 0 | 0 | 66 | 54.5 % | `Y` (21) |
| `Y` | 101 | 0 | 0 | 63 | 65.1 % | `y` (11) |
| `z` | 205 | 0 | 0 | 135 | 66.7 % | `\mathbb{Z}` (39) |
| `\alpha` | 1986 | 0 | 7 | 388 | 93.0 % | `\propto` (23) |
| `\beta` | 816 | 0 | 6 | 218 | 96.8 % | `B` (4) |
| `\gamma` | 842 | 0 | 4 | 201 | 97.0 % | `Y` (3) |
| `\delta` | 952 | 0 | 3 | 186 | 98.4 % | `\partial` (2) |
| `\epsilon` | 2670 | 0 | 11 | 604 | 99.5 % | `\Sigma` (3) |
| `\zeta` | 738 | 0 | 15 | 162 | 93.2 % | `\xi` (5) |
| `\eta` | 689 | 0 | 1 | 134 | 100.0 % | - |
| `\theta` | 1054 | 0 | 2 | 222 | 97.7 % | `\emptyset` (1) |
| `\lambda` | 760 | 0 | 1 | 156 | 96.2 % | `x` (3) |
| `\mu` | 826 | 0 | 1 | 228 | 97.8 % | `junk` (2) |
| `\xi` | 1971 | 0 | 5 | 372 | 97.6 % | `\zeta` (4) |
| `\pi` | 1185 | 0 | 10 | 206 | 77.7 % | `\Pi` (45) |
| `\rho` | 727 | 0 | 3 | 188 | 93.1 % | `e` (4) |
| `\sigma` | 856 | 0 | 4 | 169 | 96.4 % | `0` (2) |
| `\tau` | 561 | 0 | 5 | 117 | 96.6 % | `T` (3) |
| `\phi` | 2103 | 0 | 18 | 462 | 92.9 % | `\emptyset` (28) |
| `\psi` | 745 | 0 | 2 | 181 | 99.4 % | `\phi` (1) |
| `\omega` | 617 | 0 | 4 | 130 | 96.9 % | `u` (2) |
| `\Gamma` | 573 | 0 | 2 | 188 | 100.0 % | - |
| `\Delta` | 1046 | 0 | 9 | 253 | 99.6 % | `\angle` (1) |
| `\Lambda` | 1419 | 0 | 7 | 308 | 100.0 % | - |
| `\Xi` | 381 | 0 | 10 | 86 | 96.5 % | `\equiv` (2) |
| `\Pi` | 1506 | 0 | 12 | 225 | 91.6 % | `\pi` (17) |
| `\Sigma` | 4172 | 0 | 17 | 658 | 99.2 % | `junk` (4) |
| `\Omega` | 774 | 0 | 4 | 289 | 99.3 % | `junk` (2) |
| `\nabla` | 946 | 0 | 0 | 166 | 98.8 % | `junk` (2) |
| `\partial` | 1889 | 0 | 6 | 308 | 97.7 % | `\delta` (2) |
| `\infty` | 2319 | 0 | 3 | 334 | 99.7 % | `junk` (1) |
| `\emptyset` | 1227 | 0 | 3 | 240 | 96.7 % | `\phi` (8) |
| `\hbar` | 483 | 0 | 0 | 130 | 100.0 % | - |
| `-` | 441 | 0 | 1 | 148 | 98.6 % | `\sim` (2) |
| `+` | 21 | 0 | 0 | 67 | 100.0 % | - |
| `\pm` | 1170 | 0 | 6 | 222 | 99.5 % | `junk` (1) |
| `\mp` | 104 | 0 | 2 | 14 | 100.0 % | - |
| `\div` | 341 | 0 | 1 | 77 | 93.5 % | `:` (4) |
| `*` | 709 | 0 | 1 | 106 | 98.1 % | `junk` (1) |
| `\cdot` | 723 | 0 | 22 | 171 | 81.9 % | `0` (6) |
| `,` | 95 | 0 | 1 | 12 | 66.7 % | `)` (3) |
| `/` | 713 | 0 | 22 | 180 | 78.9 % | `,` (10) |
| `:` | 124 | 0 | 0 | 15 | 93.3 % | `!` (1) |
| `;` | 96 | 0 | 0 | 12 | 100.0 % | - |
| `!` | 96 | 0 | 0 | 12 | 100.0 % | - |
| `\%` | 774 | 0 | 11 | 134 | 97.0 % | `junk` (3) |
| `=` | 0 | 800 | 0 | 100 | 100.0 % | - |
| `<` | 723 | 0 | 0 | 197 | 92.4 % | `\angle` (13) |
| `>` | 740 | 0 | 0 | 171 | 99.4 % | `)` (1) |
| `\le` | 1138 | 0 | 3 | 185 | 99.5 % | `\subseteq` (1) |
| `\ge` | 904 | 0 | 12 | 153 | 99.3 % | `>` (1) |
| `\ne` | 1176 | 0 | 4 | 216 | 99.1 % | `\pm` (1) |
| `\approx` | 1610 | 0 | 8 | 243 | 99.2 % | `\cong` (2) |
| `\sim` | 1557 | 0 | 5 | 270 | 100.0 % | - |
| `\equiv` | 1979 | 0 | 1 | 318 | 99.7 % | `\Xi` (1) |
| `\cong` | 1793 | 0 | 9 | 276 | 99.3 % | `\equiv` (2) |
| `\propto` | 1166 | 0 | 5 | 218 | 61.5 % | `\alpha` (76) |
| `\to` | 1238 | 0 | 3 | 206 | 98.1 % | `junk` (3) |
| `\mapsto` | 876 | 0 | 3 | 119 | 100.0 % | - |
| `\Rightarrow` | 1586 | 0 | 6 | 260 | 98.8 % | `junk` (2) |
| `\Leftrightarrow` | 1145 | 0 | 3 | 199 | 96.0 % | `junk` (8) |
| `\notin` | 1039 | 0 | 4 | 147 | 100.0 % | - |
| `\subset` | 659 | 0 | 7 | 190 | 97.4 % | `c` (4) |
| `\subseteq` | 1233 | 0 | 2 | 204 | 100.0 % | - |
| `\cap` | 828 | 0 | 1 | 177 | 98.9 % | `/` (1) |
| `\setminus` | 741 | 0 | 2 | 170 | 98.8 % | `-` (1) |
| `\perp` | 1404 | 0 | 17 | 256 | 99.2 % | `\angle` (1) |
| `\forall` | 1695 | 0 | 8 | 247 | 99.6 % | `junk` (1) |
| `\exists` | 1042 | 0 | 1 | 243 | 100.0 % | - |
| `\neg` | 803 | 0 | 1 | 105 | 100.0 % | - |
| `\angle` | 219 | 0 | 4 | 31 | 100.0 % | - |
| `\int` | 2778 | 0 | 13 | 414 | 99.0 % | `s` (1) |
| `\oint` | 880 | 0 | 2 | 207 | 99.0 % | `\phi` (1) |
| `\sqrt` | 732 | 0 | 6 | 180 | 82.8 % | `v` (16) |
| `(` | 94 | 0 | 2 | 12 | 75.0 % | `c` (3) |
| `)` | 96 | 0 | 0 | 12 | 100.0 % | - |
| `[` | 723 | 0 | 5 | 190 | 99.5 % | `\int` (1) |
| `]` | 153 | 0 | 0 | 117 | 100.0 % | - |
| `\{` | 838 | 0 | 21 | 181 | 98.3 % | `\Sigma` (1) |
| `\}` | 289 | 0 | 4 | 124 | 97.6 % | `\xi` (1) |
| `\|` | 723 | 0 | 4 | 191 | 90.6 % | `I` (8) |
| `\mathbb{R}` | 1930 | 0 | 0 | 290 | 98.6 % | `junk` (3) |
| `\mathbb{N}` | 816 | 0 | 4 | 156 | 100.0 % | - |
| `\mathbb{Z}` | 811 | 0 | 2 | 171 | 98.2 % | `z` (2) |
| `\mathbb{Q}` | 212 | 0 | 0 | 85 | 97.6 % | `Q` (1) |
| `\mathbb{C}` | 394 | 0 | 1 | 52 | 100.0 % | - |
| `junk` | made anew | - | - | 3315 | 99.5 % | `\mathbb{N}` (3) |

In this table digits and letters are the *classes*: `x` holds `\times` and `\chi`, `v` holds `\vee` and `\nu`, and so on; UJI's o and O count as `0`.

## Data

* Classes left out: none. All 133 and `junk` are in the file.
* Read: 168233 HWRT, 11640 UJI, 210454 Detexify. None was without points.
* Duplicates removed before splitting: 126958, of which 126797 were Detexify drawings already in HWRT. 499 duplicates carried another label; the first one was kept, in the order HWRT test, HWRT training, UJI, Detexify.
* Detexify after that: 4589 used to fill classes up to 1000, 26592 not needed.
* Synthetic: 1000 of `=` (800 / 100 / 100).
* Parts: 94546 training, 10599 validation, 22102 test, without junk. Writers (training / validation / test): HWRT 265 / 33 / 143, UJI 48 / 6 / 6.
* Cleaning: 467 training samples dropped. Only samples among the worst 3 % of their class, with less than 5 % chance for their own label *and* another first guess, were dropped. 200 of them were looked at: mostly plain mislabellings, some only badly drawn.
* A single tap has no size, so by the letter of the duplicate rule all taps would be one drawing. Taps were compared by where they were made instead; otherwise almost every real `\cdot` would have been lost.

## Training

As in section 5: 40 epochs of 199 680 samples (390 batches of 512), twice. Choices the instructions left open: the macro accuracy that picks the weights
counts `junk` as one more class; the signs for junk are drawn with the same class balance as training; training junk is varied by `augment()` too.

| | Best epoch | Validation, macro with junk | Validation, signs |
|---|---|---|---|
| First training | 39 | 95.17 % | 96.08 % |
| Second, after cleaning (**handed over**) | 33 | 95.10 % | 95.87 % |

So the cleaning did not raise the validation numbers; the second one was handed over because the instructions say so.

* File check (section 6): 150 samples (one per sign and 17 junk, because 133 + 20 would be more than 150), worst difference 0.000001, 1 916 928 bytes, all tensors F32.
* Seeds: 20261226 for data, first training, validation and test junk; 20261227 for the second training.
* Python 3.12.0, PyTorch 2.14.1+cu126, NumPy 2.5.5, safetensors 0.8.0, Windows 11, one graphics card with 12 GB, 8 loader workers.
* Time: about 27 minutes for both trainings. The first was stopped on purpose after epoch 2 and resumed, to test the checkpoints. GPU arithmetic is not forced to be deterministic, so a repeat may differ slightly.
* `noteapp_symbols.py` is unchanged; no mistake was found in it.

To do it again: put the downloads where `prepare_data.py` says, then `prepare_data.py parse`, `prepare_data.py build`, `train.py all`, `train.py test`, `check_export.py`, `report.py`.

## Names unknown to `canonical()`

Signs of `CLASSES` under other names, added in `prepare_data.py` (`ALIASES`), with their counts before removing duplicates: `latex2e-OT1-[` → `[` (862, detexify), `latex2e-OT1-/` → `/` (809, detexify), `latex2e-OT1-_textless` → `<` (703, detexify), `latex2e-OT1-_textgreater` → `>` (684, detexify), `upgreek-OT1-_uppi` → `\pi` (526, detexify), `upgreek-OT1-_upalpha` → `\alpha` (516, detexify), `latex2e-OT1-_textbraceleft` → `\{` (480, detexify), `latex2e-OT1-|` → `|` (462, detexify), `latex2e-OT1-_bigcup` → `u` (457, detexify), `textcomp-OT1-_textpm` → `\pm` (422, detexify), `textcomp-OT1-_texttimes` → `x` (405, detexify), `textcomp-OT1-_textdegree` → `0` (382, detexify), `upgreek-OT1-_upxi` → `\xi` (362, detexify), `\ohm` → `\Omega` (330, hwrt), `stmaryrd-OT1-_shortrightarrow` → `\to` (295, detexify), `upgreek-OT1-_upmu` → `\mu` (285, detexify), `latex2e-OT1-_bigcap` → `\cap` (282, detexify), `\shortrightarrow` → `\to` (275, hwrt), `gensymb-OT1-_ohm` → `\Omega` (261, detexify), `upgreek-OT1-_uptau` → `\tau` (258, detexify), `latex2e-OT1-_bigwedge` → `\Lambda` (256, detexify), `upgreek-OT1-_uplambda` → `\lambda` (236, detexify), `upgreek-OT1-_Upsigma` → `\Sigma` (211, detexify), `upgreek-OT1-_Uppi` → `\Pi` (205, detexify), `upgreek-OT1-_upbeta` → `\beta` (200, detexify), `upgreek-OT1-_updelta` → `\delta` (194, detexify), `latex2e-OT1-_textbackslash` → `\setminus` (190, detexify), `\longmapsto` → `\mapsto` (181, hwrt), `upgreek-OT1-_Upomega` → `\Omega` (181, detexify), `upgreek-OT1-_upgamma` → `\gamma` (175, detexify), `latex2e-OT1-]` → `]` (171, detexify), `latex2e-OT1-_bigvee` → `v` (169, detexify), `latex2e-OT1-_longmapsto` → `\mapsto` (165, detexify), `upgreek-OT1-_upsigma` → `\sigma` (156, detexify), `amssymb-OT1-_thicksim` → `\sim` (153, detexify), `latex2e-OT1-_textasteriskcentered` → `*` (151, detexify), `textcomp-OT1-_textrightarrow` → `\to` (151, detexify), `textcomp-OT1-_textasteriskcentered` → `*` (145, detexify), `latex2e-OT1-_textbar` → `|` (138, detexify), `upgreek-OT1-_Updelta` → `\Delta` (133, detexify), `upgreek-OT1-_upzeta` → `\zeta` (122, detexify), `amssymb-OT1-_thickapprox` → `\approx` (120, detexify), `upgreek-OT1-_Upgamma` → `\Gamma` (118, detexify), `latex2e-OT1-_---` → `-` (114, detexify), `latex2e-OT1-_--` → `-` (93, detexify), `textcomp-OT1-_textlnot` → `\neg` (89, detexify), `textcomp-OT1-_textdiv` → `\div` (88, detexify), `upgreek-OT1-_uppsi` → `\psi` (86, detexify), `latex2e-OT1-_textendash` → `-` (85, detexify), `upgreek-OT1-_upeta` → `\eta` (84, detexify), `latex2e-OT1-_textbraceright` → `\}` (83, detexify), `amssymb-OT1-_smallsetminus` → `\setminus` (78, detexify), `latex2e-OT1-_cdotp` → `\cdot` (78, detexify), `upgreek-OT1-_uprho` → `\rho` (75, detexify), `upgreek-OT1-_upomega` → `\omega` (75, detexify), `latex2e-OT1-_textemdash` → `-` (72, detexify), `latex2e-OT1-_colon` → `:` (68, detexify), `upgreek-OT1-_Upxi` → `\Xi` (59, detexify), `amssymb-OT1-_hslash` → `\hbar` (56, detexify), `amssymb-OT1-_centerdot` → `\cdot` (49, detexify), `textcomp-OT1-_textminus` → `-` (42, detexify), `latex2e-OT1-_ldotp` → `\cdot` (40, detexify), `upgreek-OT1-_Uplambda` → `\Lambda` (38, detexify), `latex2e-OT1-_textperiodcentered` → `\cdot` (21, detexify), `textcomp-OT1-_textperiodcentered` → `\cdot` (18, detexify).

Left out, HWRT: `\square` 2179, `\oplus` 1337, `\&` 1286, `\otimes` 1076, `\vdash` 1068, `\#` 1067, `\mathbb{1}` 948, `\heartsuit` 910, `\checkmark` 875, `\mathcal{O}` 867, `\mathscr{L}` 804, `\lesssim` 773, `\llbracket` 773, `\aleph` 763, `\therefore` 762, `\AA` 758, `\mathcal{L}` 743, `\hookrightarrow` 667, `\gtrsim` 641, `\leadsto` 624, `\triangleq` 569, `\lightning` 549, `\prec` 523, `\leftrightarrow` 505, `\ni` 489, `\odot` 486, `\models` 474, `\vDash` 453, `\lfloor` 420, `\twoheadrightarrow` 415, `\supset` 411, `\vdots` 408, `\supseteq` 404, `\blacksquare` 402, `\ddots` 399, `\mathcal{F}` 393, `\$` 387, `\not\equiv` 383, `\male` 380, `\|` 370, `\succ` 362, `\mathcal{P}` 362, `\parallel` 359, `\mathcal{A}` 359, `\wp` 356, `\bullet` 350, `\nmid` 348, `\lceil` 347, `\S` 345, `\mathcal{N}` 330, `\celsius` 329, `\oiint` 320, `\o` 314, `\nexists` 312, `\mathds{1}` 311, `\astrosun` 298, `\fint` 296, `\sqsubseteq` 288, `\ae` 286, `\mathcal{E}` 282, `\checked` 279, `\preceq` 277, `\clubsuit` 274, `\Bowtie` 268, `\rtimes` 267, `\sqcup` 264, `\star` 261, `\dag` 252, `\diamond` 250, `\mathcal{H}` 242, `\copyright` 241, `\bowtie` 240, `\ss` 240, `\subsetneq` 239, `\iddots` 238, `\sharp` 237, `\O` 237, `\aa` 231, `\uparrow` 227, `\mars` 227, `\mathfrak{S}` 223, `\ltimes` 221, `\mathcal{M}` 221, `\mathscr{C}` 219, `\rightharpoonup` 217, `\because` 215, `\boxtimes` 214, `\dashv` 213, `\leftarrow` 209, `\rightleftharpoons` 209, `\mathscr{H}` 209, `\downarrow` 204, `\mathcal{D}` 204, `\mathds{E}` 203, `\with` 202, `\succeq` 201, `\nearrow` 201, `\nsubseteq` 199, `\mathds{P}` 198, `\triangledown` 194, `\Re` 193, `\mathscr{S}` 193, `\nrightarrow` 185, `\mathscr{A}` 185, `\amalg` 184, `\uplus` 184, `\mathcal{C}` 184, `\mathcal{T}` 184, `\preccurlyeq` 183, `\mathcal{S}` 183, `\doteq` 180, `\female` 176, `\rceil` 175, `\rrbracket` 175, `\rightsquigarrow` 171, `\coprod` 167, `\trianglelefteq` 167, `\circlearrowleft` 167, `\Downarrow` 164, `\curvearrowright` 163, `\sun` 163, `\mathcal{B}` 160, `\mathcal{R}` 160, `\iota` 156, `\mathcal{Z}` 156, `\lozenge` 155, `\mathfrak{A}` 154, `\triangleright` 152, `\pounds` 150, `\asymp` 150, `\dotsc` 150, `\AE` 149, `\sqcap` 148, `\rfloor` 147, `\varpi` 146, `\nvDash` 144, `\searrow` 142, `\fullmoon` 142, `\varoiint` 141, `\backsim` 141, `\Leftarrow` 140, `\circlearrowright` 139, `\rightrightarrows` 139, `\upharpoonright` 139, `\mathscr{D}` 139, `\dots` 138, `\Vdash` 135, `\triangleleft` 133, `\mathscr{F}` 132, `\mathsection` 127, `\flat` 127, `\venus` 126, `\mathcal{X}` 124, `\rightleftarrows` 123, `\boxdot` 121, `\mapsfrom` 121, `\Im` 121, `\circledR` 119, `\circledast` 118, `\mathfrak{X}` 115, `\mathscr{P}` 115, `\mathcal{G}` 114, `\mathcal{U}` 114, `\circledcirc` 113, `L` 111, `\pitchfork` 111, `\diamondsuit` 111, `\mathfrak{M}` 110, `\barwedge` 108, `\guillemotleft` 107, `\boxplus` 105, `\lhd` 105, `\sphericalangle` 103, `\ominus` 101, `\mathscr{E}` 101, `\leftmoon` 101, `\multimap` 99, `\L` 99, `\varsubsetneq` 98, `\gtrless` 97, `\nRightarrow` 97, `\parr` 95, `\between` 94, `\frown` 90, `\mathbb{H}` 72, `\blacktriangleright` 60, `\wr` 56.

Left out, UJI: `ñ` 120, `á` 120, `é` 120, `í` 120, `ó` 120, `ú` 120, `ü` 120, `L` 120, `Ñ` 120, `Á` 120, `É` 120, `Í` 120, `Ó` 120, `Ú` 120, `Ü` 120, `¿` 120, `?` 120, `¡` 120, `"` 120, `@` 120, `€` 120, `$` 120, `º` 120, `ª` 120. `L` is a plain letter that `CLASSES` lacks.

Left out, Detexify: 924 names, in `unknown_names.txt` with their counts.
