package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbDiscoverResponse
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.time.LocalDate

class TmdbDiscoverFeedSourceTest {
    /** One recorded discover call: which feed it was, read from the query it sent. */
    private data class Call(val media: String, val page: Int, val withGenres: String?, val dateGte: String?, val minVotes: Int?)

    private val calls = mutableListOf<Call>()
    private val tmdbApi = mockk<TmdbApi>()
    private val today = LocalDate.of(2026, 6, 15)

    private fun source(enabled: Boolean = true, apiKey: String = "test-key") = TmdbDiscoverFeedSource(
        tmdbApi = tmdbApi,
        tmdbService = tmdbServiceWithKey(apiKey),
        tmdbSettingsDataStore = tmdbSettingsStore(enabled = enabled),
        today = { today }
    )

    private fun result(id: Int, genreIds: List<Int>) = TmdbDiscoverResult(
        id = id,
        title = "Movie $id",
        name = "Show $id",
        releaseDate = "2026-05-01",
        firstAirDate = "2025-09-09",
        voteAverage = 7.0,
        voteCount = 300,
        genreIds = genreIds
    )

    /** Movie ids are 1xxx, series ids 2xxx; the hundreds digit tells new (1), popular (2), genre (3). */
    private fun stubDiscover() {
        coEvery {
            tmdbApi.discoverMovies(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } answers {
            val call = Call("movie", arg(2), arg(7), arg(8), arg(6))
            calls += call
            Response.success(TmdbDiscoverResponse(results = listOf(result(1000 + feedDigit(call) * 100, listOf(28)))))
        }
        coEvery {
            tmdbApi.discoverTv(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } answers {
            val call = Call("tv", arg(2), arg(8), arg(9), arg(7))
            calls += call
            Response.success(TmdbDiscoverResponse(results = listOf(result(2000 + feedDigit(call) * 100, listOf(10765)))))
        }
    }

    private fun feedDigit(call: Call): Int = when {
        call.withGenres != null -> 3
        call.dateGte != null -> 1
        else -> 2
    }

    @Test
    fun `without known genres it mixes new and popular movies and series`() = runTest {
        stubDiscover()

        val page = source().load(FeedSourceRequest(limit = 12))

        assertEquals(
            listOf(setOf("tmdb:1100"), setOf("tmdb:1200"), setOf("tmdb:2100"), setOf("tmdb:2200")),
            page.map { it.ids }
        )
        assertTrue(page.all { it.source == FeedSourceKind.TMDB_DISCOVER })
        val newMovies = calls.single { it.media == "movie" && it.dateGte != null }
        assertEquals("2026-03-17", newMovies.dateGte)
        assertTrue(calls.all { it.page == 1 && it.withGenres == null })
    }

    @Test
    fun `items map with tmdb ids, normalised genres, year and type`() = runTest {
        stubDiscover()

        val page = source().load(FeedSourceRequest(limit = 12))

        val movie = page.first { it.ids == setOf("tmdb:1100") }
        assertEquals("movie", movie.type)
        assertEquals("Movie 1100", movie.name)
        assertEquals(listOf("action"), movie.genres)
        assertEquals(2026, movie.year)
        assertEquals(7.0f, movie.rating)
        assertEquals(300, movie.voteCount)
        val show = page.first { it.ids == setOf("tmdb:2100") }
        assertEquals("series", show.type)
        assertEquals("Show 2100", show.name)
        assertEquals(listOf("sci fi", "fantasy"), show.genres)
        assertEquals(2025, show.year)
        assertFalse(show.genresInherited)
    }

    @Test
    fun `known top genres add discover-by-genre ahead of new releases`() = runTest {
        stubDiscover()

        val page = source().load(
            FeedSourceRequest(limit = 12, pageIndex = 2, preferredGenres = listOf("action", "sci fi", "crime", "drama"))
        )

        assertEquals(
            listOf(FeedSourceKind.TMDB_DISCOVER_GENRE, FeedSourceKind.TMDB_DISCOVER_GENRE,
                FeedSourceKind.TMDB_DISCOVER, FeedSourceKind.TMDB_DISCOVER),
            page.map { it.source }
        )
        assertEquals("28|878|80", calls.single { it.media == "movie" && it.withGenres != null }.withGenres)
        assertEquals("10759|10765|80", calls.single { it.media == "tv" && it.withGenres != null }.withGenres)
        assertTrue("no plain popular call once genres are known", calls.none { feedDigit(it) == 2 })
        assertTrue("feed page 2 reads TMDB page 3", calls.all { it.page == 3 })
    }

    @Test
    fun `limit caps the page and excluded titles are skipped`() = runTest {
        stubDiscover()

        val page = source().load(FeedSourceRequest(limit = 2, excludeIds = setOf("tmdb:1100")))

        assertEquals(listOf(setOf("tmdb:1200"), setOf("tmdb:2100")), page.map { it.ids })
        assertEquals(listOf(0, 1), page.map { it.sourceRank })
        assertEquals(listOf(2, 2), page.map { it.sourceSize })
    }

    @Test
    fun `master switch off or no key makes discover unavailable without calls`() = runTest {
        stubDiscover()

        assertFalse(source(enabled = false).isAvailable())
        assertTrue(source(enabled = false).load(FeedSourceRequest(limit = 5)).isEmpty())
        assertFalse(source(apiKey = " ").isAvailable())
        assertTrue(source(apiKey = " ").load(FeedSourceRequest(limit = 5)).isEmpty())
        assertTrue(source().isAvailable())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `failing discover calls give an empty list instead of throwing`() = runTest {
        coEvery {
            tmdbApi.discoverMovies(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } throws RuntimeException("timeout")

        // discoverTv is unstubbed: the strict mock throws too.
        assertTrue(source().load(FeedSourceRequest(limit = 5)).isEmpty())
    }
}
