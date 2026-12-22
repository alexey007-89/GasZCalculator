pluginManagement {
    plugins {
        id("com.android.application") version "8.5.2"
        kotlin("android") version "1.9.24"
        kotlin("jvm") version "1.9.24"
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroup("cz.adaptech.tesseract4android") }
        }
    }
}

rootProject.name = "GasZCalculator"
include(":core", ":desktop")
if (!providers.gradleProperty("desktopOnly").isPresent) include(":app")
