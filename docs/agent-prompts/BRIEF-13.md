# BRIEF-13: frame the Full Space scene properly and remove the ghost deck

Do NOT run shell commands; the lead compiles and runs the emulator for you. Do not download anything. Never use picospaceprogram.com. Work only on E: (never D:).

CRITICAL: do NOT spawn subagents (invoke_subagent) and never call `run_workflow`, scripts, python or any command-execution tool (previous runs were cancelled for that). Use ONLY file view / list / search / edit tools. Key files (all under E:\Respaldo-D-2026-12-01\PICO\acoustibench\app\src\main\kotlin\com\acoustibench\app\): Main.kt, spatial\PicoSpatialContainerBridge.kt, spatial\PicoSpatialSceneBridge.kt, spatial\SpatialSceneMath.kt, ui\AcoustiSpatialStageView.kt, ui\AcoustiControlDeckScreen.kt. SDK API: `E:\Respaldo-D-2026-12-01\PICO\docs\sdk-api\*.txt`; sample: `E:\toolchain\sample-spatial`.

## State (tested on the PICO emulator after BRIEF-12)
Full Space no longer renders empty: pressing "Full Space" now shows a new planar container `AcoustiFullSpaceDeck` (with an "Exit Full Space" button) and the 3D room shell (blue floor grid, wireframe walls) in the stage. Two defects remain, seen in a screenshot of the emulator view:
1. FRAMING: the 3D room is far too big and too close to the camera: its wireframe edges run to the edges of the field of view and the floor grid fills the lower half of the view. `computeFullSpaceStagePlacement` (SpatialSceneMath.kt) is supposed to scale the room to ~2.4 m wide / 1.7 m high and place it ~1.25 m in front and above the floor, but the result on screen is much larger. Check: whether the placement/scale is applied to the right entity (root vs children), whether `TransformComponent` scale/position are in the units the Stage uses (meters vs the dp/length conversion used in `AcoustiSpatialStageView` and the volume's 2625x2125x2625 size), whether the room mesh sizes already include a scale so the factor is applied twice or not at all, and whether the stage origin is at the user's feet or head. Goal: in Full Space the user sees a table-top-sized "dollhouse" of the room (about 1.5 to 2 m wide) floating about 1.3 m in front at roughly chest-to-eye height, fully inside the field of view, with sources, listener, baffles and rays visible, and the Control Deck panel beside or below it not overlapping the model.
2. GHOST DECK: behind the new Full Space deck, a faded copy of the old planar Control Deck (the `DefaultWindowContainer` window) is still visible (translucent, offset). Hide/close or minimize the default window while in Full Space and restore it when exiting (use the SDK navigator/window-container APIs that exist in docs/sdk-api), so only one deck is visible.

## Also verify by reading code (cannot be tested by the lead without more work)
- "Exit Full Space" returns to the shared space with the Control Deck and no leftover containers (sequence in `PicoSpatialContainerBridge`). Fix any bug you can see by reading it.

Rules: every SDK symbol must exist in docs/sdk-api or the sample; the Entity enabled property is `enabled` (not isEnabled/setEnabled). Do not touch `:core-*`. Keep all unit tests passing (update `SpatialSceneMathTest` if you change `computeFullSpaceStagePlacement`). Keep volume mode and planar mode working as they are.

Finish within 25 minutes with: what you changed per file, your diagnosis of the framing problem (the real cause), and what you could not verify.
