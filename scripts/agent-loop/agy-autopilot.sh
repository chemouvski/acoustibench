#!/bin/bash
# The automated build / test / emulator verification loop around an AI coding agent.
#
# usage: agy-autopilot.sh <brief.md> [maxIters=3] [skipFirstAgentRun=0]
#
#   1. The coding agent (Antigravity CLI, see agy-run.sh) works the brief.
#   2. verify-build.sh compiles everything and runs ALL unit tests.
#   3. If that passes, emu-check.sh runs the PICO emulator smoke test (skipped when an emulator PASS report
#      is already newer than the last source edit).
#   4. If anything fails, the failure report (compile errors, failing tests, or the emulator report with
#      the screenshots listed) is appended to the brief as "ITERATION n+1" and the agent is run again.
#
# Progress is appended to <workdir>/autopilot-state.txt.
# Exit codes: 0 all green | 1 out of iterations | 3,5,6,7 environment problem (disk, emulator), not the code.
#
# Configuration (optional environment variables):
#   REPO         repository root                  (default: parent of this scripts/ folder's parent)
#   WORKDIR      where briefs, agent reports and state live (default: $REPO/..)
#   SCRIPTS      folder holding verify-build.sh, emu-check.sh and agy-run.sh (default: $REPO/scripts)
#   VERIFY_OUT   where verify-build.sh writes verify-last.txt (default: $REPO/build/verify)
#   EMU_OUT      where emu-check.sh writes emu-report.txt   (default: $REPO/build/emu-check)
#   EXTRA_DIR    extra directory the agent may read (e.g. a sample project with API docs)
#   STANDING_RULES  file with the standing rules prepended to every follow-up brief (optional)

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="${REPO:-$(cd "$HERE/../.." && pwd)}"
WORKDIR="${WORKDIR:-$(cd "$REPO/.." && pwd)}"
SCRIPTS="${SCRIPTS:-$REPO/scripts}"
VERIFY_OUT="${VERIFY_OUT:-$REPO/build/verify}"
EMU_OUT="${EMU_OUT:-$REPO/build/emu-check}"
brief="$1"; max="${2:-3}"; skip="${3:-0}"; name=$(basename "$brief" .md)
state="$WORKDIR/autopilot-state.txt"
log(){ echo "$(date +%d-%H:%M) $*" >> "$state"; }
echo "=== autopilot $(date +%d-%H:%M) brief=$name max=$max ===" >> "$state"
cur="$brief"
for i in $(seq 1 "$max"); do
  if [ "$i" -eq 1 ] && [ "$skip" = "1" ]; then log "iter 1: agent already worked (manual brief), going straight to verification"; else
    log "iter $i: agent works $(basename "$cur")"
    "$SCRIPTS/agent-loop/agy-run.sh" "$WORKDIR" "$cur" "$WORKDIR/agy-$name-i$i.out" "$EXTRA_DIR" > /dev/null 2>&1
    log "iter $i: agent finished ($(wc -c < "$WORKDIR/agy-$name-i$i.out") bytes of report)"
  fi
  "$SCRIPTS/verify-build.sh" > /dev/null 2>&1; vrc=$?
  if [ $vrc -ne 0 ]; then
    log "iter $i: verify FAILED (rc $vrc)"; [ $vrc -eq 3 ] && { log "STOP: no disk space"; exit 3; }
    feedback="$VERIFY_OUT/verify-last.txt"
  else
    log "iter $i: build + unit tests OK"
    # skip the emulator run if an emulator PASS is already newer than the last source edit
    newest=$(find "$REPO/app/src" "$REPO"/core-* -type f -name '*.kt' -printf '%T@\n' 2>/dev/null | sort -n | tail -1 | cut -d. -f1)
    rep=$(stat -c %Y "$EMU_OUT/emu-report.txt" 2>/dev/null || echo 0)
    if [ "$rep" -gt "${newest:-0}" ] && grep -q "^RESULT: PASS" "$EMU_OUT/emu-report.txt" 2>/dev/null; then erc=0; log "iter $i: emulator PASS report is still current"
    else "$SCRIPTS/emu-check.sh" > /dev/null 2>&1; erc=$?; log "iter $i: emu-check rc=$erc ($(grep '^RESULT' "$EMU_OUT/emu-report.txt" | head -1))"; fi
    if [ $erc -eq 0 ]; then log "DONE OK: build, tests and emulator are green"; exit 0; fi
    if [ $erc -eq 3 ] || [ $erc -eq 5 ] || [ $erc -eq 6 ] || [ $erc -eq 7 ]; then log "STOP: emulator environment problem (rc $erc), not a code problem"; exit $erc; fi
    feedback="$EMU_OUT/emu-report.txt"
  fi
  next="$WORKDIR/${name}-fix$i.md"
  {
    [ -f "$STANDING_RULES" ] && cat "$STANDING_RULES"
    cat "$brief"; echo
    echo "## ITERATION $((i+1)): fix what the automatic verification found"
    echo "Latest result of the automatic checks (build/tests: verify-last.txt; emulator: emu-report.txt, screenshots emu-*.png - look at them):"
    echo '```'; cat "$feedback"; echo '```'
    echo "Fix the real causes, re-run verify-build.sh yourself until PASS, then finish."
  } > "$next"
  cur="$next"
done
log "END: $max iterations used without everything green (see the last report)"
exit 1
