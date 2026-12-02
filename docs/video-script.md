# AcoustiBench — Demo Video Script & 30-Second Social Clip

> **Contest Limits ([Devpost Rules](https://pico-space-program.devpost.com/rules)):**
> - **Main Demo Runtime:** **2:45** (strictly under the **3:00** limit with a 15-second margin).
> - **Capture Rule:** Every app shot must be **real screen capture** from the official **PICO OS 6 Emulator** (no standalone AI-generated footage standing in for the app).
> - **Bonus Category Proof:** Must explicitly show **AI Coach** tool-calling/validation inside the app *and* the **Agentic Workflow** (`@picoxr/pico-cli` + AI coding agents + automated verification).
> - **Status:** The app, tests, and emulator flows below all run today. Recording narration, capturing final video/audio, uploading to YouTube, and publishing are **human actions still required** (see checklist at bottom).

---

## 1. Main Demo Video Shot List (Total: 2:45)

| Time | Segment | On-Screen Visual (Real Capture) | Voiceover Narration |
| :--- | :--- | :--- | :--- |
| **0:00 – 0:18** *(18 s)* | **1. Hook & Problem** | **PICO Emulator (Shared Space):** `AcoustiBench Control Deck` open on `Bedroom Desk Studio` (`Eyring 1 kHz: 1.94 s`, `Flutter Risk: WEST/EAST (HIGH)`), plus `Open 3D Stage` showing the Volumetric `AcoustiRoomVolume` with rose/red untreated reflection rays and warm floor heatmap. | *"Treating a bedroom studio or podcast booth usually means guessing where to stick foam on a flat floor plan. Meet AcoustiBench—a mixed-reality room-acoustics lab for PICO OS 6 built with Kotlin and the PICO Spatial SDK. Here, rose-red early reflection rays bounce off untreated walls and estimated 1 kHz Eyring RT60 sits at 1.94 seconds."* |
| **0:18 – 0:45** *(27 s)* | **2. Interactive Room, 3D Stage & Audio** | **PICO Emulator (Shared Space):** Tap **Concrete Loft** then back to **Bedroom Desk Studio**; show the 2D floorplan and 3D `SpatialView` (amber source spheres, cyan listener marker, floor energy heatmap) updating together. Tap **Play Audio** on the 3D Stage HUD (toggles to **Pause Audio**), and briefly show **Audio & Presets** track chips (**Dry Voice**, **Acoustic Guitar**, **Ambient Synth**) and per-source occlusion dB readouts. | *"Switch presets or wall materials and our pure-Kotlin acoustics engine recomputes Sabine, Norris-Eyring, and Fitzroy RT60, diffuse clarity, and 1st- and 2nd-order image-source reflections in real time—plus Maekawa edge diffraction for freestanding baffles and procedural 48 kHz spatial audio loops."* |
| **0:45 – 1:35** *(50 s)* | **3. AI Acoustic Coach & Before/After** | **PICO Emulator (Shared Space):** Open the **AI Coach** tab. Briefly highlight **Live API Setup** (Gemini / OpenAI-compatible, memory-only key) and **Offline Demo Coach (no API key)**, then tap **Ask Acoustic Coach** *(note: record with a live key if desired—key hidden—or honestly show Offline Demo Coach)*. Inspect **Staged Ghost Preview** (`1.94 s -> 0.70 s`, `Panels: 0 -> 4`) and ghost panels on the floorplan/3D view. Tap **Apply Plan**, expand **How the Coach Decided** (**Show Steps**), and toggle **View: After (Tap for Before)** <-> **View: Before (Tap for After)**. | *"Next, open the AI Acoustic Coach. Whether calling a Frontier model like Gemini or running zero-key Offline Demo Coach, the model returns strict JSON spatial actions—never free-form edits—checked by CoachPlanValidator with automatic repair retries. Ghost panels preview the drop from 1.94 to 0.70 seconds before Apply Plan commits them, How the Coach Decided explains every check, and Before/After proves the delta."* |
| **1:35 – 2:00** *(25 s)* | **4. Full Space Mixed-Reality View** | **PICO Emulator (Full Space):** Tap **Full Space** on the Control Deck. Show `StageStyle.Mixed` placing the 3D room inside the mixed-reality room with a single planar Control Deck beside it. Orbit camera slightly to show green treated rays and baffles, then tap **Exit Full Space** cleanly back to Shared Space. | *"Tapping Full Space transitions into mixed reality over passthrough so you can inspect treated green reflection paths at room scale alongside a single Control Deck, then exit cleanly back to Shared Space."* |
| **2:00 – 2:32** *(32 s)* | **5. Agentic Workflow Proof** | **Editor + Terminal Capture:** Quick split/cuts showing `docs/agent-prompts/` written briefs, `scripts/verify-build.sh` compiling and passing all 74 JUnit 5 tests, and `scripts/emu-check.sh` driving the PICO Emulator via `pico-cli interact` and `pico-cli capture screenshot` to `RESULT: PASS`. | *"AcoustiBench was built using an agentic workflow powered by the PICO CLI and AI coding agents. From scoped written briefs, agents edited Kotlin modules while an automated Gradle, JUnit, and pico-cli emulator loop fed real compile errors, test failures, and spatial screenshots back until every check passed."* |
| **2:32 – 2:45** *(13 s)* | **6. Closing & Judge Testability** | **PICO Emulator + Title Card:** Treated 3D stage beside clean closing card: *"AcoustiBench • MIT Open Source • APK & Source on GitHub • Zero-Key Offline Demo Coach Included"*. | *"Install the APK on the PICO Emulator today and test every feature out of the box with no API key required. Thanks for watching."* |

---

## 2. 30-Second Social-Clip Variant (`#PICOSpaceProgram`)

Target channels: X, LinkedIn, Instagram, TikTok, or YouTube Shorts (30 seconds exact, vertical/16:9 crop of real emulator capture).

| Time | Visual (Real PICO Emulator Capture) | Audio & Captions |
| :--- | :--- | :--- |
| **0:00 – 0:07** *(7 s)* | Untreated **Bedroom Desk Studio** with 3D Stage open (`Open 3D Stage`). Red/rose 1st-order reflection rays bounce off bare walls; `Eyring 1 kHz: 1.94 s`, `Flutter Risk: HIGH`. Tap **Play Audio**. | *Audio:* Untreated dry voice loop. *Caption:* **"Before: 1.94 s RT60 & untreated red reflection rays."** |
| **0:07 – 0:15** *(8 s)* | Tap **AI Coach** -> **Ask Acoustic Coach** -> **Staged Ghost Preview** flashes ghost panels -> tap **Apply Plan**. | *Caption:* **"AI Coach places 4 validated acoustic panels."** |
| **0:15 – 0:24** *(9 s)* | Green panels drop onto the walls, reflection rays turn from **red to green**, KPI flips to `0.70 s (-1.23s)`. Quick toggle **View: After / Before** to flash red vs. green rays. | *Audio:* Audible shift after treatment / occlusion change *(capture real emulator host audio loopback)*. *Caption:* **"Red rays -> Green. 1.94 s -> 0.70 s."** |
| **0:24 – 0:30** *(6 s)* | Quick **Full Space** shot over mixed-reality room + end card: **`AcoustiBench` • Built for `#PICOSpaceProgram` • Open Source (MIT)**. | *Voice/Caption:* **"AcoustiBench — Mixed-reality room acoustics for PICO OS 6. #PICOSpaceProgram"** |

> **Honest Capture Note:** Record real emulator audio output via host loopback if available on your machine; if emulator audio is silent on your setup, state that honestly in the post caption rather than faking audio.

---

## 3. Human Actions Still Required

- [ ] **Capture real PICO Emulator video** (1920×1080 or 1600×900) walking through shots 1–4 and the 30-second social clip (plus terminal/editor capture for shot 5).
- [ ] **Verify no secrets on screen** (never display a real Gemini/OpenAI API key or `local.properties` contents if demonstrating Live Frontier Coach).
- [ ] **Record human voiceover narration** and edit final main video (**< 3:00**, target 2:45) and **30s social cut**.
- [ ] **Upload main video to YouTube** (public or unlisted) and confirm playback + duration.
- [ ] **Publish optional social post** tagging PICO with `#PICOSpaceProgram` if entering *Most Viral on Social*.
- [ ] **Create GitHub repo + Release APK** and **fill/submit Devpost** using `docs/devpost-draft.md`.
