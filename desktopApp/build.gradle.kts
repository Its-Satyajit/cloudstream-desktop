// CloudStream Desktop - Desktop Application Entry Point

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    application
}

description = "CloudStream Desktop Application"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

dependencies {
    implementation(project(":library"))
    implementation(project(":shared"))
    implementation(project(":platform"))
    implementation(project(":plugin-worker")) // M3.3a: protocol types for worker host
    implementation(kotlin("stdlib"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jsoup:jsoup:1.22.1") // HTML-to-text for provider metadata (presentation boundary)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Testing
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// PluginLifecycleIntegrationTest consumes the real archiveorg-provider jar as its fixture;
// build it first so the test is reproducible without a pre-run of the whole build.
tasks.named<Test>("test") {
    dependsOn(":plugins:archiveorg-provider:jar")
}

application {
    mainClass.set("com.example.cloudstream.MainKt")
}

kotlin {
    jvmToolchain(21)
    
    sourceSets {
        main {
            kotlin.srcDir("src/jvmMain/kotlin")
            resources.srcDir("src/jvmMain/resources")
        }
        test {
            kotlin.srcDir("src/jvmTest/kotlin")
            resources.srcDir("src/jvmTest/resources")
        }
    }
}