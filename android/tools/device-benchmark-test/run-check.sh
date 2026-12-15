#!/bin/bash
# Standalone JVM contract check for core/DeviceBenchmark.kt against the
# golden payload fixture. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/DeviceBenchmark.kt" "$DIR/BenchmarkBackend.kt" "$DIR/SpeculativeDecoding.kt" "$DIR/ModelDisplayName.kt" "$DIR/device-benchmark-check.jar"' EXIT
cp "$REPO/DeviceBenchmark.kt" "$DIR/DeviceBenchmark.kt"
cp "$REPO/BenchmarkBackend.kt" "$DIR/BenchmarkBackend.kt"
cp "$REPO/SpeculativeDecoding.kt" "$DIR/SpeculativeDecoding.kt"
cp "$REPO/ModelDisplayName.kt" "$DIR/ModelDisplayName.kt"

"$KOTLINC" -d "$DIR/device-benchmark-check.jar" \
  "$DIR/DeviceBenchmark.kt" "$DIR/BenchmarkBackend.kt" "$DIR/SpeculativeDecoding.kt" "$DIR/ModelDisplayName.kt" "$DIR/DeviceBenchmarkTest.kt"
java -cp "$DIR/device-benchmark-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.core.DeviceBenchmarkTestKt "$DIR/payload-v2-golden.json"
