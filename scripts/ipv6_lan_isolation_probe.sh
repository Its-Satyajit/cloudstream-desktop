#!/usr/bin/env bash
set -euo pipefail
# M3.3k reproducible IPv6 LAN isolation probe (disposable privileged Linux VM/CI).
# Creates isolated veth+ULA topology, starts harmless listener, then asks operator to
# run worker probe against the host-side ULA address. Does NOT modify real host network.
# Requires: ip, python3, CAP_NET_ADMIN in a userns or root.

if [[ "${1:-}" != "--run" ]]; then
  echo "Usage: $0 --run (inside disposable VM/CI)."
  echo "Creates temp netns+veth pair with ULA IPv6, verifies host-side listener,"
  echo "prints target address for worker sandbox probe, then cleans up."
  exit 2
fi

NS="cs-ipv6-probe-$$"
VETH_H="vethh$$"
VETH_W="vethw$$"
ADDR_H="fd00:cs::1" # placeholder - replaced below
ADDR_H="fd00:1::1"
ADDR_W="fd00:1::2"
cleanup() { ip netns del "$NS" 2>/dev/null || true; ip link del "$VETH_H" 2>/dev/null || true; }
trap cleanup EXIT

ip netns add "$NS"
ip link add "$VETH_H" type veth peer name "$VETH_W"
ip link set "$VETH_W" netns "$NS"
ip addr add "$ADDR_H/64" dev "$VETH_H"
ip link set "$VETH_H" up
ip -n "$NS" addr add "$ADDR_W/64" dev "$VETH_W"
ip -n "$NS" link set "$VETH_W" up
ip -n "$NS" link set lo up

# harmless listener on host side
python3 - <<PY &
import socket, os
s=socket.socket(socket.AF_INET6, socket.SOCK_STREAM)
s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(("fd00:1::1", 9099, 0, 0))
s.listen(1)
print("LISTENING fd00:1::1 9099", flush=True)
s.accept()
PY
sleep 1
echo "Host-side IPv6 listener ready at [fd00:1::1]:9099"
echo "Run sandboxed worker probe connect to [fd00:1::1]:9099; expected DENIED/no route."
echo "UNVERIFIED until executed in suitable privileged environment."
wait || true
