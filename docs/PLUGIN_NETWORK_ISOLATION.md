# Plugin Worker Network Isolation (M3.3c)

## Current policy (M3.3c)

- Sandbox profile: `linux-bubblewrap/m3.3c-v1`
- Network: **disabled**.
- Mechanism: Bubblewrap `--unshare-net` (separate network namespace). Host network namespace is not shared.
- Host loopback services are not reachable from worker namespace (verified by integration test against host 127.0.0.1 test server).

## What was verified

- Sandboxed worker could not connect to a host-side loopback TCP test server (`CONNECT_DENIED`).
- IPC over inherited stdin/stdout pipes still functioned.

## Not verified / not implemented

- External internet egress blocking beyond namespace isolation was not separately exercised with a real external endpoint (namespace isolation makes it unreachable in principle; test used loopback control).
- No DNS filtering, no proxy, no per-domain allowlist.

## Future problem

CloudStream extensions commonly need network access for catalog/search/stream resolution. M3.3c's no-network policy is safe but functionally limiting. Future design must provide host-mediated network capability (explicit allowlist/proxy), per-plugin policy, auditing, and no ambient credential leakage.

## M3.3g1 Note

No network behavior change. Existing netns deny-all remains; full M3.3g3 network matrix still pending.

## M3.3g3 Verification

`WorkerNetworkIsolationTest` (Linux bwrap netns) passed:
- loopback IPv4 denied; loopback IPv6 denied (`[::1]:9` connection refused)
- host LAN IPv4 denied (192.168.1.45:9 => Network is unreachable)
- external IPv4 literal denied (1.1.1.1:443 => Network is unreachable)
- external IPv6 literal denied ([2606:4700:4700::1111]:443 => Network is unreachable)
- DNS UDP denied (1.1.1.1:53 => Network is unreachable)
- DNS TCP denied (1.1.1.1:53 => Network is unreachable)
- only `lo` interface visible; `/proc/net/route` header-only; IPv6 routes lo-only

UNVERIFIED: host LAN IPv6 (no non-loopback IPv6 on host). No proxy mode added.
