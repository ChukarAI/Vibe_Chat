#!/bin/bash
# Standalone JVM check for core/PromptContext.kt (pure Kotlin, no
# Android dependency). Copies the real file from the repo so the
# check always runs the current code, compiles it with the test
# main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/PromptContext.kt" "$DIR/ToolCall.kt" "$DIR/prompt-context-check.jar"' EXIT
cp "$REPO/PromptContext.kt" "$DIR/PromptContext.kt"
cp "$REPO/ToolCall.kt" "$DIR/ToolCall.kt"

"$KOTLINC" -d "$DIR/prompt-context-check.jar" \
  "$DIR/PromptContext.kt" "$DIR/ToolCall.kt" "$DIR/PromptContextTest.kt"
java -cp "$DIR/prompt-context-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" com.vibelocal.app.core.PromptContextTestKt
