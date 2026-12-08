package com.example.cloudstream.desktop.ui

import com.example.cloudstream.content.ContentType
import com.example.cloudstream.content.EpisodeInfo
import com.example.cloudstream.content.MediaDetail
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeScreenLogicTest {
    @Test
    fun normalizeSearchQuery_trimsWhitespace() {
        assertEquals("night of the living dead", normalizeSearchQuery("  night of the living dead  "))
        assertEquals("", normalizeSearchQuery("   "))
        assertEquals("", normalizeSearchQuery(""))
    }

    @Test
    fun shouldApplySearchResult_onlyLatestRequestWins() {
        assertTrue(shouldApplySearchResult(3, 3))
        assertFalse(shouldApplySearchResult(2, 3))
        assertFalse(shouldApplySearchResult(4, 3))
    }

    @Test
    fun episodeLabel_formatsSeasonEpisodeAndName() {
        assertEquals("S1E2 · Pilot", episodeLabel(EpisodeInfo(id = "1", name = "Pilot", season = 1, episode = 2)))
        assertEquals("S1E2", episodeLabel(EpisodeInfo(id = "1", season = 1, episode = 2)))
        assertEquals("Pilot", episodeLabel(EpisodeInfo(id = "1", name = "Pilot")))
        assertEquals("Episode", episodeLabel(EpisodeInfo(id = "1")))
    }

    @Test
    fun hasNavigableEpisodes_falseForSyntheticSingleMovieEpisode() {
        val movie = MediaDetail(
            id = "m1",
            name = "Movie",
            url = "u",
            apiName = "p",
            type = ContentType.MOVIE,
            episodes = listOf(EpisodeInfo(id = "m1", name = "Movie", data = "https://example.com/video.mp4"))
        )
        assertFalse(hasNavigableEpisodes(movie))
    }

    @Test
    fun hasNavigableEpisodes_trueForRealEpisodes() {
        val series = MediaDetail(
            id = "s1",
            name = "Series",
            url = "u",
            apiName = "p",
            type = ContentType.TV_SERIES,
            episodes = listOf(
                EpisodeInfo(id = "e1", name = "Part 1", season = 1, episode = 1, data = "d1"),
                EpisodeInfo(id = "e2", name = "Part 2", season = 1, episode = 2, data = "d2"),
            )
        )
        assertTrue(hasNavigableEpisodes(series))
    }

    @Test
    fun groupEpisodesBySeason_groupsAndSorts() {
        val groups = groupEpisodesBySeason(
            listOf(
                EpisodeInfo(id = "e3", name = "S2E1", season = 2, episode = 1),
                EpisodeInfo(id = "e2", name = "S1E2", season = 1, episode = 2),
                EpisodeInfo(id = "e1", name = "S1E1", season = 1, episode = 1),
            )
        )
        assertEquals(listOf(1, 2), groups.map { it.first })
        assertEquals(listOf("e1", "e2"), groups[0].second.map { it.id })
        assertEquals(listOf("e3"), groups[1].second.map { it.id })
    }

    @Test
    fun hasNavigableEpisodes_trueForSingleEpisodeWithSeasonNumber() {
        val special = MediaDetail(
            id = "x", name = "Special", url = "u", apiName = "p", type = ContentType.TV_SERIES,
            episodes = listOf(EpisodeInfo(id = "e1", name = "Special", season = 1, episode = 1, data = "d"))
        )
        assertTrue(hasNavigableEpisodes(special))
    }
}
