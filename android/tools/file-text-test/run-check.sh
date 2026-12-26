#!/bin/bash
# Standalone JVM check for core/FileText.kt (+ WebText.kt it
# reuses for HTML). Copies the real files from the repo so the
# check always runs the current code.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/FileText.kt" "$DIR/WebText.kt" "$DIR/file-text-check.jar"' EXIT
cp "$REPO/FileText.kt" "$DIR/FileText.kt"
cp "$REPO/WebText.kt" "$DIR/WebText.kt"

"$KOTLINC" -d "$DIR/file-text-check.jar" \
  "$DIR/FileText.kt" "$DIR/WebText.kt" "$DIR/FileTextTest.kt"
java -cp "$DIR/file-text-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" com.vibelocal.app.core.FileTextTestKt
