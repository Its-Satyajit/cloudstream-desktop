package com.example.cloudstream.archiveorg

import com.lagradost.cloudstream3.plugins.BasePlugin

class ArchiveOrgPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(ArchiveOrgProvider())
    }
}
