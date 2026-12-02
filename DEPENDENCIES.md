# AcoustiBench Core — First-Build Dependencies

This document lists every Gradle plugin, implicit Kotlin toolchain artifact, and library dependency that a fresh build of `acoustibench/` downloads directly from the **Gradle Plugin Portal** or **Maven Central**, based on the pinned versions in [`gradle/libs.versions.toml`](gradle/libs.versions.toml), [`settings.gradle.kts`](settings.gradle.kts), [`build.gradle.kts`](build.gradle.kts), and the three subproject build scripts.

> **Note:** No Gradle wrapper binary is committed in this stage. Install **Gradle 8.10.2** and **JDK 17** locally before running `gradle test`. Note also that Kotlin `2.0.21`'s officially documented Gradle compatibility range is `6.8.3`–`8.8`, so running it on Gradle `8.10.2` for these pure Kotlin/JVM modules has not yet been executed locally.

---

## 1. Gradle Plugins (Declared in `[plugins]`)

Resolved from **Gradle Plugin Portal** (`gradlePluginPortal()`, with fallback to `mavenCentral()`) via `pluginManagement` in `settings.gradle.kts`.

| Plugin / Marker Artifact | Version | Modules | Repository & Verification URL | Approximate Size |
| :--- | :--- | :--- | :--- | :--- |
| `org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin` | `2.0.21` | All subprojects (`:core-acoustics`, `:core-ai`, `:core-state`) | Gradle Plugin Portal ([plugin page](https://plugins.gradle.org/plugin/org.jetbrains.kotlin.jvm/2.0.21)) | Marker POM: `unknown` (resolves `org.jetbrains.kotlin:kotlin-gradle-plugin:2.0.21`, ~14.3 MB JAR) |
| `org.jetbrains.kotlin.plugin.serialization:org.jetbrains.kotlin.plugin.serialization.gradle.plugin` | `2.0.21` | `:core-state` | Gradle Plugin Portal ([plugin page](https://plugins.gradle.org/plugin/org.jetbrains.kotlin.plugin.serialization/2.0.21)) | Marker POM: `unknown` (resolves `org.jetbrains.kotlin:kotlin-serialization:2.0.21`, JAR size `unknown`) |

---

## 2. Implicit Kotlin Runtime & Compiler Artifacts

Added automatically by the `org.jetbrains.kotlin.jvm` and `org.jetbrains.kotlin.plugin.serialization` (`2.0.21`) plugins during the first build and resolved from **Maven Central** (`mavenCentral()`).

| Group & Artifact | Version | Role / Scope | Repository & URL | Approximate Size |
| :--- | :--- | :--- | :--- | :--- |
| `org.jetbrains.kotlin:kotlin-stdlib` | `2.0.21` | Kotlin standard library (`api` / `implementation` across all subprojects) | Maven Central (`https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.0.21/`) | ~1.7 MB JAR |
| `org.jetbrains.kotlin:kotlin-compiler-embeddable` | `2.0.21` | Kotlin compiler daemon (`compileKotlin` / `compileTestKotlin`) | Maven Central (`https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-compiler-embeddable/2.0.21/`) | ~55.6–55.8 MB JAR |
| `org.jetbrains.kotlin:kotlin-serialization-compiler-plugin-embeddable` | `2.0.21` | Kotlin serialization compiler plugin (`:core-state`) | Maven Central (`https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-serialization-compiler-plugin-embeddable/2.0.21/`) | ~698 KB JAR |

---

## 3. Direct Library Dependencies (Declared in `[libraries]`)

Resolved centrally from **Maven Central** (`https://repo1.maven.org/maven2/`) with `RepositoriesMode.FAIL_ON_PROJECT_REPOS` enforced in `settings.gradle.kts`.

| Group & Artifact | Version | Configuration & Modules | Repository & URL | Approximate Size |
| :--- | :--- | :--- | :--- | :--- |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` (JVM variant `kotlinx-serialization-json-jvm`) | `1.7.3` | `implementation` in `:core-ai`, `:core-state` | Maven Central (`https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json/1.7.3/`) | Root module metadata: `unknown`; `kotlinx-serialization-json-jvm-1.7.3.jar`: ~173 KB |
| `org.junit.jupiter:junit-jupiter-api` | `5.11.3` | `testImplementation` in all subprojects | Maven Central (`https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-api/5.11.3/`) | ~211 KB JAR |
| `org.junit.jupiter:junit-jupiter-params` | `5.11.3` | `testImplementation` in all subprojects | Maven Central (`https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-params/5.11.3/`) | ~577 KB JAR |
| `org.junit.jupiter:junit-jupiter-engine` | `5.11.3` | `testRuntimeOnly` in all subprojects | Maven Central (`https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-engine/5.11.3/`) | ~254 KB JAR |
| `org.junit.platform:junit-platform-launcher` | `1.11.3` | `testRuntimeOnly` in all subprojects | Maven Central (`https://repo1.maven.org/maven2/org/junit/platform/junit-platform-launcher/1.11.3/`) | ~184 KB JAR |

---

## 4. Transitive Downloads Note

In addition to the direct artifacts above, the first Gradle build will pull transitive dependencies (including `kotlinx-serialization-core-jvm:1.7.3`, `junit-platform-commons:1.11.3`, `junit-platform-engine:1.11.3`, `opentest4j`, `apiguardian-api`, and Kotlin Gradle plugin daemon/build-tools helper JARs). The exact combined size of transitive artifacts is `unknown` without executing a live Gradle dependency resolution.
