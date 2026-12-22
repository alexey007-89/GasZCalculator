// Keep Kotlin and (when enabled) Android Gradle on the same parent classpath.
buildscript {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:1.9.24")
        if (!project.hasProperty("desktopOnly")) {
            classpath("com.android.tools.build:gradle:8.5.2")
        }
    }
}
