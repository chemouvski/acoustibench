#!/bin/bash
# Run ONE brief through the Antigravity CLI (`agy`) in non-interactive mode.
#
# usage: agy-run.sh <workdir> <brief.md> <outfile> [extra-dir-to-allow]
#
# Model policy used during the hackathon: try a Claude model first; if its quota is (almost) exhausted,
# or the call fails with a quota error, re-run the same brief on the Gemini orchestrator
# (planner model + coder model). Tools are auto-approved inside the allowed directories only.
#
# Configuration (optional environment variables):
#   ENV_SH               file to `source` first (JAVA_HOME, ANDROID_HOME, PICO_HOME ...)
#   AGY_CLAUDE_MODEL     Claude model id from `agy models`      (default: claude-sonnet)
#   AGY_GEMINI_MODEL     Gemini orchestrator model id           (default: gemini-pro-orchestrator)
#   AGY_GEMINI_SETTINGS  Optional JSON `--settings` override for Gemini orchestrator
#   AGY_YOLO             1 = auto-approve every tool call (default), 0 = accept-edits mode
# NOTE: adjust AGY_CLAUDE_MODEL / AGY_GEMINI_MODEL to the model ids enabled in your `agy` install.

[ -n "$ENV_SH" ] && source "$ENV_SH"
dir="$1"; brief="$2"; out="$3"; extra="$4"
cd "$dir" || exit 2
ARGS=(--add-dir "$(pwd -W 2>/dev/null || pwd)" --print-timeout 2400s)
[ -n "$extra" ] && ARGS+=(--add-dir "$extra")
if [ "${AGY_YOLO:-1}" = "1" ]; then ARGS+=(--dangerously-skip-permissions); else ARGS+=(--mode accept-edits); fi
CLAUDE_MODEL="${AGY_CLAUDE_MODEL:-claude-sonnet}"
GEMINI_MODEL="${AGY_GEMINI_MODEL:-gemini-pro-orchestrator}"
usage=$(timeout 60 agy usage 2>/dev/null | grep -i "Claude and GPT")
five=$(echo "$usage" | grep -i "Five Hour" | grep -o '[0-9]\+%' | head -1 | tr -d '%')
week=$(echo "$usage" | grep -i "Weekly" | grep -o '[0-9]\+%' | head -1 | tr -d '%')
quota_hit(){ # quota/limit errors at the start or at the end of the output
  head -c 3000 "$1" | grep -q -i -E "RESOURCE_EXHAUSTED|credits balance|usage limit|quota (exceeded|exhausted)|exceeded your|limit reached|rate limit|[^0-9]429[^0-9]" && return 0
  tail -c 800 "$1" | grep -q -i -E "RESOURCE_EXHAUSTED|credits balance|usage limit|quota (exceeded|exhausted)|exceeded your|limit reached|rate limit|[^0-9]429[^0-9]" && return 0
  return 1; }
used=""; rc=0
rm -f "$out.fallback" "$out.claude-partial"
if [ "${five:-100}" -ge 8 ] && [ "${week:-100}" -ge 4 ]; then
  used="claude:$CLAUDE_MODEL"
  timeout 2500 agy -p "$(cat "$brief")" --model "$CLAUDE_MODEL" "${ARGS[@]}" < /dev/null > "$out" 2>&1; rc=$?
  if quota_hit "$out"; then
    echo "[agy-run $(date +%H:%M)] Claude quota exhausted: falling back to the Gemini orchestrator" > "$out.fallback"
    cp "$out" "$out.claude-partial"; used=""
  fi
else
  echo "[agy-run $(date +%H:%M)] Claude quota almost gone (5h=${five}% week=${week}%): using the Gemini orchestrator directly" > "$out.fallback"
fi
if [ -z "$used" ]; then
  used="gemini-orchestrator:$GEMINI_MODEL"
  GEMINI_ARGS=()
  [ -n "$AGY_GEMINI_SETTINGS" ] && GEMINI_ARGS+=(--settings "$AGY_GEMINI_SETTINGS")
  timeout 2500 agy -p "$(cat "$brief")" --model "$GEMINI_MODEL" "${GEMINI_ARGS[@]}" "${ARGS[@]}" < /dev/null > "$out" 2>&1; rc=$?
fi
echo "$used" > "$out.model"
echo "EXIT $rc ($used)"; tail -c 3000 "$out"
exit $rc
