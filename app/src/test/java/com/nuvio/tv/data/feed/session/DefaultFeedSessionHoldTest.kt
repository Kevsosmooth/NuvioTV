package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedResumePoint
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Holding the feed place: the held queue, the saved snapshot, restore and the open/prewarm ladder. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DefaultFeedSessionHoldTest {

    private val sample = FeedWatchSample(watchedMs = 4_000L, durationMs = 10_000L)
    private val catalog = feedTestCatalog("c", 40, listOf("action", "comedy", "drama"))

    private fun TestScope.harness(resolver: FakeFeedItemResolver = FakeFeedItemResolver()) =
        FeedSessionHarness(backgroundScope, catalogSource(catalog), resolver = resolver)

    private fun TestScope.openedAndMoved(harness: FeedSessionHarness): FeedSessionHarness {
        harness.session.open(backgroundScope)
        settle()
        assertEquals(FeedMoveResult.MOVED, harness.session.next(sample))
        settle()
        return harness
    }

    private fun FeedSessionHarness.currentKey(): String =
        session.state.value.let { it.items[it.index].key }

    private fun saved(vararg titles: FeedCandidate, positionMs: Long, ageMs: Long) =
        FeedSnapshot(titles.toList(), positionMs, savedAtMs = FEED_TEST_NOW - ageMs)

    @Test
    fun `a held queue is adopted under 30 minutes with its place`() = runTest {
        val harness = openedAndMoved(harness())
        val key = harness.currentKey()

        harness.session.hold(12_000L)
        settle()
        harness.nowMs += 29 * MINUTE_MS
        harness.session.open(backgroundScope)
        settle()

        assertEquals(1, harness.engines.size)
        assertEquals(key, harness.currentKey())
        assertEquals(FeedResumePoint(key, 12_000L), harness.session.state.value.resume)
        assertEquals(12_000L, harness.snapshots.saved.getValue(1).positionMs)
    }

    @Test
    fun `a hold older than 30 minutes opens a fresh queue and clears the snapshot`() = runTest {
        val harness = openedAndMoved(harness())
        harness.session.hold(12_000L)
        settle()
        assertNotNull(harness.snapshots.saved[1])

        harness.nowMs += 31 * MINUTE_MS
        harness.session.open(backgroundScope)
        settle()

        val state = harness.session.state.value
        assertEquals(2, harness.engines.size)
        assertEquals(1, harness.snapshots.clears)
        assertEquals(0, state.index)
        assertNull(state.resume)
        val fresh = harness.snapshots.saved.getValue(1)
        assertEquals(harness.nowMs, fresh.savedAtMs)
        assertEquals(0L, fresh.positionMs)
    }

    @Test
    fun `the hold expires after 30 minutes on its own`() = runTest {
        val harness = openedAndMoved(harness())
        harness.session.hold(12_000L)
        settle()
        assertTrue(harness.session.state.value.items.isNotEmpty())

        harness.nowMs += 31 * MINUTE_MS
        settle()

        assertTrue(harness.session.state.value.items.isEmpty())
        assertNull(harness.snapshots.saved[1])
        assertEquals(1, harness.snapshots.clears)
    }

    @Test
    fun `prewarm then open lands on the saved snapshot`() = runTest {
        val harness = harness()
        harness.snapshots.saved[1] = saved(catalog[20], catalog[21], catalog[22], positionMs = 7_000L, ageMs = 10 * MINUTE_MS)

        harness.session.prewarm()
        settle()
        assertTrue(harness.snapshots.writes.isEmpty())
        harness.session.open(backgroundScope)
        settle()

        val state = harness.session.state.value
        val keys = state.items.map { it.key }
        val restored = listOf(catalog[20], catalog[21], catalog[22]).map(::feedLookupId)
        assertEquals(1, harness.engines.size)
        assertEquals(restored, keys.take(3))
        assertEquals(0, state.index)
        assertEquals(FeedResumePoint(restored[0], 7_000L), state.resume)
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(state.items.size > 3)
        assertEquals(7_000L, harness.snapshots.writes.last().positionMs)
    }

    @Test
    fun `a warm queue restored from a snapshot is dropped once the snapshot is 30 minutes old`() = runTest {
        val harness = harness()
        harness.snapshots.saved[1] = saved(catalog[20], catalog[21], positionMs = 7_000L, ageMs = 25 * MINUTE_MS)
        harness.session.prewarm()
        settle()

        harness.nowMs += 6 * MINUTE_MS
        harness.session.open(backgroundScope)
        settle()

        assertEquals(2, harness.engines.size)
        assertNull(harness.session.state.value.resume)
        assertEquals(1, harness.snapshots.clears)
    }

    @Test
    fun `a profile switch discards the held queue`() = runTest {
        val harness = openedAndMoved(harness())
        harness.session.hold(12_000L)
        settle()

        harness.profileId = 2
        harness.session.open(backgroundScope)
        settle()

        assertEquals(2, harness.engines.size)
        assertEquals(0, harness.session.state.value.index)
        assertNull(harness.session.state.value.resume)
        assertEquals(12_000L, harness.snapshots.saved.getValue(1).positionMs)
    }

    @Test
    fun `a saved current title that fails to resolve opens on the next without resume`() = runTest {
        val resolver = FakeFeedItemResolver(unresolvable = catalog[20].ids)
        val harness = harness(resolver)
        harness.snapshots.saved[1] = saved(catalog[20], catalog[21], catalog[22], positionMs = 7_000L, ageMs = MINUTE_MS)

        harness.session.open(backgroundScope)
        settle()

        val state = harness.session.state.value
        assertEquals(feedLookupId(catalog[21]), state.items[0].key)
        assertEquals(feedLookupId(catalog[22]), state.items[1].key)
        assertNull(state.resume)
        assertTrue(state.items.none { it.key == feedLookupId(catalog[20]) })
    }

    @Test
    fun `the snapshot is written on every move and on checkpoint`() = runTest {
        val harness = openedAndMoved(harness())
        val moved = harness.snapshots.writes.last()
        val state = harness.session.state.value

        assertEquals(state.items[state.index].candidate, moved.candidates.first())
        assertEquals(0L, moved.positionMs)
        assertTrue(moved.candidates.size in 2..8)

        harness.session.checkpoint(4_200L)
        settle()

        val checkpoint = harness.snapshots.writes.last()
        assertEquals(moved.candidates.first(), checkpoint.candidates.first())
        assertEquals(4_200L, checkpoint.positionMs)
    }

    private companion object {
        const val MINUTE_MS = 60 * 1_000L
    }
}
