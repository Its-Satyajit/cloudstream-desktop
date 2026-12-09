plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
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

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}
