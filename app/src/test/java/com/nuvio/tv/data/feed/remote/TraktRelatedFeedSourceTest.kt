package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.repository.TraktAuthService
import com.nuvio.tv.data.repository.TraktRelatedService
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktRelatedFeedSourceTest {
    private val relatedService = mockk<TraktRelatedService>()

    private fun source(hasClientId: Boolean = true, loggedIn: Boolean = true) = TraktRelatedFeedSource(
        traktRelatedService = relatedService,
        traktAuthService = mockk<TraktAuthService> { every { hasRequiredCredentials() } returns hasClientId },
        traktAuthDataStore = mockk<TraktAuthDataStore> { every { isAuthenticated } returns flowOf(loggedIn) }
    )

    private fun stubRelated(seedId: String, vararg items: MetaPreview) {
        coEvery { relatedService.getRelated(match { it.id == seedId }, any(), any(), any()) } returns items.toList()
    }

    @Test
    fun `trakt items keep their own genres and ids and carry the seed`() = runTest {
        stubRelated(
            "tt1",
            relatedPreview("tt0000101", genres = listOf("science-fiction", "Action"), year = "2019"),
            relatedPreview("trakt:55", type = ContentType.SERIES)
        )

        val page = source().load(FeedSourceRequest(limit = 10, seeds = listOf(feedSeed("tt1", strength = 0.8))))

        val first = page[0]
        assertEquals(setOf("tt0000101"), first.ids)
        assertEquals(FeedSourceKind.RELATED_TRAKT, first.source)
        assertEquals(listOf("sci fi", "action"), first.genres)
        assertFalse(first.genresInherited)
        assertEquals(2019, first.year)
        assertEquals("Seed tt1", first.seedName)
        assertEquals(0.8, first.seedStrength, 0.0)
        val second = page[1]
        assertEquals("series", second.type)
        assertEquals(listOf("crime", "thriller"), second.genres)
        assertTrue(second.genresInherited)
    }

    @Test
    fun `at most three seeds are asked per page`() = runTest {
        (1..4).forEach { stubRelated("tt$it", relatedPreview("tt00000$it")) }

        val page = source().load(FeedSourceRequest(limit = 10, seeds = (1..4).map { feedSeed("tt$it") }))

        assertEquals(3, page.size)
        coVerify(exactly = 0) { relatedService.getRelated(match { it.id == "tt4" }, any(), any(), any()) }
    }

    @Test
    fun `not logged in or no client id makes trakt unavailable and silent`() = runTest {
        val request = FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1")))

        assertFalse(source(loggedIn = false).isAvailable())
        assertFalse(source(hasClientId = false).isAvailable())
        assertTrue(source(loggedIn = false).load(request).isEmpty())
        assertTrue(source().isAvailable())
        coVerify(exactly = 0) { relatedService.getRelated(any(), any(), any(), any()) }
    }

    @Test
    fun `a trakt failure becomes an empty list`() = runTest {
        coEvery { relatedService.getRelated(any(), any(), any(), any()) } throws IllegalStateException("Trakt 503")

        val page = source().load(FeedSourceRequest(limit = 5, seeds = listOf(feedSeed("tt1"), feedSeed("tt2"))))

        assertTrue(page.isEmpty())
    }

    @Test
    fun `no seeds or no quota means no calls`() = runTest {
        assertTrue(source().load(FeedSourceRequest(limit = 5)).isEmpty())
        assertTrue(source().load(FeedSourceRequest(limit = 0, seeds = listOf(feedSeed("tt1")))).isEmpty())
        coVerify(exactly = 0) { relatedService.getRelated(any(), any(), any(), any()) }
    }
}
