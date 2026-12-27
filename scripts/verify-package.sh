#!/usr/bin/env bash
#
# Checks that a .inknote package this app produced is a valid archive by someone else's definition.
#
# "Any tool can open it" is not a claim a self-test can honestly make: the same code would be
# writing and reading. So this runs the system `unzip` and Python's `zipfile` against a package,
# then reads the JSON back with a parser that knows nothing about this project.
#
# Usage:
#   ./gradlew :core:jvmTest --tests '*ZipDeflateTest*'   # produces the sample package
#   ./scripts/verify-package.sh [path-to.inknote]

set -euo pipefail

PACKAGE="${1:-core/build/test-artifacts/sample.inknote}"

if [[ ! -f "$PACKAGE" ]]; then
    echo "No package at $PACKAGE" >&2
    echo "Run: ./gradlew :core:jvmTest --tests '*ZipDeflateTest*'" >&2
    exit 1
fi

echo "Verifying $PACKAGE ($(wc -c < "$PACKAGE") bytes)"
echo

if command -v unzip >/dev/null 2>&1; then
    echo "--- system unzip ---"
    unzip -t "$PACKAGE" | tail -1
else
    echo "--- system unzip not installed, skipped ---"
fi
echo

echo "--- python zipfile ---"
# -I isolates the interpreter so nothing is imported from the current directory.
python3 -I - "$PACKAGE" <<'PY'
import json
import sys
import zipfile

path = sys.argv[1]
with zipfile.ZipFile(path) as archive:
    broken = archive.testzip()
    if broken is not None:
        sys.exit(f"CRC failure in {broken}")
    names = archive.namelist()
    print(f"entries: {len(names)}, all CRCs OK")

    for required in ("manifest.json", "document.json"):
        if required not in names:
            sys.exit(f"package is missing {required}")

    manifest = json.loads(archive.read("manifest.json"))
    for key in ("formatVersion", "noteId"):
        if key not in manifest:
            sys.exit(f"manifest has no {key}")
    print(
        "manifest: version={formatVersion} note={noteId} "
        "title={title!r} mode={canvasMode} pages={pageCount} strokes={strokeCount}".format(
            **{
                "formatVersion": manifest["formatVersion"],
                "noteId": manifest["noteId"],
                "title": manifest.get("title", ""),
                "canvasMode": manifest.get("canvasMode", "?"),
                "pageCount": manifest.get("pageCount", 0),
                "strokeCount": manifest.get("strokeCount", 0),
            }
        )
    )

    document = json.loads(archive.read("document.json"))
    if "objects" not in document:
        sys.exit("document.json has no 'objects'")
    objects = document["objects"]
    print(f"document: {len(objects)} objects, watermark={document.get('watermark')}")

    if "ROOT000000000000" not in objects:
        sys.exit("document.json has no root note object")

    # Every field must carry the stamp that set it; that is what makes replay idempotent.
    for object_id, entry in objects.items():
        for field, register in entry.get("f", {}).items():
            if "s" not in register or "v" not in register:
                sys.exit(f"field {object_id}.{field} is missing its stamp or value")
    print("every field carries a stamp")

    strokes = [n for n in names if n.startswith("strokes/")]
    if strokes:
        magic = archive.read(strokes[0])[:4]
        if magic != b"INKS":
            sys.exit(f"stroke file has wrong magic: {magic!r}")
        total = sum(archive.getinfo(n).file_size for n in strokes)
        print(f"geometry: {len(strokes)} stroke files, {total} bytes uncompressed, magic OK")

    compressed = sum(archive.getinfo(n).compress_size for n in names)
    print(f"compressed payload: {compressed} bytes")
PY

echo
echo "OK: $PACKAGE is a valid archive and a well-formed note."
