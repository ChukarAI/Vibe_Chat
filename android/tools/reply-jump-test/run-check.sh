#!/bin/bash
# Standalone JVM check for resolveReplyTargetIndex in
# core/Models.kt. Copies the real files from the repo so the
# check always runs the current code, compiles them with the
# test main against the real org.json jar, and runs it.
# Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"
JSON_JAR="$HOME/workspace/.scratch/json-20240303.jar"

APP="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app"
# The copied files and the jar are build outputs, not sources:
# remove them on exit so the repo tree stays clean.
trap 'rm -f "$DIR/Models.kt" "$DIR/JsonUtils.kt" "$DIR/reply-jump-check.jar"' EXIT
cp "$APP/core/Models.kt" "$DIR/Models.kt"
cp "$APP/util/JsonUtils.kt" "$DIR/JsonUtils.kt"

"$KOTLINC" -cp "$JSON_JAR" -d "$DIR/reply-jump-check.jar" \
  "$DIR/Models.kt" \
  "$DIR/JsonUtils.kt" \
  "$DIR/ReplyJumpTest.kt"

java -cp "$DIR/reply-jump-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar:$JSON_JAR" ReplyJumpTestKt
