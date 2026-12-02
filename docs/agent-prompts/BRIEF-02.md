# BRIEF-02: build the SDK-free core of AcoustiBench

Read `docs/design.md` and `docs/rules.md`. Create the project in `acoustibench/`. Do NOT run shell commands. Do not install or download anything.

Scope: only the pure Kotlin/JVM modules `:core-acoustics`, `:core-ai` and `:core-state`, with JUnit 5 tests, and a Gradle (Kotlin DSL) multi-module build that works with JDK 17 and needs no Android or PICO SDK. Do not create the `:app` module yet. Do not add a Gradle wrapper binary; say which Gradle version to use. Pin exact versions of the Kotlin plugin and test libraries, only from Maven Central or the Gradle Plugin Portal, and list every dependency in `acoustibench/README.md`.

Requirements:
- Acoustics: implement the documented physics honestly (cite the formula and its limits in code comments, for example Sabine/Eyring reverberation and first-order image-source reflections). Never present estimates as measurements. Validate inputs; deterministic results; tests with hand-computed expected values.
- AI coach: no network calls and no API keys in this round. Define the adapter interface, the typed plan, a strict validator (bounds, overlap, panel count, unknown actions rejected) and the deterministic Offline Demo Coach, with tests including malformed and hostile input.
- State: apply / reject / undo of plans, A/B comparison and preset JSON export/import with versioning, with tests.
- `.gitignore`, `LICENSE` (MIT, copyright line "AcoustiBench contributors"), README in English.

Finish with: files created, anything you could not verify, and what the next round needs.
