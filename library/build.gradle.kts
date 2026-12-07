// CloudStream Desktop - Library Module (Plugin API)
// Ported from upstream cloudstream v4.9.1 library (JVM-safe subset).
// Android/web targets and buildkonfig/dokka publishing are intentionally omitted.

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

description = "CloudStream Desktop Plugin API - JVM-compatible subset of upstream library"

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        all {
            languageSettings {
                optIn("com.lagradost.cloudstream3.InternalAPI")
                optIn("com.lagradost.cloudstream3.Prerelease")
                optIn("kotlin.time.ExperimentalTime")
                optIn("kotlin.uuid.ExperimentalUuidApi")
                optIn("kotlinx.serialization.ExperimentalSerializationApi")
            }
        }

        val commonMain by getting {
            dependencies {
                implementation("androidx.annotation:annotation:1.9.1")
                implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.13.1")
                implementation("org.jsoup:jsoup:1.22.1")
                implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.2")
                implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.6.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
                implementation("com.fleeksoft.ksoup:ksoup:0.2.6")
                implementation("io.ktor:ktor-http:3.5.0")
                implementation("com.github.Blatzar:NiceHttp:0.4.18")
                implementation("org.mozilla:rhino:1.8.1")
                implementation("dev.whyoleg.cryptography:cryptography-core:0.6.0")
                implementation("dev.whyoleg.cryptography:cryptography-provider-optimal:0.6.0")
            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation(kotlin("reflect"))
                implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.3")
            }
        }

        val jvmMain by getting {
            dependsOn(jvmCommonMain)
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
            }
        }
    }
}
