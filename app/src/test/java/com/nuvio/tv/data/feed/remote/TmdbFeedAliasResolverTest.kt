package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbFeedAliasResolverTest {
    private val tmdbService = mockk<TmdbService> {
        every { apiKey() } returns "test-key"
        coEvery { tmdbToImdb(any(), any()) } answers { "TT${firstArg<Int>()}" }
    }

    private fun resolver(enabled: Boolean = true) = TmdbFeedAliasResolver(tmdbService, tmdbSettingsStore(enabled = enabled))

    private fun candidate(vararg ids: String, type: String = "movie") = FeedCandidate(
        ids = ids.toSet(),
        type = type,
        name = "Title ${ids.first()}",
        genres = listOf("drama"),
        year = 2024,
        rating = null,
        source = FeedSourceKind.TMDB_DISCOVER,
        sourceRank = 0,
        sourceSize = 1,
        seedName = null,
        seedStrength = 0.0,
        hasTrailerIds = false
    )

    @Test
    fun `tmdb candidates gain a lowercase imdb alias, order and count kept`() = runTest {
        val input = listOf(candidate("tmdb:1"), candidate("cinemeta:x"), candidate("tmdb:2", type = "series"))

        val output = resolver().resolve(input)

        assertEquals(listOf(setOf("tmdb:1", "tt1"), setOf("cinemeta:x"), setOf("tmdb:2", "tt2")), output.map { it.ids })
        assertEquals(input.map { it.name }, output.map { it.name })
        coVerify { tmdbService.tmdbToImdb(2, "series") }
    }

    @Test
    fun `candidates that already have an imdb id are not looked up`() = runTest {
        val input = listOf(candidate("tmdb:5", "tt0000005"))

        assertEquals(input, resolver().resolve(input))
        coVerify(exactly = 0) { tmdbService.tmdbToImdb(any(), any()) }
    }

    @Test
    fun `only the top forty are resolved, the rest pass through unchanged`() = runTest {
        val input = (1..45).map { candidate("tmdb:$it") }

        val output = resolver().resolve(input)

        assertEquals(45, output.size)
        assertTrue(output.take(FEED_ALIAS_RESOLVE_LIMIT).all { it.ids.size == 2 })
        assertEquals(input.drop(FEED_ALIAS_RESOLVE_LIMIT), output.drop(FEED_ALIAS_RESOLVE_LIMIT))
        coVerify(exactly = FEED_ALIAS_RESOLVE_LIMIT) { tmdbService.tmdbToImdb(any(), any()) }
    }

    @Test
    fun `failed, empty or non-imdb lookups leave the candidate unchanged`() = runTest {
        coEvery { tmdbService.tmdbToImdb(1, any()) } throws RuntimeException("offline")
        coEvery { tmdbService.tmdbToImdb(2, any()) } returns null
        coEvery { tmdbService.tmdbToImdb(3, any()) } returns "nm123"
        val input = listOf(candidate("tmdb:1"), candidate("tmdb:2"), candidate("tmdb:3"), candidate("tmdb:4"))

        val output = resolver().resolve(input)

        assertEquals(input.take(3), output.take(3))
        assertEquals(setOf("tmdb:4", "tt4"), output[3].ids)
    }

    @Test
    fun `ids always stay a superset of the input`() = runTest {
        val input = listOf(candidate("tmdb:9", "simkl:9"), candidate("trakt:3"))

        val output = resolver().resolve(input)

        input.zip(output).forEach { (before, after) -> assertTrue(after.ids.containsAll(before.ids)) }
        assertEquals(setOf("tmdb:9", "simkl:9", "tt9"), output[0].ids)
    }

    @Test
    fun `tmdb master switch off or no key resolves nothing`() = runTest {
        val input = listOf(candidate("tmdb:1"))

        assertEquals(input, resolver(enabled = false).resolve(input))
        every { tmdbService.apiKey() } returns ""
        assertEquals(input, resolver().resolve(input))
        coVerify(exactly = 0) { tmdbService.tmdbToImdb(any(), any()) }
    }
}
