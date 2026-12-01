package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.feedProgress
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Event rules of the feed session: learning, Not interested, live watched mode, playback errors. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DefaultFeedSessionEventsTest {

    private val sample = FeedWatchSample(watchedMs = 4_000L, durationMs = 10_000L)

    private fun TestScope.opened(harness: FeedSessionHarness): FeedSessionHarness {
        harness.session.open(backgroundScope)
        settle()
        return harness
    }

    private fun TestScope.mixedHarness(preload: Int = 1) =
        FeedSessionHarness(backgroundScope, catalogSource(feedTestCatalog("c", 30, GENRES)), preload = preload)

    @Test
    fun `leaving a trailer writes a TrailerLeft event`() = runTest {
        val harness = opened(mixedHarness())
        val left = harness.session.state.value.items.first()

        assertEquals(FeedMoveResult.MOVED, harness.session.next(sample))
        settle()

        assertEquals(1, harness.stored.eventCount)
        assertTrue(left.candidate.ids.any { it in harness.stored.seenAtMs })
    }

    @Test
    fun `not interested hides the title, keeps the pinned head and blocks its genre`() = runTest {
        val harness = opened(mixedHarness())
        val before = harness.session.state.value
        val current = before.items[before.index]
        val pinnedNext = before.items[before.index + 1]
        val genre = current.candidate.mainGenre

        harness.session.onAction(FeedActionKind.NOT_INTERESTED, sample)
        settle()

        val after = harness.session.state.value
        assertEquals(before.index, after.index)
        assertEquals(pinnedNext.key, after.items[after.index].key)
        assertTrue(after.items.none { it.key == current.key })
        assertTrue(current.candidate.ids.all { it in harness.stored.hiddenIds })

        repeat(5) {
            harness.session.next(sample)
            settle()
        }
        val queue = harness.session.state.value.items
        val nextFive = queue.drop(after.index + 2).take(5)
        assertEquals(5, nextFive.size)
        assertTrue(nextFive.none { it.candidate.mainGenre == genre })
    }

    @Test
    fun `other actions only learn`() = runTest {
        val harness = opened(mixedHarness())
        val before = harness.session.state.value

        harness.session.onAction(FeedActionKind.MY_LIST, sample)
        settle()

        assertEquals(before.items.map { it.key }, harness.session.state.value.items.map { it.key })
        assertEquals(1, harness.stored.eventCount)
        assertTrue(harness.stored.hiddenIds.isEmpty())
    }

    @Test
    fun `watched titles leave the queue ahead but never the current one`() = runTest {
        val harness = opened(mixedHarness())
        val before = harness.session.state.value
        val current = before.items[before.index]
        val ahead = before.items[before.index + 2]

        harness.finishedIds.value = setOf(current.key, ahead.key)
        settle()

        val after = harness.session.state.value
        assertEquals(current.key, after.items[after.index].key)
        assertEquals(FeedWatchBadge.Finished, after.items[after.index].badge)
        assertTrue(after.items.none { it.key == ahead.key })
        assertTrue(after.items.size - 1 - after.index >= 3)
    }

    @Test
    fun `switching to show all keeps started titles and badges them`() = runTest {
        val harness = opened(mixedHarness())
        harness.settings.value = harness.settings.value.copy(feedWatchedMode = FeedWatchedMode.SHOW_ALL)
        settle()
        val before = harness.session.state.value
        val ahead = before.items[before.index + 1]

        harness.progress.value = listOf(feedProgress(ahead.key, lastWatched = 1L))
        settle()

        val badged = harness.session.state.value.items.first { it.key == ahead.key }
        assertEquals(FeedWatchBadge.MovieProgress(0.4f), badged.badge)

        harness.settings.value = harness.settings.value.copy(feedWatchedMode = FeedWatchedMode.HIDE_STARTED_OR_FINISHED)
        settle()
        assertFalse(harness.session.state.value.items.any { it.key == ahead.key })
    }

    @Test
    fun `a playback error removes the title and moves on`() = runTest {
        val harness = opened(mixedHarness())
        val before = harness.session.state.value
        val broken = before.items[before.index]

        harness.session.onPlaybackError(broken.key)
        settle()

        val after = harness.session.state.value
        assertEquals(FeedPhase.READY, after.phase)
        assertEquals(before.index, after.index)
        assertNotEquals(broken.key, after.items[after.index].key)
        assertTrue(after.items.none { it.key == broken.key })
        assertTrue(after.items.size - 1 - after.index >= 3)
    }

    private companion object {
        val GENRES = listOf("action", "comedy", "drama", "horror", "thriller")
    }
}
