# BRIEF-05: compile-readiness review and one download list

Do NOT run shell commands. Do not install or download anything. Use only official sources (developer.picoxr.com, developer.android.com, official Maven repository pages); never picospaceprogram.com.

Nothing in `acoustibench/` has ever been compiled. Review it as if you were the compiler.

1. Read every Kotlin and Gradle file in `acoustibench/` (all modules, including `:app`). Fix real compile errors: imports, package names, signatures that `:app` calls on `:core-state` / `:core-acoustics` / `:core-ai` that do not exist or differ, non-exhaustive `when`, missing opt-ins, wrong Compose APIs, version-catalog aliases, plugin declarations, JVM toolchain mismatches, manifest and resource references. Check the unit tests against the current sources too.
2. Make the three pure Kotlin modules buildable and testable without the Android Gradle plugin being resolved (for example, include `:app` only when a Gradle property or an Android SDK is present), so the core tests can run first. Document the exact commands.
3. Try to resolve the BOM / artifact coordinate ambiguity noted in `docs/sdk-notes.md` from official pages. If it cannot be resolved, say so.
4. Write `docs/downloads.md`: a single ordered table of everything that must be downloaded, in two stages (A: only what the core unit tests need; B: app and emulator). For each: name, exact version or coordinates, source URL, size if documented (otherwise "unknown"), and why it is needed.

Finish with the list of files changed, the errors fixed, and what remains unverified.
