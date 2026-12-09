# 03 - Host process manager

Status: ready-for-agent
Type: task

## Description
Implement WorkerProcessManager on desktop/host side:
- Explicit Java executable resolution
- ProcessBuilder with separate args
- stdin/stdout protocol streams, concurrent stderr drain
- HELLO handshake + protocol validation
- State tracking, shutdown, timeout, termination escalation, cleanup
- Bounded diagnostic output capture

## Acceptance
- Launches real worker JVM process.
- Detects crash/timeout/incompatible protocol/malformed response.
- No leaked processes.
