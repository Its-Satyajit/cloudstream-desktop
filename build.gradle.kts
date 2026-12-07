// CloudStream Desktop - Root build file
// Kotlin Multiplatform + Compose Multiplatform

plugins {
    kotlin("multiplatform") apply false
    id("org.jetbrains.compose") apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.0" apply false
}

tasks.register("validateAdr") {
    description = "Validates all ADRs are properly formatted"
    doLast {
        println("ADR validation placeholder - implement later")
    }
}

subprojects {
    repositories {
        google()
        mavenCentral()
    }
}