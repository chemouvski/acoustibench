import java.io.File
import java.util.Properties

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}

rootProject.name = "acoustibench"

include(":core-acoustics")
include(":core-ai")
include(":core-state")

val includeAppProp = providers.gradleProperty("includeApp").orNull?.trim()?.lowercase()
val hasLocalSdkDir =
    run {
        val localPropertiesFile = rootDir.resolve("local.properties")
        if (!localPropertiesFile.isFile) {
            false
        } else {
            val props = Properties()
            localPropertiesFile.inputStream().use { props.load(it) }
            val sdkDir = props.getProperty("sdk.dir")?.trim()
            !sdkDir.isNullOrEmpty() && File(sdkDir).isDirectory
        }
    }

val includeApp =
    when (includeAppProp) {
        "true", "1", "yes" -> true
        "false", "0", "no" -> false
        else -> hasLocalSdkDir
    }

if (includeApp) {
    include(":app")
}
