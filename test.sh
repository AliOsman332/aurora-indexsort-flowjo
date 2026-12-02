#!/usr/bin/env bash
# Builds the JAR, then runs the headless tests on synthetic Aurora-like data.
# GUI smoke test: ./test.sh gui   (needs a display, or run under xvfb-run)
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
mkdir -p build/test
javac --release 8 -Xlint:-options -encoding UTF-8 -cp dist/AuroraIndexSortViewer.jar:build/stubs -d build/test test/aurora/*.java
CP=dist/AuroraIndexSortViewer.jar:build/stubs:build/test
java -Djava.util.prefs.userRoot="$PWD/build/prefs" -Dlegacy.jar=test/legacy/AuroraIndexSortViewer-0.2.jar -cp "$CP" aurora.Tests
if [[ "${1:-}" == "gui" ]]; then
  java -Djava.util.prefs.userRoot="$PWD/build/prefs" -cp "$CP" aurora.GuiTest docs
fi
if [[ "${1:-}" == "examples" ]]; then
  java -cp "$CP" aurora.MakeExamples examples
fi
