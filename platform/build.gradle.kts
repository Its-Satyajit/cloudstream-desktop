// CloudStream Desktop - Platform Layer

plugins {
    alias(libs.plugins.kotlin.jvm)
}

description = "Platform-specific adapters for Linux/Windows desktop"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(11))
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.coroutines.core)
    
    // Platform-specific dependencies will be added here
    // e.g., libmpv bindings, VLC bindings, file system APIs
    
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
}

tasks.withType<Test> {
    useJUnitPlatform()
}