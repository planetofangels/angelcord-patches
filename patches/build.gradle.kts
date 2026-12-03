plugins {
    kotlin("jvm")
}

// The Morphe desktop jar bundles morphe-patcher 2.3.0 and smali, so we compile
// against it instead of pulling the patcher from GitHub Packages.
// Path from the MORPHE_JAR environment variable, or tools/ next to this project.
val morpheJar = file(System.getenv("MORPHE_JAR") ?: rootProject.file("../../deins/xpatch/tools/morphe-desktop-2.1.1-all.jar").path)

dependencies {
    compileOnly(files(morpheJar))
}

// Morphe Manager on Android can only load Java 17 class files.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.jar {
    archiveFileName.set("patches.jar")
}
