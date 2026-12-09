package com.example.cloudstream.desktop.worker.fixture

import com.lagradost.cloudstream3.plugins.BasePlugin

class FailingInitPlugin : BasePlugin() {
    override fun load() {
        error("boom: init failure")
    }
}
