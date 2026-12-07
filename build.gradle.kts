// CloudStream Desktop - Root build file
// Kotlin Multiplatform + Compose Multiplatform

// NOTE: Gradle 9.0.0 requires plugins to be resolved from repositories
// We use the version catalog for dependencies
plugins {
    // Plugins will be resolved via settings.gradle.kts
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