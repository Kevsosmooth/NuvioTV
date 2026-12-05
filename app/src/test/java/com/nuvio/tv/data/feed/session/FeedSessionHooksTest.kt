package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedPlanStages
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.FeedStagedRanking
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The session's hooks for the seen ledger and follow-ups: shown titles, events, offers, catch-up paging. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedSessionHooksTest {

    private val sample = FeedWatchSample(watchedMs = 9_500L, durationMs = 10_000L)
    private val catalog = feedTestCatalog("c", 30, listOf("action", "comedy", "drama"))

    private fun TestScope.opened(harness: FeedSessionHarness): FeedSessionHarness {
        harness.session.open(backgroundScope)
        settle()
        return harness
    }

    @Test
    fun `shown titles, left trailers and actions reach the follow-up engine`() = runTest {
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(catalog)))
        val engine = harness.engines.single()
        val first = harness.session.state.value.items[0]
        assertEquals(listOf(first.candidate), engine.shown)

        harness.session.next(sample)
        settle()
        val second = harness.session.state.value.items[1]
        harness.session.onAction(FeedActionKind.DETAILS, sample)
        settle()

        assertEquals(listOf(first.candidate, second.candidate), engine.shown)
        val (left, leftItem) = engine.events[0]
        assertTrue(left is FeedEvent.TrailerLeft)
        assertEquals(first.candidate, (left as FeedEvent.TrailerLeft).candidate)
        assertEquals(0.95, left.watchedFraction, 1e-9)
        assertEquals(first.key, leftItem.key)
        assertEquals(FeedEvent.Action(second.candidate, FeedActionKind.DETAILS) to second, engine.events[1])
        assertEquals(2, engine.events.size)
    }

    @Test
    fun `a warm queue reports nothing shown until it is opened`() = runTest {
        val harness = FeedSessionHarness(backgroundScope, catalogSource(catalog))
        harness.session.prewarm()
        settle()
        val engine = harness.engines.single()
        assertTrue(engine.shown.isEmpty())

        harness.session.open(backgroundScope)
        settle()

        assertEquals(listOf(harness.session.state.value.items[0].candidate), engine.shown)
    }

    @Test
    fun `titles a follow-up finds are offered to the pool`() = runTest {
        val extra = feedCandidate("f0", genres = listOf("drama"))
        val harness = opened(
            FeedSessionHarness(backgroundScope, catalogSource(catalog), followUp = { event ->
                if (event is FeedEvent.TrailerLeft) FeedFollowUpResult(listOf(extra), replan = true) else FeedFollowUpResult.NONE
            })
        )
        val engine = harness.engines.single()

        harness.session.next(sample)
        settle()
        harness.session.onAction(FeedActionKind.MY_LIST, sample)
        settle()

        assertFalse(engine.pools[0].any { it.sharesAliasWith(extra.ids) })
        assertTrue(engine.pools[1].any { it.sharesAliasWith(extra.ids) })
    }

    @Test
    fun `an offer never marks the pool dry`() = runTest {
        val pool = feedTestPool(catalogSource(catalog), FeedSessionClock({ FEED_TEST_NOW }, Random(1)))
        pool.start(emptyList(), FeedProfile())
        pool.merge(catalog.take(5))

        pool.offer(catalog.take(5))
        assertFalse(pool.dry)
        val extra = feedCandidate("f0")
        pool.offer(listOf(extra))
        assertFalse(pool.dry)
        assertTrue(pool.candidates().any { it.sharesAliasWith(extra.ids) })

        pool.merge(catalog.take(5))
        assertTrue(pool.dry)
    }

    @Test
    fun `an offer tags pool titles with the latest follow-up anchor`() = runTest {
        val pool = feedTestPool(catalogSource(catalog), FeedSessionClock({ FEED_TEST_NOW }, Random(1)))
        pool.start(emptyList(), FeedProfile())
        pool.merge(catalog.take(5))
        val watch = FeedWatchSnapshot()

        assertTrue(pool.nextPageRequest(FeedProfile(), watch, emptySet()).queuedIds.containsAll(catalog[2].ids))
        assertFalse(pool.offerRequest(FeedProfile(), watch, emptySet()).queuedIds.any(catalog[2].ids::contains))

        pool.offer(listOf(catalog[2].copy(followUpOf = "First", sourceRank = 99)))
        pool.offer(listOf(catalog[2].copy(followUpOf = "Second")))

        assertEquals(5, pool.candidates().size)
        assertEquals(catalog[2].copy(followUpOf = "Second"), pool.candidates()[2])
        assertEquals(catalog.take(5).filterIndexed { i, _ -> i != 2 }, pool.candidates().filterIndexed { i, _ -> i != 2 })
    }

    @Test
    fun `a plan short of fresh titles pages to catch up at most three times`() = runTest {
        val baseline = PagingSource(feedTestCatalog("p", 400, listOf("action", "comedy", "drama")))
        opened(FeedSessionHarness(backgroundScope, setOf(baseline)))
        val catchingUp = PagingSource(feedTestCatalog("p", 400, listOf("action", "comedy", "drama")))
        val stages = mockk<FeedPlanStages> {
            every { apply(any(), any(), any(), any()) } answers { FeedStagedRanking(firstArg(), freshShort = true) }
        }
        val harness = opened(FeedSessionHarness(backgroundScope, setOf(catchingUp), stages = stages))

        assertEquals(baseline.pages.size + 3, catchingUp.pages.size)
        repeat(6) {
            harness.session.next(sample)
            settle()
        }
        assertEquals(baseline.pages.size + 3, catchingUp.pages.size)
    }

    /** A catalog that serves unseen titles on every page and records the pages asked for. */
    private class PagingSource(private val items: List<FeedCandidate>) : FeedCandidateSource {
        val pages = HashSet<Int>()
        override val kind: FeedSourceKind = FeedSourceKind.ADDON_CATALOG

        override suspend fun isAvailable(): Boolean = true

        override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
            pages += request.pageIndex
            return items.filterNot { it.sharesAliasWith(request.excludeIds) }.take(request.limit)
        }
    }
}
