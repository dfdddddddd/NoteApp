#!/usr/bin/env bash
# Opens the sample exports the tests write with real readers: python-docx and LibreOffice for the
# Word files, pdfinfo and pdftotext for the PDFs. A test that parses a file with our own reader
# proves very little about whether Word will open it; this is the check that does.
#
#   ./gradlew :core:jvmTest --tests '*DocxFilesTest*'
#   ./gradlew :androidApp:testDebugUnitTest --tests '*PdfOriginalMergerTest*'
#   scripts/verify-exports.sh
#
# Needs: python3 with python-docx, libreoffice (soffice), poppler-utils. Anything missing is skipped
# with a note rather than failing, so this is useful on a machine that has only some of them.
set -u
cd "$(dirname "$0")/.."
status=0
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

say() { printf '%s\n' "$*"; }

for docx in core/build/export-samples/*.docx; do
  [ -e "$docx" ] || { say "no .docx samples - run the DocxFilesTest first"; break; }
  say "== $docx"
  if python3 -c 'import docx' 2>/dev/null; then
    python3 - "$docx" <<'PY' || status=1
import sys, docx
d = docx.Document(sys.argv[1])
print(f"  python-docx: {len(d.paragraphs)} paragraphs, {len(d.tables)} tables, "
      f"{len(d.sections)} sections, {len(d.inline_shapes)} inline pictures")
PY
  else
    say "  (python-docx not installed, skipped)"
  fi
  if command -v soffice >/dev/null 2>&1; then
    cp "$docx" "$work/"
    if (cd "$work" && timeout 180 soffice --headless --convert-to pdf "$(basename "$docx")" >/dev/null 2>&1) \
        && [ -s "$work/$(basename "${docx%.docx}").pdf" ]; then
      say "  LibreOffice: converted, $(pdfinfo "$work/$(basename "${docx%.docx}").pdf" 2>/dev/null | grep Pages)"
    else
      say "  LibreOffice could NOT open it"; status=1
    fi
  else
    say "  (LibreOffice not installed, skipped)"
  fi
done

for pdf in androidApp/build/export-samples/merged.pdf; do
  [ -e "$pdf" ] || continue
  say "== $pdf"
  if command -v pdfinfo >/dev/null 2>&1; then
    pdfinfo "$pdf" | grep -E 'Pages|Page size' | sed 's/^/  /'
    say "  text still in the original pages:"
    pdftotext -layout "$pdf" - | grep -v '^$' | sed 's/^/    /' | head -8
  else
    say "  (poppler not installed, skipped)"
  fi
done
exit $status
