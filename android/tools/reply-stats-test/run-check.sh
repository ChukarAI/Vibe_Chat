#!/bin/bash
# Standalone JVM check for core/ReplyStats.kt (pure Kotlin, no
# Android dependency). Copies the real file from the repo so the
# check always runs the current code, compiles it with the test
# main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
# The copied file and the jar are build outputs, not sources:
# remove them on exit so the repo tree stays clean.
trap 'rm -f "$DIR/ReplyStats.kt" "$DIR/reply-stats-check.jar"' EXIT
cp "$REPO/ReplyStats.kt" "$DIR/ReplyStats.kt"

"$KOTLINC" -d "$DIR/reply-stats-check.jar" \
  "$DIR/ReplyStats.kt" \
  "$DIR/ReplyStatsTest.kt"

java -cp "$DIR/reply-stats-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" ReplyStatsTestKt
