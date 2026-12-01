package com.nuvio.tv.data.feed

import com.nuvio.tv.data.local.MoreLikeThisSourcePreference
import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.simkl.SimklAuthRepository
import com.nuvio.tv.data.simkl.SimklAuthState
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedTierResolverTest {
    private fun resolver(
        trakt: Boolean,
        simkl: Boolean,
        preference: MoreLikeThisSourcePreference = MoreLikeThisSourcePreference.TRAKT
    ): Pair<FeedTierResolver, TraktSettingsDataStore> {
        val traktAuth = mockk<TraktAuthDataStore> { every { isAuthenticated } returns flowOf(trakt) }
        val simklAuth = mockk<SimklAuthRepository> {
            every { state } returns MutableStateFlow(SimklAuthState(isAuthenticated = simkl))
        }
        val settings = mockk<TraktSettingsDataStore> { every { moreLikeThisSource } returns flowOf(preference) }
        return FeedTierResolver(traktAuth, simklAuth, settings) to settings
    }

    @Test
    fun `quotas of every tier fill a page of 30`() {
        FeedTier.entries.forEach { tier -> assertEquals("tier $tier", 30, tier.total) }
    }

    @Test
    fun `every tier gives trending 3 slots taken from discover`() {
        FeedTier.entries.forEach { tier -> assertEquals("tier $tier", TRENDING_SLOTS, tier.trending) }
        assertEquals(3, TRENDING_SLOTS)
        assertEquals(listOf(9, 3, 2, 2, 2), FeedTier.entries.map { it.discover })
    }

    @Test
    fun `no history is the cold tier even with a tracker connected`() = runTest {
        assertEquals(FeedTier.A_COLD, resolver(trakt = true, simkl = true).first.resolve(hasLocalHistory = false).tier)
        assertEquals(FeedTier.A_COLD, resolver(trakt = false, simkl = false).first.resolve(hasLocalHistory = false).tier)
    }

    @Test
    fun `local history without trackers relates through TMDB`() = runTest {
        val plan = resolver(trakt = false, simkl = false).first.resolve(hasLocalHistory = true)

        assertEquals(FeedTierPlan(FeedTier.B_LOCAL, listOf(FeedSourceKind.RELATED_TMDB)), plan)
    }

    @Test
    fun `one tracker picks tier C or D with TMDB as last resort`() = runTest {
        assertEquals(
            FeedTierPlan(FeedTier.C_TRAKT, listOf(FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_TMDB)),
            resolver(trakt = true, simkl = false).first.resolve(hasLocalHistory = true)
        )
        assertEquals(
            FeedTierPlan(FeedTier.D_SIMKL, listOf(FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TMDB)),
            resolver(trakt = false, simkl = true).first.resolve(hasLocalHistory = true)
        )
    }

    @Test
    fun `both trackers follow the More like this preference`() = runTest {
        assertEquals(
            listOf(FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_TMDB),
            resolver(true, true, MoreLikeThisSourcePreference.SIMKL).first.resolve(true).relatedOrder
        )
        assertEquals(
            listOf(FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TMDB),
            resolver(true, true, MoreLikeThisSourcePreference.TRAKT).first.resolve(true).relatedOrder
        )
        val tmdbFirst = resolver(true, true, MoreLikeThisSourcePreference.TMDB).first.resolve(true)
        assertEquals(FeedTier.E_BOTH, tmdbFirst.tier)
        assertEquals(FeedSourceKind.RELATED_TMDB, tmdbFirst.relatedOrder.first())
    }

    @Test
    fun `the preference is only read when both trackers are connected`() = runTest {
        val (single, settings) = resolver(trakt = true, simkl = false)

        single.resolve(hasLocalHistory = true)

        verify(exactly = 0) { settings.moreLikeThisSource }
    }
}
