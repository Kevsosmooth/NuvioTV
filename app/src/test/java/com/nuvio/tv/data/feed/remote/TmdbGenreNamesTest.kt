package com.nuvio.tv.data.feed.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbGenreNamesTest {
    @Test
    fun `movie ids map to normalised names in TMDB order`() {
        assertEquals(
            listOf("thriller", "sci fi", "action"),
            TmdbGenreNames.namesOf(listOf(53, 878, 28), TmdbFeedMedia.MOVIE)
        )
    }

    @Test
    fun `tv combined genres split like add-on genres`() {
        assertEquals(
            listOf("sci fi", "fantasy", "action", "adventure", "war", "politics"),
            TmdbGenreNames.namesOf(listOf(10765, 10759, 10768), TmdbFeedMedia.TV)
        )
    }

    @Test
    fun `unknown and missing ids are dropped`() {
        assertEquals(listOf("drama"), TmdbGenreNames.namesOf(listOf(999_999, 18), TmdbFeedMedia.MOVIE))
        assertTrue(TmdbGenreNames.namesOf(null, TmdbFeedMedia.TV).isEmpty())
        // 10765 is a TV-only id.
        assertTrue(TmdbGenreNames.namesOf(listOf(10765), TmdbFeedMedia.MOVIE).isEmpty())
    }

    @Test
    fun `genre names map back to the ids of each media family`() {
        assertEquals(listOf(878), TmdbGenreNames.idsOf(listOf("sci fi"), TmdbFeedMedia.MOVIE))
        assertEquals(listOf(10765), TmdbGenreNames.idsOf(listOf("Sci-Fi"), TmdbFeedMedia.TV))
        assertEquals(listOf(28, 80), TmdbGenreNames.idsOf(listOf("action", "crime"), TmdbFeedMedia.MOVIE))
        assertEquals(listOf(10759, 80), TmdbGenreNames.idsOf(listOf("action", "crime"), TmdbFeedMedia.TV))
        assertTrue(TmdbGenreNames.idsOf(listOf("anime"), TmdbFeedMedia.MOVIE).isEmpty())
    }

    @Test
    fun `api types map to media families`() {
        assertEquals(TmdbFeedMedia.TV, TmdbFeedMedia.ofApiType("series"))
        assertEquals(TmdbFeedMedia.TV, TmdbFeedMedia.ofApiType(" TV "))
        assertEquals(TmdbFeedMedia.MOVIE, TmdbFeedMedia.ofApiType("movie"))
    }
}
