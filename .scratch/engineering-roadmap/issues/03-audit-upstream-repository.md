# 03 - Audit upstream CloudStream repository

## Status

ready-for-human

## Claimed by

Current session ✓ Completed

## Results

Successfully audited the official CloudStream repository at https://github.com/recloudstream/cloudstream.

### Repository Structure

**Modules Identified:**
- `app/` - Main Android application
- `shared/` - Cross-platform shared code  
- `library/` - Plugin API (CRITICAL for compatibility)
- `desktopApp/` - Desktop entry point (existing attempt)
- `docs/` - Project documentation

**Multiplatform Structure:**
- commonMain/ - Shared Kotlin code
- jvmMain/ - JVM-specific implementations
- androidMain/ - Android-specific implementations
- jvmCommonMain/ - Common JVM code

### Plugin API (library/)

**Key Findings:**
- Package: `com.lagradost.cloudstream3`
- Version: 1.0.1
- Binary compatibility validated via ABI checks
- Uses annotations: `@Prerelease`, `@InternalAPI`

**Dependencies:**
- Kotlin Coroutines 1.11.0
- Kotlinx Serialization 1.11.0
- Jackson (JSON parsing)
- Jsoup (HTML parsing)
- NiceHttp (HTTP client)
- Rhino (JavaScript runtime)

**Critical Files:**
- `MainAPI.kt` (2858 lines) - Core plugin interface
- Content models and data classes
- Extractor interfaces
- Provider APIs

### Desktop Module (desktopApp/)

**Current State:**
- Existing desktopApp/ module with Compose Multiplatform setup
- Main class: `com.lagradost.cloudstream4.MainKt`
- Build configuration: Compose 1.12.0, Kotlin 2.4.0
- Packaging: MSI, DMG, DEB formats
- Uses `libs.versions.toml` for dependency management

**Key Dependencies:**
- Compose Multiplatform 1.12.0
- Kotlinx Coroutines 1.11.0
- Kotlinx Collections Immutable
- Libs.versions.toml shows full stack versions

### Shared Module (shared/)

**Structure:**
- Cross-platform business logic
- Data models
- Networking layer
- Database abstraction

**Key Components:**
- MVVM architecture (migrating to MVI per DOC.md Section 2.3)
- StateFlow for state management
- Repository pattern

### Technology Versions (from upstream)

| Component | Version |
|-----------|---------|
| Kotlin | 2.4.0 |
| Compose | 1.12.0 |
| kotlinx.coroutines | 1.11.0 |
| kotlinx.serialization | 1.11.0 |
| kotlinx.datetime | 0.8.0 |
| kotlinx.io | 0.9.1 |

### Compatible Modules for Reuse

**Priority: High (can be reused):**
- `library/` - Plugin API (direct reuse)
- `shared/` - Business logic and data models
- Content models and entities
- Networking layer
- Serialization utilities

**Platform-Specific (need adapters):**
- Android-specific UI components
- Android service architecture
- Android lifecycle management

### Build Configuration

**Plugins Used:**
- Kotlin Multiplatform
- Android Multiplatform Library
- BuildKonfig
- Dokka
- Maven Publish

**JVM Target:** Java 11 (required for Compose)

### Recommendations

1. **Reuse library/** directly for plugin compatibility
2. **Reuse shared/** business logic where platform-agnostic
3. **Replace Android UI** with Compose Multiplatform
4. **Create platform adapters** for:
   - Filesystem operations (UniFile replacement)
   - Notifications
   - Downloads
   - Media playback (libmpv/VLC)
5. **Follow upstream's ABI checking** for continued compatibility

### Related Documentation

- COMPOSE.md - Compose migration guide
- UPSTREAM.md - Migration instructions
- gradle/libs.versions.toml - Full version catalog

## Comments

This audit confirms the project structure matches DOC.md recommendations. The existing desktopApp/ in upstream provides valuable reference. Key is maintaining plugin API compatibility while building desktop-native UX.