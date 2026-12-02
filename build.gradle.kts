import org.gradle.api.JavaVersion
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

buildscript {
    val includeApp = project.findProject(":app") != null
    repositories {
        mavenCentral()
        gradlePluginPortal()
        if (includeApp) {
            google()
        }
    }
    dependencies {
        // Keep plugin versions synchronized with gradle/libs.versions.toml ([versions]: kotlin, agp).
        // AGP and the Compose compiler plugin are only resolved when :app is included in settings.gradle.kts,
        // keeping them in the same root buildscript classloader as kotlin-gradle-plugin when :app is enabled.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.20")
        classpath("org.jetbrains.kotlin:kotlin-serialization:2.1.20")
        if (includeApp) {
            classpath("com.android.tools.build:gradle:8.13.2")
            classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.1.20")
        }
    }
}

subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }

        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging {
                events("passed", "skipped", "failed")
            }
        }
    }
}
