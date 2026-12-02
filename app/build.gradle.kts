import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun escapeBuildConfig(value: String): String =
    value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\r", "")
        .replace("\n", "")

android {
    namespace = "com.acoustibench.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.acoustibench.app"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += "arm64-v8a"
        }

        buildConfigField(
            "String",
            "ACOUSTI_COACH_PROVIDER",
            "\"${escapeBuildConfig(localProps.getProperty("ACOUSTI_COACH_PROVIDER", "").trim())}\"",
        )
        buildConfigField(
            "String",
            "ACOUSTI_COACH_MODEL",
            "\"${escapeBuildConfig(localProps.getProperty("ACOUSTI_COACH_MODEL", "").trim())}\"",
        )
        buildConfigField(
            "String",
            "ACOUSTI_COACH_API_KEY",
            "\"${escapeBuildConfig(localProps.getProperty("ACOUSTI_COACH_API_KEY", "").trim())}\"",
        )
        buildConfigField(
            "String",
            "ACOUSTI_COACH_ENDPOINT",
            "\"${escapeBuildConfig(localProps.getProperty("ACOUSTI_COACH_ENDPOINT", "").trim())}\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core-state"))

    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    debugImplementation(libs.androidx.ui.tooling.preview)

    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
