// CloudStream Desktop - Gradle settings
// Multi-module Kotlin multiplatform project

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        maven {
            name = "MavenCentral"
            url = uri("https://repo1.maven.org/maven2")
        }
        google()
        maven { url = uri("https://jitpack.io") }
        gradlePluginPortal()
    }
}

rootProject.name = "cloudstream-desktop"

// Core modules
include(":library")      // Plugin API (upstream-compatible)
include(":shared")       // Cross-platform shared code
include(":desktopApp")   // Desktop entry point
include(":platform")     // Platform adapters layer
include(":plugin-worker") // Experimental isolated worker (M3.3)
include(":plugins:archiveorg-provider") // M4 real provider plugin (JVM-compatible)

// Future modules (to be added in Phase 2+)
// include(":runtime")    // Plugin runtime
// include(":desktop:ui")
// include(":desktop:packaging")