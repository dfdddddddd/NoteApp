# Train a pen-stroke classifier for handwritten maths signs

*Paste this whole file to the AI that will do the training. It needs to be able to run Python and to download
files. Nothing else from the project is needed.*

---

You are training a small neural network that tells which **one maths sign** a few pen strokes are: a digit, a
letter, `+`, `\int`, `\sqrt`. It goes into NoteApp, a handwriting note app for Android tablets. The app already
does everything else: it groups the strokes on a page into signs, asks this network about each group, and builds the
equation from the answers and their positions. **Do not build an equation recogniser. Train this one classifier.**

The app reads your result with its own code, without PyTorch or ONNX. So the input, the network and the file
format below are fixed. **Use the module `noteapp_symbols.py` from section 3 unchanged.** If you find a
mistake in it, stop and say so instead of working around it.

## 1. What to hand over

| File | What it is |
|---|---|
| `symbols.safetensors` | the trained network, written by `export()` |
| `symbols-check.json` | test signs with the answers it gave, written by `write_check()`; the app proves with it that it computes the same |
| `REPORT.md` | the numbers of section 7, honestly, also where a target was missed |
| `ATTRIBUTION.md` | every dataset used: name, authors, where from, licence, what was changed |
| `train.py`, `prepare_data.py` | everything needed to do it again from the original downloads, with fixed random seeds |

## 2. Data: only what may be used in an app that is sold

The app will be sold and will show ads. **Every sample must be allowed for commercial use.** Read the licence on
the dataset's own page before using it, and write it into `ATTRIBUTION.md`. If it is not what is said here, stop
and tell me.

| Use | Dataset | Licence as far as I know | Where |
|---|---|---|---|
| **Main** | HWRT, "database of handwritten symbols" (Martin Thoma; about 90 % of it comes from Detexify). Roughly 370 kinds of sign, digits and Latin letters among them | ODbL | https://zenodo.org/records/50022 (about 141 MB), described at https://martin-thoma.com/write-math/ |
| **Digits, letters, brackets, punctuation** | UJI Pen Characters, version 2: 11 640 characters by 60 people | CC BY 4.0 | https://archive.ics.uci.edu/dataset/177 |
| Only to fill up signs with fewer than 1000 samples | Detexify's own data, newer than HWRT | ODbL | https://github.com/kirel/detexify-data (its README links to the download) |
| Signs the others lack | `synthetic()` in the module | ours | - |

**Never use** MathWriting, CROHME, HME100K or anything marked NC, "research only" or without a licence. Do not start
from pretrained weights either: train from nothing. If I also gave you a file `NoteApp-maths-samples.json`, it is
the app's own exam: do not train on it, and do not look at it to make decisions.

What is known of the formats. Look at the files yourself; where they differ, the files are right:

* **HWRT**: `symbols.csv` (symbol_id, latex, ...) and `train-data.csv` / `test-data.csv`. The strokes are JSON: a list of
  strokes, each a list of `{"x":, "y":, "time":}`. y goes down.
* **UJI**: `ujipenchars2.txt`, plain text, `//` begins a comment. `WORD <character> <session>`, then `NUMSTROKES n`, then
  for each stroke `POINTS n # x1 y1 x2 y2 ...`. Check whether y goes down by drawing a few; turn it over if not.
* **Detexify**: records with a key such as `amssymb-OT1-_bigstar` (package, encoding, command with `_` for the
  backslash) and `data`, a list of strokes of `{x, y, t}`.

### Preparing it

1. Turn every sample into `(label, strokes, source, writer)`. A stroke is a list of `(x, y)`, y down. Drop samples
   without points. `canonical(latex)` in the module gives the app's label or `None`; leave out what is `None`.
   **Print every LaTeX name that came out as `None`, with its count**, and look through that list: if a sign
   of `CLASSES` hides there under a name I did not foresee, add the name to that class and say so in the report.
   Do not add, remove or rename classes.
2. Remove duplicates **before splitting**: HWRT contains Detexify's data, so the same drawing can come twice. Two samples are the
   same when their points, moved to 0, 0 and scaled to 100, agree after rounding.
3. Split by **writer**, 80 / 10 / 10, wherever the writer is known, so that nobody is in two parts. Keep HWRT's own
   test part in the test part. Where the writer is not known, split by sample.
4. **Draw 20 random samples of each class into one picture and look at it**, if you can look at pictures. Crowd-sourced drawings contain
   nonsense, and an upside-down dataset shows at once.
5. A class with fewer than 100 real samples gets `synthetic()` ones up to 1000, if the module can make it. If it cannot
   and there are fewer than 50, leave the class out of the labels and say so. The app copes with a missing label.

## 3. The module

Save as `noteapp_symbols.py`. It needs only `torch` and `numpy`.

```python
"""What NoteApp and its training must agree on: labels, input, network, file. Do not change it."""
import json, math, struct
import numpy as np
import torch
from torch import nn

SIZE, CHANNELS, EXTRA = 32, 5, 3
JUNK = "junk"

# The app's label, and the names the datasets have for it. Signs that look the same once their size is taken
# away are one class: the app tells x from X and from a multiplication sign by size and place.
CLASSES = {
    "0": "0 o O \\circ \\degree \\bigcirc", "1": "1", "2": "2", "3": "3", "4": "4", "5": "5", "6": "6", "7": "7", "8": "8", "9": "9",
    "a": "a", "A": "A", "b": "b", "B": "B", "c": "c C", "d": "d", "D": "D", "e": "e", "E": "E", "f": "f", "F": "F",
    "g": "g", "G": "G", "h": "h", "H": "H", "i": "i", "I": "I", "j": "j", "J": "J", "k": "k K \\kappa \\varkappa", "l": "l \\ell",
    "m": "m", "M": "M", "n": "n", "N": "N", "p": "p P", "q": "q", "Q": "Q", "r": "r", "R": "R", "s": "s S", "t": "t", "T": "T \\top",
    "u": "u U \\cup \\upsilon", "v": "v V \\vee \\nu", "w": "w W", "x": "x X \\times \\chi", "y": "y", "Y": "Y", "z": "z Z",
    "\\alpha": "\\alpha", "\\beta": "\\beta", "\\gamma": "\\gamma", "\\delta": "\\delta",
    "\\epsilon": "\\epsilon \\varepsilon \\in", "\\zeta": "\\zeta", "\\eta": "\\eta", "\\theta": "\\theta \\vartheta \\Theta",
    "\\lambda": "\\lambda", "\\mu": "\\mu", "\\xi": "\\xi", "\\pi": "\\pi", "\\rho": "\\rho \\varrho", "\\sigma": "\\sigma",
    "\\tau": "\\tau", "\\phi": "\\phi \\varphi \\Phi", "\\psi": "\\psi \\Psi", "\\omega": "\\omega", "\\Gamma": "\\Gamma",
    "\\Delta": "\\Delta \\triangle \\vartriangle", "\\Lambda": "\\Lambda \\wedge \\land", "\\Xi": "\\Xi",
    "\\Pi": "\\Pi \\prod", "\\Sigma": "\\Sigma \\sum", "\\Omega": "\\Omega", "\\nabla": "\\nabla", "\\partial": "\\partial",
    "\\infty": "\\infty", "\\emptyset": "\\emptyset \\varnothing \\diameter", "\\hbar": "\\hbar",
    "-": "-", "+": "+", "\\pm": "\\pm", "\\mp": "\\mp", "\\div": "\\div", "*": "* \\ast", "\\cdot": "\\cdot .", ",": ",",
    "/": "/ \\prime '", ":": ":", ";": ";", "!": "!", "\\%": "\\% %", "=": "=",
    "<": "< \\langle", ">": "> \\rangle", "\\le": "\\le \\leq \\leqslant", "\\ge": "\\ge \\geq \\geqslant", "\\ne": "\\ne \\neq",
    "\\approx": "\\approx", "\\sim": "\\sim", "\\equiv": "\\equiv", "\\cong": "\\cong \\simeq", "\\propto": "\\propto \\varpropto",
    "\\to": "\\to \\rightarrow \\longrightarrow", "\\mapsto": "\\mapsto", "\\Rightarrow": "\\Rightarrow \\Longrightarrow \\implies",
    "\\Leftrightarrow": "\\Leftrightarrow \\Longleftrightarrow \\iff",
    "\\notin": "\\notin", "\\subset": "\\subset", "\\subseteq": "\\subseteq", "\\cap": "\\cap", "\\setminus": "\\setminus \\backslash",
    "\\perp": "\\perp \\bot", "\\forall": "\\forall", "\\exists": "\\exists", "\\neg": "\\neg \\lnot", "\\angle": "\\angle",
    "\\int": "\\int", "\\oint": "\\oint", "\\sqrt": "\\sqrt \\sqrt{} \\surd",
    "(": "(", ")": ")", "[": "[", "]": "]", "\\{": "\\{ \\lbrace", "\\}": "\\} \\rbrace", "|": "| \\mid \\vert",
    "\\mathbb{R}": "\\mathbb{R} \\mathds{R}", "\\mathbb{N}": "\\mathbb{N} \\mathds{N}", "\\mathbb{Z}": "\\mathbb{Z} \\mathds{Z}",
    "\\mathbb{Q}": "\\mathbb{Q} \\mathds{Q}", "\\mathbb{C}": "\\mathbb{C} \\mathds{C}",
}
_NAMES = {name: label for label, names in CLASSES.items() for name in names.split()}


def canonical(latex):
    """The app's label for a dataset's LaTeX, or None. Takes Detexify's keys ("amssymb-OT1-_leqslant") as well."""
    name = latex.strip().strip("$")
    if name in _NAMES:
        return _NAMES[name]
    if name.count("-") >= 2 and "_" in name:
        return _NAMES.get("\\" + name.split("_", 1)[1])
    return None


# ------------------------------------------------------------------------------------- the input

def features(strokes):
    """Strokes, each a list of (x, y) with y down, as (CHANNELS, SIZE, SIZE) and (EXTRA,) float32.

    Channels 0 to 3 are how much ink runs at 0, 45, 90 and 135 degrees, 4 is where strokes begin and end.
    Neither the order nor the direction of the strokes matters.
    """
    picture = np.zeros((CHANNELS, SIZE, SIZE), np.float64)
    extra = np.zeros(EXTRA, np.float32)
    strokes = [np.asarray(s, np.float64).reshape(-1, 2) for s in strokes if len(s)]
    if not strokes:
        return picture.astype(np.float32), extra
    points = np.concatenate(strokes)
    low, high = points.min(0), points.max(0)
    width, height = high - low
    size = max(width, height)
    scale = 27.0 / size if size > 0 else 0.0
    middle = (low + high) / 2

    def splat(channel, x, y, weight):
        x0, y0 = np.floor(x).astype(np.int64), np.floor(y).astype(np.int64)
        fx, fy = x - x0, y - y0
        np.add.at(picture, (channel, y0, x0), weight * (1 - fx) * (1 - fy))
        np.add.at(picture, (channel, y0, x0 + 1), weight * fx * (1 - fy))
        np.add.at(picture, (channel, y0 + 1, x0), weight * (1 - fx) * fy)
        np.add.at(picture, (channel, y0 + 1, x0 + 1), weight * fx * fy)

    total = 0.0
    for stroke in strokes:
        p = 15.5 + (stroke - middle) * scale
        for end in (p[0], p[-1]):
            splat(np.array([4]), end[:1], end[1:], 1.0)
        d = p[1:] - p[:-1]
        length = np.sqrt(d[:, 0] * d[:, 0] + d[:, 1] * d[:, 1])
        keep = length > 1e-9
        a, d, length = p[:-1][keep], d[keep], length[keep]
        if not len(length):
            continue
        total += length.sum()
        pieces = np.maximum(1, np.ceil(length / 0.5)).astype(np.int64)
        which = np.repeat(np.arange(len(pieces)), pieces)
        step = np.arange(pieces.sum()) - np.repeat(np.cumsum(pieces) - pieces, pieces)
        along = (step + 0.5) / pieces[which]
        x, y = a[which, 0] + d[which, 0] * along, a[which, 1] + d[which, 1] * along
        weight = (length / pieces)[which]
        turn = np.mod(np.arctan2(d[:, 1], d[:, 0]) / (math.pi / 4), 4.0)
        first = np.floor(turn).astype(np.int64)
        part = (turn - first)[which]
        first = first[which]
        splat(first % 4, x, y, weight * (1 - part))
        splat((first + 1) % 4, x, y, weight * part)
    if size > 0:
        extra[0] = (width - height) / size
        extra[2] = min(1.0, total / 270.0)
    extra[1] = min(1.0, len(strokes) / 5.0)
    return np.minimum(picture, 1.0).astype(np.float32), extra


# ------------------------------------------------------------------------------------- the network

class SymbolNet(nn.Module):
    """About half a million weights. Small because a tablet runs it a hundred times for one line of writing."""

    def __init__(self, classes):
        super().__init__()
        def conv(a, b):
            return nn.Sequential(nn.Conv2d(a, b, 3, padding=1, bias=False), nn.BatchNorm2d(b), nn.ReLU())
        self.conv1, self.conv2, self.conv3 = conv(CHANNELS, 24), conv(24, 48), conv(48, 48)
        self.conv4, self.conv5 = conv(48, 96), conv(96, 96)
        self.pool, self.drop = nn.MaxPool2d(2), nn.Dropout(0.4)
        self.dense1, self.dense2 = nn.Linear(96 * 4 * 4 + EXTRA, 192), nn.Linear(192, classes)

    def forward(self, picture, extra):
        x = self.pool(self.conv1(picture))
        x = self.pool(self.conv3(self.conv2(x)))
        x = self.pool(self.conv5(self.conv4(x)))
        x = torch.cat([x.flatten(1), extra], 1)
        return self.dense2(self.drop(torch.relu(self.dense1(self.drop(x)))))


# ------------------------------------------------------------------------------------- the files

def export(net, labels, temperature, attribution, path="symbols.safetensors"):
    """labels: in the order of the outputs. The batch normalisation is worked into the weights."""
    net.eval()
    assert net.dense2.out_features == len(labels) and labels.count(JUNK) == 1
    assert all(label == JUNK or label in CLASSES for label in labels) and len(set(labels)) == len(labels)
    tensors = {}
    for i in range(1, 6):
        conv, norm = getattr(net, f"conv{i}")[0], getattr(net, f"conv{i}")[1]
        by = norm.weight / torch.sqrt(norm.running_var + norm.eps)
        tensors[f"conv{i}.weight"] = conv.weight * by[:, None, None, None]
        tensors[f"conv{i}.bias"] = norm.bias - norm.running_mean * by
    for name in ("dense1", "dense2"):
        tensors[f"{name}.weight"], tensors[f"{name}.bias"] = getattr(net, name).weight, getattr(net, name).bias
    header = {"__metadata__": {
        "format": "noteapp-maths-symbols", "version": "1", "labels": json.dumps(labels),
        "temperature": repr(float(temperature)), "attribution": attribution,
    }}
    data = b""
    for name, tensor in tensors.items():
        raw = tensor.detach().cpu().numpy().astype("<f4").tobytes()
        header[name] = {"dtype": "F32", "shape": list(tensor.shape), "data_offsets": [len(data), len(data) + len(raw)]}
        data += raw
    text = json.dumps(header).encode()
    text += b" " * (-len(text) % 8)
    with open(path, "wb") as out:
        out.write(struct.pack("<Q", len(text)) + text + data)


def write_check(net, labels, temperature, samples, path="symbols-check.json"):
    """samples: a hundred or more (label, strokes) of the test part, some of them junk."""
    net.eval()
    checks = []
    for label, strokes in samples:
        strokes = [[[round(float(x), 2), round(float(y), 2)] for x, y in s] for s in strokes]
        picture, extra = features(strokes)
        with torch.no_grad():
            logits = net.cpu()(torch.from_numpy(picture)[None], torch.from_numpy(extra)[None])[0]
        chances = torch.softmax(logits / temperature, 0).tolist()
        checks.append({"label": label, "strokes": strokes, "chances": [round(c, 6) for c in chances]})
    with open(path, "w") as out:
        json.dump({"labels": labels, "checks": checks}, out)


# ------------------------------------------------------------------------------------- made-up and varied samples

def _line(a, b, rng, bend=0.04):
    a, b = np.asarray(a, float), np.asarray(b, float)
    t = np.linspace(0, 1, 16)[:, None]
    side = np.array([a[1] - b[1], b[0] - a[0]])
    return a + (b - a) * t + side * (rng.normal(0, bend) * 4 * t * (1 - t))


def synthetic(label, rng):
    """A made-up drawing of one of the plainest signs, in a box of about 100, or None for any other."""
    n = lambda spread=4: rng.normal(0, spread)
    dot = lambda x, y: np.array([x, y]) + np.cumsum(rng.normal(0, 1.2, (rng.integers(1, 6), 2)), 0)
    if label == "-":
        return [_line((0, n()), (100, n()), rng)]
    if label == "=":
        gap = rng.uniform(15, 60)
        return [_line((n(6), n()), (100 + n(6), n()), rng), _line((n(6), gap + n()), (100 + n(6), gap + n()), rng)]
    if label == "|":
        return [_line((n(3), 0), (n(3), 100), rng, 0.02)]
    if label == "/":
        return [_line((rng.uniform(15, 70), 0), (0, 100), rng)]
    if label == "\\cdot":
        return [dot(0, 0)]
    if label == ":":
        return [dot(n(6), 0), dot(n(6), 60 + n(12))]
    if label in ",;":
        comma = (_line((rng.uniform(10, 50), 0), (0, 100), rng, 0.2) if rng.random() < .5 else
                 np.array([[20, 0], [32, 10], [30, 45], [0, 100]]) + rng.normal(0, 5, (4, 2)))
        return [comma] if label == "," else [dot(rng.uniform(10, 50), -rng.uniform(40, 130)), comma]
    if label == "!":
        return [_line((n(3), 0), (n(3), 75), rng, 0.02), dot(n(3), 100)]
    if label in "()":
        t = np.linspace(-1, 1, 24)
        depth = rng.uniform(12, 35)
        x = depth * np.abs(t) ** rng.uniform(1.6, 2.6)
        return [np.stack([x if label == "(" else -x, 50 * t + n(1)], 1)]
    if label in "[]":
        w = rng.uniform(15, 40) * (1 if label == "[" else -1)
        corners = [(w + n(3), n(3)), (n(2), n(3)), (n(2), 100 + n(3)), (w + n(3), 100 + n(3))]
        return [np.concatenate([_line(corners[i], corners[i + 1], rng) for i in range(3)])]
    return None


WIDE = {"-", "=", "\\to", "\\Rightarrow", "\\Leftrightarrow", "\\mapsto", "\\sim", "\\approx"}
TALL = {"(", ")", "[", "]", "\\{", "\\}", "|", "\\int", "\\oint", "/"}


def augment(label, strokes, rng):
    """A new variation of a training sample. Never used on validation or test samples."""
    strokes = [np.asarray(s, np.float64).reshape(-1, 2).copy() for s in strokes if len(s)]
    points = np.concatenate(strokes)
    size = max(np.ptp(points, 0).max(), 1e-6)
    middle = (points.min(0) + points.max(0)) / 2
    strokes = [(s - middle) / size for s in strokes]
    if label == "\\sqrt" and rng.random() < .8:
        # In an equation the bar goes on over whatever is under it.
        last = max(range(len(strokes)), key=lambda i: strokes[i][:, 0].max())
        s = strokes[last]
        s = s if s[-1, 0] >= s[0, 0] else s[::-1]
        end, more = s[-1], rng.uniform(0, 5)
        t = np.linspace(0, 1, 20)[1:, None]
        strokes[last] = np.concatenate([s, end + t * np.array([more, rng.normal(0, .05) * more])])
    turn, shear = rng.normal(0, math.radians(5)), rng.normal(0, .12)
    stretch = np.exp(rng.normal(0, .12, 2))
    if label in WIDE:
        stretch[0] *= np.exp(rng.uniform(0, 1.0))
    if label in TALL:
        stretch[1] *= np.exp(rng.uniform(0, 1.0))
    matrix = np.array([[math.cos(turn), -math.sin(turn)], [math.sin(turn), math.cos(turn)]]) @ np.array([[1, shear], [0, 1]]) @ np.diag(stretch)
    wave, phase = rng.normal(0, .012, (2, 2)), rng.uniform(0, 6.3, 2)
    out = []
    for s in strokes:
        s = s @ matrix.T
        s = s + np.sin(s[:, ::-1] * 7 + phase) @ wave
        out.append((s + rng.normal(0, .02, 2)) * 100)
    return out


def junk(pick, rng):
    """Strokes that belong to two signs. pick() gives a random (label, strokes) of the same part of the data."""
    plain = {"-", "|", "/", ",", "\\cdot", ":", ";", "1", "l", "I", "=", "(", ")", "\\sqrt"}
    while True:
        (a, first), (b, second) = pick(), pick()
        if a not in plain and b not in plain:
            break
    def unit(strokes):
        points = np.concatenate(strokes)
        return [(s - points.min(0)) / max(np.ptp(points, 0).max(), 1e-6) for s in strokes]
    first, second = unit([np.asarray(s, float).reshape(-1, 2) for s in first if len(s)]), unit([np.asarray(s, float).reshape(-1, 2) for s in second if len(s)])
    if len(second) > 1 and rng.random() < .5:
        second = [second[rng.integers(len(second))]]
    scale = rng.choice([1.0, rng.uniform(.4, .8)])
    right = max(s[:, 0].max() for s in first)
    left = min(s[:, 0].min() for s in second) * scale
    move = np.array([right + rng.uniform(-.05, .35) - left, rng.uniform(-.4, .6)])
    return [s * 100 for s in first] + [(s * scale + move) * 100 for s in second]
```

## 4. The class `junk`

The app also asks about groups of strokes that are *not* one sign: half of an `x` with the `2` beside it. For those
the network must say `junk`. Make them with `junk(pick, rng)`, always from samples of the same part of the data
(training junk from training samples, test junk from test samples), fresh in every epoch, and let them be **15 % of
every batch**. In the validation and test parts, add as many junk samples as 15 % of that part, made once with a fixed seed.

## 5. Training

This is a starting point that should work; change it if the validation part says so, and write down what you changed.

* Input: `features(augment(label, strokes, rng))` for training, `features(strokes)` for validation and test. Augment anew every epoch.
* Balance: draw a class with a chance proportional to the **square root** of its size, with at most 3000 counted, so rare signs are learned and
  common ones not forgotten.
* Loss: cross-entropy with label smoothing 0.05. AdamW, weight decay 0.01, learning rate 0.002 with one warm-up epoch and then a cosine down
  to nothing. Batches of 512, about 40 epochs of 200 000 samples. Keep the weights with the best **macro** accuracy on the validation part.
* It is small: any graphics card or a free notebook will do, and a processor alone if you are patient. Making the features takes most of the time, so
  use several data loader workers.
* **One round of cleaning**: when the first training is done, look at the *training* samples it finds least likely to be what they are called.
  Drop at most the worst 3 % of each class, and train once more from nothing. Never clean the validation or test parts.
* **Temperature**: afterwards, with the weights fixed, find the one number `temperature` that makes the cross-entropy (without smoothing) on the validation part
  smallest for `softmax(logits / temperature)`. The app shows doubt to the person, so 0.7 must mean right in seven cases of ten.

Before the long training, do a short one of a few minutes with everything including `export` and `write_check`, to see that all of it works.

## 6. Check the file before handing it over

Read `symbols.safetensors` back with the `safetensors` library, build the same network **without** batch normalisation (`nn.Conv2d(..., bias=True)`)
from it, run every sample of `symbols-check.json` through it, and compare with the `chances` there. They must agree within 0.0001. The file must be
smaller than 3 MB and must have the tensors `conv1` to `conv5`, `dense1` and `dense2`, each with `weight` and `bias`, all `F32`.

`symbols-check.json` needs 150 samples of the test part: one of each class and the rest at random, about 20 of them junk.

## 7. The report

All on the **test part**, which is used once, at the end. If you looked at it and then changed something, say so.

| Number | Hoped for |
|---|---|
| Right at first guess, over all samples without junk | 92 % |
| The same, averaged over the classes (macro) | 88 % |
| Right within the first three guesses | 98.5 % |
| Junk that is called junk | 90 % |
| Real signs that are called junk | under 3 % |
| Expected calibration error, 15 bins | under 0.03 |

These are hopes and not known to be reachable: report what came out, and do not adjust anything to make a number look better. Also give:

* a table of all classes: training samples (real / synthetic), test samples, accuracy, and what it is most often taken for;
* the twenty most common confusions;
* the accuracy for digits alone and for Latin letters alone, for the UJI and the HWRT samples separately;
* which classes were left out, which names were unknown to `canonical()`, how many duplicates and how many samples were dropped;
* the seeds, versions, the machine and how long it took.

## 8. When something does not work

Say plainly what you could not do. A download that fails, a licence that differs, a class without data or a target missed is a result I can work with;
an invented number or a dataset quietly swapped for another is not.
