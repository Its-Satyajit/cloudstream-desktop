// CloudStream Desktop - Desktop Application Entry Point

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

description = "CloudStream Desktop Application"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(11))
    }
}

dependencies {
    implementation(project(":library"))
    implementation(project(":shared"))
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.flow)
    implementation(libs.kotlinx.serialization.json)

    // Compose Multiplatform
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.desktop)

    // Testing
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

compose {
    desktop {
        application {
            mainClass.set("com.example.cloudstream.MainKt")
        }
    }
}