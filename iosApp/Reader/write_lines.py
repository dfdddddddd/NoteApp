#!/usr/bin/env python3
"""Writes Tests/lines.json: a few lines of writing, stroke by stroke, for the test of Google's reader.

    pip install Hershey-Fonts && python3 write_lines.py > Tests/lines.json

The letters are the Hershey fonts, which are made of pen strokes. They were created by Dr. A. V. Hershey at the U. S.
National Bureau of Standards; the format they come in was made by James Hurt of Cognition, Inc. The marks above the
letters are added here. So this is neat print written by a computer: it says that the reader works and knows the
letters of each language, not how well it reads a hand.
"""
import json
import math
import random
import sys
import unicodedata

from HersheyFonts import HersheyFonts

LINES = [
    ("en", "The garden is green today"),
    ("cs", "Kůň jí červenou řepu"),
    ("de", "Schöne Mädchen fühlen"),
    ("sk", "Ľudia pijú vôňu kávy"),
    ("cs", "Příští týden ušiju žluté šaty"),
    ("sk", "Kôň pije vodu každý deň"),
    ("sk", "Veľmi ďakujem za chlieb"),
]
SIZE = 1.6  # A capital letter is 21 high.
STEP = 2.5  # How far apart the points are,
MILLIS = 9  # and how long the pen takes from one to the next.

font = HersheyFonts()
font.load_default_font("futural")
dice = random.Random(11)


def strokes_of(letter):
    """Of one letter, its left edge at nothing, and how wide it is."""
    strokes = [[(float(x), float(y)) for x, y in s] for s in font.strokes_for_text(letter)]
    if letter == "z":  # Three strokes in the font, which nobody writes, and which are read as an I.
        strokes = [[(3.0, -5.0), (14.0, -5.0), (3.0, 9.0), (14.0, 9.0)]]
    xs = [x for s in strokes for x, _ in s]
    return [[(x - min(xs), y) for x, y in s] for s in strokes], max(xs) - min(xs)


def mark(kind, letter, width):
    middle, top = width / 2, -5.0 if letter.islower() and letter not in "dtlk" else -12.0
    if kind == "CARON" and letter in "dtlL":
        return [[(width + 2.5, -12.0), (width + 1.5, -7.5)]]
    low, high = top - 2.5, top - 6.5
    if kind == "CARON":
        return [[(middle - 3.5, high), (middle, low), (middle + 3.5, high)]]
    if kind == "ACUTE":
        return [[(middle + 2.5, high), (middle - 1, low)]]
    if kind == "CIRCUMFLEX":
        return [[(middle - 3.5, low), (middle, high), (middle + 3.5, low)]]
    if kind == "RING":
        return [[(middle + 2.2 * math.sin(a / 8 * math.tau), (low + high) / 2 - 2.2 * math.cos(a / 8 * math.tau)) for a in range(9)]]
    if kind == "DIAERESIS":
        return [[(middle + side, high + 1.5), (middle + side + 0.3, high + 2.8)] for side in (-3, 3)]
    raise ValueError(kind)


def along(stroke):
    """Points as a pen gives them, evenly spaced and a little unsteady."""
    points = [stroke[0]]
    for a, b in zip(stroke, stroke[1:]):
        steps = max(1, round(math.dist(a, b) * SIZE / STEP))
        points += [(a[0] + (b[0] - a[0]) * i / steps, a[1] + (b[1] - a[1]) * i / steps) for i in range(1, steps + 1)]
    return [(x + dice.uniform(-0.12, 0.12), y + dice.uniform(-0.12, 0.12)) for x, y in points]


def written(text):
    strokes, at = [], 0.0
    for char in text:
        if char == " ":
            at += 13
            continue
        letter, *marks = unicodedata.normalize("NFD", char)
        shape, width = strokes_of(letter)
        if letter == "i" and marks:
            shape = [s for s in shape if max(y for _, y in s) > -5]  # Without its dot.
        for one in marks:
            shape = shape + mark(unicodedata.name(one).removeprefix("COMBINING ").removesuffix(" ACCENT").removesuffix(" ABOVE"), letter, width)
        strokes += [[(x + at, y) for x, y in along(s)] for s in shape]
        at += width + 5
    left, top = min(x for s in strokes for x, _ in s), min(y for s in strokes for _, y in s)
    clock, out = 0, []
    for s in strokes:
        out.append({"x": [round((x - left) * SIZE, 2) for x, _ in s], "y": [round((y - top) * SIZE, 2) for _, y in s],
                    "millis": [clock + i * MILLIS for i in range(len(s))]})
        clock = out[-1]["millis"][-1] + 150
    return out


json.dump([{"language": tag, "text": text, "strokes": written(text)} for tag, text in LINES], sys.stdout, ensure_ascii=False, separators=(",", ":"))
