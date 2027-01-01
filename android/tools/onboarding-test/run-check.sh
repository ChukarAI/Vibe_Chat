#!/bin/bash
# Standalone JVM check for onboarding/OnboardingFlow.kt (pure
# Kotlin, no Android dependency). Copies the real file from
# the repo so the check always runs the current code,
# compiles it with the test main, and runs it.
# Exit code 0 = all pass.
set -euo pipefail
export PATH="$HOME/tools/jre-21-temurin/bin:$PATH"
DIR="$(cd "$(dirname "$0")" && pwd)"
KOTLINC="$HOME/tools/kotlinc/bin/kotlinc"
KOTLIN_LIB="$HOME/tools/kotlinc/lib"

REPO="$HOME/workspace/projects/github-projects/Vibe_Local/android/app/src/main/java/com/vibelocal/app/ui/onboarding"
trap 'rm -f "$DIR/OnboardingFlow.kt" "$DIR/onboarding-check.jar"' EXIT
cp "$REPO/OnboardingFlow.kt" "$DIR/OnboardingFlow.kt"

"$KOTLINC" -d "$DIR/onboarding-check.jar" \
  "$DIR/OnboardingFlow.kt" \
  "$DIR/OnboardingFlowTest.kt"

java -cp "$DIR/onboarding-check.jar:$KOTLIN_LIB/kotlin-stdlib.jar" \
  com.vibelocal.app.ui.onboarding.OnboardingFlowTestKt
