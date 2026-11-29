package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.data.local.TrailerFeedSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Paused titles keep their info up; the side-menu latch sets on the first idle hide and holds until leave. */
@OptIn(ExperimentalCoroutinesApi::class)
class FeedChromeHoldTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val harness = TrailerFeedViewModelHarness()

    @Test
    fun pauseHoldsTheInfoAndPlayRestartsTheIdleTimer() = runTest {
        val viewModel = harness.start(this)

        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS * 3)
        runCurrent()
        assertTrue(viewModel.uiState.value.infoVisible)

        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS - 1)
        runCurrent()
        assertTrue(viewModel.uiState.value.infoVisible)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(viewModel.uiState.value.infoVisible)
    }

    @Test
    fun keyPressWhilePausedDoesNotStartAHideTimer() = runTest {
        val viewModel = harness.start(this)
        viewModel.onIntent(TrailerFeedIntent.TogglePlay)

        viewModel.onIntent(TrailerFeedIntent.UserActivity)
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS * 2)
        runCurrent()
        assertTrue(viewModel.uiState.value.infoVisible)
    }

    @Test
    fun movingToANewTitleReleasesTheHold() = runTest {
        val viewModel = harness.start(this)
        viewModel.onIntent(TrailerFeedIntent.TogglePlay)

        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS)
        runCurrent()
        assertFalse(viewModel.uiState.value.infoVisible)
    }

    @Test
    fun endWithoutAutoAdvanceHoldsTheInfo() = runTest {
        val viewModel = harness.start(this)
        harness.settings.tryEmit(TrailerFeedSettings(autoAdvance = false))
        runCurrent()

        harness.playback.playback.value = harness.playback.playback.value.copy(ended = true)
        runCurrent()
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS * 2)
        runCurrent()
        assertTrue(viewModel.uiState.value.infoVisible)
    }

    @Test
    fun railLatchesOnFirstIdleHideAndHoldsUntilLeave() = runTest {
        val viewModel = harness.start(this)
        assertFalse(viewModel.uiState.value.railHidden)

        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS)
        runCurrent()
        assertTrue(viewModel.uiState.value.railHidden)

        viewModel.onIntent(TrailerFeedIntent.UserActivity)
        viewModel.onIntent(TrailerFeedIntent.Next)
        viewModel.onIntent(TrailerFeedIntent.Seek(10_000L))
        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        runCurrent()
        assertTrue(viewModel.uiState.value.railHidden)

        viewModel.leave()
        assertFalse(viewModel.uiState.value.railHidden)
    }

    @Test
    fun movesRecordTheirDirection() = runTest {
        val viewModel = harness.start(this)

        viewModel.onIntent(TrailerFeedIntent.Next)
        assertTrue(viewModel.uiState.value.movedForward)
        viewModel.onIntent(TrailerFeedIntent.Previous)
        assertFalse(viewModel.uiState.value.movedForward)
    }
}
