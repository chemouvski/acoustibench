# BRIEF-03: make the core compile and pass on the first run

The code in `acoustibench/` has never been compiled: running it needs libraries that are not downloaded yet. Do NOT run shell commands. Do not install or download anything.

1. Review every Kotlin and Gradle file as a strict compiler would for Kotlin 2.0.21, JDK 17, Gradle 8.10.2, JUnit 5 and kotlinx.serialization: imports, visibility, nullability, exhaustive `when`, serialization annotations and plugin setup, test source layout, JUnit platform launcher configuration. Fix what you find.
2. Recompute by hand every expected number in the tests (reverberation, image sources, scores) and show the arithmetic in a comment where it is not obvious. Fix code or test, whichever is wrong, and say which.
3. Check the Gradle Plugin Portal and Maven Central pages to confirm every pinned version exists. Write `acoustibench/DEPENDENCIES.md` listing each artifact that a first build downloads directly, with its repository and approximate size (mark unknown sizes as unknown).

Finish with a short list of what you fixed and what is still unverified.
