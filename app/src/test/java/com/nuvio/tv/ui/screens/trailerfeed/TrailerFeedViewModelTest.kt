package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Chrome timers, moves, edges and end-of-trailer handling. Lifecycle and actions live in sibling tests. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrailerFeedViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val harness = TrailerFeedViewModelHarness()
    private val session get() = harness.session
    private val playback get() = harness.playback

    @Test
    fun infoPanelFadesAfterFourIdleSecondsAndAnyKeyBringsItBack() = runTest {
        val viewModel = harness.start(this)
        assertTrue(viewModel.uiState.value.infoVisible)

        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS - 1)
        runCurrent()
        assertTrue(viewModel.uiState.value.infoVisible)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(viewModel.uiState.value.infoVisible)

        viewModel.onIntent(TrailerFeedIntent.UserActivity)
        assertTrue(viewModel.uiState.value.infoVisible)
        advanceTimeBy(FeedChromeTimers.INFO_IDLE_MS)
        runCurrent()
        assertFalse(viewModel.uiState.value.infoVisible)
    }

    @Test
    fun playIconShowsOnlyAfterAPressAndClearsAfterOneSecond() = runTest {
        val viewModel = harness.start(this)
        playback.progress(positionMs = 2_000L, durationMs = 30_000L)
        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        assertNull(viewModel.uiState.value.playIcon)

        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        assertEquals(FeedPlayIcon.PAUSE, viewModel.uiState.value.playIcon)
        assertEquals(listOf(false), playback.playing)
        advanceTimeBy(FeedChromeTimers.PLAY_ICON_MS - 1)
        runCurrent()
        assertEquals(FeedPlayIcon.PAUSE, viewModel.uiState.value.playIcon)
        advanceTimeBy(1)
        runCurrent()
        assertNull(viewModel.uiState.value.playIcon)

        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        assertEquals(FeedPlayIcon.PLAY, viewModel.uiState.value.playIcon)
        assertEquals(listOf(false, true), playback.playing)
    }

    @Test
    fun seekExpandsTheBarAndAddsUpTheSkipUntilItSettles() = runTest {
        val viewModel = harness.start(this)

        viewModel.onIntent(TrailerFeedIntent.Seek(10_000L))
        viewModel.onIntent(TrailerFeedIntent.Seek(10_000L))
        viewModel.onIntent(TrailerFeedIntent.Seek(-10_000L))
        viewModel.onIntent(TrailerFeedIntent.Seek(10_000L))

        assertEquals(listOf(10_000L, 10_000L, -10_000L, 10_000L), playback.seeks)
        assertEquals(FeedProgressUi(expanded = true, skipSeconds = 20), viewModel.uiState.value.progress)
        advanceTimeBy(FeedChromeTimers.SEEK_EXPANDED_MS)
        runCurrent()
        assertFalse(viewModel.uiState.value.progress.expanded)
        assertNull(viewModel.uiState.value.progress.skipSeconds)
    }

    @Test
    fun edgesShowFirstAndLastToasts() = runTest {
        val viewModel = harness.start(this, count = 2)

        viewModel.onIntent(TrailerFeedIntent.Previous)
        assertEquals(FeedToast.FIRST, viewModel.uiState.value.toast)
        viewModel.onIntent(TrailerFeedIntent.ToastShown)
        assertNull(viewModel.uiState.value.toast)

        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        assertEquals("tt1", viewModel.uiState.value.item?.key)
        assertNull(viewModel.uiState.value.toast)
        viewModel.onIntent(TrailerFeedIntent.Next)
        assertEquals(FeedToast.LAST, viewModel.uiState.value.toast)
    }

    @Test
    fun playbackWindowPreloadsOneBehindAndTheDeviceLimitAhead() = runTest {
        val viewModel = harness.start(this, count = 6)
        val first = playback.shows.single()
        assertEquals("tt0", first.first.current.key)
        assertEquals(emptyList<String>(), first.first.previous.map { it.key })
        assertEquals(listOf("tt1", "tt2"), first.first.next.map { it.key })

        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()

        val (window, start) = playback.shows.last()
        assertEquals("tt2", window.current.key)
        assertEquals(listOf("tt1"), window.previous.map { it.key })
        assertEquals(listOf("tt3", "tt4"), window.next.map { it.key })
        assertEquals(0L, start)
        assertEquals(3, playback.shows.size)
    }

    @Test
    fun nextWhileTheQueueIsStillResolvingMovesOnceTheNextTitleArrives() = runTest {
        val viewModel = harness.start(this, count = 1)
        session.forcedNext = FeedMoveResult.WAITING
        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        assertEquals("tt0", viewModel.uiState.value.item?.key)

        session.forcedNext = null
        session.load(feedItems(3))
        runCurrent()

        assertEquals("tt1", viewModel.uiState.value.item?.key)
        assertEquals(listOf("tt0", "tt1"), playback.shows.map { it.first.current.key })
    }

    @Test
    fun playbackErrorIsForwardedOncePerKey() = runTest {
        harness.start(this)

        playback.playback.value = playback.playback.value.copy(errorKey = "tt0")
        runCurrent()
        playback.progress(positionMs = 1_000L, durationMs = 2_000L)
        runCurrent()

        assertEquals(listOf("tt0"), session.errors)
    }

    @Test
    fun endedTrailerAutoAdvancesWithTheFullWatchSample() = runTest {
        val viewModel = harness.start(this)
        playback.progress(positionMs = 30_000L, durationMs = 30_000L)
        runCurrent()

        playback.playback.value = playback.playback.value.copy(ended = true)
        runCurrent()

        assertEquals("tt1", viewModel.uiState.value.item?.key)
        assertEquals(FeedWatchSample(watchedMs = 30_000L, durationMs = 30_000L), session.samples.single())
        assertEquals("tt1", playback.shows.last().first.current.key)
    }

    @Test
    fun withAutoAdvanceOffTheEndStaysAndOkReplays() = runTest {
        val manual = TrailerFeedViewModelHarness(TrailerFeedSettings(autoAdvance = false))
        val viewModel = manual.start(this)
        manual.playback.progress(positionMs = 30_000L, durationMs = 30_000L)
        manual.playback.playback.value = manual.playback.playback.value.copy(ended = true)
        runCurrent()

        assertEquals("tt0", viewModel.uiState.value.item?.key)
        assertTrue(manual.session.samples.isEmpty())

        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        assertEquals(listOf(true), manual.playback.playing)
        assertEquals(FeedPlayIcon.PLAY, viewModel.uiState.value.playIcon)
        runCurrent()
        viewModel.onIntent(TrailerFeedIntent.TogglePlay)
        assertEquals(listOf(true, false), manual.playback.playing)
    }
}
