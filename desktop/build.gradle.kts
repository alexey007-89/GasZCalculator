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
    implementation("org.bytedeco:tesseract:5.5.3-1.5.14")
    implementation("com.drewnoakes:metadata-extractor:2.19.0")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    runtimeOnly("org.apache.pdfbox:jbig2-imageio:3.0.5")
    runtimeOnly("org.bytedeco:javacpp:1.5.14:linux-x86_64")
    runtimeOnly("org.bytedeco:leptonica:1.87.0-1.5.14:linux-x86_64")
    runtimeOnly("org.bytedeco:tesseract:5.5.3-1.5.14:linux-x86_64")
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

tasks.processResources {
    from(rootProject.file("app/src/main/assets/tessdata")) {
        include("rus.traineddata", "LICENSE")
        into("tessdata")
    }
}

tasks.jar {
    archiveFileName.set("gasz-desktop.jar")
    val runtimeFiles = configurations.runtimeClasspath
    inputs.files(runtimeFiles)
    doFirst {
        manifest.attributes(
            "Main-Class" to "com.gazflow.gaszcalculator.desktop.DesktopKt",
            "Class-Path" to runtimeFiles.get().files.joinToString(" ") { it.name },
        )
    }
}

tasks.register<JavaExec>("ocrSmoke") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.gazflow.gaszcalculator.desktop.PassportOcrSmokeKt")
    providers.gradleProperty("ocrSampleOutput").orNull?.let { args(it) }
    jvmArgs("-Djava.awt.headless=true")
}

tasks.register<JavaExec>("excelSmoke") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.gazflow.gaszcalculator.desktop.CompositionExcelSmokeKt")
    providers.gradleProperty("excelSampleOutput").orNull?.let { args(it) }
    jvmArgs("-Djava.awt.headless=true")
}

tasks.register<JavaExec>("pdfSmoke") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.gazflow.gaszcalculator.desktop.PassportPdfSmokeKt")
    providers.gradleProperty("pdfSampleOutput").orNull?.let { args(it) }
    jvmArgs("-Djava.awt.headless=true")
}

tasks.register<JavaExec>("pdfGuiSmoke") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.gazflow.gaszcalculator.desktop.PassportPdfGuiSmokeKt")
    providers.gradleProperty("pdfSampleOutput").orNull?.let { args(it) }
}
