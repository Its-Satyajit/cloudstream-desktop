// CloudStream Desktop - Library Module (Plugin API)
// This module contains the plugin API that must be binary-compatible with upstream

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

description = "CloudStream Desktop Plugin API - must remain compatible with upstream"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(11))
    }
}

dependencies {
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    
    // Optional: logging abstraction
    // implementation("org.jetbrains.kotlinx:kotlinx-logging-jvm:2.1.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.checkKotlinAbi {
    // Enable ABI checking for backward compatibility
    // This ensures plugin compatibility is maintained
}