// CloudStream Desktop - Root build file
// Kotlin Multiplatform + Compose Multiplatform

// Apply Kotlin plugin from parent to avoid "loaded multiple times" error
plugins {
    kotlin("jvm") version "2.2.0" apply false
    kotlin("plugin.serialization") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0" apply false
    id("org.jetbrains.compose") version "1.8.2" apply false
}

tasks.register("validateAdr") {
    description = "Validates all ADRs are properly formatted"
    doLast {
        println("ADR validation placeholder - implement later")
    }
}

subprojects {
    repositories {
        mavenCentral()
    }
}