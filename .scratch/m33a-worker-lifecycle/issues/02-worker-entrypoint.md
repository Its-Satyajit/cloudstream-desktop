# 02 - Worker entry point

Status: ready-for-agent
Type: task

## Description
Implement minimal executable worker main:
- Read frames from stdin, write to stdout, logs only to stderr
- HELLO handshake using existing DTOs/WorkerFraming
- Handle SHUTDOWN
- Structured errors for unsupported ops / malformed requests
- Clear lifecycle state; no banners on stdout

## Acceptance
- Worker can be launched as a JVM process and completes handshake.
- Unsupported ops return structured NOT_IMPLEMENTED/UNSUPPORTED errors.
