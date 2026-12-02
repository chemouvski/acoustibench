#!/bin/bash
# Run several briefs one after another through the autopilot loop (max 3 iterations each).
# usage: agy-queue.sh <brief.md> [<brief.md> ...]
# Stops early on an environment problem (disk / emulator), because retrying the code cannot fix that.
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="${REPO:-$(cd "$HERE/../.." && pwd)}"
WORKDIR="${WORKDIR:-$(cd "$REPO/.." && pwd)}"
state="$WORKDIR/autopilot-state.txt"
for b in "$@"; do
  echo "$(date +%d-%H:%M) QUEUE: starting $(basename "$b")" >> "$state"
  bash "$HERE/agy-autopilot.sh" "$b" 3 0; rc=$?
  echo "$(date +%d-%H:%M) QUEUE: $(basename "$b") finished rc=$rc" >> "$state"
  if [ $rc -eq 3 ] || [ $rc -eq 5 ] || [ $rc -eq 6 ] || [ $rc -eq 7 ]; then echo "$(date +%d-%H:%M) QUEUE: stopping, environment problem (rc $rc)" >> "$state"; exit $rc; fi
done
echo "$(date +%d-%H:%M) QUEUE: done" >> "$state"
