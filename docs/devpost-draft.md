# AcoustiBench — Devpost Submission Draft

> **Contest:** Build with AI — PICO Space Program ([https://pico-space-program.devpost.com/](https://pico-space-program.devpost.com/))  
> **Submission Deadline:** February 1, 2027 at 12:00 PM PST  
> **Primary Track:** Android Track (`Kotlin` + Jetpack Compose + PICO Spatial SDK 6.2.8)  
> **Bonus Categories:** **Best Use of Frontier Models**, **Best Use of Agentic Workflow**, *(optional)* **Most Viral on Social** (`#PICOSpaceProgram`)  
> **Status:** App builds, all 74 JUnit 5 tests pass, and the 8-step PICO OS 6 Emulator smoke test passes (`docs/media/*.jpg`). See [Human Actions Still Required](#human-actions-still-required) before submitting on Devpost.

---

## Project Title & Tagline

- **Project Name:** AcoustiBench
- **Tagline (128 chars):** Mixed-reality room-acoustics lab for PICO OS 6: live 3D reflection rays, Sabine/Eyring/Fitzroy RT60, and a validated AI Coach.

---

## Inspiration

Treating a bedroom studio, podcast booth, or concrete loft usually means guessing where to stick acoustic foam on a flat 2D floorplan without seeing early reflection paths or comparing treatment impact before buying panels. **AcoustiBench** turns acoustic planning into a mixed-reality workbench for PICO OS 6: inspect a room in 3D, watch 1st- and 2nd-order specular reflection rays and a floor energy heatmap react as panels are placed, and collaborate with an AI Acoustic Coach whose proposals are checked by a deterministic geometry and physics validator before they touch the scene.

---

## What It Does

1. **Planar Control Deck (`AcoustiBench Control Deck`):**
   - Switch between 4 deterministic presets (**Bedroom Desk Studio**, **Podcast Booth**, **Concrete Loft**, **Living Room Cinema**) or edit wall surface materials and acoustic panels in **Room & Panels**.
   - Live KPI strip displays **Eyring** and **Sabine** RT60 estimates at `250 Hz`, `1 kHz`, and `4 kHz`, diffuse-field **C50 / C80** clarity, **Schroeder crossover frequency**, **Treatment Coverage** (`panels` and `m² treated`), and **Flutter Risk** (`HIGH` / `MOD` / `None flagged`), paired with an explicit engineering-estimate disclaimer.
   - **2D Floorplan & Heatmap Preview (`N=top, W=left`)** visualizes sound sources (amber), listener (cyan), placed panels (green), dashed AI ghost previews, and untreated/treated rays.
   - **Undo / Redo**, **Set Baseline**, and **View: After (Tap for Before)** / **View: Before (Tap for After)** let users compare untreated vs. treated metrics side by side.
   - **Audio & Presets** tab supports `PresetCodec` (`schemaVersion = 1`) JSON export/import and per-source occlusion telemetry.
2. **Pure-Kotlin Room Acoustics Engine (`:core-acoustics`):**
   - **Reverberation & Diagnostics (`ReverberationModel`, `RoomDiagnostics`, `FlutterEchoDetector`):** Computes Sabine (1922), Norris-Eyring (1930), and Fitzroy (1959) axial RT60, diffuse-field $C_{50}$/$C_{80}$, Kuttruff critical distance, Schroeder frequency, coincident axial room modes, early-reflection comb-filter risk, and scattering-aware parallel-wall flutter echo.
   - **0th/1st/2nd-Order Image-Source Ray Tracer (`ReflectionSolver`):** Traces direct and up to 36 specular reflection paths per source, models wall-panel interception and **Maekawa (1968) / ISO 9613-2** finite-barrier edge diffraction for freestanding baffles, and computes a direct + 1st-order + diffuse-tail floor energy heatmap.
3. **Volumetric 3D Stage & Full Space (`AcoustiRoomVolume` / `Stage`):**
   - Tapping **Open 3D Stage** opens a side-by-side Volumetric `WindowContainer` (`SpatialView`) rendering the 3D wireframe room shell, source spheres, listener head marker, baffles, color-coded reflection rays (rose/red when untreated, green when treated), and floor energy heatmap.
   - Tapping **Play Audio** / **Pause Audio** on the 3D Stage HUD (or **Play Loop** in **Audio & Presets**) synthesizes 3 seamless 48 kHz WAV loops (**Dry Voice**, **Acoustic Guitar**, **Ambient Synth**) played through PICO `ObjectAudioComponent` (`Entity.playAudio`) with an Android `AudioTrack` stereo fallback.
   - Tapping **Full Space** transitions from `SHARED_SPACE` into `FULL_SPACE` (`StageStyle.Mixed`) with a single planar Control Deck window (`AcoustiFullSpaceDeck`); **Exit Full Space** returns cleanly to `SHARED_SPACE`.
4. **Validated Frontier AI Acoustic Coach (`:core-ai`):**
   - **Live Frontier Coach (`LiveFrontierCoachAdapter`):** Calls **Gemini** (`generateContent`, default `gemini-2.5-flash`) or any **OpenAI-compatible** (`chat/completions`) endpoint over `HttpURLConnection` with strict JSON output (`CoachPlanJsonParser` with Markdown fence stripping) and an automatic **validation-error repair retry** (`CoachPromptSerializer.serializeRepairPrompt`). API keys are entered in **AI Coach > Live API Setup** (memory-only, never saved or logged) or via git-ignored `local.properties`.
   - **Offline Demo Coach (`OfflineDemoCoach`) & Fallback (`ResilientAcousticCoachAdapter`):** Runs locally with zero API key or network access, diagnosing the room and proposing up to 4 validated panels.
   - **Deterministic Spatial Guardrails (`CoachPlanValidator`):** Rejects out-of-bounds panels, non-flush wall mounts, overlapping panels, source/listener collisions, wrong material categories, and panel-budget overflows before rendering a **Staged Ghost Preview**.
   - **Apply & Explainability:** Tapping **Apply Plan** commits the staged proposal and reveals the **How the Coach Decided** transcript (`Show Steps` / `Hide Steps`) documenting the prompt summary, model/offline rule pass, repair attempts, and validator verdict.

---

## How We Built It

- **Architecture:** Four-module Gradle project (`:core-acoustics`, `:core-ai`, `:core-state`, `:app`). Physics, AI prompt serialization/validation/repair, and unidirectional MVI state (`AcoustiStore` / `AcoustiReducer`) live in pure Kotlin/JVM so they compile and run unit tests without the Android SDK. All PICO Spatial SDK 6.2.8 calls sit behind five interfaces (`SpatialContainerBridge`, `SpatialSceneBridge`, `SpatialAudioBridge`, `SpatialInputBridge`, `SpatialEnvironmentBridge`) with `Pico*` runtime implementations and `Stub*` test doubles.
- **PICO Spatial SDK 6.2.8 APIs Used:** `SpatialLaunchActivity`, `DefaultWindowContainer`, `WindowContainer` (`Form.Planar`, `Form.Volumetric`), `Stage` (`StageStyle.Mixed`), `SpatialNavigator`, `getSelfSpaceState()`, `SpatialView`, `Entity`, `ModelEntity`, `MeshResource`, `PhysicallyBasedMaterial`, `UnlitMaterial`, `detectSpatialTapGesture` / `DragGesture` / `ScaleGesture`, `AudioResource`, `ObjectAudioComponent`, `MeshTrackingManager`, and `com.pico.spatial.ui.design` (`PicoTheme`).
- **Frontier AI & Agentic Workflow:**
  - **Runtime Frontier Model Integration:** Structured JSON spatial tool calls (`AddBaffle`, `MoveBaffle`, `RemoveBaffle`, `UpdateBaffleMaterial`, `SetWallMaterial`, `SetSourcePosition`, `ExplainIssue`) checked by `CoachPlanValidator` with automated repair retries and offline fallback.
  - **Development Workflow (`docs/agentic-workflow.md`):** Built from 16 scoped written briefs (`docs/agent-prompts/BRIEF-01.md`..`BRIEF-16.md`) directed and verified by Claude Code and implemented by Gemini-based coding agents (the "Orchestrator (Neon)" model) via the Antigravity CLI (`agy`); the launcher tries a Claude model first, but that allowance ran out almost immediately, as documented in `docs/agentic-workflow.md`. An automated verification loop (`scripts/verify-build.sh`, `scripts/emu-check.sh`, `scripts/agent-loop/agy-autopilot.sh`) compiled, ran all 74 JUnit 5 tests, drove the live UI on the PICO Emulator via `@picoxr/pico-cli` (`pico-cli interact` + `pico-cli capture screenshot`), and fed failures and screenshots back into the next agent iteration.

---

## Challenges & Engineering Decisions

- **SDK Isolation & API Verification:** Because PICO Spatial SDK 6.2.8 method signatures and container DSL builders differ across documentation versions, we kept `:core-*` strictly pure Kotlin and verified exact SDK signatures from `javap` API dumps, resolving 74 initial Phase-2 compile errors in a single targeted pass (`BRIEF-11`).
- **Emulator-Caught Full Space Regressions:** Visual inspection of automated `pico-cli` emulator screenshots surfaced low-contrast dark controls, clipped Full Space framing, a duplicate Control Deck window in Full Space, and a stuck `Exit Full Space` transition (`BRIEF-12` through `BRIEF-14`), all caught and verified fixed by `emu-check.sh`.
- **Upgrading Acoustic Fidelity:** Replaced naive `(1 - alpha)` barrier transmission with Maekawa (1968) edge diffraction, added material scattering to flutter-echo retention, and added Fitzroy (1959) axial RT60 alongside Sabine and Norris-Eyring.

---

## Honest Limitations

- **Engineering estimates only:** Acoustic numbers use Sabine, Norris-Eyring, Fitzroy, and 0th/1st/2nd-order image-source models on shoebox rooms—not wave-equation simulations or measured room impulse responses.
- **Emulator-only verification:** No physical PICO headset was available; all runtime checks ran on the PICO OS 6 Emulator.
- **3D gestures & HRTF audio:** `detectSpatialTapGesture`, `detectSpatialDragGesture`, and `detectSpatialScaleGesture` compile and their geometry math is unit-tested, but they were not exercised end to end; `emu-check.sh` drives 2D controls via the accessibility layer. Audio playback toggles and logs `ObjectAudioComponent` / `AudioTrack` activity without crashing, but audible head-tracked HRTF behavior was not verified on hardware.
- **Live LLM & Spatial Mesh:** `LiveFrontierCoachAdapter` is verified by unit tests against a mock HTTP transport (not live network calls inside the emulator smoke test). `MeshTrackingManager` is subscribed in Full Space, but room geometry comes from presets rather than scanned meshes.
- **Debug APK:** Only debug APK builds are configured today (no release keystore signing).

---

## Testing Instructions for Judges

Full step-by-step instructions live in **`docs/TESTING.md`**:

```bash
pico-cli emulator start
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace
pico-cli app launch com.acoustibench.app
```

Walkthrough highlights: pick a room preset (`Bedroom Desk Studio` / `Concrete Loft`) -> **AI Coach** -> **Ask Acoustic Coach** (zero-key **Offline Demo Coach**, or enter a key in **Live API Setup**) -> **Apply Plan** -> **View: After / Before** toggle -> **Open 3D Stage** -> **Play Audio** -> **Full Space** -> **Exit Full Space**. Unit tests run with `./gradlew test` (50 core tests) or `./gradlew test :app:assembleDebug :app:testDebugUnitTest -PincludeApp` (74 tests + APK).

---

## Media Assets (Real PICO Emulator Captures)

- `docs/media/01-ai-coach-staged-ghost-preview.jpg` — Control Deck showing `Staged Ghost Preview` (`1.94 s -> 0.70 s`, `0 -> 4` panels)
- `docs/media/02-ai-coach-applied-before-after-kpis.jpg` — Applied plan with Before/After KPI deltas and `How the Coach Decided` transcript
- `docs/media/03-volumetric-3d-stage-rays-and-heatmap.jpg` — Volumetric 3D Stage with reflection rays, source spheres, and floor heatmap
- `docs/media/04-full-space-deck-and-3d-room.jpg` — Full Space (`StageStyle.Mixed`) with Control Deck and 3D room

---

## Human Actions Still Required

Before submitting on Devpost (deadline **February 1, 2027 12:00 PM PST**):

- [x] **GitHub repository created:** https://github.com/chemouvski/acoustibench (public, MIT), with the release **v0.1.0** containing the installable debug APK: https://github.com/chemouvski/acoustibench/releases/tag/v0.1.0
- [x] **Demo video produced (2:42, real emulator footage, see `docs/video-script.md`)**, attached to the release as `AcoustiBench_demo.mp4`.
- [x] **Video uploaded to YouTube (public, 2:43):** https://youtu.be/EKrlcItkz6Y (linked from the README).
- [ ] **Register for the hackathon on Devpost** (the form asks for the Discord username and the two agreement checkboxes), then fill and submit the project form with the GitHub URL, APK release URL, YouTube link, the four screenshots from `docs/media/`, and the track/bonus categories (**Android Track**, **Best Use of Agentic Workflow**, **Best Use of Frontier Models**). Ready-to-paste text: `docs/devpost-draft.md` (this file).
- [ ] **Join the PICO Developer Discord** and verify the entrant accounts per contest rules.
- [ ] *(optional)* 30-second social clip for **Most Viral on Social** (`#PICOSpaceProgram`).
