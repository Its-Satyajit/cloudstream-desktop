# 01 - Architecture and protocol docs

Status: ready-for-agent
Type: task

## Description
Inspect existing plugin architecture and create:
- docs/M3_3_PLUGIN_WORKER_IMPLEMENTATION.md
- docs/PLUGIN_WORKER_IPC_PROTOCOL.md
Keep consistent with actual code. Document host/worker responsibilities, module deps, launch strategy, lifecycle, protocol, errors, security limitations, deferred work.

## Acceptance
- Docs exist and match implemented protocol/framing and lifecycle.
- Security limitations explicitly state "not a security sandbox".
