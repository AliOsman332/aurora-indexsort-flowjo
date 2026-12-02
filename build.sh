#!/usr/bin/env bash
# Builds AuroraIndexSortViewer.jar (Java 8 bytecode).
#   ./build.sh                      compile against the bundled API stubs (stubs are NOT packaged)
#   FLOWJO_JAR=/path/to/fjlib.jar ./build.sh   compile against FlowJo's real plugin library instead
set -euo pipefail
cd "$(dirname "$0")"
VERSION=$(sed -n 's/.*VERSION = "\(.*\)".*/\1/p' src/aurora/Viewer.java)
rm -rf build && mkdir -p build/stubs build/classes dist
if [[ -n "${FLOWJO_JAR:-}" ]]; then
  CP="$FLOWJO_JAR"
else
  javac --release 8 -nowarn -d build/stubs $(find stubs -name '*.java')
  CP=build/stubs
fi
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$CP" -d build/classes src/aurora/*.java
printf 'Main-Class: aurora.Viewer\nImplementation-Title: Aurora IndexSort Viewer\nImplementation-Version: %s\n' "$VERSION" > build/manifest.txt
jar cfm dist/AuroraIndexSortViewer.jar build/manifest.txt -C build/classes .
echo "Built dist/AuroraIndexSortViewer.jar (v$VERSION)"
