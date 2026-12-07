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

// Desktop-specific modules
include(":desktop:ui")
include(":desktop:packaging")

// Platform adapter modules
include(":platform:api")
include(":platform:linux")
include(":platform:windows")

// Extension runtime
include(":runtime")