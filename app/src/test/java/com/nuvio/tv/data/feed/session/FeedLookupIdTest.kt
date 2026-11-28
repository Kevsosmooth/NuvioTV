package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedLookupIdTest {

    @Test
    fun `an IMDb alias wins`() {
        val candidate = feedCandidate("tmdb:5", extraIds = setOf("kitsu:9", "tt0123"))

        assertEquals("tt0123", feedLookupId(candidate))
    }

    @Test
    fun `without IMDb the first non TMDB alias is used`() {
        val candidate = feedCandidate("tmdb:5", extraIds = setOf("kitsu:9", "anilist:3"))

        assertEquals("kitsu:9", feedLookupId(candidate))
    }

    @Test
    fun `a TMDB only title is looked up by its TMDB alias`() {
        assertEquals("tmdb:5", feedLookupId(feedCandidate("tmdb:5")))
    }
}
