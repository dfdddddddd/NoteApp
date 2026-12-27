#!/usr/bin/env bash
# Puts NoteApp for Windows together on a computer that does not run Windows: a folder with NoteApp.exe in
# it, as a zip. For trying it out. An installer can only be made on Windows, by `packageMsi`.
#
#   scripts/windows-zip.sh WINDOWS_JDK OUT.zip [VC_RUNTIME]
#
# WINDOWS_JDK  a JDK for Windows, unpacked, of the same version as the one that runs here (it has `jmods`)
# VC_RUNTIME   a folder with vcruntime140.dll, vcruntime140_1.dll and msvcp140.dll, where the JDK has none
set -euo pipefail
[ $# -ge 2 ] || { sed -n '2,9p' "$0"; exit 2; }
jdk=$(cd "$1" && pwd); out=$(realpath -m "$2"); runtime_files=${3:+$(cd "$3" && pwd)}
cd "$(dirname "$0")/.."
work=$(mktemp -d)

modules=$(sed -n 's/^ *modules(\(.*\))$/\1/p' androidApp/build.gradle.kts | tr -d '" ')
[ -n "$modules" ] || { echo "no modules(...) in androidApp/build.gradle.kts" >&2; exit 1; }
version=$(sed -n 's/^ *packageVersion = "\(.*\)"$/\1/p' androidApp/build.gradle.kts)
[ -f "$jdk/bin/vcruntime140.dll" ] || [ -n "$runtime_files" ] || { echo "$jdk has no vcruntime140.dll: name a folder that has" >&2; exit 1; }

./gradlew -q :androidApp:stageDesktopJars -Pnoteapp.forWindows=true

app="$work/NoteApp"
mkdir -p "$app/app"
cp androidApp/build/desktop-jars/*.jar "$app/app/"
jlink --module-path "$jdk/jmods" --add-modules "java.base,java.desktop,java.logging,$modules,jdk.crypto.mscapi" \
    --strip-debug --no-man-pages --no-header-files --output "$app/runtime"

# The program that starts it is the one `jpackage` would use on Windows.
jmod extract --dir "$work/jpackage" "$jdk/jmods/jdk.jpackage.jmod"
cp "$work/jpackage/classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe" "$app/NoteApp.exe"
if [ -n "$runtime_files" ]; then
    for file in vcruntime140.dll vcruntime140_1.dll msvcp140.dll; do
        cp "$runtime_files/$file" "$app/"
        cp "$runtime_files/$file" "$app/runtime/bin/"
    done
fi

{
    echo "[Application]"
    for jar in "$app/app"/*.jar; do echo "app.classpath=\$APPDIR\\$(basename "$jar")"; done
    echo "app.mainclass=com.example.noteapp.MainKt"
    echo
    echo "[JavaOptions]"
    echo "java-options=-Djpackage.app-version=$version"
    echo "java-options=-Dcompose.application.configure.swing.globals=true"
} | sed 's/$/\r/' > "$app/app/NoteApp.cfg"

mkdir -p "$(dirname "$out")"
python3 - "$work" "$out" <<'P'
import os, sys, zipfile
work, out = sys.argv[1:]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as packed:
    for folder, _, names in os.walk(os.path.join(work, "NoteApp")):
        for name in sorted(names):
            path = os.path.join(folder, name)
            packed.write(path, os.path.relpath(path, work))
P
echo "$out ($(du -h "$out" | cut -f1)); unpacked in $app"
