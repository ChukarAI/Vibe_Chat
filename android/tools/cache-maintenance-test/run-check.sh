#!/bin/bash
# Standalone JVM check for data/CacheMaintenance.kt (pure java.io,
# no Android dependency). Copies the real file from the repo so the
# check always runs the current code, compiles it with the test
# main, and runs it. Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/data"
trap 'rm -f "$DIR/CacheMaintenance.kt" "$DIR/cache-maintenance-check.jar"' EXIT
cp "$REPO/CacheMaintenance.kt" "$DIR/CacheMaintenance.kt"

"$KOTLINC" -d "$DIR/cache-maintenance-check.jar" \
  "$DIR/CacheMaintenance.kt" \
  "$DIR/CacheMaintenanceTest.kt"

java -cp "$DIR/cache-maintenance-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.data.CacheMaintenanceTestKt
