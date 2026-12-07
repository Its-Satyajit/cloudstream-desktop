// CloudStream Desktop - Library Module (Plugin API)
// This module contains the plugin API that must be binary-compatible with upstream

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

description = "CloudStream Desktop Plugin API - must remain compatible with upstream"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

dependencies {
    implementation(kotlin("stdlib"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")

    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
}

// Note: ABI checking requires gradle-versions-plugin
// Enable for release builds to maintain plugin compatibility