# Agentic Workflow Log — How AcoustiBench Was Built

This document records the agentic development workflow used to build **AcoustiBench** for the **PICO Space Program** hackathon (*Best Use of Agentic Workflow* bonus category). Every claim below reflects what actually ran on our local toolchain, including failures caught by the loop and one bug in our own smoke-test script.

---

## 1. Roles & Toolchain

| Role | Tool / Model | Responsibility |
| :--- | :--- | :--- |
| **Human Entrant** | Local workstation (Windows 11) | Set project goals, approved toolchain setup, inspected final results, and owns final publishing (video recording, GitHub repo, Devpost). |
| **Director / Lead** | **Claude Code** | Analyzed contest rules (`docs/rules.md`), dumped PICO Spatial SDK 6.2.8 classes via `javap`, inspected emulator screenshots and logs, wrote scoped briefs (`BRIEF-01` through `BRIEF-16`), and maintained the automated verification scripts. |
| **Coding Agent** | **Antigravity CLI (`agy`)**, model **Orchestrator (Neon)** (`gemini-pro-orchestrator-neon`: a Gemini-based planner that delegates to sub-agents) | Implemented each brief inside the workspace through `scripts/agent-loop/agy-run.sh`. The launcher tries a Claude model first and falls back to the Neon orchestrator when the Claude allowance is exhausted (`429` / `RESOURCE_EXHAUSTED`). **Model attribution, honestly:** every run log we kept resolves to `Orchestrator (Neon)`; an early planner/executor override meant to select Claude never moved the Claude usage counters (`agy usage`), and the only direct Claude run (`claude-sonnet-5-5-high`, start of `BRIEF-16`) used up the whole weekly Claude allowance in about 7 minutes before handing off to Neon. So the code was written by Gemini-based Antigravity agents, directed and verified by Claude Code. |
| **PICO CLI & Emulator** | **`@picoxr/pico-cli` (`pico-cli`)** + PICO OS 6 Emulator | Booted the emulator, drove the live app UI by accessible text (`pico-cli interact`), and captured spatial + ADB screenshots (`pico-cli capture screenshot`) for inspection. |

---

## 2. How `@picoxr/pico-cli` Powered Automated Verification

Rather than relying on manual clicks or unverified "it compiles" assumptions, `scripts/emu-check.sh` drives the live Android/Spatial app through `pico-cli`:

1. **Lifecycle:** `pico-cli emulator start` boots the PICO OS 6 Emulator; `adb` cleanly reinstalls `app-debug.apk` and starts `com.acoustibench.app/.platform.LaunchActivity`.
2. **Semantic UI Interaction (`pico-cli interact`):**
   - `pico-cli interact query --package com.acoustibench.app --format json` inspects live accessibility nodes (confirming `Open 3D Stage`, `Close 3D Stage`, `SpatialView`, `Pause Audio`, `Exit Full Space`, and `4 panels` coverage).
   - `pico-cli interact act --package com.acoustibench.app --text "<label>" --action click` (with `perform --action-id 16` fallback on ambiguous targets) clicks real buttons in order: `Open 3D Stage` -> `Play Audio` -> `Full Space` -> `Exit Full Space` -> `AI Coach` -> `Ask Acoustic Coach` -> `Apply Plan`.
3. **Visual Capture (`pico-cli capture`):**
   - `pico-cli capture screenshot --spatial --size 1600x900` captures the spatial compositor view (`docs/media/*.jpg` came from these runs), paired with `adb exec-out screencap -p` and `adb logcat -d -b crash`.

---

## 3. The Automated Build / Test / Emulator Feedback Loop

```mermaid
flowchart TD
    B["Written Brief (docs/agent-prompts/BRIEF-XX.md)"] --> R["agy-run.sh<br/>(Claude Sonnet first -> Neon orchestrator fallback on quota)"]
    R --> V["scripts/verify-build.sh<br/>Gradle compile + 74 JUnit 5 tests"]
    V -->|"FAIL (compile or test error)"| F1["Append verify-last.txt as ITERATION n+1"]
    V -->|"PASS (RESULT: PASS)"| E["scripts/emu-check.sh<br/>Boot PICO Emulator + 8 pico-cli steps + logcat"]
    E -->|"FAIL (app check or crash)"| F2["Append emu-report.txt + screenshots as ITERATION n+1"]
    E -->|"ENV STOP (disk/boot/lock)"| S["Abort loop without blaming code"]
    F1 --> R
    F2 --> R
    E -->|"PASS (RESULT: PASS)"| D["Green: move to next brief"]
```

### Verification & Orchestration Scripts (`scripts/`)

| Script | Purpose |
| :--- | :--- |
| [`scripts/verify-build.sh`](../scripts/verify-build.sh) | Runs `./gradlew test :app:assembleDebug :app:testDebugUnitTest -PincludeApp`, summarizes compile errors and test failures into `verify-last.txt`, and exits `0` only on `RESULT: PASS`. |
| [`scripts/emu-check.sh`](../scripts/emu-check.sh) | Runs the 8-step PICO Emulator smoke test (`boot`, `launch`, `planar-deck`, `open-3d-stage`, `audio`, `full-space`, `exit-full-space`, `ai-coach`), checks `logcat` for zero crashes/FATALS, and writes `emu-report.txt` + `emu-*.png`. |
| [`scripts/agent-loop/agy-run.sh`](../scripts/agent-loop/agy-run.sh) | Invokes `agy` on one brief in non-interactive mode (tool permissions auto-approved by the human's standing order, scope limited to the project folders by the brief). Checks `agy usage` first, tries a Claude model directly, and falls back to the Neon orchestrator when the Claude allowance is exhausted. |
| [`scripts/agent-loop/agy-autopilot.sh`](../scripts/agent-loop/agy-autopilot.sh) | Executes the `agy-run.sh` -> `verify-build.sh` -> `emu-check.sh` loop up to 3 iterations per brief, feeding failure reports back as `BRIEF-XX-fixN.md`. |
| [`scripts/agent-loop/agy-queue.sh`](../scripts/agent-loop/agy-queue.sh) | Runs multiple briefs sequentially through `agy-autopilot.sh`, halting early on environment issues (disk low, emulator boot timeout). |

---

## 4. Development Timeline & Real Defects Caught by the Loop

1. **SDK-Free Core First (`BRIEF-01` – `BRIEF-08`):**
   - Built `:core-acoustics`, `:core-ai`, and `:core-state` as pure Kotlin/JVM modules before touching the PICO SDK. That let agents verify Sabine/Eyring/Fitzroy RT60, Maekawa diffraction, `CoachPlanValidator`, `LiveFrontierCoachAdapter` repair retries, and `AcoustiStore` undo/redo with fast `./gradlew test` runs.
2. **PICO Spatial SDK 6.2.8 Integration (`BRIEF-09` – `BRIEF-11`):**
   - `BRIEF-09` wired real containers (`DefaultWindowContainer`, `WindowContainer`, `Stage`). `BRIEF-10` wired the 3D ECS scene (`Entity`, `MeshResource`, materials), spatial gestures, and `ObjectAudioComponent`, leaving **74 Kotlin compile errors** due to unverified SDK parameter signatures.
   - The lead dumped SDK bytecode signatures with `javap`, and `BRIEF-11` resolved all 74 compile errors against `verify-build.sh` until `:app:assembleDebug` and all unit tests passed.
3. **Visual & Space-Transition Defects Caught on the Emulator (`BRIEF-12` – `BRIEF-14`):**
   - Inspecting `emu-*.png` screenshots revealed issues that unit tests could not see: low-contrast dark text/controls, clipped Full Space room framing, a duplicate Control Deck window inside Full Space, and `Exit Full Space` leaving the app stuck in `FULL_SPACE`.
   - `BRIEF-12`, `BRIEF-13`, and `BRIEF-14` fixed each issue and verified `Exit Full Space` round-tripping in `emu-check.sh`.
   - *Honest note on `BRIEF-14-fix1`:* During `BRIEF-14` iteration 1, `emu-check.sh` reported a `planar-deck` failure and generated `BRIEF-14-fix1.md`; manual review showed the app was working and the failure was a bug in `emu-check.sh` itself (fixed by the lead, after which `BRIEF-14` passed).
4. **Live Frontier Coach, Transcript & App Icon (`BRIEF-15`):**
   - Wired `LiveFrontierCoachAdapter` into the UI with memory-only key setup, added the `"How the Coach Decided"` step-by-step transcript card, and added the launcher icon. Passed `verify-build.sh` (74 tests) and `emu-check.sh` (`RESULT: PASS`, 0 crash/FATAL lines) on the first iteration.
5. **Submission Readiness (`BRIEF-16`):**
   - Rewrote `README.md`, created `docs/TESTING.md` and `docs/agentic-workflow.md`, updated `docs/devpost-draft.md` and `docs/video-script.md`, parameterized `scripts/` for public use, archived all 17 briefs into `docs/agent-prompts/`, and ran `verify-build.sh` to confirm the build and all 74 tests remained green. (During `BRIEF-16` iteration 1, the Claude run hit a credit/quota limit and handed off cleanly.)

---

## 5. Prompt Log (`docs/agent-prompts/`)

All written briefs given to the coding agents are preserved verbatim (containing only local workspace paths and instructions; zero API keys):

| Brief | Scope & Outcome |
| :--- | :--- |
| [BRIEF-01.md](agent-prompts/BRIEF-01.md) | Contest rules research, PICO SDK notes, and initial design architecture |
| [BRIEF-02.md](agent-prompts/BRIEF-02.md) | Scaffold pure-Kotlin core modules (`:core-acoustics`, `:core-ai`, `:core-state`) |
| [BRIEF-03.md](agent-prompts/BRIEF-03.md) | Bring pure-Kotlin core to first green Gradle compile and JUnit 5 test pass |
| [BRIEF-04.md](agent-prompts/BRIEF-04.md) | Verified SDK notes and `:app` Compose + spatial-bridge plan |
| [BRIEF-05.md](agent-prompts/BRIEF-05.md) | Compile-readiness review and dependency checklist |
| [BRIEF-06.md](agent-prompts/BRIEF-06.md) | Physics upgrades (Maekawa diffraction, Fitzroy RT60, scattering, room diagnostics), `LiveFrontierCoachAdapter` + repair loop, reducer tests, Devpost/video drafts |
| [BRIEF-07.md](agent-prompts/BRIEF-07.md) | Compile-readiness review of pure-Kotlin upgrades |
| [BRIEF-08.md](agent-prompts/BRIEF-08.md) | Procedural 48 kHz WAV audio synthesizer + `:app` unit test coverage |
| [BRIEF-09.md](agent-prompts/BRIEF-09.md) | Phase 1: migrate `:app` containers onto PICO Spatial SDK 6.2.8 |
| [BRIEF-10.md](agent-prompts/BRIEF-10.md) | Phase 2: implement 3D ECS scene, spatial audio, and spatial gesture bridges |
| [BRIEF-11.md](agent-prompts/BRIEF-11.md) | Fix all 74 Phase-2 Kotlin compile errors against `javap` SDK dumps |
| [BRIEF-12.md](agent-prompts/BRIEF-12.md) | Fix Full Space rendering and low-contrast Compose UI caught in emulator shots |
| [BRIEF-13.md](agent-prompts/BRIEF-13.md) | Fix Full Space 3D room framing and remove ghost Control Deck artifacts |
| [BRIEF-14.md](agent-prompts/BRIEF-14.md) | Remove duplicate Control Deck in Full Space, unhide 3D room, verify `Exit Full Space` |
| [BRIEF-14-fix1.md](agent-prompts/BRIEF-14-fix1.md) | Auto-generated iteration-2 fix brief (root cause turned out to be a bug in `emu-check.sh`) |
| [BRIEF-15.md](agent-prompts/BRIEF-15.md) | In-app Live Frontier Coach setup, `"How the Coach Decided"` transcript, and launcher icon |
| [BRIEF-16.md](agent-prompts/BRIEF-16.md) | Submission readiness: `README.md`, `LICENSE`, `.gitignore`, `TESTING.md`, Devpost/video docs, prompt log |

---

## 6. Honest Verification Boundaries

- **Verified by automation:** Kotlin compilation across all 4 modules, 74 JUnit 5 unit tests (`verify-build.sh`), 8-step PICO Emulator UI/container/audio/AI-coach lifecycle via `pico-cli` (`emu-check.sh`), zero `FATAL EXCEPTION` / crash log lines, and visual inspection of captured emulator screenshots.
- **Not verified by automation:** End-to-end 3D spatial drag/tap/scale gestures on ECS entities, audible head-tracked HRTF audio on physical PICO hardware, physical headset Room Capture / Spatial Mesh scanning, and live external Gemini/OpenAI HTTP calls inside the emulator smoke test (`LiveFrontierCoachAdapter` is unit-tested against a mock HTTP transport).
