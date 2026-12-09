package com.lagradost.cloudstream3.plugins

import android.content.Context

/**
 * Minimal worker-side compat for upstream CloudStream Plugin (v4.9.1 ABI shape).
 *
 * Upstream Plugin extends BasePlugin and adds Context-aware load(). We provide only
 * the binary-compatible surface needed by converted plugins; no Resources, UI
 * settings, or VideoClickAction registration.
 */
abstract class Plugin : BasePlugin() {
    /**
     * Called when a plugin is loaded. Falls back to no-arg load() like upstream.
     */
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }
}
