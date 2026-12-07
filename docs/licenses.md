# License Inventory (Draft)

This is a working inventory for release preparation. It is **not a legal opinion**.
Before publishing a release, verify transitive dependency licenses and include required notices in distributable artifacts.

## Project

- CloudStream Desktop (this repository): license file not yet established in repo; define project license before release.
- Upstream CloudStream (recloudstream/cloudstream): review upstream license/NOTICE obligations before distributing derivative work. The `library/` module contains code ported from upstream v4.9.1.

## Declared build dependencies

| Dependency | Version (declared) | Module(s) | License (verify) |
|---|---:|---|---|
| Kotlin stdlib / Kotlin Gradle plugins | 2.2.0 | all | Apache-2.0 (verify) |
| JetBrains Compose Multiplatform | 1.8.2 | desktopApp | Apache-2.0 (verify) |
| kotlinx-coroutines | 1.9.0 | shared/platform/desktopApp/library | Apache-2.0 (verify) |
| kotlinx-serialization-json | 1.9.0 | shared/platform/desktopApp/library | Apache-2.0 (verify) |
| kotlinx-datetime | 0.6.2 | shared/library | Apache-2.0 (verify) |
| kotlinx-io-core | 0.6.0 | library | Apache-2.0 (verify) |
| kotlinx-atomicfu | 0.33.0 | library | Apache-2.0 (verify) |
| Ktor HTTP | 3.5.0 | library | Apache-2.0 (verify) |
| NiceHttp (Blatzar/NiceHttp) | 0.4.18 | library | Verify upstream license |
| NewPipeExtractor (TeamNewPipe) | v0.26.3 | library | GPL-3.0 (verify; compatibility review required before distribution) |
| Rhino (Mozilla) | 1.8.1 | library | MPL-2.0 (verify) |
| Jsoup | 1.22.1 | library | MIT (verify) |
| ksoup (Fleeksoft) | 0.2.6 | library | Verify upstream license |
| Jackson module-kotlin | 2.13.1 | library | Apache-2.0 (verify) |
| androidx.annotation | 1.9.1 | library | Apache-2.0 (verify) |
| cryptography-kotlin (whyoleg) | 0.6.0 | library | Apache-2.0 (verify) |
| JUnit Jupiter | 5.10.0 | tests | EPL-2.0 (verify) |
| Gradle | 9.6.0 wrapper | build | Apache-2.0 (verify) |

## Native/runtime components (packaging-time)

| Component | Status | License (verify) |
|---|---|---|
| libmpv / mpv | Not bundled/verified in repo; adapter scaffold only | verify (GPL/LGPL build options matter) |
| VLC / libVLC | Not bundled/verified in repo; adapter scaffold only | verify (LGPL/GPL components matter) |
| FFmpeg (if used by packaged player) | Not bundled/verified | verify codec/build/license obligations |

## Required before release

- [ ] Confirm project license and add root `LICENSE`.
- [ ] Confirm upstream CloudStream license obligations for ported code.
- [ ] Run a Gradle dependency license report (or equivalent) including transitive deps.
- [ ] Review NewPipeExtractor GPL compatibility with intended distribution/license.
- [ ] Review libmpv/VLC/FFmpeg redistribution terms for chosen binaries/codecs.
- [ ] Include third-party notices in installers/AppImage.
