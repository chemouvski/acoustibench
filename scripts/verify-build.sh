#!/bin/bash
# Compile everything and run every unit test (core modules + app module).
# Summary goes to <repo>/build/verify/verify-last.txt, the full Gradle log to verify-full.log.
# Exit 0 = PASS.
#
# Configuration (optional environment variables):
#   ENV_SH      file to `source` first (e.g. to set JAVA_HOME, ANDROID_HOME, GRADLE_USER_HOME)
#   MIN_FREE_MB abort if the disk holding the repo has less free space (default: 800)
#   TIMEOUT_S   Gradle timeout in seconds (default: 900)
# Requirements: JDK 17 (JAVA_HOME), Android SDK platform 35 and a local.properties with sdk.dir for the :app module.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -n "$ENV_SH" ] && source "$ENV_SH"
OUTDIR="$ROOT/build/verify"; mkdir -p "$OUTDIR"
LOG="$OUTDIR/verify-full.log"; OUT="$OUTDIR/verify-last.txt"
cd "$ROOT" || exit 9
free=$(df -m "$ROOT" | tail -1 | awk '{print $4}')
if [ "$free" -lt "${MIN_FREE_MB:-800}" ]; then echo "ABORT: only ${free} MB free" > "$OUT"; exit 3; fi
if [ -f ./gradlew.bat ] && command -v powershell.exe >/dev/null 2>&1; then GRADLEW=./gradlew.bat; else GRADLEW=./gradlew; fi
timeout "${TIMEOUT_S:-900}" $GRADLEW test :app:assembleDebug :app:testDebugUnitTest -PincludeApp --console=plain --no-daemon > "$LOG" 2>&1
rc=$?
{
  date "+verify %d-%H:%M"
  if [ $rc -eq 0 ]; then echo "RESULT: PASS (compile + all unit tests)"; else echo "RESULT: FAIL (gradle exit $rc)"; fi
  echo "--- compile errors (max 80):"
  grep "^e: " "$LOG" | head -80
  echo "--- failed tests / task failures (max 40):"
  grep -E "FAILED|AssertionError|Exception in|What went wrong" -A2 "$LOG" | head -40
  echo "--- tail:"
  tail -12 "$LOG"
} > "$OUT"
cat "$OUT" | head -3
exit $([ $rc -eq 0 ] && echo 0 || echo 1)
