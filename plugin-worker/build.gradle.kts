plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("app.cash.sqldelight") version "2.1.0"
}

description = "Experimental plugin worker process (M3.3) - not a security sandbox"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

dependencies {
    implementation(project(":library"))
    implementation(project(":shared"))
    implementation(kotlin("stdlib"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    // Needed for worker-scoped NewPipe downloader init (used by library extractors/plugins).
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.3")

    // S5e: local SQLite results DB for historical compatibility queries (SQLDelight 2.x).
    implementation("app.cash.sqldelight:sqlite-driver:2.1.0")

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

sqldelight {
    databases {
        register("CompatibilityDb") {
            packageName.set("com.example.cloudstream.plugins.diagnostics.db")
            dialect("app.cash.sqldelight:sqlite-3-38-dialect:2.1.0")
        }
    }
}

kotlin {
    jvmToolchain(21)
}
