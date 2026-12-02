# BRIEF-12: fix Full Space rendering and low-contrast UI (tested on the PICO emulator)

Do NOT run shell commands; the lead compiles and runs the emulator for you. Do not download anything. Never use picospaceprogram.com. Work only on E: (never D:).

CRITICAL: do NOT spawn subagents (invoke_subagent) and never call `run_workflow`, scripts, python or any command-execution tool (a previous run was cancelled for that). Use ONLY file view / list / search / edit tools. Key files (all under E:Respaldo-D-2026-12-01PICOcoustibenchppsrcmainkotlinmcoustibenchpp): Main.kt, spatialPicoSpatialContainerBridge.kt, spatialPicoSpatialSceneBridge.kt, spatialSpatialBridges.kt, uiAcoustiSpatialStageView.kt, uiAcoustiControlDeckScreen.kt, uiAcoustiTheme.kt, ui*Section.kt.

Phase 2 compiles, installs and runs on the PICO emulator (OS 6.2.1). Verified OK: planar Control Deck, "Open 3D Stage" creates the `AcoustiRoomVolume` container with a `SpatialView` showing room, listener, sources and rays; audio plays via native `ObjectAudioComponent`.

## Bug 1 (most important): Full Space renders nothing
Pressing "Enter Full Space" makes the SDK change to `FULL_SPACE` and create a container `AcoustiFullSpaceStage` (type=stage, visible=true, focus=true), and destroys `AcoustiRoomVolume`. But the screen shows only the emulator's real room: no Control Deck, no 3D scene, no rays. The control "Exit Full Space" does appear in the semantic tree, so Compose exists but nothing is visible/placed. Investigate `PicoSpatialContainerBridge`, `AcoustiSpatialStageView.kt`, `Main.kt`, `PicoSpatialSceneBridge` and compare with how `E:\toolchain\sample-spatial` and `docs/sdk-api` (`Stage`, `StageStyle`, `SpatialView`, container APIs) set up a full-space stage and its content. Likely causes to check: the `SpatialView`/scene content is attached only to the volume and not re-attached to the stage; entities have size/position that are 0, outside the user's view, or at a wrong origin; the stage content has no root/anchor; the Control Deck is not shown as a panel in the stage. Goal: in Full Space the user sees the room scene life-size or comfortably scaled in front of them with rays/sources/listener, plus the Control Deck panel reachable, and can "Exit Full Space" back.

## Bug 2: contrast
In the planar Control Deck the preset chips (Bedroom Desk Studio, Podcast Booth, Concrete Loft, Living Room Cinema), tab chips (Room & Panels, AI Coach, Audio & Presets), wall chips (WEST..SOUTH), Undo/Redo and surface option chips have nearly invisible text (dark text on a dark chip). Fix the colours in the theme/chips (`AcoustiTheme.kt`, `AcoustiControlDeckScreen.kt`, the section files) so unselected chips use a readable light text on a slightly lighter dark chip and the selected chip is clearly highlighted (accent colour with dark text or vice versa), WCAG-ish contrast >= 4.5:1.

Rules: every SDK symbol must exist in `docs/sdk-api` or the sample; the property for Entity enabled is `enabled` (not isEnabled/setEnabled); setters on materials are Java-style methods already used in the code. Do not touch `:core-*`. Keep all unit tests passing (4 app test classes + core). Do not remove the working planar + volume behaviour.

Finish within 25 minutes with: what you changed per file, your diagnosis of Bug 1 (which was the real cause), and what you could not verify.
