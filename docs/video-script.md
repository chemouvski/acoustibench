# AcoustiBench: demo video script (as produced)

The demo video is **2:42** (limit: 3:00). Every app shot is **real footage recorded on the official PICO OS 6 emulator** with `pico-cli capture record`, while the buttons were pressed by `pico-cli interact` (the same mechanism as `scripts/emu-check.sh`). The cards for the agent workflow show real output of that loop. The narration is a **local synthetic voice** (Windows text-to-speech, Microsoft Zira), generated from the text below. The video is attached to the `v0.1.0` GitHub release as `AcoustiBench_demo.mp4` and is uploaded to YouTube for the Devpost submission.

| Time | Segment | On screen |
| :-- | :-- | :-- |
| 0:00 | Title | Card |
| 0:07 | Control Deck | Real footage: RT60, clarity, flutter-echo risk for the bedroom studio |
| 0:22 | Room presets | Real footage: concrete loft (5.87 s at 1 kHz), back to the bedroom |
| 0:29 | Volumetric 3D stage | Real footage: room shell, sources, listener, red untreated rays, floor heat-map |
| 0:40 | Spatial audio | Real footage: Play Audio in the 3D stage |
| 0:47 | AI Coach | Real footage: staged ghost preview, RT60 1.94 s to 0.70 s |
| 1:03 | Apply Plan | Real footage: 4 panels, KPI deltas |
| 1:12 | How the coach decided | Real footage: transcript card (prompt, validator, plan) |
| 1:23 | Before / After | Real footage: baseline toggle |
| 1:27 | Treated room in 3D | Real footage: green panels, green rays |
| 1:32 | Full Space | Real footage: Stage over passthrough, deck window, 3D model beside it |
| 1:42 | Built with AI agents | Card: brief, agent, Gradle + 74 tests, emulator via pico-cli, report back |
| 2:03 | The loop, for real | Card: real `emu-check.sh` output, PICO CLI calls, defects the loop caught |
| 2:19 | Frontier-model path | Card: live coach, strict JSON, validator, repair retry, offline fallback |
| 2:34 | End | Card: repository, license, APK, `#PICOSpaceProgram` |

## Narration

1. Acousti-Bench: a room acoustics lab in mixed reality, with an AI coach.
2. The Acousti-Bench control deck, on the Pico emulator. Pick a room, and it estimates reverberation time, clarity and flutter echo risk. This bedroom studio rings for almost two seconds.
3. Switch to a bare concrete loft: more than five seconds of reverb. Back to the bedroom.
4. Open the 3D stage: a volumetric window with the sources, the listener, and every first reflection as a ray. Red means untreated.
5. Play audio, and three synthesised loops play from the source positions through Pico object audio.
6. Now ask the AI coach. A physical validator checks every panel it proposes. The offline coach stages four ghost panels, and previews reverb time falling from 1.94 seconds to 0.7.
7. Apply the plan: four panels, reverb time down by 1.2 seconds, clearer speech, less flutter echo.
8. The deck shows how the coach decided: the prompt, the validator verdict and the final plan, so the result is explained, not just trusted.
9. Toggle before and after to compare.
10. In 3D, the reflections that hit a panel turn green.
11. In Full Space the room opens around you over passthrough, with the deck as its own window and the model beside it. Exit returns to shared space.
12. Acousti-Bench was built with AI coding agents. Claude Code directed the work through written briefs, and Antigravity's Gemini-based agents implemented each one. After every change a loop compiles, runs 74 unit tests, boots the Pico emulator, and drives the real app through the Pico CLI.
13. Failures and screenshots go back to the agent as the next brief. The loop caught defects unit tests cannot see, like a duplicated deck in Full Space. The 17 briefs are in the repository as the prompt log.
14. At runtime the coach can call a live frontier model, Gemini or any OpenAI-compatible endpoint, with validation and a repair retry. That path is unit tested; this demo uses the offline coach.
15. Acousti-Bench is open source under the MIT license, with the code and APK on GitHub. Thanks for watching.

## Honest notes about the footage

- The Full Space segment shows the deck window and the 3D model over the emulator's synthetic room (there is no real passthrough in the emulator).
- The live coach is **not** shown running: it needs an API key and is covered by unit tests with a mock transport.
- 3D tap/drag/scale gestures are not shown because they were not verified end to end (see the README limitations).

## How the video was made

1. `scripts/emu-check.sh`-style helpers start the emulator and install `app-debug.apk`.
2. A scripted run presses the real buttons through `pico-cli interact act ... --text "<label>"` while `pico-cli capture record start` records the screen (three takes: full flow, AI coach plus transcript, Full Space round trip).
3. The footage is cropped and captioned with ffmpeg and Pillow, narration is synthesised locally, and loudness is normalised (EBU R128, -16 LUFS).
