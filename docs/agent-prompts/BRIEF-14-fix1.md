# STANDING RULES FROM THE USER (they override any line below that says "do not run shell commands")
- You ARE allowed to run shell commands now (every permission is auto-approved). Do not stop to ask; keep working until the goal is met and verified.
- Scope: work only inside E:\Respaldo-D-2026-12-01\PICO and E:\toolchain. Never read or write drive D: (it is unreliable). No downloads, no package installs, never picospaceprogram.com. Do not delete anything except files you created or source files you are replacing.
- Build + ALL unit tests: run `bash E:/toolchain/verify-build.sh` (1-2 minutes; summary in E:\Respaldo-D-2026-12-01\PICO\verify-last.txt, full log verify-full.log). Run it after every meaningful change and fix until the first line says `RESULT: PASS`. Never leave the code non-compiling.
- Emulator smoke test: `bash E:/toolchain/emu-check.sh` (about 5 minutes; summary in PICO\emu-report.txt, screenshots PICO\shots\emu-*.png: open and look at them). Run it only after verify-build PASS, at most twice per session. Never start or stop the emulator by hand and never run gradle while it runs (drive C: fills while the emulator runs and a guard stops it if C: gets low; if the report says the guard stopped it, do not retry, just finish).
- Useful facts: SDK API dumps in PICO\docs\sdk-api (javap). Kotlin property for Entity visibility is `enabled`. Buttons are found by text with pico-cli (names: "Open 3D Stage", "Close 3D Stage", "Full Space", "Exit Full Space", "Play Audio", "Pause Audio").
- You may use subagents for read-only research. Finish with: what you changed per file, the real cause of each defect, results of verify-build/emu-check, and what you could not verify.

# BRIEF-14: remove the duplicate Control Deck in Full Space, unhide the dollhouse, verify Exit Full Space

Do NOT run shell commands; the lead compiles and runs the emulator for you. Do not download anything. Never use picospaceprogram.com. Work only on E: (never D:).

CRITICAL: do NOT spawn subagents (invoke_subagent) and never call `run_workflow`, scripts, python or any command-execution tool (previous runs were cancelled for that). Use ONLY file view / list / search / edit tools. Key files (all under E:\Respaldo-D-2026-12-01\PICO\acoustibench\app\src\main\kotlin\com\acoustibench\app\): Main.kt, spatial\PicoSpatialContainerBridge.kt, spatial\PicoSpatialSceneBridge.kt, spatial\SpatialSceneMath.kt, ui\AcoustiSpatialStageView.kt, ui\AcoustiControlDeckScreen.kt. SDK API: `E:\Respaldo-D-2026-12-01\PICO\docs\sdk-api\*.txt`; sample: `E:\toolchain\sample-spatial`.

## State (emulator test after BRIEF-13; screenshot E:\Respaldo-D-2026-12-01\PICO\shots\g1.png, look at it)
Full Space works but has three defects:
1. DUPLICATE DECK: the semantic tree shows TWO Control Decks in Full Space: the planar window `AcoustiFullSpaceDeck` AND an in-stage deck inside the `SpatialView` overlay (it has "Play Audio", "Env: Preset Shoebox", "Exit Full Space", "Close 3D Stage"). "Exit Full Space" therefore matches 2 nodes. Keep exactly ONE deck in Full Space: the planar `AcoustiFullSpaceDeck` window. Remove or disable the in-stage deck fallback when the Full Space deck window is open (keep the in-stage deck only if there is no planar deck, e.g. as a fallback if opening the window fails). A translucent grey "glass" rectangle is also visible behind the deck: find what draws it (probably the SpatialView/volume container background or a closing default window) and remove it in Full Space.
2. DOLLHOUSE HIDDEN: the 3D room model (the blue wireframe box with floor grid) sits to the right and BEHIND the deck, so only one corner is visible. Place the Full Space deck low/left/side and the dollhouse so the two do not overlap from the user's point of view: e.g. dollhouse centered about 1.8 m in front and ~1.3 m high (chest-to-eye), deck to the LEFT of it (or below it) with a clear gap. Check in the code where each is positioned (the deck window placement vs `computeFullSpaceStagePlacement` lateralOffsetMeters/front/floor clearances) and make them consistent; use SDK placement APIs for the window container only if they exist in docs/sdk-api, otherwise move the model to the other side/further back so it stays visible beyond the deck. The model must be fully inside the field of view.
3. EXIT FULL SPACE untested: verify by reading code that pressing "Exit Full Space" closes the Full Space deck and the stage, reopens the default planar Control Deck window (visible) and keeps the app alive (no leftover containers, bridges not released). Fix any bug found.

Rules: every SDK symbol must exist in docs/sdk-api or the sample; the Entity enabled property is `enabled` (not isEnabled/setEnabled). Do not touch `:core-*`. Keep all unit tests passing (update `SpatialSceneMathTest` if you change `computeFullSpaceStagePlacement`). Keep volume mode and planar mode working as they are.

Finish within 25 minutes with: what you changed per file, the real cause of each defect, and what you could not verify.

## ITERATION 2: fix what the automatic verification found
Latest result of the lead's checks (build/tests: verify-last.txt; emulator: emu-report.txt, screenshots in PICO/shots/emu-*.png, look at them):
```
emu-check 02-13:06 C free at start: 11791 MB
STEP boot: PASS (C free 11789 MB)
STEP launch: PASS - app alive, controls: 31
STEP planar-deck: PASS - Open 3D Stage button present
STEP planar-deck: FAIL - Control Deck controls not found
STEP open-3d-stage: PASS - volume open (Close 3D Stage present), SpatialView nodes: 1
STEP audio: PASS - Pause Audio present, audio log lines: 10
STEP full-space: PASS - Full Space entered, exactly one Exit Full Space control
STEP exit-full-space: PASS - back to shared space, Full Space button available again
crash buffer lines mentioning app: 0 ; FATAL lines: 0
--- app-level warnings/errors from our code (max 15):
12-02 13:07:42.553   893  1043 W ActivityTaskManager: startActivity, ComponentInfo{com.acoustibench.app/com.acoustibench.app.platform.LaunchActivity} intent Intent { flg=0x10000000 xflg=0x5 cmp=com.acoustibench.app/.platform.LaunchActivity 
12-02 13:07:42.565   893  1043 W TransitionController: abortTransactionIfNeeded, Task{df33076 #11 type=standard A=10090:com.acoustibench.app}, com.android.server.wm.TransitionController.requestStartTransition:842 com.android.server.wm.Activ
12-02 13:07:42.566   893  1043 W ContainerManager: handleOpenRequestResult callback null, lunch intent Intent { flg=0x10000000 xflg=0x5 cmp=com.acoustibench.app/.platform.LaunchActivity }
12-02 13:07:42.643   893  2225 W ActivityManager: attachApplicationLocked appInfo (false) AppSpatialConfig{mPackageName='com.acoustibench.app', mLaunchStyle='null', mEnable2dSpatial=true, mEnable2DMipmap=false, mHasAppLevelConfig=false, mEn
12-02 13:07:42.650  3630  3640 W ActivityThread: bindApplication AppSpatialConfig{mPackageName='com.acoustibench.app', mLaunchStyle='null', mEnable2dSpatial=true, mEnable2DMipmap=false, mHasAppLevelConfig=false, mEnableTapCompat=false, mSki
12-02 13:07:44.506   893  3159 W ContainerManager: registerSpatialAppPid 3630, com.acoustibench.app
12-02 13:07:44.594   893  1042 W ActivityTaskManager: adjustLaunchActivityItem containerId 3, spaceState 0, ActivityRecord{103418779 u0 com.acoustibench.app/.platform.LaunchActivity t11}
12-02 13:07:44.604   893   976 W SurfaceControl: setInputWindowInfo: sc: Surface(name=4525b38 ActivityRecordInputSink com.acoustibench.app/.platform.LaunchActivity)/@0x5f1c756, inputWindowHandle: 4525b38 ActivityRecordInputSink com.acoustib
12-02 13:07:44.640  3630  3630 W Activity: onCreate com.acoustibench.app.platform.LaunchActivity@bf23537
12-02 13:07:44.668  3630  3630 W Activity: onResume com.acoustibench.app.platform.LaunchActivity@bf23537
12-02 13:07:45.102   893  1042 W WindowManager: resetDrawState Window{bc764e1 u0 com.acoustibench.app/com.acoustibench.app.platform.LaunchActivity}, to DRAW_PENDING com.android.server.wm.WindowStateAnimator.createSurfaceLocked:318 com.andro
12-02 13:07:45.103   893  1042 W ContainerManager: updateFocusedWindow, oldFocus: null, newFocus: Window{bc764e1 u0 com.acoustibench.app/com.acoustibench.app.platform.LaunchActivity}
12-02 13:07:45.104   893   976 W SurfaceControl: setInputWindowInfo: sc: Surface(name=com.acoustibench.app/com.acoustibench.app.platform.LaunchActivity)/@0x227f08c, inputWindowHandle: bc764e1 com.acoustibench.app/com.acoustibench.app.platfo
12-02 13:07:45.203   893  2225 W WindowManager: finishDrawingLocked Window{bc764e1 u0 com.acoustibench.app/com.acoustibench.app.platform.LaunchActivity}, mDrawState=DRAW_PENDING
12-02 13:07:45.204   893   976 W ContainerManager: updateLocalTransitionInfo container 3, [com.acoustibench.app/.platform.LaunchActivity], startUptimeNs 54889750164
C free at end: 8160 MB
RESULT: FAIL (1 failing checks)
```
Fix the real causes, re-run E:/toolchain/verify-build.sh yourself until PASS, then finish.
