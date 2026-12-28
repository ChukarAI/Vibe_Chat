#!/bin/bash
# Standalone JVM check for core/AssistantThinking.kt (pure Kotlin, no
# Android dependency). Copies the real file from the repo so the
# check always runs the current code, compiles it with the test
# main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/AssistantThinking.kt" "$DIR/assistant-thinking-check.jar"' EXIT
cp "$REPO/AssistantThinking.kt" "$DIR/AssistantThinking.kt"

"$KOTLINC" -d "$DIR/assistant-thinking-check.jar" \
  "$DIR/AssistantThinking.kt" \
  "$DIR/AssistantThinkingTest.kt"

java -cp "$DIR/assistant-thinking-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.core.AssistantThinkingTestKt
