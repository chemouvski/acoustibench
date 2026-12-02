# BRIEF-11: fix the 74 compile errors left by phase 2 (BRIEF-10)

Do NOT run shell commands; the lead compiles for you. Do not download anything. Never use picospaceprogram.com. Work only on E: (never D:).

`:app` does not compile. The full list is in `E:\Respaldo-D-2026-12-01\PICO\errors-10.txt` (file:line:col + message; full gradle log in `build-10.out`). Fix ALL of them in `acoustibench/app/src/main/kotlin/com/acoustibench/app/`:
- `PicoSpatialSceneBridge.kt` (most errors): `isEnabled`, `name`, `baseColor`, `opacity`, `cullingMode`, `depthWrite`, `roughness`, `metallic`, `emissiveColor` do not resolve on the SDK types you used, and `CollisionComponent()` has an internal constructor. Go back to `docs/sdk-api/*.txt` (`javap -public`: a property only exists in Kotlin if a `getX()`/`setX()` pair is there; otherwise use the real method, a builder, a different class or a factory) and to `E:\toolchain\sample-spatial` for how the sample creates entities/materials. Check the exact types of the objects each error is on.
- `PicoSpatialAudioBridge.kt`: `rt60MidSec`, `isValid` do not exist on our core types: look at `core-acoustics` (`AcousticAnalysisResult` and friends) and use the real names, WITHOUT changing the core modules.
- `PicoSpatialEnvironmentBridge.kt`: `MeshTrackingManager.INSTANCE` does not resolve: check how the class is exposed (Kotlin object / companion / top-level) in `com.pico.spatial.sense__sense__6.2.8.txt`.
- `AcoustiSpatialStageView.kt`, `SpatialSceneMath.kt`: `treatedReflectionRatio`, `rt60MidSec`, `firstReflectionDelaySec`, `energyContribution` also come from wrong names on core types.
Rules: do not invent SDK names; every symbol must appear in `docs/sdk-api` or the sample. If an SDK feature cannot be reached, degrade it (keep the stub path, note it in `implementationNote`) instead of guessing. Do not touch `:core-*`. Keep the 3 new `:app` test files consistent. Errors in later compile stages (tests) may appear after these are fixed: that is expected, the lead will send them next.

Finish within 25 minutes with: what you changed per file and which SDK symbols you replaced with what (cite the docs file).
