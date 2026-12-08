package com.example.cloudstream.desktop.worker

enum class WorkerNetworkMode {
    /** Default. Worker netns has no external network (`--unshare-net`). */
    DISABLED,
    /** Explicit opt-in. Worker keeps --unshare-net but gets a single restricted HTTP proxy channel. */
    RESTRICTED_PUBLIC_PROXY,
}
