// CloudStream Desktop - Gradle settings
// Multi-module Kotlin multiplatform project

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "cloudstream-desktop"

// Core modules
include(":library")      // Plugin API (upstream-compatible)
include(":shared")       // Cross-platform shared code
include(":desktopApp")   // Desktop entry point
include(":platform")     // Platform adapters layer

// Future modules (to be added in Phase 2+)
// include(":runtime")    // Plugin runtime
// include(":desktop:ui")
// include(":desktop:packaging")