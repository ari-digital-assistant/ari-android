pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Only sherpa-onnx, which publishes its Android library nowhere else,
        // and our own build of LiteRT-LM for the F-Droid version.
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.k2-fsa.sherpa-onnx")
                includeModule("com.github.ari-digital-assistant", "litert-lm-android")
            }
        }
    }
}

rootProject.name = "Ari"
include(":app")
