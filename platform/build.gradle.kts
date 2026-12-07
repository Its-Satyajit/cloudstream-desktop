// CloudStream Desktop - Platform Layer

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.0.0"
}

description = "Platform-specific adapters for Linux/Windows desktop"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(27))
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    
    // kotlinx-coroutines-flow is part of coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.junit:junit:5.10.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}