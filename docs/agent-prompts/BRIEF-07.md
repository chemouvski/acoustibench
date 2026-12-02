# BRIEF-07: compile-readiness review of the last core changes

Do NOT run shell commands. Do not install or download anything. Never use picospaceprogram.com.

IMPORTANT: this folder is a working copy on drive E:. Drive D: is failing: never read or write anything on D:.

The pure Kotlin modules in `acoustibench/` (`core-acoustics`, `core-ai`, `core-state`) compiled and passed 35/35 tests before the last pass (`BRIEF-06.md`, report in `agy-06b.out`). That pass added code and tests that have never been compiled successfully.

1. Review every file it changed as if you were the Kotlin 2.0.21 compiler and the JUnit 5 runner: imports, signatures, exhaustive `when` over sealed types (new `CoachAction` cases in `core-state` and `app`), serialization annotations, and each assertion's arithmetic.
2. Fix only real errors, with the smallest change.
3. Finish well within 20 minutes with: errors found, files changed, and what remains uncertain.
