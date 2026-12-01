package com.nuvio.tv.data.feed

import com.nuvio.tv.data.local.MoreLikeThisSourcePreference
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCandidateMixerTest {
    private val plenty = 60

    private fun allSources(): Set<FeedCandidateSource> = setOf(
        fakeFeedSource(FeedSourceKind.MY_LIST, "list", plenty),
        fakeFeedSource(FeedSourceKind.RELATED_TMDB, "tmdbrel", plenty),
        fakeFeedSource(FeedSourceKind.RELATED_TRAKT, "trakt", plenty),
        fakeFeedSource(FeedSourceKind.RELATED_SIMKL, "simkl", plenty),
        fakeFeedSource(FeedSourceKind.TMDB_TRENDING, "trend", plenty),
        fakeFeedSource(FeedSourceKind.TMDB_DISCOVER, "disc", plenty),
        fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty)
    )

    private fun plan(tier: FeedTier, preference: MoreLikeThisSourcePreference = MoreLikeThisSourcePreference.TRAKT) =
        when (tier) {
            FeedTier.A_COLD -> FeedTierResolver.planFor(false, false, false, preference)
            FeedTier.B_LOCAL -> FeedTierResolver.planFor(true, false, false, preference)
            FeedTier.C_TRAKT -> FeedTierResolver.planFor(true, true, false, preference)
            FeedTier.D_SIMKL -> FeedTierResolver.planFor(true, false, true, preference)
            FeedTier.E_BOTH -> FeedTierResolver.planFor(true, true, true, preference)
        }

    private fun List<FeedCandidate>.countsBySource(): Map<FeedSourceKind, Int> = groupingBy { it.source }.eachCount()

    private suspend fun mix(
        sources: Set<FeedCandidateSource>,
        tier: FeedTier,
        request: FeedMixRequest = FeedMixRequest(),
        preference: MoreLikeThisSourcePreference = MoreLikeThisSourcePreference.TRAKT
    ): List<FeedCandidate> = FeedCandidateMixer(sources).mix(plan(tier, preference), request)

    @Test
    fun `tier A is trending 3, discover 9 and catalog 18`() = runTest {
        val page = mix(allSources(), FeedTier.A_COLD)

        assertEquals(
            mapOf(
                FeedSourceKind.TMDB_TRENDING to 3,
                FeedSourceKind.TMDB_DISCOVER to 9,
                FeedSourceKind.ADDON_CATALOG to 18
            ),
            page.countsBySource()
        )
    }

    @Test
    fun `tier B mixes TMDB related 11, list 4, trending 3, discover 3, catalog 9`() = runTest {
        val page = mix(allSources(), FeedTier.B_LOCAL)

        assertEquals(
            mapOf(
                FeedSourceKind.RELATED_TMDB to 11,
                FeedSourceKind.MY_LIST to 4,
                FeedSourceKind.TMDB_TRENDING to 3,
                FeedSourceKind.TMDB_DISCOVER to 3,
                FeedSourceKind.ADDON_CATALOG to 9
            ),
            page.countsBySource()
        )
    }

    @Test
    fun `tier C takes 14 related from Trakt`() = runTest {
        val page = mix(allSources(), FeedTier.C_TRAKT)

        assertEquals(trackerMix(FeedSourceKind.RELATED_TRAKT), page.countsBySource())
    }

    @Test
    fun `tier D takes 14 related from Simkl`() = runTest {
        val page = mix(allSources(), FeedTier.D_SIMKL)

        assertEquals(trackerMix(FeedSourceKind.RELATED_SIMKL), page.countsBySource())
    }

    @Test
    fun `tier E takes related from the preferred provider`() = runTest {
        val simklFirst = mix(allSources(), FeedTier.E_BOTH, preference = MoreLikeThisSourcePreference.SIMKL)
        val traktFirst = mix(allSources(), FeedTier.E_BOTH, preference = MoreLikeThisSourcePreference.TRAKT)

        assertEquals(trackerMix(FeedSourceKind.RELATED_SIMKL), simklFirst.countsBySource())
        assertEquals(trackerMix(FeedSourceKind.RELATED_TRAKT), traktFirst.countsBySource())
    }

    @Test
    fun `tier E falls back to the other provider when the preferred one is empty`() = runTest {
        val sources = allSources().filterNot { it.kind == FeedSourceKind.RELATED_TRAKT }.toSet() +
            fakeFeedSource(FeedSourceKind.RELATED_TRAKT, "trakt", 0)

        val page = mix(sources, FeedTier.E_BOTH, preference = MoreLikeThisSourcePreference.TRAKT)

        assertEquals(trackerMix(FeedSourceKind.RELATED_SIMKL), page.countsBySource())
    }

    @Test
    fun `short sources spill into discover, then catalog`() = runTest {
        val sources = setOf(
            fakeFeedSource(FeedSourceKind.MY_LIST, "list", 1),
            fakeFeedSource(FeedSourceKind.RELATED_TMDB, "tmdbrel", 5),
            fakeFeedSource(FeedSourceKind.TMDB_DISCOVER, "disc", 10),
            fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty)
        )

        val page = mix(sources, FeedTier.B_LOCAL)

        assertEquals(30, page.size)
        assertEquals(
            mapOf(
                FeedSourceKind.MY_LIST to 1,
                FeedSourceKind.RELATED_TMDB to 5,
                FeedSourceKind.TMDB_DISCOVER to 10,
                FeedSourceKind.ADDON_CATALOG to 14
            ),
            page.countsBySource()
        )
    }

    @Test
    fun `a short list spills into related first`() = runTest {
        val sources = allSources().filterNot { it.kind == FeedSourceKind.MY_LIST }.toSet() +
            fakeFeedSource(FeedSourceKind.MY_LIST, "list", 1)

        val page = mix(sources, FeedTier.B_LOCAL)

        assertEquals(30, page.size)
        assertEquals(14, page.countsBySource()[FeedSourceKind.RELATED_TMDB])
        assertEquals(3, page.countsBySource()[FeedSourceKind.TMDB_TRENDING])
        assertEquals(3, page.countsBySource()[FeedSourceKind.TMDB_DISCOVER])
        assertEquals(9, page.countsBySource()[FeedSourceKind.ADDON_CATALOG])
    }

    @Test
    fun `genre discover fills before plain discover`() = runTest {
        val sources = allSources() + fakeFeedSource(FeedSourceKind.TMDB_DISCOVER_GENRE, "genre", 4)

        val page = mix(sources, FeedTier.A_COLD)

        assertEquals(4, page.countsBySource()[FeedSourceKind.TMDB_DISCOVER_GENRE])
        assertEquals(5, page.countsBySource()[FeedSourceKind.TMDB_DISCOVER])
    }

    @Test
    fun `every tier gives trending 3 slots`() = runTest {
        FeedTier.entries.forEach { tier ->
            val page = mix(allSources(), tier)

            assertEquals("tier $tier", 3, page.countsBySource()[FeedSourceKind.TMDB_TRENDING])
            assertEquals("tier $tier", 30, page.size)
        }
    }

    @Test
    fun `trending slots left empty go to discover`() = runTest {
        val noTrending = allSources().filterNot { it.kind == FeedSourceKind.TMDB_TRENDING }.toSet()

        val page = mix(noTrending, FeedTier.A_COLD)

        assertEquals(mapOf(FeedSourceKind.TMDB_DISCOVER to 12, FeedSourceKind.ADDON_CATALOG to 18), page.countsBySource())
    }

    @Test
    fun `a trending title also found by discover keeps the trending copy`() = runTest {
        val trending = feedCandidate("tmdb:5", source = FeedSourceKind.TMDB_TRENDING)
        val discover = feedCandidate("tmdb:5", source = FeedSourceKind.TMDB_DISCOVER)
        val sources = setOf(
            fakeFeedSourceOf(FeedSourceKind.TMDB_TRENDING, listOf(trending)),
            fakeFeedSourceOf(FeedSourceKind.TMDB_DISCOVER, listOf(discover), honoursExclude = false),
            fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty)
        )

        val page = mix(sources, FeedTier.A_COLD)

        assertEquals(listOf(FeedSourceKind.TMDB_TRENDING), page.filter { "tmdb:5" in it.ids }.map { it.source })
    }

    @Test
    fun `keyless cold start fills the page from the catalog`() = runTest {
        val sources = setOf(
            fakeFeedSource(FeedSourceKind.TMDB_DISCOVER, "disc", plenty, available = false),
            fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty)
        )

        val page = mix(sources, FeedTier.A_COLD)

        assertEquals(mapOf(FeedSourceKind.ADDON_CATALOG to 30), page.countsBySource())
    }

    @Test
    fun `the page is never empty while the catalog has titles, even when other sources fail`() = runTest {
        val sources = setOf(
            fakeFeedSource(FeedSourceKind.RELATED_TRAKT, "trakt", plenty, failure = IllegalStateException("down")),
            fakeFeedSource(FeedSourceKind.RELATED_SIMKL, "simkl", plenty, failure = IllegalStateException("down")),
            fakeFeedSource(FeedSourceKind.MY_LIST, "list", 0),
            fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty)
        )

        FeedTier.entries.forEach { tier ->
            val page = mix(sources, tier)
            assertEquals("tier $tier", mapOf(FeedSourceKind.ADDON_CATALOG to 30), page.countsBySource())
        }
    }

    @Test
    fun `titles shared by two sources count once and keep the stronger source`() = runTest {
        val listed = feedCandidate("tt1", source = FeedSourceKind.MY_LIST)
        val catalogCopy = feedCandidate("cinemeta:tt1", source = FeedSourceKind.ADDON_CATALOG, extraIds = setOf("tt1"))
        val sources = setOf(
            fakeFeedSourceOf(FeedSourceKind.MY_LIST, listOf(listed)),
            fakeFeedSourceOf(
                FeedSourceKind.ADDON_CATALOG,
                listOf(catalogCopy) + (0 until 40).map { feedCandidate("cat$it") },
                honoursExclude = false
            )
        )

        val page = mix(sources, FeedTier.B_LOCAL)

        val copies = page.filter { "tt1" in it.ids }
        assertEquals(1, copies.size)
        assertEquals(FeedSourceKind.MY_LIST, copies.single().source)
        assertEquals(setOf("tt1", "cinemeta:tt1"), copies.single().ids)
        assertEquals(page.size, page.flatMap { it.ids }.toSet().size - 1)
    }

    @Test
    fun `hidden, queued and watched titles are dropped even when a source ignores excludeIds`() = runTest {
        val catalog = fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty, honoursExclude = false)
        val request = FeedMixRequest(
            queuedIds = setOf("cat0"),
            hiddenIds = setOf("cat1"),
            watchStates = mapOf("cat2" to FeedWatchState.FINISHED, "cat3" to FeedWatchState.IN_PROGRESS)
        )

        val page = mix(setOf(catalog), FeedTier.A_COLD, request)
        val ids = page.flatMap { it.ids }.toSet()

        assertTrue(page.isNotEmpty())
        listOf("cat0", "cat1", "cat2", "cat3").forEach { assertFalse(it, it in ids) }
    }

    @Test
    fun `the watched mode decides which watched titles stay`() = runTest {
        val states = mapOf("cat0" to FeedWatchState.FINISHED, "cat1" to FeedWatchState.IN_PROGRESS)
        val catalog = fakeFeedSource(FeedSourceKind.ADDON_CATALOG, "cat", plenty, honoursExclude = false)

        val hideFinished = mix(
            setOf(catalog),
            FeedTier.A_COLD,
            FeedMixRequest(watchStates = states, watchedMode = FeedWatchedMode.HIDE_FINISHED)
        )
        val showAll = mix(
            setOf(catalog),
            FeedTier.A_COLD,
            FeedMixRequest(watchStates = states, watchedMode = FeedWatchedMode.SHOW_ALL)
        )

        val hideFinishedIds = hideFinished.flatMap { it.ids }.toSet()
        assertFalse("cat0" in hideFinishedIds)
        assertTrue("cat1" in hideFinishedIds)
        assertTrue(showAll.flatMap { it.ids }.containsAll(listOf("cat0", "cat1")))
    }

    private fun trackerMix(related: FeedSourceKind) = mapOf(
        related to 14,
        FeedSourceKind.MY_LIST to 4,
        FeedSourceKind.TMDB_TRENDING to 3,
        FeedSourceKind.TMDB_DISCOVER to 2,
        FeedSourceKind.ADDON_CATALOG to 7
    )
}
