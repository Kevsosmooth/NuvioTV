package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The cast panel mode: opens over the playing trailer, holds the info, Back returns to the buttons. */
@OptIn(ExperimentalCoroutinesApi::class)
class FeedCastModeTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val harness = TrailerFeedViewModelHarness()

    @Test
    fun openCastKeepsPlaybackAndHoldsTheInfo() = runTest {
        val viewModel = harness.start(this)
        viewModel.onIntent(TrailerFeedIntent.OpenButtons)
        val callsBefore = harness.playback.calls.toList()
        val playingBefore = harness.playback.playing.toList()

        viewModel.onIntent(TrailerFeedIntent.OpenCast)
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS * 3)
        runCurrent()

        assertEquals(FeedMode.CAST, viewModel.uiState.value.mode)
        assertTrue(viewModel.uiState.value.infoVisible)
        assertEquals(callsBefore, harness.playback.calls)
        assertEquals(playingBefore, harness.playback.playing)
    }

    @Test
    fun closeCastReturnsToTheButtons() = runTest {
        val viewModel = harness.start(this)
        viewModel.onIntent(TrailerFeedIntent.OpenButtons)
        viewModel.onIntent(TrailerFeedIntent.OpenCast)

        viewModel.onIntent(TrailerFeedIntent.CloseCast)

        assertEquals(FeedMode.BUTTONS, viewModel.uiState.value.mode)
    }

    @Test
    fun backIntentClosesCastThenButtonsThenLeavesWatchToTheRoute() {
        assertEquals(TrailerFeedIntent.CloseCast, FeedKeyMapper.backIntent(FeedMode.CAST))
        assertEquals(TrailerFeedIntent.CloseButtons, FeedKeyMapper.backIntent(FeedMode.BUTTONS))
        assertNull(FeedKeyMapper.backIntent(FeedMode.WATCH))
    }
}
