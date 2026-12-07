package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.StreamSource

object PlaybackSourceSelector {
    fun select(sources: List<StreamSource>, preferredQuality: String?): StreamSource? {
        if (sources.isEmpty()) return null
        val pref = preferredQuality?.trim().orEmpty()
        if (pref.isEmpty()) return sources.first()
        val byName = sources.firstOrNull { it.name.contains(pref, ignoreCase = true) }
        if (byName != null) return byName
        val prefNum = pref.filter { it.isDigit() }.toIntOrNull()
        if (prefNum != null) {
            val byQuality = sources.firstOrNull { it.quality == prefNum }
            if (byQuality != null) return byQuality
        }
        return sources.first()
    }
}
