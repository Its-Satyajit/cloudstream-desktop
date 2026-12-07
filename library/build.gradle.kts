// CloudStream Desktop - Library Module (Plugin API)
// This module contains the plugin API that must be binary-compatible with upstream

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.0.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.0.0"
}

description = "CloudStream Desktop Plugin API - must remain compatible with upstream"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(27))
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")
}

// Note: ABI checking requires gradle-versions-plugin
// Enable for release builds to maintain plugin compatibility