package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbDiscoverResponse
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class TmdbTrendingFeedSourceTest {
    private val tmdbApi = mockk<TmdbApi>()

    private fun source(enabled: Boolean = true, apiKey: String = "test-key") = TmdbTrendingFeedSource(
        tmdbApi = tmdbApi,
        tmdbService = tmdbServiceWithKey(apiKey),
        tmdbSettingsDataStore = tmdbSettingsStore(enabled = enabled)
    )

    private fun result(id: Int, genreIds: List<Int> = listOf(28), voteCount: Int = 900) = TmdbDiscoverResult(
        id = id,
        title = "Movie $id",
        name = "Show $id",
        releaseDate = "2026-05-01",
        firstAirDate = "2025-09-09",
        voteAverage = 7.4,
        voteCount = voteCount,
        genreIds = genreIds
    )

    private fun stubTrending(mediaType: String, vararg results: TmdbDiscoverResult) {
        coEvery { tmdbApi.getTrendingWeek(mediaType, any(), any(), any()) } returns
            Response.success(TmdbDiscoverResponse(results = results.toList()))
    }

    @Test
    fun `movies and series are interleaved into trending candidates with their facts`() = runTest {
        stubTrending("movie", result(1, voteCount = 4200), result(2))
        stubTrending("tv", result(11, genreIds = listOf(10765)), result(12))

        val page = source().load(FeedSourceRequest(limit = 10))

        assertEquals(
            listOf(setOf("tmdb:1"), setOf("tmdb:11"), setOf("tmdb:2"), setOf("tmdb:12")),
            page.map { it.ids }
        )
        assertTrue(page.all { it.source == FeedSourceKind.TMDB_TRENDING })
        val movie = page.first()
        assertEquals("movie", movie.type)
        assertEquals("Movie 1", movie.name)
        assertEquals(listOf("action"), movie.genres)
        assertEquals(2026, movie.year)
        assertEquals(7.4f, movie.rating)
        assertEquals(4200, movie.voteCount)
        val show = page[1]
        assertEquals("series", show.type)
        assertEquals("Show 11", show.name)
        assertEquals(listOf("sci fi", "fantasy"), show.genres)
        assertEquals(listOf(0, 1, 2, 3), page.map { it.sourceRank })
        assertEquals(listOf(4, 4, 4, 4), page.map { it.sourceSize })
    }

    @Test
    fun `one call per media type reads the tmdb page after the feed page`() = runTest {
        stubTrending("movie", result(1))
        stubTrending("tv", result(11))

        source().load(FeedSourceRequest(limit = 10, pageIndex = 2))

        coVerify(exactly = 1) { tmdbApi.getTrendingWeek("movie", "test-key", "en", 3) }
        coVerify(exactly = 1) { tmdbApi.getTrendingWeek("tv", "test-key", "en", 3) }
    }

    @Test
    fun `limit caps the page and excluded titles are skipped`() = runTest {
        stubTrending("movie", result(1), result(2))
        stubTrending("tv", result(11), result(12))

        val page = source().load(FeedSourceRequest(limit = 2, excludeIds = setOf("tmdb:1")))

        assertEquals(listOf(setOf("tmdb:11"), setOf("tmdb:2")), page.map { it.ids })
    }

    @Test
    fun `master switch off or no key makes the source unavailable without calls`() = runTest {
        assertFalse(source(enabled = false).isAvailable())
        assertTrue(source(enabled = false).load(FeedSourceRequest(limit = 5)).isEmpty())
        assertFalse(source(apiKey = " ").isAvailable())
        assertTrue(source(apiKey = " ").load(FeedSourceRequest(limit = 5)).isEmpty())
        assertTrue(source().isAvailable())
        coVerify(exactly = 0) { tmdbApi.getTrendingWeek(any(), any(), any(), any()) }
    }

    @Test
    fun `a failing media type contributes nothing and never throws`() = runTest {
        coEvery { tmdbApi.getTrendingWeek("movie", any(), any(), any()) } throws RuntimeException("timeout")
        stubTrending("tv", result(11))

        val page = source().load(FeedSourceRequest(limit = 5))

        assertEquals(listOf(setOf("tmdb:11")), page.map { it.ids })
    }

    @Test
    fun `an unsuccessful response gives an empty list`() = runTest {
        coEvery { tmdbApi.getTrendingWeek(any(), any(), any(), any()) } returns
            Response.error(500, "".toResponseBody(null))

        assertTrue(source().load(FeedSourceRequest(limit = 5)).isEmpty())
    }
}
