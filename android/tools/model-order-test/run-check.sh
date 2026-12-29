#!/bin/bash
# Standalone JVM check for core/ModelOrder.kt (pure Kotlin).
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"
REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/core"
trap 'rm -f "$DIR/ModelOrder.kt" "$DIR/model-order-check.jar"' EXIT
cp "$REPO/ModelOrder.kt" "$DIR/ModelOrder.kt"
"$KOTLINC" -d "$DIR/model-order-check.jar" \
  "$DIR/ModelOrder.kt" "$DIR/ModelOrderTest.kt"
java -cp "$DIR/model-order-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.core.ModelOrderTestKt
