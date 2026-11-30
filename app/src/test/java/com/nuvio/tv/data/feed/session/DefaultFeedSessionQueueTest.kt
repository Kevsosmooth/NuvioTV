package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Queue rules of the feed session: resolve-first, resolve ahead, no wrap, paging, dry round. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DefaultFeedSessionQueueTest {

    private val sample = FeedWatchSample(watchedMs = 4_000L, durationMs = 10_000L)

    private fun TestScope.opened(harness: FeedSessionHarness): FeedSessionHarness {
        harness.session.open(backgroundScope)
        settle()
        return harness
    }

    private fun FeedQueueState.ahead(): Int = items.size - 1 - index

    @Test
    fun `the first item appears only after its trailer resolved`() = runTest {
        val harness = FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 30)))
        val gate = CompletableDeferred<Unit>()
        harness.resolver.gate = gate
        opened(harness)

        assertEquals(FeedPhase.LOADING, harness.session.state.value.phase)
        assertTrue(harness.session.state.value.items.isEmpty())

        gate.complete(Unit)
        settle()

        val state = harness.session.state.value
        assertEquals(FeedPhase.READY, state.phase)
        assertEquals(0, state.index)
        assertTrue(state.items.isNotEmpty())
        assertTrue(state.items.all { it.trailer.videoUrl.isNotEmpty() })
    }

    @Test
    fun `unresolvable titles are dropped and the next planned title is pulled`() = runTest {
        val catalog = feedTestCatalog("c", 30)
        val unresolvable = catalog.take(10).flatMapTo(HashSet()) { it.ids }
        val harness = opened(
            FeedSessionHarness(backgroundScope, catalogSource(catalog), resolver = FakeFeedItemResolver(unresolvable))
        )

        val state = harness.session.state.value
        assertEquals(FeedPhase.READY, state.phase)
        assertTrue(state.ahead() >= 3)
        assertTrue(state.items.none { it.candidate.ids.any(unresolvable::contains) })
    }

    @Test
    fun `three titles stay resolved ahead with at most two lookups in flight`() = runTest {
        val resolver = FakeFeedItemResolver(delayMs = 500L)
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 30)), resolver = resolver))

        assertTrue(harness.session.state.value.ahead() >= 3)
        repeat(8) {
            assertEquals(FeedMoveResult.MOVED, harness.session.next(sample))
            settle()
            assertTrue(harness.session.state.value.ahead() >= 3)
        }
        assertTrue("peak in flight ${resolver.maxInFlight}", resolver.maxInFlight in 1..2)
        assertTrue(resolver.heights.all { it == FEED_TEST_MAX_HEIGHT })
    }

    @Test
    fun `previous at the first title does not wrap`() = runTest {
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 30))))

        assertEquals(FeedMoveResult.AT_FIRST, harness.session.previous(sample))
        assertEquals(0, harness.session.state.value.index)
        assertEquals(FeedMoveResult.MOVED, harness.session.next(sample))
        settle()
        assertEquals(FeedMoveResult.MOVED, harness.session.previous(sample))
        assertEquals(0, harness.session.state.value.index)
    }

    @Test
    fun `next waits while the next lookup runs and stops at the last title`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val harness = FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 3)))
        opened(harness)
        val last = harness.session.state.value.items.lastIndex
        repeat(last) { harness.session.next(sample) }
        settle()
        assertEquals(last, harness.session.state.value.index)

        assertEquals(FeedMoveResult.AT_LAST, harness.session.next(sample))
        assertEquals(FeedMoveResult.AT_LAST, harness.session.next(sample))
        assertEquals(last, harness.session.state.value.index)

        val slow = FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("s", 30)))
        slow.resolver.gate = gate
        slow.session.open(backgroundScope)
        settle()
        assertEquals(FeedMoveResult.WAITING, slow.session.next(sample))
        gate.complete(Unit)
        settle()
        assertEquals(FeedMoveResult.MOVED, slow.session.next(sample))
    }

    @Test
    fun `the next page is mixed near the end of the plan`() = runTest {
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 90, GENRES))))

        repeat(40) {
            harness.session.next(sample)
            settle()
        }

        val shown = harness.session.state.value.items.map { it.key }
        assertTrue(shown.any { it.removePrefix("c").toInt() >= 30 })
        assertEquals(shown.size, shown.toSet().size)
    }

    @Test
    fun `a dry pool plays every title once and then ends`() = runTest {
        val catalog = feedTestCatalog("c", 40, GENRES)
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(catalog)))

        var moves = 0
        while (harness.session.next(sample) == FeedMoveResult.MOVED && moves < 100) {
            moves++
            settle()
        }
        settle()

        val state = harness.session.state.value
        val shown = state.items.map { it.key }
        assertEquals(FeedMoveResult.AT_LAST, harness.session.next(sample))
        assertEquals(state.items.lastIndex, state.index)
        assertEquals(shown.size, shown.toSet().size)
        assertEquals(catalog.map { feedLookupId(it) }.toSet(), shown.toSet())
    }

    @Test
    fun `a feed with no titles is empty`() = runTest {
        val harness = opened(FeedSessionHarness(backgroundScope, catalogSource(emptyList())))

        assertEquals(FeedPhase.EMPTY, harness.session.state.value.phase)
        assertEquals(FeedMoveResult.AT_LAST, harness.session.next(sample))
        assertEquals(FeedMoveResult.AT_FIRST, harness.session.previous(sample))
    }

    @Test
    fun `close resets the state and ignores late results`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val harness = FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 30)))
        harness.resolver.gate = gate
        opened(harness)

        harness.session.close()
        gate.complete(Unit)
        settle()

        assertTrue(harness.session.state.value.items.isEmpty())
        assertEquals(FeedPhase.LOADING, harness.session.state.value.phase)
    }

    private companion object {
        val GENRES = listOf("action", "comedy", "drama", "horror", "thriller")
    }
}
