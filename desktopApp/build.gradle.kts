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
    implementation(project(":platform"))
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

// Packaging tasks
tasks.register<Copy>("bundleLinux") {
    description = "Create Linux distribution bundle"
    group = "packaging"
    
    from("src/resources") {
        into("resources")
    }
    into("build/bundle/linux")
}

tasks.register<Zip>("packageLinux") {
    description = "Create Linux ZIP package"
    group = "packaging"
    
    archiveBaseName.set("cloudstream-desktop-linux")
    destinationDirectory.set(file("build/distributions"))
    
    from("build/bundle/linux")
}

tasks.register<Copy>("bundleWindows") {
    description = "Create Windows distribution bundle"
    group = "packaging"
    
    from("src/resources") {
        into("resources")
    }
    into("build/bundle/windows")
}

tasks.register<Zip>("packageWindows") {
    description = "Create Windows ZIP package"
    group = "packaging"
    
    archiveBaseName.set("cloudstream-desktop-windows")
    destinationDirectory.set(file("build/distributions"))
    
    from("build/bundle/windows")
}

tasks.register<JavaExec>("runApp") {
    description = "Run the desktop application directly"
    group = "application"
    
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.example.cloudstream.MainKt")
}