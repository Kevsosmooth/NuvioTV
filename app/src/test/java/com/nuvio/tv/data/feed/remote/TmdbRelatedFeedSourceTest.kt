package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbRecommendationResult
import com.nuvio.tv.data.remote.api.TmdbRecommendationsResponse
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.ContentType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class TmdbRelatedFeedSourceTest {
    private val tmdbApi = mockk<TmdbApi>()
    private val tmdbService = mockk<TmdbService> {
        every { apiKey() } returns "test-key"
        // Seeds are "tt<N>"; their TMDB id is N.
        coEvery { ensureTmdbId(any(), any(), any()) } answers { firstArg<String>().removePrefix("tt") }
    }

    private fun source(enabled: Boolean = true) =
        TmdbRelatedFeedSource(tmdbApi, tmdbService, tmdbSettingsStore(enabled = enabled))

    private fun rec(id: Int, genreIds: List<Int>? = null, voteCount: Int = 500, mediaType: String? = null) =
        TmdbRecommendationResult(
            id = id,
            title = "Movie $id",
            name = "Show $id",
            mediaType = mediaType,
            releaseDate = "2023-05-01",
            firstAirDate = "2021-02-03",
            voteAverage = 7.8,
            voteCount = voteCount,
            genreIds = genreIds
        )

    private fun stubMovieRecs(seedTmdbId: Int, vararg results: TmdbRecommendationResult) {
        coEvery { tmdbApi.getMovieRecommendations(seedTmdbId, any(), any(), any()) } returns
            Response.success(TmdbRecommendationsResponse(results.toList()))
    }

    @Test
    fun `recommendations map to tmdb ids with their own genres, year and rating`() = runTest {
        stubMovieRecs(1, rec(101, genreIds = listOf(28, 878)), rec(102, genreIds = listOf(18), voteCount = 3))

        val page = source().load(FeedSourceRequest(limit = 10, seeds = listOf(feedSeed("tt1"))))

        assertEquals(listOf(setOf("tmdb:101"), setOf("tmdb:102")), page.map { it.ids })
        val first = page.first()
        assertEquals(FeedSourceKind.RELATED_TMDB, first.source)
        assertEquals("movie", first.type)
        assertEquals("Movie 101", first.name)
        assertEquals(listOf("action", "sci fi"), first.genres)
        assertFalse(first.genresInherited)
        assertEquals(2023, first.year)
        assertEquals(7.8f, first.rating)
        assertEquals("Seed tt1", first.seedName)
        assertEquals(1.0, first.seedStrength, 0.0)
        assertEquals(listOf(0, 1), page.map { it.sourceRank })
        assertEquals(listOf(2, 2), page.map { it.sourceSize })
        assertNull("too few votes for a trustworthy rating", page[1].rating)
        assertEquals(listOf(500, 3), page.map { it.voteCount })
    }

    @Test
    fun `series seeds use tv recommendations and items without genres inherit the seed's`() = runTest {
        coEvery { tmdbApi.getTvRecommendations(7, "test-key", "en", 1) } returns
            Response.success(TmdbRecommendationsResponse(listOf(rec(201, genreIds = emptyList()))))
        val seed = feedSeed("tt7", genres = listOf("Sci-Fi & Fantasy"), strength = 0.6, type = ContentType.SERIES)

        val candidate = source().load(FeedSourceRequest(limit = 5, seeds = listOf(seed))).single()

        assertEquals("series", candidate.type)
        assertEquals("Show 201", candidate.name)
        assertEquals(2021, candidate.year)
        assertEquals(listOf("sci fi", "fantasy"), candidate.genres)
        assertTrue(candidate.genresInherited)
        assertEquals(0.6, candidate.seedStrength, 0.0)
    }

    @Test
    fun `only three seeds are asked per page, rotating on later pages`() = runTest {
        (1..5).forEach { stubMovieRecs(it, rec(100 + it, genreIds = listOf(18))) }
        val seeds = (1..5).map { feedSeed("tt$it") }

        val first = source().load(FeedSourceRequest(limit = 30, pageIndex = 0, seeds = seeds))
        val second = source().load(FeedSourceRequest(limit = 30, pageIndex = 1, seeds = seeds))

        assertEquals(listOf("Seed tt1", "Seed tt2", "Seed tt3"), first.map { it.seedName })
        assertEquals(listOf("Seed tt4", "Seed tt5", "Seed tt1"), second.map { it.seedName })
        coVerify(exactly = 2) { tmdbApi.getMovieRecommendations(1, any(), any(), any()) }
        coVerify(exactly = 1) { tmdbApi.getMovieRecommendations(4, any(), any(), any()) }
    }

    @Test
    fun `seeds share a capped page round-robin and excluded or repeated titles are dropped`() = runTest {
        stubMovieRecs(1, rec(11), rec(12), rec(13), rec(99))
        stubMovieRecs(2, rec(99), rec(22), rec(23))

        val page = source().load(
            FeedSourceRequest(limit = 4, seeds = listOf(feedSeed("tt1"), feedSeed("tt2")), excludeIds = setOf("tmdb:12"))
        )

        assertEquals(
            listOf("tmdb:11", "tmdb:99", "tmdb:22", "tmdb:13"),
            page.map { it.ids.single() }
        )
        assertEquals(listOf("Seed tt1", "Seed tt2", "Seed tt2", "Seed tt1"), page.map { it.seedName })
    }

    @Test
    fun `master switch off or no key makes the source unavailable and silent`() = runTest {
        val request = FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1")))

        assertFalse(source(enabled = false).isAvailable())
        assertTrue(source(enabled = false).load(request).isEmpty())
        every { tmdbService.apiKey() } returns ""
        assertFalse(source().isAvailable())
        assertTrue(source().load(request).isEmpty())
        coVerify(exactly = 0) { tmdbApi.getMovieRecommendations(any(), any(), any(), any()) }
    }

    @Test
    fun `a failing seed contributes nothing and never throws`() = runTest {
        coEvery { tmdbApi.getMovieRecommendations(1, any(), any(), any()) } throws RuntimeException("boom")
        stubMovieRecs(2, rec(21))
        coEvery { tmdbService.ensureTmdbId("tt3", any(), any()) } returns null

        val page = source().load(
            FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1"), feedSeed("tt2"), feedSeed("tt3")))
        )

        assertEquals(listOf(setOf("tmdb:21")), page.map { it.ids })
    }

    @Test
    fun `every seed failing gives an empty list`() = runTest {
        coEvery { tmdbService.ensureTmdbId(any(), any(), any()) } throws IllegalStateException("offline")

        val page = source().load(FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1"))))

        assertTrue(page.isEmpty())
    }
}
