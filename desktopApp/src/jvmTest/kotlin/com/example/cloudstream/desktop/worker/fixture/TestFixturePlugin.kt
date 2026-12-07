package com.example.cloudstream.desktop.worker.fixture

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.plugins.BasePlugin

class TestFixturePlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(TestFixtureProvider())
    }
}

class TestFixtureProvider : MainAPI() {
    override var name = "TestFixtureProvider"
    override var mainUrl = "https://fixture.local"
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Movie)

    override suspend fun search(query: String): List<SearchResponse>? {
        val pid = ProcessHandle.current().pid()
        return listOf(
            newMovieSearchResponse(
                name = "Fixture match for $query",
                url = "https://fixture.local/item/${query.trim().ifEmpty { "empty" }}?pid=$pid",
                type = TvType.Movie,
            ) {
                this.year = 2026
            }
        )
    }
}
