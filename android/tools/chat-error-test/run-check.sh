#!/bin/bash
# Standalone JVM check for core/ChatError.kt (pure Kotlin, no Android
# dependency). Mirrors the kotlin-check pattern: copies the real file
# from the repo so the check always runs the current code, compiles
# it with the test main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
# The copied file and the jar are build outputs, not sources: remove
# them on exit (success or failure) so the repo tree stays clean —
# a previous run left both untracked and the parent had to clean
# them (2026-12-11).
trap 'rm -f "$DIR/ChatError.kt" "$DIR/chat-error-check.jar"' EXIT
cp "$REPO/ChatError.kt" "$DIR/ChatError.kt"

"$KOTLINC" -d "$DIR/chat-error-check.jar" \
  "$DIR/ChatError.kt" \
  "$DIR/ChatErrorTest.kt"

java -cp "$DIR/chat-error-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" ChatErrorTestKt
