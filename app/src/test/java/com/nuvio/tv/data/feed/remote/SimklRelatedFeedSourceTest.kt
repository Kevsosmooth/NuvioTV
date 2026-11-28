package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.simkl.SimklAuthRepository
import com.nuvio.tv.data.simkl.SimklAuthState
import com.nuvio.tv.data.simkl.SimklRelatedService
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.Meta
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimklRelatedFeedSourceTest {
    private val relatedService = mockk<SimklRelatedService>()

    private fun source(hasClientId: Boolean = true, loggedIn: Boolean = true) = SimklRelatedFeedSource(
        simklRelatedService = relatedService,
        simklAuthRepository = mockk<SimklAuthRepository> {
            every { hasRequiredCredentials() } returns hasClientId
            every { state } returns MutableStateFlow(SimklAuthState(isAuthenticated = loggedIn))
        }
    )

    @Test
    fun `simkl items have no genres so they inherit the seed's, marked inherited`() = runTest {
        coEvery { relatedService.getRelated(any(), any(), any(), any()) } returns listOf(
            relatedPreview("tt0000301", imdbId = "TT0000301"),
            relatedPreview("tmdb:77")
        )
        val seed = feedSeed("tt1", genres = listOf("Horror", "Mystery"), strength = 0.6)

        val page = source().load(FeedSourceRequest(limit = 10, seeds = listOf(seed)))

        assertEquals(listOf(setOf("tt0000301"), setOf("tmdb:77")), page.map { it.ids })
        assertTrue(page.all { it.source == FeedSourceKind.RELATED_SIMKL })
        assertTrue(page.all { it.genres == listOf("horror", "mystery") && it.genresInherited })
        assertTrue(page.all { it.seedName == "Seed tt1" && it.seedStrength == 0.6 })
    }

    @Test
    fun `a seed without genres leaves items genre-less and not inherited`() = runTest {
        coEvery { relatedService.getRelated(any(), any(), any(), any()) } returns listOf(relatedPreview("tt0000301"))

        val candidate = source().load(
            FeedSourceRequest(limit = 10, seeds = listOf(feedSeed("tt1", genres = emptyList())))
        ).single()

        assertTrue(candidate.genres.isEmpty())
        assertFalse(candidate.genresInherited)
    }

    @Test
    fun `at most three seeds are asked per page`() = runTest {
        coEvery { relatedService.getRelated(any(), any(), any(), any()) } answers {
            listOf(relatedPreview("related-of-${firstArg<Meta>().id}"))
        }

        val page = source().load(FeedSourceRequest(limit = 10, seeds = (1..6).map { feedSeed("tt$it") }))

        assertEquals(listOf("Seed tt1", "Seed tt2", "Seed tt3"), page.map { it.seedName })
        coVerify(exactly = 3) { relatedService.getRelated(any(), any(), any(), any()) }
    }

    @Test
    fun `not connected or no client id makes simkl unavailable and silent`() = runTest {
        val request = FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1")))

        assertFalse(source(loggedIn = false).isAvailable())
        assertFalse(source(hasClientId = false).isAvailable())
        assertTrue(source(hasClientId = false).load(request).isEmpty())
        assertTrue(source().isAvailable())
        coVerify(exactly = 0) { relatedService.getRelated(any(), any(), any(), any()) }
    }

    @Test
    fun `a simkl failure becomes an empty list`() = runTest {
        coEvery { relatedService.getRelated(any(), any(), any(), any()) } throws RuntimeException("Simkl down")

        assertTrue(source().load(FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1")))).isEmpty())
    }
}
