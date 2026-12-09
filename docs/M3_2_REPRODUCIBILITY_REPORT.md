# M3.2 Reproducibility Report

Date: 2026-12-07  
Branch: `experiment/dex2jvm-spike`  
Baseline: `a8142fd50f34fcc02bc9518ee0ffb7c33ca8d9e7` (M3.1)

## Environment

| Item | Value |
|---|---|
| OS/arch | Linux x86_64 (CachyOS, kernel 7.3.7-2-cachyos) |
| JDK | OpenJDK 27.0.1.1 (build 27.0.1.1) |
| Gradle | 9.6.0 (wrapper, project default) |
| Kotlin | 2.2.0 (project) |
| dex2jvm source | `https://github.com/kksimp/dex2jvm.git` commit `6041373` ("Merge pull request #5 from kksimp/claude/project-thread-5puff4") |
| dex2jvm jar SHA-256 | `0c5722df42faa5fb851b601fc0a5e80520dff84366c8c7f0eb70309fcd597965` |

## Source artifacts (official extensions repo)

Manifest: `https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json` -> `https://raw.githubusercontent.com/recloudstream/extensions/builds/plugins.json`

| Artifact | Version | Size (bytes) | SHA-256 |
|---|---:|---:|---|
| DailymotionProvider.cs3 | v4 | 11472 | `9036525a64e8b3c8fe04f94e9fe89a744c13d69af684ed0d2ad2a7eb0f332cd9` |
| DailymotionProvider.jar (companion) | v4 | 49791 | `542c325f2e1e1f61db60952d161325b62ff58712b1b2020e6df50727fdd03bf2` |
| InternetArchiveProvider.cs3 | v1 | 28037 | `54f3de560bebeff2e4a10d1163f6146313c59061d21c3a230125611f01b531eb` |
| InternetArchiveProvider.jar (companion) | v1 | 125513 | `765f2f7664630c343420019ee86345451f5c950177b0f0319623282bde9bd58f` |
| DailymotionProvider.classes.dex | - | 26036 | `7629717b150a4f98f53d8fcf8e1455007a7cd5fbe02ef562d32cbadda7fc3124` |
| InternetArchiveProvider.classes.dex | - | 67456 | `b77e9c347af16fa0e1f8b72c5cf2b0ef60f8ae58cb02e3785f23d004574aabcd` |

## Commands

```bash
# Build dex2jvm
git clone --depth 1 https://github.com/kksimp/dex2jvm.git /tmp/dex2jvm
(cd /tmp/dex2jvm && bash build.sh)

# Convert (manual spike)
unzip -p /tmp/cs-ext/DailymotionProvider.cs3 classes.dex > /tmp/cs-ext/DailymotionProvider.classes.dex
java -jar /tmp/dex2jvm/build/dex2jvm.jar /tmp/cs-ext/DailymotionProvider.classes.dex /tmp/cs-ext/DailymotionProvider.dex2jvm.jar
# [dex2jvm] 14 classes -> ... in 157 ms

unzip -p /tmp/cs-ext/InternetArchiveProvider.cs3 classes.dex > /tmp/cs-ext/InternetArchiveProvider.classes.dex
java -jar /tmp/dex2jvm/build/dex2jvm.jar /tmp/cs-ext/InternetArchiveProvider.classes.dex /tmp/cs-ext/InternetArchiveProvider.dex2jvm.jar
# [dex2jvm] 33 classes -> ... in 206 ms

# Gated adapter integration test (M3.1 adapter path)
DEX2JVM_SPIKE_DIR=/tmp/cs-ext \
DEX2JVM_CMD="java -jar /tmp/dex2jvm/build/dex2jvm.jar" \
./gradlew :desktopApp:test --tests Dex2JvmAdapterSpikeTest
```

## Gated test result

`Dex2JvmAdapterSpikeTest` (2 tests): **PASS** (BUILD SUCCESSFUL, 8s, 1 task executed) when run with the env vars above.

Covers:
- DailymotionProvider.cs3: preflight accept -> converter invoked -> converted jar staged with sibling .cs3 manifest -> existing `JvmPluginLoader` loads -> provider registered (`Dailymotion`) -> `getMainPage(Popular,1)` non-empty -> `search("music",1)` non-empty.
- InternetArchiveProvider.cs3: same adapter path -> provider registered (`Internet Archive`) -> `search("night of the living dead",1)` non-empty.

## Reproduction notes

- The gated test expects `DEX2JVM_SPIKE_DIR` to contain `DailymotionProvider.cs3` and `InternetArchiveProvider.cs3` (exact names). It passes `DEX2JVM_CMD` split by whitespace to `Dex2JvmToolRunner` which appends `<source> <output>`.
- Test uses isolated temp staging/cache dirs; it does not modify source artifacts.
- A preflight false positive was found during reproduction: `dalvik.annotation.*` DEX metadata annotations (`EnclosingClass`, `InnerClass`, `Signature`, etc.) were flagged by the `Ldalvik/` forbidden prefix. Fixed by narrowing to `Ldalvik/system/` and `Ldalvik/bytecode/`; full build remained green.

## Cache reuse/invalidation

- Cache reuse: covered by unit test `adapter_usesCache_andLoadsConvertedJar` (fake converter called once; second load uses cached jar). Also by `cache_reusesAndInvalidates`.
- Cache invalidation: covered by `cache_reusesAndInvalidates` (different source hash / converter version => miss).
- Real-converter cache-hit path is exercised by adapter code; not separately timed in gated integration test (test uses fresh temp cache).

## Limitations

- Only 2 official extensions executed (small, non-representative sample).
- No WebView/Android-API/resource/multidex extension executed.
- Network-dependent provider operations (real HTTP); results depend on upstream service availability.
- Dailymotion `loadLinks` returned 0 links in earlier spike due extractor schema drift (not translation failure) — not re-asserted in this gated test.
