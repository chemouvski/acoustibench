# AcoustiBench — Testing Guide for Judges

This guide covers installing and running **AcoustiBench** (`com.acoustibench.app`) on the official **PICO OS 6 Emulator**, walking through every implemented feature with expected outcomes, running the JUnit 5 test suites, and running the automated emulator smoke test (`scripts/emu-check.sh`).

> **Zero-Key Judging:** Every core feature—including the **AI Acoustic Coach**—works out of the box with the built-in deterministic **Offline Demo Coach**. No API key or external network connection is required.

---

## 1. Prerequisites & APK

### Option A: Use a Published Release/Debug APK
Download `app-debug.apk` from the project's GitHub Releases page (once published by the entrant).

### Option B: Build from Source
Requirements: **JDK 17**, **Android SDK Platform 35**, and the bundled **Gradle 8.13** wrapper. The Volcengine Maven repository hosting `com.pico.spatial:bom:6.2.8` is already configured in `settings.gradle.kts`.

```bash
# 1. Point Gradle to your Android SDK (git-ignored)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
# Windows PowerShell/CMD: sdk.dir=C\:\\Android\\Sdk

# 2. Build the debug APK
./gradlew :app:assembleDebug -PincludeApp
# Windows: .\gradlew.bat :app:assembleDebug -PincludeApp
# Output: app/build/outputs/apk/debug/app-debug.apk
```

Note: `settings.gradle.kts` includes `:app` when `-PincludeApp` (`-PincludeApp=true`) is passed or when `local.properties` contains a valid `sdk.dir` directory.

### Install the PICO CLI & Emulator
1. Install Node.js and `@picoxr/pico-cli` (`pico-cli`), then install the **PICO OS 6 Emulator** following the official [PICO CLI Documentation](https://developer.picoxr.com/document/latest/pico-cli/).
2. Ensure `adb` (Android SDK `platform-tools`) and `pico-cli` are on your `PATH`.

---

## 2. Start Emulator, Install, and Launch

Run these exact commands from the repository root:

```bash
pico-cli emulator start
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --replace
pico-cli app launch com.acoustibench.app
```

Wait until the emulator finishes booting before installing (you can check `adb shell getprop sys.boot_completed` returns `1`).

**`adb` equivalent (if you prefer `adb` directly):**

```bash
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.acoustibench.app/.platform.LaunchActivity
```

---

## 3. Numbered Judge Walkthrough

Perform these steps in order from a fresh launch in Shared Space.

### Step 1 — Launch & Planar Control Deck
- **Action:** Launch `com.acoustibench.app` and wait ~10–25 seconds for the spatial container to appear.
- **Expected result:**
  - The planar **AcoustiBench Control Deck** window opens in Shared Space showing `Active Room: Bedroom Desk Studio (AFTER_CURRENT)` and a dismissible **Quick Start (3 Steps)** card (`Dismiss` / `Guide`).
  - The KPI strip displays:
    - `Eyring 250 Hz`: `0.83 s` (`Sabine 0.88s • C50 1.1dB`)
    - `Eyring 1 kHz`: `1.94 s` (`Sabine 1.98s • C50 -3.7dB`)
    - `Eyring 4 kHz`: `1.37 s` (`Sabine 1.41s • C50 -1.8dB`)
    - `Clarity & Crossover`: `C80 -1.1 dB` (`Schroeder 444 Hz`)
    - `Treatment Coverage`: `0 panels` (`0.00 m² treated`)
  - Below the KPI chips, `Flutter Risk: WEST/EAST (HIGH), FLOOR/CEILING (MOD), NORTH/SOUTH (HIGH)` and the engineering-estimate disclaimer appear.
  - The **2D Floorplan & Heatmap Preview (N=top, W=left)** shows two amber source dots, one cyan listener dot, and rose untreated reflection rays (`3.6m × 4.2m`).
  - Three tabs are shown below the floorplan: **Room & Panels**, **AI Coach**, and **Audio & Presets**.

### Step 2 — Pick a Room Preset
- **Action:** Tap **Concrete Loft** (and optionally **Podcast Booth** and **Living Room Cinema**) in the top preset row, then tap **Bedroom Desk Studio** again to match the numbers in Step 3.
- **Expected result:**
  - `Active Room:` updates immediately to the selected preset name.
  - The floorplan dimensions change (`6.0m × 5.0m` for Concrete Loft, `2.2m × 2.6m` for Podcast Booth, `3.6m × 4.2m` for Bedroom Desk Studio).
  - All RT60, C50/C80, Schroeder frequency, and flutter-echo metrics recompute immediately, and the Before baseline resets to that preset.

### Step 3 — Open AI Coach and Apply the Offline Plan
- **Action:**
  1. Tap the **AI Coach** tab (`Offline Demo Coach (no API key)` is selected by default).
  2. Tap **Ask Acoustic Coach** (or any of the quick prompt chips).
- **Expected result (Ghost Preview):**
  - A **Staged Ghost Preview (OFFLINE_DEMO)** card appears with the summary, preview delta line (`Preview 1 kHz Eyring RT60: 1.94 s -> 0.70 s (-1.23 s) • Panels: 0 -> 4`), list of proposed `AddBaffle` actions, and **Apply Plan** / **Discard** buttons.
  - Dashed ghost panels appear on the 2D floorplan (and translucent cyan ghost panels appear in the 3D Stage if it is open).
- **Action:**
  3. Tap **Apply Plan**.
- **Expected result (Applied Plan & Decision Transcript):**
  - **Treatment Coverage** updates to `4 panels` (`5.76 m² treated`).
  - KPI chips update with green/negative RT60 deltas:
    - `Eyring 250 Hz`: `0.53 s (-0.30s)`
    - `Eyring 1 kHz`: `0.70 s (-1.23s)`
    - `Eyring 4 kHz`: `0.62 s (-0.75s)`
    - `Clarity & Crossover`: `C80 5.8 dB` (`Schroeder 268 Hz`)
  - `Flutter Risk` drops from `HIGH` to `MOD` (`WEST/EAST (MOD), FLOOR/CEILING (MOD), NORTH/SOUTH (MOD)`).
  - Four green panels and treated green reflection paths appear on the 2D floorplan.
  - The **How the Coach Decided** card appears (`Show Steps` / `Hide Steps` expands the Prompt -> Offline Rules -> `CoachPlanValidator` verdict steps).
- *Optional Live Frontier Coach:* Tap **Live API Setup (No Key)** to enter a Gemini (`gemini-2.5-flash` default) or OpenAI-compatible API key (held in memory only, never saved or logged), or pre-configure `ACOUSTI_COACH_PROVIDER`, `ACOUSTI_COACH_MODEL`, `ACOUSTI_COACH_API_KEY` (and optional `ACOUSTI_COACH_ENDPOINT`) in `local.properties` before building. Validation failures trigger an automatic repair retry and fall back to `OfflineDemoCoach` if the network call fails.

### Step 4 — Before / After Toggle
- **Action:** Tap **View: After (Tap for Before)** in the header toolbar, inspect the screen, then tap **View: Before (Tap for After)** to return.
- **Expected result:**
  - Toggling to Before switches the header to `Active Room: Bedroom Desk Studio (BEFORE_BASELINE)`.
  - KPI values revert to the untreated baseline (`Eyring 1 kHz: 1.94 s`, `0 panels`), and the 2D/3D scenes hide the added treatment panels so untreated vs. treated acoustics can be compared directly.
  - Toggling back to After restores the treated `0.70 s` state (`4 panels`). You can also test **Undo**, **Redo**, and **Set Baseline** from the same toolbar.

### Step 5 — Open 3D Stage
- **Action:** Tap **Open 3D Stage** in the header toolbar.
- **Expected result:**
  - The button label changes to **Close 3D Stage**.
  - A side-by-side Volumetric `WindowContainer` (`AcoustiRoomVolume`) opens containing a `SpatialView` with the 3D wireframe room shell, amber source spheres, cyan listener head marker, green acoustic baffles, glowing 1st/2nd-order reflection rays (rose/red untreated, green treated), floor energy heatmap, and a bottom telemetry HUD (`Play Audio`, `Env: ...`, `Enter Full Space`, `Close 3D Stage`).

### Step 6 — Play Audio
- **Action:** Tap **Play Audio** on the 3D Stage bottom HUD (or **Play Loop** in the **Audio & Presets** tab), then tap **Pause Audio** (or **Pause Loop**) to stop.
- **Expected result:**
  - The button toggles between **Play Audio** and **Pause Audio** (and **Play Loop** / **Pause Loop** in the Control Deck).
  - Procedural 48 kHz WAV synthesis starts via PICO `ObjectAudioComponent` (`Entity.playAudio`) with an Android `AudioTrack` stereo fallback when needed.
  - In **Audio & Presets**, you can switch between **Dry Voice**, **Acoustic Guitar**, and **Ambient Synth** and toggle per-source **Solo** chips showing occlusion attenuation in dB.
  - *Honest limit:* Whether audio is audible depends on emulator host audio routing; head-tracked HRTF audio has not been verified on physical PICO hardware.

### Step 7 — Full Space
- **Action:** Tap **Full Space** on the Control Deck (or **Enter Full Space** on the 3D Stage HUD).
- **Expected result:**
  - The app transitions from `SHARED_SPACE` to `FULL_SPACE` (`StageStyle.Mixed`), showing the 3D room over the emulator's mixed-reality room environment alongside a single planar Control Deck window (`AcoustiFullSpaceDeck`).
  - The toolbar displays **Exit Full Space** (no duplicate deck windows).

### Step 8 — Exit Full Space
- **Action:** Tap **Exit Full Space**.
- **Expected result:**
  - The app returns cleanly to `SHARED_SPACE`, **Exit Full Space** disappears, and **Full Space** is available again on the Control Deck.

---

## 4. Running the Unit Tests

### Pure-Kotlin Core Only (JDK 17, No Android SDK Required)

```bash
./gradlew test
# Windows: .\gradlew.bat test
```

Runs **50 JUnit 5 tests** across 12 test classes in `:core-acoustics`, `:core-ai`, and `:core-state`.

### Full Project (Core + Android `:app`, JDK 17 + Android SDK Platform 35)

```bash
./gradlew test :app:assembleDebug :app:testDebugUnitTest -PincludeApp
# Or using the bundled helper script:
bash scripts/verify-build.sh
```

Runs **74 JUnit 5 tests** across 17 test classes and builds `app/build/outputs/apk/debug/app-debug.apk`.

| Module | Test Count | What Is Verified |
| :--- | :---: | :--- |
| `:core-acoustics` | 24 (5 files) | Hand-checked Sabine, Norris-Eyring, Fitzroy RT60, diffuse C50/C80, critical distance, Schroeder frequency, Maekawa finite-barrier diffraction, 0th/1st/2nd-order image-source geometry, scattering-aware flutter echo, axial modes, comb-filtering, 4 presets |
| `:core-ai` | 21 (5 files) | Strict JSON parsing + Markdown fence stripping, `CoachPlanValidator` rejections (bounds, wall flushness, overlap, source/listener collision, material category, panel budget), `LiveFrontierCoachAdapter` repair retry + offline fallback against mock transport, `OfflineDemoCoach`, `CoachDecisionTranscriptBuilder` |
| `:core-state` | 5 (2 files) | `AcoustiStore` / `AcoustiReducer` apply/reject/undo/redo/baseline flows, `AcoustiComparison` deltas, `PresetCodec` (`schemaVersion = 1`) round-trip |
| `:app` | 24 (5 files) | `AcoustiControlController` state transitions, coach mode selection & fallback, `SpatialSceneMath` 3D coordinates & ray colors, `ProceduralAudioLoopSynthesizer` 48 kHz WAV headers/samples, `SpatialBridges` contract integration |

---

## 5. Automated Emulator Smoke Test (`scripts/emu-check.sh`)

A parameterized copy of the emulator smoke-test script lives at [`scripts/emu-check.sh`](../scripts/emu-check.sh).

### What It Does
1. Checks free disk space (`MIN_FREE_MB`, default `3000` MB) and verifies the debug APK exists.
2. Starts the PICO emulator (`pico-cli emulator start`) and waits for `sys.boot_completed=1`.
3. Reinstalls `app-debug.apk` cleanly via `adb` and launches `com.acoustibench.app/.platform.LaunchActivity`.
4. Uses `pico-cli interact query` / `act` / `perform` (matching accessible text labels) and `pico-cli capture screenshot --spatial` + `adb exec-out screencap` to verify 8 steps:
   - `boot`: emulator booted within timeout
   - `launch`: app process alive and accessibility controls exposed
   - `planar-deck`: `Open 3D Stage` control present
   - `open-3d-stage`: tapping `Open 3D Stage` switches to `Close 3D Stage` and exposes a `SpatialView` node
   - `audio`: tapping `Play Audio` switches to `Pause Audio` and logs audio pipeline activity
   - `full-space`: tapping `Full Space` enters Full Space with exactly one `Exit Full Space` control (catches duplicate deck regressions)
   - `exit-full-space`: tapping `Exit Full Space` returns cleanly to Shared Space (`Full Space` visible again)
   - `ai-coach`: opening `AI Coach`, tapping `Ask Acoustic Coach`, then `Apply Plan` produces `> 0 panels` in Treatment Coverage and activates the decision transcript
5. Scans `adb logcat` crash buffer and `FATAL EXCEPTION` lines for zero app crashes, then stops the emulator on exit.
6. Writes a plain-text report to `build/emu-check/emu-report.txt` and screenshots to `build/emu-check/shots/emu-*.png`.

### Usage & Configuration

```bash
# Prerequisites: debug APK built, pico-cli & adb on PATH (or set via env vars)
bash scripts/emu-check.sh
```

Optional environment variables:

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `PICO_CLI` | `pico-cli` | Path to `pico-cli` executable |
| `ADB` | `adb` | Path to `adb` executable |
| `EMU_SERIAL` | `emulator-5554` | Target emulator serial |
| `APK` | `app/build/outputs/apk/debug/app-debug.apk` | APK path to install and test |
| `OUT_DIR` | `build/emu-check` | Output directory for `emu-report.txt` and `shots/` |
| `ENV_SH` | *(unset)* | Optional shell script sourced for `JAVA_HOME` / `ANDROID_HOME` / `PATH` |
| `FREE_PATH` | `/c` (Git Bash) or repo root | Filesystem checked for `MIN_FREE_MB` |
| `MIN_FREE_MB` | `3000` | Minimum free disk (MB) before starting the emulator |
| `BOOT_WAIT_TRIES` | `24` | Number of 10-second boot polls (240 s default) |

Exit codes: `0` PASS, `1` app-level FAIL, `3` low disk space, `4` missing APK, `5` lock already held, `6` emulator failed to boot, `7` optional disk-guard stopped the emulator.
