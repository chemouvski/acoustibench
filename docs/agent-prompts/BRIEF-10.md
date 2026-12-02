# BRIEF-10 (phase 2): real 3D scene, spatial audio and gestures on PICO Spatial SDK 6.2.8

Do NOT run shell commands; the lead runs every build and test for you. Do not download anything. Never use picospaceprogram.com.

IMPORTANT: this folder is a working copy on drive E:. Drive D: is failing: never read or write anything on D:.

## State
Phase 1 (BRIEF-09) is done and COMPILES: `:app` runs on SDK 6.2.8 with `Main.kt` (`mainApp` -> `DefaultWindowContainer { PicoTheme { ... } }`), `SpatialApplication`, `LaunchActivity`, planar manifest. The SDK-facing bridges in `app/src/main/kotlin/com/acoustibench/app/spatial/` are still `Stub*`: `SpatialSceneBridge`, `SpatialAudioBridge`, `SpatialContainerBridge`, `SpatialInputBridge`, `SpatialEnvironmentBridge` (plus `SpatialBridges.kt`). The 2D `RoomFloorplanCanvas` and the Control Deck work. Core modules (`:core-acoustics`, `:core-ai`, `:core-state`) must stay untouched and their 46 tests green.

## Ground truth (read before writing code; everything on E:)
- `E:\toolchain\sample-spatial\` compiles; study `HomeVolume.kt` and the manifest meta-data (volumetric container keys).
- `docs/sdk-api/*.txt` = real public API (`javap -public`), start with `_INDEX.txt`. Relevant: `core.container` (`WindowContainer`, `Stage`, `SpatialView`), `core.ecs` (`Entity`, components, `MeshResource`, materials), audio (`SpatialAudioTrackExtension`, `ObjectAudioComponent`, `AudioResource`), input/gesture classes. Kotlin top-level functions appear as static methods of `*Kt` classes with the receiver as first parameter.
- `docs/design.md` and `docs/judging-gaps.md` section 2.1 say what the design promises.

## Task
Replace each stub with a real implementation, one bridge at a time, keeping the interface and the stub as the fallback used by unit tests:
1. Scene bridge: build the room as 3D entities in a `SpatialView` (room shell, listener, sources, baffles, ghost baffles for the pending coach plan, reflection ray segments from `AcousticAnalysisResult.reflectionPaths`), synced from `SpatialSceneSyncSnapshot`. Keep the 2D floorplan available as fallback.
2. Audio bridge: spatial playback of the three `AudioLoopTrack`s as object audio on the source entities, solo source, per-source attenuation from `syncAcoustics`. If the SDK audio API cannot do something, fall back to Android audio and say so in `implementationNote`.
3. Container bridge: volumetric window container with SHARED_SPACE <-> FULL_SPACE transition as the SDK documents it (see the sample).
4. Input bridge: 3D tap / drag / scale gestures to select and move baffles and sources, mapped to the existing app actions.
5. Environment bridge only if the SDK exposes what it needs; otherwise leave the stub and list it.
Hard rules: every SDK class or function you call must appear in `docs/sdk-api` or in the sample project; never invent API names. If one is missing, leave a clearly named stub and list it. Keep `-PincludeApp` gating, JVM 17 core modules, and keep/extend `:app` unit tests so they stay meaningful (stubs still test the logic; real bridges are isolated behind the interfaces so tests do not need the device).
Update `docs/` briefly (what is real vs stub).

Finish within 30 minutes with: files changed, every SDK symbol used (with the `docs/sdk-api` file that proves it), what is still stubbed, what you could not verify (it will be tested on the emulator by the lead).
