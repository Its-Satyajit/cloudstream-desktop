# 04 - Lifecycle tests and doc updates

Status: ready-for-agent
Type: task

## Description
Add integration tests covering required lifecycle/failure cases. Update roadmap and security design docs.

## Acceptance
- Required test cases pass.
- ./gradlew :desktopApp:test --tests DexCompatibilityAdapterTest passes
- ./gradlew :plugin-worker:test passes
- ./gradlew build passes
