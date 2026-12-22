plugins {
    kotlin("jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.jvmTarget = "17"
}

dependencies {
    implementation(project(":core"))
}

application {
    applicationName = "gasz-desktop"
    mainClass.set("com.gazflow.gaszcalculator.desktop.DesktopKt")
}

tasks.register<JavaExec>("smoke") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.gazflow.gaszcalculator.desktop.DesktopSmokeKt")
    jvmArgs("-Djava.awt.headless=true")
}
