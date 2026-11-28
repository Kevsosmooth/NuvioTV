package com.nuvio.tv.data.feed

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFeedSeedProviderTest {
    private fun meta(id: String, genres: List<String> = listOf("Thriller")) = Meta(
        id = id,
        type = ContentType.MOVIE,
        name = "Meta $id",
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = null,
        genres = genres,
        runtime = null,
        director = emptyList(),
        cast = emptyList(),
        videos = emptyList(),
        country = null,
        awards = null,
        language = null,
        links = emptyList()
    )

    @Test
    fun `six most recent distinct watched titles plus four newest list items`() {
        val progress = (0 until 8).map { feedProgress("w$it", lastWatched = 100L + it) } +
            feedProgress("w7", lastWatched = 50L)
        val library = (0 until 6).map { feedLibraryEntry("l$it", listedAt = 10L + it) }

        val picks = HistoryFeedSeedProvider.pickSeeds(progress, emptySet(), library)

        assertEquals(listOf("w7", "w6", "w5", "w4", "w3", "w2", "l5", "l4", "l3", "l2"), picks.map { it.id })
    }

    @Test
    fun `strengths follow the recipe prior`() {
        val progress = listOf(
            feedProgress("finishedMovie", lastWatched = 6L, position = 95L),
            feedProgress("startedMovie", lastWatched = 5L, position = 40L),
            feedProgress("show", lastWatched = 4L, contentType = "series", position = 100L),
            feedProgress("finishedShow", lastWatched = 3L, contentType = "series"),
            feedProgress("listedAndStarted", lastWatched = 2L)
        )
        val library = listOf(
            feedLibraryEntry("listedAndStarted", listedAt = 9L),
            feedLibraryEntry("listed", listedAt = 1L)
        )

        val strengths = HistoryFeedSeedProvider.pickSeeds(progress, setOf("finishedShow"), library)
            .associate { it.id to it.strength }

        assertEquals(
            mapOf(
                "finishedMovie" to 1.0,
                "startedMovie" to 0.6,
                "show" to 0.6,
                "finishedShow" to 1.0,
                "listedAndStarted" to 0.8,
                "listed" to 0.8
            ),
            strengths
        )
    }

    @Test
    fun `a listed title matching a watched one by IMDb id takes no library slot`() {
        val picks = HistoryFeedSeedProvider.pickSeeds(
            progress = listOf(feedProgress("tt1", lastWatched = 5L)),
            finishedIds = emptySet(),
            library = listOf(feedLibraryEntry("cinemeta:tt1", listedAt = 1L, imdbId = "tt1"))
        )

        assertEquals(listOf("tt1"), picks.map { it.id })
        assertEquals(0.8, picks.single().strength, 0.0)
    }

    @Test
    fun `seed Meta comes from the cache first, then the add-ons, else a minimal Meta`() = runTest {
        var inFlight = 0
        var maxInFlight = 0
        val metaRepository = mockk<MetaRepository> {
            every { getCachedMeta(any(), any()) } returns null
            every { getCachedMeta("movie", "cached") } returns meta("cached")
            every { getMetaFromAllAddons(any(), any(), any()) } answers {
                val id = arg<String>(1)
                flow {
                    inFlight++
                    maxInFlight = maxOf(maxInFlight, inFlight)
                    emit(NetworkResult.Loading)
                    delay(if (id == "slow") 10_000L else 100L)
                    inFlight--
                    emit(NetworkResult.Success(meta(id, genres = listOf("Horror"))))
                }
            }
        }
        val provider = provider(
            progress = listOf("cached", "slow", "a", "b", "c").mapIndexed { index, id ->
                feedProgress(id, lastWatched = 10L - index)
            },
            library = listOf(feedLibraryEntry("listed", listedAt = 1L, genres = listOf("Comedy"))),
            metaRepository = metaRepository
        )

        val seeds = provider.seeds().associateBy { it.meta.id }

        assertEquals(listOf("Thriller"), seeds.getValue("cached").meta.genres)
        assertEquals(listOf("Horror"), seeds.getValue("a").meta.genres)
        assertEquals("slow", seeds.getValue("slow").meta.id)
        assertTrue(seeds.getValue("slow").meta.genres.isEmpty())
        assertEquals(10L, seeds.getValue("cached").lastWatchedMs)
        assertTrue(maxInFlight <= HistoryFeedSeedProvider.MAX_META_IN_FLIGHT)
        verify(exactly = 0) { metaRepository.getMetaFromAllAddons("movie", "cached", any()) }
    }

    @Test
    fun `a failed fetch keeps the seed with its library genres`() = runTest {
        val metaRepository = mockk<MetaRepository> {
            every { getCachedMeta(any(), any()) } returns null
            every { getMetaFromAllAddons(any(), any(), any()) } returns flowOf(NetworkResult.Error("offline"))
        }
        val provider = provider(
            progress = emptyList(),
            library = listOf(feedLibraryEntry("listed", listedAt = 1L, imdbId = "tt7", genres = listOf("Comedy"))),
            metaRepository = metaRepository
        )

        val seed = provider.seeds().single()

        assertEquals(listOf("Comedy"), seed.meta.genres)
        assertEquals("tt7", seed.meta.imdbId)
        assertEquals(0.8, seed.strength, 0.0)
    }

    private fun provider(
        progress: List<WatchProgress>,
        library: List<LibraryEntry>,
        metaRepository: MetaRepository
    ): HistoryFeedSeedProvider {
        val progressRepository = mockk<WatchProgressRepository> {
            every { allProgress } returns flowOf(progress)
            every { observeWatchedMovieIds() } returns flowOf(emptySet())
        }
        val libraryRepository = mockk<LibraryRepository> { every { libraryItems } returns flowOf(library) }
        return HistoryFeedSeedProvider(progressRepository, libraryRepository, metaRepository)
    }
}
