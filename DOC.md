# CloudStream Desktop
## Fresh-Start Architecture, Porting & Ecosystem Integration Specification

**Project:** CloudStream Desktop
**Target platforms:** Linux and Windows
**Upstream:** https://github.com/recloudstream/cloudstream
**Upstream organization:** https://github.com/recloudstream
**Architecture direction:** Kotlin Multiplatform / Kotlin JVM + Compose Multiplatform
**Development strategy:** Upstream-first, adapter-based, incremental port
**Document status:** Initial engineering specification
**Version:** 1.0

---

# 1. Project Vision

## 1.1 Objective

Build a fully functional desktop application for Linux and Windows using the existing CloudStream ecosystem.

The application should preserve as much of the original CloudStream functionality, architecture, plugin compatibility, and extension ecosystem as technically possible.

This is not a project to recreate CloudStream from scratch.

It is a downstream desktop implementation that should reuse and follow the official upstream project wherever possible.

The application should eventually support:

- Content discovery through installed extensions.
- Extension repository management.
- Extension installation, updates and removal.
- Existing compatible CloudStream plugins.
- Search and browsing.
- Content details and episode lists.
- Video extraction and source selection.
- Cross-platform video playback.
- Subtitle and audio-track selection.
- Watch history and bookmarks.
- Download management.
- User settings and preferences.
- Tracking integrations where supported.
- Desktop-native filesystem integration.
- Linux and Windows distribution.

## 1.2 Primary architectural objective

The most important requirement is long-term maintainability.

Upstream development must be easy to incorporate into the downstream desktop implementation.

Whenever upstream introduces:

- A new feature.
- A bug fix.
- A plugin API improvement.
- A networking improvement.
- A database change.
- A parser improvement.
- A shared business-logic improvement.
- A new extension capability.

The desktop project should be able to adopt that change with minimal additional work.

The desktop implementation must avoid unnecessary divergence from upstream.

## 1.3 Project philosophy

Follow these principles:

1. Reuse before rewriting.
2. Investigate before implementing.
3. Prefer upstream implementations over downstream duplicates.
4. Keep platform-specific functionality behind interfaces.
5. Avoid modifying upstream files unnecessarily.
6. Preserve existing plugin compatibility.
7. Keep the desktop application independent of Android UI.
8. Avoid unnecessary architectural complexity.
9. Make Linux and Windows first-class targets.
10. Treat upstream synchronization as a permanent engineering requirement.

---

# 2. Technology Decisions

## 2.1 Recommended technology stack

| Component | Recommended technology |
|---|---|
| Main language | Kotlin |
| Shared code | Kotlin Multiplatform where appropriate |
| Desktop runtime | Kotlin/JVM |
| Desktop UI | Compose Multiplatform |
| Build system | Gradle Kotlin DSL |
| Dependency injection | Follow upstream conventions; evaluate Koin or existing DI |
| Serialization | Reuse compatible upstream serialization |
| Networking | NiceHttp where compatible |
| HTML parsing | Existing upstream dependencies |
| Database | Reuse upstream data layer where possible |
| Media playback | libmpv or VLC |
| Logging | Kotlin-compatible logging abstraction |
| Testing | Kotlin test, JUnit and integration tests |
| CI/CD | GitHub Actions |
| Linux packaging | AppImage, Flatpak and native packages |
| Windows packaging | MSI/EXE installer and portable distribution |

Do not introduce all these technologies immediately. Confirm versions and existing dependencies during the audit.

## 2.2 Why Kotlin instead of Rust?

The original CloudStream application is Kotlin-based.

Rewriting its business logic in Rust would introduce unnecessary duplication.

A Rust implementation would need to reproduce or bridge:

- Plugin APIs.
- Extension execution.
- Networking.
- Content models.
- Extractor functionality.
- Serialization.
- Application state.
- Database behavior.
- Upstream interfaces.

Every significant upstream change could then require a separate Rust implementation.

Kotlin/JVM provides a much more direct reuse path.

Rust may still be considered for isolated native components in the future, but it should not be the primary application architecture.

## 2.3 Why Compose Multiplatform?

Compose is aligned with the official CloudStream migration direction.

The upstream architecture is moving toward:

- MVI instead of its older MVVM-oriented design.
- Immutable UI state.
- Shared ViewModels.
- Reusable UI components.
- Platform-specific presentation and integrations.
- Kotlin Multiplatform-compatible dependencies.

The desktop project should follow these architectural decisions instead of creating a competing UI architecture.

Reference:

https://github.com/recloudstream/cloudstream/blob/master/COMPOSE.md

---

# 3. Understanding the Official CloudStream Ecosystem

Before implementing the desktop application, understand that CloudStream is not just one repository.

The official organization contains multiple projects that collectively provide the application, extension APIs, extension infrastructure, libraries, documentation and supporting functionality.

Organization:

https://github.com/recloudstream

The following inventory is the initial audit scope, not a claim that every repository is required by the desktop application.

## 3.1 Main application

### Repository: cloudstream

https://github.com/recloudstream/cloudstream

**Priority: Critical**

This is the primary upstream application.

Investigate:

- Application architecture.
- Business logic.
- Content models.
- Navigation.
- ViewModels.
- Networking.
- Database.
- Settings.
- Extension management.
- Plugin execution.
- Playback integration.
- Download management.
- Tracking integrations.
- Existing Compose migration.

Important directories to investigate:

- `app/`
- `library/`
- `shared/`
- `desktopApp/`
- Build configuration.
- Gradle version catalog.
- Dependency injection.
- Existing platform-specific implementations.

Do not assume the existing `desktopApp` is a complete desktop implementation.

Audit its actual code, build configuration and dependencies.

**Desired outcome:** Establish exactly which existing upstream modules can be reused.

## 3.2 Plugin API

### Repository/module: library

https://github.com/recloudstream/cloudstream/tree/master/library

**Priority: Critical**

The library module is the official CloudStream plugin API.

It is particularly important because desktop compatibility depends on preserving the existing plugin contracts.

Investigate:

- Public plugin interfaces.
- Provider APIs.
- Extractor APIs.
- Content models.
- Data classes.
- Annotations.
- Serialization.
- Plugin lifecycle.
- API versioning.
- Binary compatibility.
- JVM artifacts.
- Android-specific dependencies.

The upstream library README explicitly requires binary compatibility for stable and prerelease extensions.

It also documents ABI validation through:

`./gradlew checkKotlinAbi`

Preserve this compatibility discipline.

Do not casually modify public plugin interfaces to make desktop integration easier.

Any required new API should be evaluated against upstream contribution opportunities and compatibility guarantees.

## 3.3 Shared architecture

### Repository/module: shared

https://github.com/recloudstream/cloudstream/tree/master/shared

**Priority: Critical**

This module is intended to contain shared Compose components and business-logic glue.

The upstream architecture documentation distinguishes shared UI components and ViewModels from the headless plugin API.

Investigate:

- Shared ViewModels.
- MVI implementation.
- UI state.
- UI events.
- Theming.
- Dependency injection.
- Navigation boundaries.
- Platform service dependencies.

Important architectural rule:

Do not put the entire desktop screen implementation into the shared module.

Share components and state-management logic where appropriate, but let desktop screens use desktop-oriented layouts and interaction patterns.

Reference:

https://github.com/recloudstream/cloudstream/blob/master/shared/readme.md

## 3.4 Desktop application starter

### Repository/module: desktopApp

https://github.com/recloudstream/cloudstream/tree/master/desktopApp

**Priority: Critical**

Investigate the actual implementation.

Determine:

- Whether it currently builds.
- Whether it launches.
- Whether it uses Compose Desktop.
- Whether it connects to shared modules.
- Whether it has any CloudStream-specific functionality.
- Which dependencies it consumes.
- Whether Linux and Windows targets are configured.
- Whether it is experimental or actively developed.

Do not blindly build on top of an incomplete example.

If it is only a starter, use it as a reference rather than assuming it is a working application.

---

# 4. Supporting Repository Audit

Every relevant official repository should be investigated before deciding whether to reuse, adapt, replace or ignore it.

## 4.1 NiceHttp

https://github.com/recloudstream/NiceHttp

**Priority: High**

Investigate its role in CloudStream networking.

Determine:

- HTTP client implementation.
- Cookie handling.
- Header management.
- Proxy support.
- Redirect handling.
- Session management.
- TLS behavior.
- JVM compatibility.
- Platform dependencies.

Preferred approach:

Reuse the official implementation where compatible.

Avoid creating a second networking implementation without a demonstrated technical requirement.

## 4.2 anime-db

https://github.com/recloudstream/anime-db

**Priority: Medium to high**

Investigate:

- Data models.
- API access.
- Metadata handling.
- Database or repository functionality.
- Current upstream consumers.
- JVM compatibility.

Reuse only the components that the desktop application actually needs.

## 4.3 gradle

https://github.com/recloudstream/gradle

**Priority: Critical for extension compatibility**

This repository provides CloudStream extension build tooling.

Investigate:

- CloudStream Gradle plugin.
- Extension compilation.
- Packaging.
- Plugin metadata.
- Dependency configuration.
- Version compatibility.
- Android Gradle Plugin requirements.
- JVM compilation configuration.

Important distinction:

The extension build system and the desktop runtime are separate concerns.

The fact that an extension is built with the official Gradle plugin does not automatically prove that it can execute on desktop.

## 4.4 extensions

https://github.com/recloudstream/extensions

**Priority: Critical**

This repository provides official example extensions.

Use it as an integration-test source.

Investigate:

- Provider implementations.
- Plugin dependencies.
- API usage.
- Android-specific imports.
- JVM-compatible functionality.
- Packaging output.
- Extension metadata.

Select several representative plugins and test them progressively.

Do not assume every extension will work unchanged.

## 4.5 cs-repos

https://github.com/recloudstream/cs-repos

**Priority: High**

This repository contains the community repository index.

Investigate:

- Repository manifest format.
- Repository validation.
- Repository metadata.
- Plugin list discovery.
- Repository trust information.
- URL handling.
- Repository update behavior.

The desktop application should preserve compatibility with the established CloudStream repository format wherever possible.

Do not create a separate desktop-only extension repository format without a compelling reason.

## 4.6 libass

https://github.com/recloudstream/libass

**Priority: Medium**

Investigate its relationship with subtitle rendering.

Determine:

- Whether the existing player can use its functionality.
- Whether it is already included through another dependency.
- Whether it requires native compilation.
- Linux and Windows packaging requirements.
- Subtitle rendering compatibility.

Avoid duplicating subtitle rendering functionality unnecessarily.

## 4.7 UniFile

https://github.com/recloudstream/UniFile

**Priority: Medium**

Investigate its Android document/file abstraction.

Determine whether the desktop project needs an equivalent abstraction.

Do not bring Android storage abstractions into desktop code simply because they exist upstream.

Use native filesystem operations behind a suitable platform interface.

## 4.8 GPUVideo-android

https://github.com/recloudstream/GPUVideo-android

**Priority: Low for initial desktop implementation**

Investigate its actual role.

It is Android-oriented and should not be assumed to work on desktop.

Compare its responsibilities against the selected desktop media-player backend.

## 4.9 NewPipeExtractor

https://github.com/recloudstream/NewPipeExtractor

**Priority: Medium**

Investigate:

- Current upstream consumers.
- Version compatibility.
- JVM compatibility.
- Dependencies.
- Whether existing extensions need it.
- Whether the main application already provides an equivalent implementation.

Do not duplicate extractor functionality.

## 4.10 Aria2cStream

https://github.com/recloudstream/Aria2cStream

**Priority: Optional**

Investigate whether it provides functionality useful for desktop download management.

Determine its current maintenance state and compatibility.

Do not make it a mandatory application dependency.

## 4.11 torrentserver

https://github.com/recloudstream/torrentserver

**Priority: Optional**

Investigate only if torrent support is within the project scope.

Determine:

- Server lifecycle.
- Communication interface.
- Linux compatibility.
- Windows compatibility.
- Packaging.
- Security implications.

Keep it isolated from the main application.

## 4.12 media-ffmpeg

https://github.com/recloudstream/media-ffmpeg

**Priority: Medium**

Investigate its actual purpose, supported platforms, build process and current upstream usage.

Do not assume that it is required if libmpv or VLC already provides the necessary playback functionality.

## 4.13 cloudstream-archive

https://github.com/recloudstream/cloudstream-archive

**Priority: Reference only**

Use this repository to understand historical behavior, removed functionality and older API compatibility.

Do not use old implementations as the default foundation when current upstream equivalents exist.

## 4.14 csdocs

https://github.com/recloudstream/csdocs

**Priority: High for developer documentation**

https://github.com/recloudstream/csdocs

Use it to investigate:

- Plugin development.
- Repository installation.
- Extension metadata.
- Application behavior.
- Existing platform setup.
- User-facing workflows.

## 4.15 Additional organization repositories

Discover and inspect all remaining public repositories under the official organization.

Do not limit the audit to the list above.

For each additional repository, decide whether it provides:

- Core application functionality.
- Shared infrastructure.
- Build tooling.
- Extension infrastructure.
- Documentation.
- Optional desktop functionality.
- Android-only functionality.
- Historical or experimental code.

---

# 5. Proposed Desktop Architecture

The desktop application should be divided into clearly defined layers.

## 5.1 Architecture overview

```text
                CloudStream Upstream
                         |
          +--------------+--------------+
          |              |              |
       library         shared        Existing
       Plugin API      Shared UI      Modules
          |              |              |
          +--------------+--------------+
                         |
                Desktop Integration
                         |
       +-----------------+------------------+
       |                 |                  |
   Application        Platform            Runtime
     Logic            Adapters           Services
       |                 |                  |
       +-----------------+------------------+
                         |
                Desktop Application
                         |
             +-----------+-----------+
             |                       |
           Linux                  Windows
```

## 5.2 Layer responsibilities

### A. Upstream layer

Contains functionality reused from the official project.

Examples:

- Plugin API.
- Shared business logic.
- Data models.
- Existing repositories.
- Networking.
- Extractor functionality.
- Shared UI components.

The goal is to keep this layer as close to upstream as possible.

### B. Desktop application layer

Contains desktop-specific application functionality.

Examples:

- Window management.
- Desktop navigation.
- Menus.
- Keyboard shortcuts.
- Desktop-oriented screens.
- Application lifecycle.
- Desktop settings presentation.

### C. Platform adapter layer

Provides operating-system-specific implementations.

Examples:

- Filesystem.
- Downloads.
- Notifications.
- Media playback.
- Native dialogs.
- Process management.
- Application data directories.

### D. Runtime layer

Provides the infrastructure needed to execute CloudStream extensions.

Examples:

- Plugin discovery.
- Plugin loading.
- Classloader management.
- Plugin dependency resolution.
- Plugin lifecycle.
- Compatibility checks.
- Error isolation.

The runtime must preserve existing plugin APIs wherever possible.

---

# 6. Proposed Project Structure

The following is a target structure, not an instruction to create every module immediately.

```text
cloudstream-desktop/
│
├── app/
│   └── src/
│       ├── commonMain/
│       ├── jvmMain/
│       └── jvmTest/
│
├── desktop/
│   ├── ui/
│   │   ├── src/
│   │   ├── screens/
│   │   ├── components/
│   │   └── navigation/
│   │
│   └── packaging/
│       ├── linux/
│       └── windows/
│
├── platform/
│   ├── api/
│   ├── linux/
│   └── windows/
│
├── runtime/
│   ├── plugin-loader/
│   ├── plugin-manager/
│   ├── compatibility/
│   └── services/
│
├── integrations/
│   ├── media-player/
│   ├── downloads/
│   ├── filesystem/
│   └── notifications/
│
├── upstream/
│   └── README.md
│
├── build-logic/
│
├── gradle/
│
├── scripts/
│
├── docs/
│   ├── ARCHITECTURE.md
│   ├── ECOSYSTEM_AUDIT.md
│   ├── UPSTREAM_SYNC.md
│   ├── PLUGIN_COMPATIBILITY.md
│   ├── PLATFORM_ADAPTERS.md
│   ├── BUILDING.md
│   └── ROADMAP.md
│
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew
└── README.md
```

### Important structure rules

- Do not copy all upstream repositories into this structure.
- Do not create placeholder modules without a demonstrated requirement.
- Do not create a separate implementation of upstream business logic.
- Keep Android-specific code out of desktop source sets.
- Use upstream modules directly when practical.
- Isolate downstream-specific patches.
- Introduce abstractions only when they solve an actual platform boundary.

The final module structure must be decided after examining upstream Gradle configuration and dependency relationships.

---

# 7. Android Compatibility Strategy

This is one of the largest technical challenges.

The original application was built for Android, and some functionality may depend on Android APIs.

The desktop port must identify and isolate these dependencies.

## 7.1 Dependency classification

Classify every relevant Android dependency into one of four groups.

**Group A: Pure Kotlin functionality**

Reuse directly.

Examples:

- Data models.
- Business logic.
- Parsing.
- Repository operations.
- Serialization.

**Group B: Platform-dependent functionality**

Provide desktop implementations.

Examples:

- Filesystem.
- Notifications.
- Download storage.
- Preferences.
- Application lifecycle.

**Group C: Android-specific UI functionality**

Replace with Compose Desktop implementations.

Examples:

- Android fragments.
- Android activities.
- XML layouts.
- Android navigation.
- Android-specific dialogs.

**Group D: Android-only functionality**

Determine whether it is required.

If required, find an appropriate desktop equivalent.

If not required, keep it out of the desktop build.

## 7.2 Avoid fake Android implementations

Do not solve every compilation issue by creating fake Android classes.

Do not return null from platform APIs just to satisfy compilation.

For example, a stubbed `ContextHelper.getContext()` may compile but fail at runtime.

Instead:

1. Identify why the Android API is being accessed.
2. Determine whether the functionality is essential.
3. Identify the correct abstraction boundary.
4. Implement a desktop adapter.
5. Test the actual runtime behavior.

## 7.3 Compatibility documentation

Every compatibility implementation must document:

- Original Android functionality.
- Why desktop requires an alternative.
- Desktop implementation.
- Supported behavior.
- Unsupported behavior.
- Tests.
- Upstream synchronization impact.

---

# 8. Plugin Runtime and Compatibility

This is one of the most important parts of the entire project.

The plugin ecosystem is a major part of CloudStream's functionality.

The desktop port should not destroy compatibility by introducing an unrelated plugin system.

## 8.1 Preserve the official plugin API

Reuse the official library module and its public interfaces wherever possible.

Do not create a separate desktop plugin API unless a genuine technical limitation requires it.

Do not require existing plugin developers to rewrite their extensions specifically for desktop.

## 8.2 Plugin execution

Investigate:

- JVM class loading.
- Classloader isolation.
- Plugin dependencies.
- Dependency conflicts.
- Plugin metadata.
- Plugin lifecycle.
- Runtime permissions.
- Plugin version compatibility.
- Host-provided dependencies.

Do not assume that loading a JAR is sufficient to make a plugin work.

The host application may need to provide specific libraries and services.

## 8.3 Plugin compatibility levels

Introduce an explicit compatibility classification.

| Level | Meaning |
|---|---|
| Fully compatible | Works without modification |
| Compatible with adapters | Uses supported desktop adapters |
| Partially compatible | Some functionality unavailable |
| Unsupported | Requires Android-only functionality |
| Failed validation | Cannot load or execute safely |

Do not silently report unsupported extensions as working.

## 8.4 Test extensions

Use official extensions as an initial test suite.

Repository:

https://github.com/recloudstream/extensions

Test multiple types of functionality rather than only one simple provider.

Examples include:

- HTML-based providers.
- HTTP-based providers.
- Video extractors.
- YouTube-related functionality.
- Twitch-related functionality.
- Internet Archive functionality.

Test the actual upstream-built plugin artifacts.

Do not merely copy provider source code into the desktop application.

## 8.5 Security

Community extensions are third-party executable code.

Treat plugin installation and execution as a security boundary.

Investigate:

- Trusted repository metadata.
- Plugin provenance.
- Download integrity.
- Dependency integrity.
- Permissions.
- Filesystem access.
- Network access.
- Classloader isolation.
- User warnings.
- Removal and cleanup.

A JVM classloader is not a security sandbox.

Do not claim that untrusted plugins are isolated merely because they use separate classloaders.

For a stronger security boundary, investigate process isolation and restricted permissions.

---

# 9. Media Playback Architecture

Playback should be an independent subsystem.

Do not tightly couple the CloudStream business logic to a specific player.

## 9.1 Player abstraction

Define a player interface around the operations actually required by CloudStream.

For example:

```kotlin
interface MediaPlayerController {
    suspend fun open(media: MediaSource)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
    fun setPlaybackSpeed(speed: Float)
    fun selectAudioTrack(trackId: String)
    fun selectSubtitleTrack(trackId: String?)
    fun release()
}
```

This is a conceptual interface. Its final shape must match the actual playback requirements discovered during the audit.

## 9.2 Candidate backends

Investigate at least:

### libmpv

Advantages to investigate:

- Cross-platform support.
- Subtitle functionality.
- Playback control.
- Audio track selection.
- Hardware acceleration.
- Native integration.

Challenges:

- Native libraries.
- Kotlin/JVM bindings.
- Packaging.
- Native ABI compatibility.
- Platform-specific rendering integration.

### VLC

Advantages to investigate:

- Mature media support.
- Cross-platform availability.
- Broad codec support.
- Established native interfaces.

Challenges:

- Native distribution.
- UI integration.
- Dependency size.
- Platform-specific packaging.

Do not commit to either player until a proof of concept has been built on Linux and Windows.

## 9.3 Playback tests

Test:

- HTTP streams.
- HLS.
- DASH where supported.
- MP4.
- MKV.
- Subtitle tracks.
- Audio tracks.
- Playback seeking.
- Fullscreen.
- Hardware acceleration.
- Playback errors.
- Resource cleanup.

Use legally distributable test media.

---

# 10. Upstream Synchronization Strategy

This requirement must influence the entire repository design.

## 10.1 Git strategy

Use a downstream fork with an official upstream remote.

Conceptual configuration:

```bash
git remote add upstream \
  https://github.com/recloudstream/cloudstream.git

git remote add origin \
  https://github.com/OWNER/cloudstream-desktop.git

git fetch upstream
git fetch origin
```

Use explicit branch conventions:

- `main`: stable downstream integration.
- `upstream-sync`: integration of upstream changes.
- `feature/*`: desktop functionality.
- `fix/*`: desktop-specific fixes.
- `release/*`: release preparation.

The exact merge/rebase policy should be documented and consistently followed.

## 10.2 Do not mirror the entire ecosystem unnecessarily

Do not automatically add every official repository as a Git submodule.

Prefer this order:

1. Official published dependency/artifact.
2. Direct upstream module integration.
3. Git dependency pinned to a commit.
4. Git submodule when independent source tracking is genuinely useful.
5. A maintained fork only when a necessary downstream patch cannot be avoided.

Do not use floating dependency versions for critical production components.

Pin versions or commit hashes and update them deliberately.

## 10.3 Keep a downstream patch register

Create:

`docs/UPSTREAM_PATCHES.md`

For every modification to upstream code, document:

- Original repository.
- Original file.
- Upstream commit.
- Downstream change.
- Reason.
- Whether the change can be contributed upstream.
- Whether the patch can eventually be removed.

The desired number of permanent upstream patches should be as small as possible.

## 10.4 Automated upstream synchronization

Create a GitHub Actions workflow that:

1. Checks for upstream changes.
2. Fetches the latest upstream commit.
3. Creates or updates an upstream synchronization branch.
4. Merges or rebases according to the documented policy.
5. Runs compilation.
6. Runs unit tests.
7. Runs plugin compatibility tests.
8. Runs Linux and Windows build checks.
9. Reports conflicts and failures.

Do not automatically publish a release just because an upstream merge succeeded.

Require successful validation and an explicit release process.

## 10.5 Compatibility gates

Every upstream synchronization must check:

- Build compatibility.
- Public plugin API compatibility.
- Dependency changes.
- Database migrations.
- Shared model changes.
- Platform interface changes.
- Extension loading.
- Playback integration.
- Linux and Windows builds.

---

# 11. User Interface Direction

Use Compose Multiplatform.

However, do not simply reproduce an Android phone interface on desktop.

Design an actual desktop experience while preserving CloudStream's familiar workflows.

## 11.1 Main navigation

Proposed navigation:

- Home.
- Discover.
- Search.
- Extensions.
- Downloads.
- Bookmarks.
- History.
- Settings.

This is an initial desktop navigation proposal, not a requirement to duplicate every screen immediately.

## 11.2 Desktop-specific behavior

Support:

- Resizable windows.
- Keyboard navigation.
- Mouse interaction.
- Context menus.
- Native file dialogs.
- Multiple window sizes.
- Fullscreen playback.
- Desktop notifications.
- Persistent settings.
- Appropriate loading and error states.

## 11.3 MVI

Follow the upstream direction toward MVI.

Conceptually:

```kotlin
data class HomeState(
    val isLoading: Boolean,
    val items: List<ContentItem>,
    val error: String?
)

sealed interface HomeEvent {
    data object Refresh : HomeEvent
    data class Search(val query: String) : HomeEvent
}
```

Use immutable state and explicit UI events.

The actual state and event structures should be aligned with upstream rather than independently invented.

---

# 12. Data, Storage and Downloads

## 12.1 Storage

Use native desktop storage conventions.

Investigate:

- Linux XDG directories.
- Windows application data directories.
- User-selected download directories.
- Cache directories.
- Database storage.
- Extension storage.
- Configuration files.

Keep storage paths out of shared business logic.

## 12.2 Database

First investigate the current upstream database implementation.

Determine:

- Whether it is reusable on desktop.
- Whether it relies on Android-specific APIs.
- Whether migrations can be shared.
- Whether desktop requires an alternate driver.
- Whether data models are shared.

Do not introduce a new database solely because desktop is a new platform.

## 12.3 Downloads

Design a platform-independent download contract.

Platform implementations should handle:

- Destination paths.
- File creation.
- Progress reporting.
- Cancellation.
- Resume support where possible.
- Error handling.
- Cleanup.

Preserve upstream download behavior where it is reusable.

---

# 13. Testing Strategy

Testing must be part of the architecture from the beginning.

## 13.1 Unit tests

Test:

- Business logic.
- Content models.
- Serialization.
- Repository logic.
- MVI state transitions.
- Plugin metadata.
- Extension discovery.
- URL handling.

## 13.2 Integration tests

Test:

- Loading official plugin artifacts.
- Calling provider interfaces.
- Networking.
- HTML parsing.
- Extraction.
- Repository updates.
- Database operations.
- Download management.

## 13.3 Platform tests

Run separate checks for:

- Linux.
- Windows.

Test native media playback, filesystem operations, notifications and packaging independently.

## 13.4 Regression tests

Maintain a set of known-good upstream plugin artifacts.

Every meaningful upstream synchronization should execute these compatibility tests.

Never assume that a successful compilation proves the application works.

---

# 14. Build and Distribution

## Linux

Investigate:

- AppImage.
- Flatpak.
- Native packages such as DEB and RPM.
- Arch Linux packaging where practical.

Consider system libraries, native player dependencies, filesystem conventions and desktop integration.

## Windows

Investigate:

- MSI.
- EXE installers.
- Portable ZIP distribution.

Test native library loading, application data paths, file associations and installer upgrades.

## Cross-platform release requirements

- Reproducible versioning.
- Clear dependency licensing.
- Bundled native library inventory.
- Upgrade behavior.
- Uninstall behavior.
- Crash logging.
- Release signatures where practical.

Do not bundle native dependencies without reviewing their redistribution licenses.

---

# 15. Development Phases

Do not implement the entire application at once.

Each phase must have measurable acceptance criteria.

## Phase 0 — Clean project and upstream audit

**Goal:** Understand what already exists before creating the architecture.

Tasks:

1. Create a fresh downstream repository.
2. Configure the upstream remote.
3. Enumerate all official organization repositories.
4. Audit the main CloudStream project.
5. Audit the library and shared modules.
6. Inspect desktopApp.
7. Audit Gradle tooling.
8. Audit official extensions.
9. Investigate the supporting repositories.
10. Build a dependency graph.
11. Document all Android dependencies.
12. Document all compatibility risks.

Deliverables:

- `ECOSYSTEM_AUDIT.md`
- `DEPENDENCY_GRAPH.md`
- `PLUGIN_COMPATIBILITY.md`
- `ANDROID_DEPENDENCIES.md`
- `ARCHITECTURE_DECISIONS.md`

Acceptance criteria:

- Every relevant upstream repository has been classified.
- Actual source files have been inspected.
- Existing desktop work has been evaluated.
- No implementation has been started based on assumptions.

## Phase 1 — Architecture and build foundation

**Goal:** Establish a minimal desktop application that uses upstream code.

Tasks:

1. Configure Gradle.
2. Establish supported Kotlin and Compose versions.
3. Integrate the selected upstream modules.
4. Create the desktop application entry point.
5. Configure Linux and Windows build targets.
6. Establish dependency injection.
7. Configure logging.
8. Create basic CI.
9. Verify reproducible builds.

Acceptance criteria:

- Application builds on Linux.
- Application builds on Windows.
- Desktop application launches.
- Upstream modules compile without unnecessary modifications.
- Android builds remain unaffected if shared source changes are introduced.

## Phase 2 — Platform abstraction

**Goal:** Replace required Android functionality with actual desktop implementations.

Tasks:

1. Inventory Android dependencies.
2. Define platform service contracts.
3. Implement filesystem services.
4. Implement preferences.
5. Implement native dialogs.
6. Implement notifications.
7. Implement application lifecycle.
8. Implement download storage.

Acceptance criteria:

- No fake Android APIs are required for desktop operation.
- Desktop services work on both target platforms.
- Platform-specific code remains isolated.

## Phase 3 — Plugin runtime

**Goal:** Execute real CloudStream extensions.

Tasks:

1. Integrate the official plugin API.
2. Investigate extension packaging.
3. Implement plugin discovery.
4. Implement plugin loading.
5. Implement dependency resolution.
6. Implement lifecycle handling.
7. Implement error reporting.
8. Test official extensions.
9. Document unsupported APIs.

Acceptance criteria:

- At least one real official JVM-compatible plugin loads.
- Provider methods execute successfully.
- Plugin metadata is recognized.
- Failure cases are reported clearly.
- Existing plugin interfaces are preserved.

## Phase 4 — Core application functionality

**Goal:** Make the desktop application useful without depending on the full UI.

Tasks:

1. Content discovery.
2. Provider search.
3. Content details.
4. Episode retrieval.
5. Source extraction.
6. Bookmarks.
7. History.
8. Repository management.
9. Settings persistence.

Acceptance criteria:

- A compatible extension can provide content.
- Users can search and browse.
- Content details and episodes work.
- Sources can be extracted.
- User data persists across restarts.

## Phase 5 — Desktop user interface

**Goal:** Provide a polished desktop experience.

Tasks:

1. Main navigation.
2. Home screen.
3. Search screen.
4. Content details.
5. Extension management.
6. Downloads screen.
7. History and bookmarks.
8. Settings.
9. Responsive desktop layouts.
10. Keyboard shortcuts.

Acceptance criteria:

- Core functionality is accessible through the UI.
- UI state is consistent.
- Window resizing works.
- Keyboard and mouse interactions work.

## Phase 6 — Media playback

**Goal:** Implement real playback on both operating systems.

Tasks:

1. Compare libmpv and VLC.
2. Build a Linux proof of concept.
3. Build a Windows proof of concept.
4. Define the player adapter.
5. Integrate source selection.
6. Integrate subtitles.
7. Integrate audio tracks.
8. Add fullscreen.
9. Add playback state persistence.
10. Test native packaging.

Acceptance criteria:

- A real CloudStream extracted source can be played.
- Playback works on both operating systems.
- Subtitle and audio selection work where supported.
- Player resources are released correctly.

## Phase 7 — Ecosystem integration and polish

**Goal:** Complete the application experience.

Tasks:

1. Community repository management.
2. Extension update handling.
3. Download management.
4. Tracking integrations where reusable.
5. Error reporting.
6. Performance optimization.
7. Accessibility.
8. Settings migration.
9. Packaging.
10. Documentation.

## Phase 8 — Upstream synchronization and release

**Goal:** Make the project maintainable long-term.

Tasks:

1. Automate upstream checks.
2. Establish synchronization workflows.
3. Add ABI compatibility checks.
4. Add extension regression tests.
5. Add Linux and Windows CI.
6. Document release procedures.
7. Audit licenses.
8. Publish initial releases.

Acceptance criteria:

- Upstream changes can be integrated through a documented workflow.
- Regression tests detect breaking changes.
- Linux and Windows builds are reproducible.
- Downstream patches are documented.

---

# 16. Repository and Documentation Governance

Maintain these documents from the beginning:

| Document | Responsibility |
|---|---|
| README.md | Project overview and setup |
| ARCHITECTURE.md | System architecture |
| ECOSYSTEM_AUDIT.md | Official repository inventory |
| DEPENDENCY_GRAPH.md | Dependency relationships |
| UPSTREAM_SYNC.md | Upstream integration |
| UPSTREAM_PATCHES.md | Downstream patches |
| PLUGIN_COMPATIBILITY.md | Plugin support |
| PLATFORM_ADAPTERS.md | Platform-specific functionality |
| BUILDING.md | Build instructions |
| TESTING.md | Test procedures |
| ROADMAP.md | Implementation progress |
| SECURITY.md | Plugin and application security |
| LICENSES.md | Third-party licensing |

Architecture changes should be documented through short Architecture Decision Records (ADRs).

For example:

`docs/adr/0001-kotlin-compose-desktop.md`

Each ADR should describe:

- Context.
- Problem.
- Decision.
- Alternatives.
- Consequences.
- Revisit conditions.

---

# 17. Engineering Rules for AI Coding Agents

AI agents may assist with implementation, code review and investigation.

However, this project must not become a collection of automatically generated modules with unclear architecture.

Follow these rules:

1. Read the architecture documentation before modifying code.
2. Inspect upstream implementation before implementing functionality.
3. Never invent upstream APIs.
4. Never create compatibility stubs without understanding their runtime behavior.
5. Do not duplicate existing business logic.
6. Do not introduce unnecessary dependencies.
7. Do not rewrite modules merely to make the code look cleaner.
8. Do not change plugin APIs without explicit compatibility analysis.
9. Do not perform broad refactors unrelated to the current task.
10. Add tests for new functionality.
11. Document upstream modifications.
12. Explain platform-specific decisions.
13. Do not claim Windows compatibility based only on a Linux build.
14. Do not claim plugin compatibility without testing actual artifacts.
15. Do not silently discard unsupported functionality.
16. Preserve existing behavior unless a deliberate change is approved.

For every implementation task, agents must provide:

- Problem statement.
- Existing upstream implementation.
- Proposed solution.
- Files to modify.
- Upstream impact.
- Platform impact.
- Tests.
- Known limitations.

Agents must not begin large implementation tasks until the relevant architecture decisions have been reviewed.

---

# 18. Initial Definition of Done

The project should not be considered a successful desktop port merely because it launches.

A meaningful first stable release should satisfy these requirements:

### Application

- [ ] Runs on Linux.
- [ ] Runs on Windows.
- [ ] Has persistent settings.
- [ ] Has desktop-native navigation.
- [ ] Handles errors and logging.

### CloudStream integration

- [ ] Reuses the official plugin API.
- [ ] Preserves compatible JVM extensions.
- [ ] Supports extension repositories.
- [ ] Supports plugin installation and updates.
- [ ] Supports content browsing and searching.
- [ ] Supports extraction.

### Playback

- [ ] Plays actual extracted sources.
- [ ] Supports subtitles where available.
- [ ] Supports audio-track selection where available.
- [ ] Supports fullscreen.
- [ ] Cleans up native resources.

### Data

- [ ] Bookmarks persist.
- [ ] Watch history persists.
- [ ] Downloads are managed.
- [ ] Data directories follow platform conventions.

### Maintainability

- [ ] Upstream synchronization is documented.
- [ ] Downstream patches are tracked.
- [ ] Compatibility tests exist.
- [ ] Linux CI passes.
- [ ] Windows CI passes.
- [ ] Licensing is documented.

---

# 19. Final Architectural Decisions

The following are the starting architectural decisions for this project.

| Decision | Direction |
|---|---|
| Foundation | Official CloudStream ecosystem |
| Primary language | Kotlin |
| Shared architecture | Kotlin Multiplatform where practical |
| Desktop runtime | JVM |
| UI | Compose Multiplatform |
| Plugin system | Preserve official CloudStream API |
| Networking | Reuse NiceHttp where compatible |
| Extension infrastructure | Reuse official repository format |
| Playback | Evaluate libmpv and VLC |
| Platform integration | Separate Linux and Windows adapters |
| Git strategy | Downstream fork with upstream remote |
| Synchronization | Automated checks and controlled merges |
| Rust | Optional isolated native components only |
| Reimplementation | Avoid unless technically necessary |

These are architectural starting points. Actual dependency integration and module boundaries must be validated against the current upstream source.

---

# 20. Immediate Next Steps

Do not begin by implementing the UI, player or plugin manager.

Start with the following sequence:

1. Create a completely fresh repository.
2. Add the official CloudStream repository as `upstream`.
3. Record the exact upstream commit being audited.
4. Inspect the complete Gradle project structure.
5. Inspect `library`, `shared` and `desktopApp`.
6. Enumerate all public repositories in the official organization.
7. Trace dependencies between the repositories.
8. Identify existing JVM-compatible modules.
9. Identify Android-only dependencies.
10. Build the complete ecosystem compatibility report.
11. Review the proposed architecture.
12. Only then start Phase 1.

**The first milestone is a verified architecture, not a running desktop UI.**

The project should grow from a small, well-understood foundation rather than another large rewrite.

---

# References

## Official organization

https://github.com/recloudstream

## Main application

https://github.com/recloudstream/cloudstream

## Architecture migration

https://github.com/recloudstream/cloudstream/blob/master/COMPOSE.md

## Shared architecture

https://github.com/recloudstream/cloudstream/tree/master/shared

## Plugin API

https://github.com/recloudstream/cloudstream/tree/master/library

## Desktop starter

https://github.com/recloudstream/cloudstream/tree/master/desktopApp

## Extension build tooling

https://github.com/recloudstream/gradle

## Official extensions

https://github.com/recloudstream/extensions

## Community repository index

https://github.com/recloudstream/cs-repos

## Networking

https://github.com/recloudstream/NiceHttp

## Anime database

https://github.com/recloudstream/anime-db

## Documentation

https://github.com/recloudstream/csdocs

---

**End of specification**

**Guiding principle: Build a desktop platform for CloudStream, not a competing implementation of CloudStream.**
