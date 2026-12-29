#!/bin/bash
# Standalone JVM check for core/InspectExport.kt against the
# real org.json jar (never android.jar stubs).
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"
JSON_JAR="$HOME/workspace/.scratch/json-20240303.jar"
REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/InspectExport.kt" "$DIR/inspect-export-check.jar"' EXIT
cp "$REPO/InspectExport.kt" "$DIR/InspectExport.kt"
"$KOTLINC" -cp "$JSON_JAR" -d "$DIR/inspect-export-check.jar" \
  "$DIR/InspectExport.kt" "$DIR/InspectExportTest.kt"
java -cp "$DIR/inspect-export-check.jar:$JSON_JAR:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.core.InspectExportTestKt
