# BRIEF-06: judge readiness of AcoustiBench, without any new download

Do NOT run shell commands. Do not install or download anything. Use only official sources; never picospaceprogram.com. Another agent may be working elsewhere on this machine: touch only files inside this folder.

1. Read `docs/rules.md` and `docs/design.md`, then write `docs/judging-gaps.md`: every judging criterion and mandatory requirement, what the current code actually delivers (not what the design promises), the gap, and the work needed, ordered by prize impact. Mark everything that depends on the PICO Spatial SDK, an emulator or a physical device.
2. Implement the highest-impact gaps that live purely in `:core-acoustics`, `:core-ai` and `:core-state` (plain Kotlin, no new dependencies), with JUnit tests. Do not touch the stubbed spatial bridges and do not invent SDK APIs.
3. Check the acoustics formulas against standard references (name them) and fix real errors, with tests that use hand-checkable numbers.
4. Draft `docs/devpost-draft.md` and `docs/video-script.md`. Claim only what works today; clearly list what is planned.

You cannot compile: re-check every signature and import carefully. Finish with files changed, errors found, and open risks.
