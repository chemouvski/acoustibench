#!/bin/bash
# AcoustiBench emulator smoke test (about 5 minutes).
#
# Boots the PICO emulator, installs the debug APK, then drives the real UI through the PICO CLI
# "interact" layer (semantic nodes found by their visible text) and checks each step:
#   launch -> planar Control Deck -> Open 3D Stage -> Play Audio -> Full Space -> Exit Full Space
#   -> AI Coach (Ask Acoustic Coach -> Apply Plan)
# It takes screenshots after each step, checks the crash log, and writes a plain-text report.
#
# Exit codes: 0 PASS | 1 app-level FAIL | 3 low disk | 4 no APK | 5 already running | 6 emulator did not boot
#             7 optional guard stopped the emulator
#
# Configuration (all optional, set as environment variables):
#   PICO_CLI        pico-cli executable            (default: pico-cli on PATH)
#   ADB             adb executable                 (default: adb on PATH)
#   EMU_SERIAL      emulator adb serial            (default: emulator-5554)
#   APK             APK to test                    (default: <repo>/app/build/outputs/apk/debug/app-debug.apk)
#   OUT_DIR         screenshots + report folder    (default: <repo>/build/emu-check)
#   ENV_SH          file to `source` first, e.g. to set JAVA_HOME / ANDROID_HOME / PICO_HOME (default: none)
#   FREE_PATH       path whose disk must have room (default: /c on Git Bash for Windows, otherwise <repo>)
#   MIN_FREE_MB     refuse to start under this much free disk (default: 3000)
#   GUARD_SCRIPT    optional script started in the background that may stop a runaway emulator
#   GUARD_LOG       optional log file that GUARD_SCRIPT writes; a line containing STOPPED fails the run
#   BOOT_WAIT_TRIES polls of 10 s waiting for boot (default: 24 = 240 s)

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ -n "$ENV_SH" ] && source "$ENV_SH"
P="${PICO_CLI:-pico-cli}"
ADB="${ADB:-adb}"
SER="${EMU_SERIAL:-emulator-5554}"
APK="${APK:-$ROOT/app/build/outputs/apk/debug/app-debug.apk}"
OUT="${OUT_DIR:-$ROOT/build/emu-check}"
S="$OUT/shots"; R="$OUT/emu-report.txt"
PKG=com.acoustibench.app
LOCK="${TMPDIR:-/tmp}/acoustibench-emu.lock"
MIN_FREE="${MIN_FREE_MB:-3000}"
if [ -z "$FREE_PATH" ]; then if [ -d /c ]; then FREE_PATH=/c; else FREE_PATH="$ROOT"; fi; fi
mkdir -p "$S"; : > "$R"
say(){ echo "$*" | tee -a "$R"; }
freec(){ df -m "$FREE_PATH" | tail -1 | awk '{print $4}'; }
kill_emulator_processes(){
  if command -v powershell.exe >/dev/null 2>&1; then
    powershell.exe -NoProfile -Command "Get-Process qemu-system-x86_64 -ErrorAction SilentlyContinue | Stop-Process -Force" >/dev/null 2>&1
  else
    pkill -f qemu-system-x86_64 >/dev/null 2>&1
  fi
}
if ! mkdir "$LOCK" 2>/dev/null; then
  # a stale lock (older than 25 min) is removed
  if [ -n "$(find "$LOCK" -maxdepth 0 -mmin +25 2>/dev/null)" ]; then rmdir "$LOCK"; mkdir "$LOCK"; else say "RESULT: SKIPPED (another emulator test is running)"; exit 5; fi
fi
FAILS=0
cleanup(){ $P emulator stop >/dev/null 2>&1; kill_emulator_processes; rmdir "$LOCK" 2>/dev/null; }
trap cleanup EXIT
if [ "$(freec)" -lt "$MIN_FREE" ]; then say "RESULT: ABORT only $(freec) MB free on $FREE_PATH (< $MIN_FREE); emulator not started"; exit 3; fi
[ -f "$APK" ] || { say "RESULT: ABORT no APK at $APK; build it first (./gradlew :app:assembleDebug -PincludeApp)"; exit 4; }
say "emu-check $(date +%d-%H:%M) free disk at start: $(freec) MB"
rm -f "$S"/emu-*.png
[ -n "$GUARD_LOG" ] && rm -f "$GUARD_LOG"
kill_emulator_processes
$ADB kill-server >/dev/null 2>&1
if [ -n "$GUARD_SCRIPT" ] && [ -x "$GUARD_SCRIPT" ]; then (nohup "$GUARD_SCRIPT" >/dev/null 2>&1 &); fi
($P emulator start > "$OUT/emu-start.out" 2>&1 &)
boot=""
for i in $(seq 1 "${BOOT_WAIT_TRIES:-24}"); do sleep 10; boot=$($ADB -s $SER shell getprop sys.boot_completed 2>/dev/null | tr -d '\r'); [ "$boot" = "1" ] && break; done
if [ "$boot" != "1" ]; then say "RESULT: FAIL emulator did not boot in time (free disk $(freec) MB)"; exit 6; fi
sleep 12
say "STEP boot: PASS (free disk $(freec) MB)"

alive(){ [ -n "$($ADB -s $SER shell pidof $PKG 2>/dev/null | tr -d '\r')" ]; }
names(){ $P interact query --package $PKG --format json 2>&1; }
names_all(){ $P interact query --package $PKG --include-hidden --format json 2>&1; }
shot(){ $P capture screenshot --spatial --size 1600x900 --out "$S/emu-$1.png" >/dev/null 2>&1; $ADB -s $SER exec-out screencap -p > "$S/emu-$1-adb.png" 2>/dev/null; }
tap(){
  local out q id
  out=$($P interact act --package $PKG --text "$1" --action click --format json 2>&1)
  if echo "$out" | grep -q '"performed": *true'; then return 0; fi
  if echo "$out" | grep -q TARGET_AMBIGUOUS; then
    q=$(names); id=$(echo "$q" | grep -o '"node":"n_[A-Za-z0-9]*","name":"'"$1"'"' | head -1 | grep -o 'n_[A-Za-z0-9]*')
    if [ -n "$id" ]; then $P interact perform --package $PKG --node $id --action-id 16 --format json >/dev/null 2>&1; return 0; fi
  fi
  return 1
}
tap_any(){
  if tap "$1"; then return 0; fi
  local q id
  q=$($P interact query --package $PKG --include-hidden --text "$1" --format json 2>&1)
  id=$(echo "$q" | grep -o '"node":"n_[A-Za-z0-9]*","name":"'"$1"'"' | head -1 | grep -o 'n_[A-Za-z0-9]*')
  if [ -n "$id" ]; then
    $P interact perform --package $PKG --node $id --action-id 16 --format json 2>&1 | grep -q '"performed": *true' && return 0
  fi
  return 1
}
count(){ echo "$1" | grep -o '"name":"'"$2"'"' | wc -l; }
step(){ # step <name> <PASS|FAIL|WARN> <detail>
  say "STEP $1: $2 - $3"; if [ "$2" = "FAIL" ]; then FAILS=$((FAILS+1)); fi; return 0; }

$ADB -s $SER uninstall $PKG >/dev/null 2>&1
inst=$($ADB -s $SER install -t "$APK" 2>&1 | tail -1)
if ! echo "$inst" | grep -q Success; then say "RESULT: FAIL install: $inst"; exit 1; fi
$ADB -s $SER logcat -c
$ADB -s $SER shell am start -n $PKG/.platform.LaunchActivity >/dev/null 2>&1
sleep 25
if alive; then q=$(names); step launch PASS "app alive, controls: $(echo "$q" | grep -o '"name":"[^"]*"' | wc -l)"; else step launch FAIL "app process not running after launch"; fi
shot 1-planar
q=$(names)
if [ "$(count "$q" "Open 3D Stage")" -ge 1 ] || [ "$(count "$q" "Close 3D Stage")" -ge 1 ]; then step planar-deck PASS "deck 3D-stage button present"; else step planar-deck FAIL "Control Deck controls not found"; fi

if tap "Open 3D Stage"; then sleep 12; q=$(names); shot 2-stage3d
  if alive && [ "$(count "$q" 'Close 3D Stage')" -ge 1 ]; then step open-3d-stage PASS "volume open (Close 3D Stage present), SpatialView nodes: $(count "$q" SpatialView)"; else step open-3d-stage FAIL "3D stage did not open or app died"; fi
else step open-3d-stage FAIL "could not press Open 3D Stage"; fi

if tap "Play Audio"; then sleep 6
  a=$($ADB -s $SER logcat -d 2>/dev/null | grep -c -E "SpatialPack_AudioResource|ObjectAudioComponent|AudioTrack")
  q=$(names); shot 3-audio
  if alive && [ "$(count "$q" 'Pause Audio')" -ge 1 ]; then step audio PASS "Pause Audio present, audio log lines: $a"; else step audio WARN "Play Audio pressed but Pause Audio not seen (audio log lines: $a)"; fi
else step audio WARN "Play Audio button not found/pressable"; fi

if tap "Full Space"; then sleep 18; q=$(names); shot 4-fullspace
  n=$(count "$q" 'Exit Full Space')
  if ! alive; then step full-space FAIL "app died entering Full Space"
  elif [ "$n" -eq 1 ]; then step full-space PASS "Full Space entered, exactly one Exit Full Space control"
  elif [ "$n" -ge 2 ]; then step full-space WARN "Full Space entered but $n Exit Full Space controls (duplicate deck)"
  else step full-space FAIL "Exit Full Space control not found after entering Full Space"; fi
  if tap "Exit Full Space"; then sleep 18; q=$(names); shot 5-exit
    if alive && [ "$(count "$q" 'Exit Full Space')" -eq 0 ] && [ "$(count "$q" 'Full Space')" -ge 1 ]; then step exit-full-space PASS "back to shared space, Full Space button available again"
    elif alive; then step exit-full-space FAIL "still shows Exit Full Space / no Full Space button after exit (stuck in Full Space)"
    else step exit-full-space FAIL "app died on Exit Full Space"; fi
  else step exit-full-space FAIL "could not press Exit Full Space"; fi
else step full-space FAIL "could not press Full Space"; fi

tap_any "Dismiss" >/dev/null 2>&1 || true
if tap_any "AI Coach"; then sleep 3
  if tap_any "Ask Acoustic Coach"; then sleep 5; shot 6-coach-preview
    if tap_any "Apply Plan"; then sleep 4
      tap_any "Show Steps" >/dev/null 2>&1 || true
      sleep 2; q=$(names_all); shot 7-coach-applied
      panels_line=$($P interact query --package $PKG --text "panels" --include-hidden --format json 2>&1 | grep -oE '[1-9][0-9]* panels' | head -1)
      if [ -z "$panels_line" ]; then
        panels_line=$($ADB -s $SER shell "uiautomator dump /sdcard/acousti-ui.xml >/dev/null 2>&1 && cat /sdcard/acousti-ui.xml" 2>/dev/null | grep -oE '[1-9][0-9]* panels' | head -1)
      fi
      if alive && [ -n "$panels_line" ]; then
        step ai-coach PASS "AI Coach applied offline plan ($panels_line)"
      elif alive && [ "$(count "$q" "Apply Plan")" -eq 0 ] && { echo "$q" | grep -q "Hide Steps" || echo "$q" | grep -q "Show Steps"; }; then
        step ai-coach PASS "AI Coach applied offline plan (transcript active, Apply Plan cleared)"
      elif alive; then
        step ai-coach FAIL "AI Coach plan applied but Treatment Coverage panels > 0 not found"
      else
        step ai-coach FAIL "app died after Apply Plan"
      fi
    else
      shot 7-coach-applied
      step ai-coach FAIL "could not press Apply Plan after Ask Acoustic Coach"
    fi
  else
    shot 6-coach-preview
    step ai-coach FAIL "could not press Ask Acoustic Coach in AI Coach tab"
  fi
else
  step ai-coach FAIL "could not open AI Coach tab"
fi

crash=$($ADB -s $SER logcat -d -b crash 2>/dev/null | grep -c "$PKG")
fatal=$($ADB -s $SER logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|AndroidRuntime.*(Exception|Error)" | grep -c "$PKG\|acoustibench")
say "crash buffer lines mentioning app: $crash ; FATAL lines: $fatal"
if [ "$crash" -gt 0 ] || [ "$fatal" -gt 0 ]; then FAILS=$((FAILS+1)); say "--- crash details:"; $ADB -s $SER logcat -d -b crash 2>/dev/null | head -30 | cut -c1-240 >> "$R"; $ADB -s $SER logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION" -A12 | head -40 | cut -c1-240 >> "$R"; fi
say "--- app-level warnings/errors from our code (max 15):"
$ADB -s $SER logcat -d 2>/dev/null | grep -i -E "Pico(Spatial)?(Scene|Audio|Container|Input|Environment)Bridge|AcoustiSpatial|AcoustiBench" | grep -E " [WE] " | head -15 | cut -c1-240 >> "$R"
say "free disk at end: $(freec) MB"
if [ -n "$GUARD_LOG" ] && [ -f "$GUARD_LOG" ] && grep -q "STOPPED" "$GUARD_LOG"; then say "RESULT: FAIL (guard stopped the emulator) - partial results above"; exit 7; fi
if [ $FAILS -eq 0 ]; then say "RESULT: PASS"; exit 0; else say "RESULT: FAIL ($FAILS failing checks)"; exit 1; fi
