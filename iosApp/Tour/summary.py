"""Reads what the tours printed and says what was tried, what failed, and which buttons were seen and never pressed.
Usage: python3 summary.py LOG... > summary.md"""
import re
import sys

steps, seen, pressed, there = [], {}, set(), {}
skipped = 0


def name_of(kind, ident, label):
    """One name for the same button in every note: identifiers end in the note's or folder's own number."""
    ident = re.sub(r"[0-9a-f]{8}-[0-9a-f-]{20,}", "*", ident)
    ident = re.sub(r"(library-(?:note|folder|group|search)[a-z-]*-).*", r"\1*", ident)
    return ident or label


for path in sys.argv[1:]:
    for line in open(path, errors="replace"):
        at = line.find("TOUR ")
        if at < 0:
            continue
        part = [p.strip() for p in line[at + 5:].rstrip("\n").split(" | ")]
        what, tour = part[0], part[1] if len(part) > 1 else ""
        if what in ("OK", "FAILED"):
            steps.append((tour, what, part[2], " | ".join(part[3:])))
        elif what == "SKIPPED":
            skipped += 1
        elif what == "THERE":
            there[len(steps)] = part[2] if len(part) > 2 else ""
        elif what in ("SEEN", "PRESSED") and len(part) >= 5:
            name = name_of(part[2], part[3], part[4])
            if what == "SEEN":
                seen.setdefault(name, (part[4], tour))
            else:
                pressed.add(name)
                pressed.add(part[4])

good = sum(1 for s in steps if s[1] == "OK")
print(f"# Tour: {good} of {len(steps)} steps passed, {skipped} not tried\n")
for tour in dict.fromkeys(s[0] for s in steps):
    mine = [s for s in steps if s[0] == tour]
    print(f"* {tour}: {sum(1 for s in mine if s[1] == 'OK')} of {len(mine)}")
print("\n## Failed\n")
last = None
for number, (tour, what, step, why) in enumerate(steps, 1):
    if what == "FAILED":
        print(f"* **{tour}: {step}**: {why[:400]}")
        if number in there and there[number] != last:
            last = there[number]
            print(f"  * on the screen: {there[number][:900]}")
never = {n: v for n, v in seen.items() if n not in pressed and v[0] not in pressed}
print(f"\n## Seen and never pressed ({len(never)} of {len(seen)})\n")
for name, (label, tour) in sorted(never.items()):
    print(f"* `{name[:80]}` {label[:80]} ({tour})")
