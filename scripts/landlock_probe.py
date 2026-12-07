#!/usr/bin/env python3
import ctypes, ctypes.util, errno, json, os, platform

# landlock_create_ruleset(NULL, 0, LANDLOCK_CREATE_RULESET_VERSION)
LANDLOCK_CREATE_RULESET_VERSION = 1
SYS_landlock_create_ruleset = {
    ('x86_64',): 444,
    ('aarch64',): 444,
}.get((platform.machine(),))
libc = ctypes.CDLL(ctypes.util.find_library('c'), use_errno=True)

def probe():
    if SYS_landlock_create_ruleset is None:
        return {"supported": False, "reason": "unknown_arch", "machine": platform.machine()}
    abi = libc.syscall(SYS_landlock_create_ruleset, None, 0, LANDLOCK_CREATE_RULESET_VERSION, use_errno=True)
    err = ctypes.get_errno()
    if abi >= 0:
        return {"supported": True, "abi": int(abi)}
    return {"supported": False, "errno": int(err), "error": os.strerror(err)}

if __name__ == '__main__':
    print(json.dumps(probe()))
