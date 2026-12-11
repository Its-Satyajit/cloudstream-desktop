# Multi-kernel reproduction of landlock fd-hygiene evidence

Status: ready-for-agent
Type: task

The landlock fd-hygiene guarantee (wrapper-injected host fds closed by
`landlock_exec` before exec; inherited fds unusable inside the worker) is verified on
one environment only: kernel `7.3.8-1-cachyos`, bwrap + systemd-run, JDK 21.

Before claiming portability of the fd-isolation evidence (docs M3.3g / security
verification report), reproduce:

- `WorkerLandlockEnforcementTest` (full class, incl. `fd_audit` content-based check)
- `WorkerFdAuditTest` (real inherited fds: file, dir, TCP, Unix, listeners)

on at least: an LTS kernel line (e.g. 6.1/6.6/6.12), and one older Landlock ABI
(v1-only kernel, e.g. 5.13-era) to exercise the `abi >= 2/3/5` feature-gating paths in
`scripts/landlock_exec.c`.

Acceptance: matrix of kernel × test results recorded in this file's `## Answer` and
summarized in ROADMAP S0/S10 evidence notes. Any `FD_READ_*_OK` with `marker=true` is
a P0 security regression, not a flake.

Blocked by: nothing.
