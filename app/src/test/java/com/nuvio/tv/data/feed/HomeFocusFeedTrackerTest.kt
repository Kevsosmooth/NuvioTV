package com.nuvio.tv.data.feed

import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeFocusFeedTrackerTest {

    private var stored = FeedProfile()
    private val store = mockk<TrailerFeedProfileDataStore> {
        coEvery { update(any()) } coAnswers {
            stored = firstArg<(FeedProfile) -> FeedProfile>()(stored)
        }
    }
    private val learner = FeedLearner(now = { NOW_MS })

    private fun tracker(scope: CoroutineScope, enabled: Boolean = true) =
        HomeFocusFeedTracker(store, scope, enabled, learner)

    private fun expectedAfter(vararg genreLists: List<String>): FeedProfile =
        genreLists.fold(FeedProfile()) { profile, genres ->
            learner.apply(profile, FeedEvent.HomeFocus(genres = genres, dwellMs = DWELL_MS))
        }

    private fun TestScope.advance(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `focus held for three seconds writes one HomeFocus event`() = runTest {
        val tracker = tracker(backgroundScope)

        tracker.onFocus("tt1", ACTION)
        advance(DWELL_MS - 1)
        coVerify(exactly = 0) { store.update(any()) }

        advance(1)
        coVerify(exactly = 1) { store.update(any()) }
        assertEquals(expectedAfter(ACTION), stored)
        assertNotEquals(FeedProfile(), stored)
    }

    @Test
    fun `focus change before three seconds cancels the pending write`() = runTest {
        val tracker = tracker(backgroundScope)

        tracker.onFocus("tt1", ACTION)
        advance(DWELL_MS - 500)
        tracker.onFocus("tt2", DRAMA)
        advance(DWELL_MS - 1)
        coVerify(exactly = 0) { store.update(any()) }

        advance(1)
        coVerify(exactly = 1) { store.update(any()) }
        assertEquals(expectedAfter(DRAMA), stored)
    }

    @Test
    fun `refocusing the same item does not restart the dwell`() = runTest {
        val tracker = tracker(backgroundScope)

        tracker.onFocus("tt1", ACTION)
        advance(DWELL_MS - 500)
        tracker.onFocus("tt1", ACTION)
        advance(500)

        coVerify(exactly = 1) { store.update(any()) }
    }

    @Test
    fun `item without genres writes nothing and still cancels the pending write`() = runTest {
        val tracker = tracker(backgroundScope)

        tracker.onFocus("tt1", ACTION)
        advance(DWELL_MS - 500)
        tracker.onFocus("tt2", emptyList())
        advance(DWELL_MS * 2)

        coVerify(exactly = 0) { store.update(any()) }
    }

    @Test
    fun `no-op when in-app trailers are off`() = runTest {
        val tracker = tracker(backgroundScope, enabled = false)

        tracker.onFocus("tt1", ACTION)
        advance(DWELL_MS * 2)

        coVerify(exactly = 0) { store.update(any()) }
        assertEquals(FeedProfile(), stored)
    }

    private companion object {
        const val DWELL_MS = 3_000L
        const val NOW_MS = 1_700_000_000_000L
        val ACTION = listOf("Action")
        val DRAMA = listOf("Drama")
    }
}
