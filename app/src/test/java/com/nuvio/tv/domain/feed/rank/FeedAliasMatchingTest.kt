package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedAliasMatchingTest {
    @Test
    fun `aliases are trimmed, lowercased and blanks dropped`() {
        assertEquals(setOf("tt0111161", "tmdb:278"), feedAliasesOf(" TT0111161 ", null, "", "TMDB:278"))
    }

    @Test
    fun `entries sharing any alias merge, the stronger source wins, aliases unite`() {
        val catalog = feedCandidate("tt1", genres = listOf("crime"), year = 1995, rating = 8.3f)
        val related = feedCandidate(
            "tmdb:5",
            genres = listOf("drama"),
            year = null,
            source = FeedSourceKind.RELATED_TMDB,
            seedName = "Heat",
            seedStrength = 1.0,
            extraIds = setOf("tt1"),
            genresInherited = true
        )
        val other = feedCandidate("tt2")

        val deduped = listOf(catalog, other, related).dedupeByAlias()

        assertEquals(2, deduped.size)
        val merged = deduped[0]
        assertEquals(setOf("tt1", "tmdb:5"), merged.ids)
        assertEquals(FeedSourceKind.RELATED_TMDB, merged.source)
        assertEquals("Heat", merged.seedName)
        assertEquals(listOf("crime"), merged.genres)
        assertEquals(false, merged.genresInherited)
        assertEquals(1995, merged.year)
        assertEquals(other, deduped[1])
    }

    @Test
    fun `merging is transitive across alias chains`() {
        val first = feedCandidate("a")
        val second = feedCandidate("b")
        val bridge = feedCandidate("c", extraIds = setOf("a", "b"))

        val deduped = listOf(first, second, bridge).dedupeByAlias()

        assertEquals(1, deduped.size)
        assertEquals(setOf("a", "b", "c"), deduped.single().ids)
    }

    @Test
    fun `hidden and seen lookups match on any alias`() {
        val candidate = feedCandidate("tmdb:5", extraIds = setOf("tt5"))

        assertEquals(emptyList<FeedCandidate>(), listOf(candidate).withoutAliases(setOf("tt5")))
        assertEquals(listOf(candidate), listOf(candidate).withoutAliases(setOf("tt6")))
        assertEquals(20L, candidate.lastSeenMs(mapOf("tt5" to 10L, "tmdb:5" to 20L)))
        assertNull(candidate.lastSeenMs(mapOf("tt6" to 10L)))
    }

    @Test
    fun `finished beats in progress across aliases`() {
        val candidate = feedCandidate("tmdb:5", extraIds = setOf("tt5"))
        val states = mapOf("tmdb:5" to FeedWatchState.IN_PROGRESS, "tt5" to FeedWatchState.FINISHED)

        assertEquals(FeedWatchState.FINISHED, candidate.watchStateIn(states))
        assertEquals(FeedWatchState.NONE, candidate.watchStateIn(emptyMap()))
    }
}
