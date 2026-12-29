#!/bin/bash
# Standalone JVM check for core/SdtNgramPolicy.kt (pure Kotlin, no
# Android dependency). Copies the real file from the repo so the
# check always runs the current code, compiles it with the test
# main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/SdtNgramPolicy.kt" "$DIR/sdt-ngram-policy-check.jar"' EXIT
cp "$REPO/SdtNgramPolicy.kt" "$DIR/SdtNgramPolicy.kt"

"$KOTLINC" -d "$DIR/sdt-ngram-policy-check.jar" \
  "$DIR/SdtNgramPolicy.kt" \
  "$DIR/SdtNgramPolicyTest.kt"

java -cp "$DIR/sdt-ngram-policy-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.core.SdtNgramPolicyTestKt
