package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.tracking.TrackingMembershipApplyResult
import com.nuvio.tv.core.tracking.TrackingMembershipRemovalConfirmation
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import com.nuvio.tv.domain.model.LibraryEntryInput
import io.mockk.coVerify
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Enter / park / leave, the Detail trip, and the buttons-row actions. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrailerFeedViewModelLifecycleTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val harness = TrailerFeedViewModelHarness()
    private val session get() = harness.session
    private val playback get() = harness.playback

    @Test
    fun playbackWaitsForTheFirstSettingsAndUsesThem() = runTest {
        val pending = TrailerFeedViewModelHarness(initialSettings = null)
        val viewModel = pending.create()
        runCurrent()
        viewModel.enter()
        runCurrent()
        assertTrue(pending.playback.activations.isEmpty())

        pending.settings.tryEmit(TrailerFeedSettings(startWithSound = false, captions = true))
        runCurrent()

        assertEquals(listOf(false to true), pending.playback.activations)
        assertEquals(1, pending.session.opens)
    }

    @Test
    fun enterIsIdempotent() = runTest {
        val viewModel = harness.start(this)
        viewModel.enter()
        runCurrent()

        assertEquals(1, session.opens)
        assertEquals(1, playback.activations.size)
        assertEquals(1, playback.shows.size)
    }

    @Test
    fun detailsTripParksAndTheReturnResumesTheSameTitleAndPosition() = runTest {
        val viewModel = harness.start(this)
        val trips = mutableListOf<FeedDetailTrip>()
        backgroundScope.launch { viewModel.detailTrips.collect { trips += it } }
        viewModel.onIntent(TrailerFeedIntent.Next)
        runCurrent()
        playback.progress(positionMs = 12_000L, durationMs = 60_000L)
        runCurrent()
        val item = requireNotNull(viewModel.uiState.value.item)

        viewModel.onIntent(TrailerFeedIntent.Details)
        runCurrent()
        assertEquals(listOf(FeedDetailTrip(item.meta.id, item.meta.apiType, playOnLoad = false)), trips)
        assertEquals(FeedActionKind.DETAILS, session.actions.single())
        assertEquals(FeedWatchSample(watchedMs = 12_000L, durationMs = 60_000L), session.samples.last())

        viewModel.onScreenDisposed()
        viewModel.enter()
        runCurrent()

        assertEquals(1, playback.parks)
        assertEquals(0, playback.releases)
        assertEquals(0, session.closes)
        assertEquals(1, session.opens)
        val (window, start) = playback.shows.last()
        assertEquals("tt1", window.current.key)
        assertEquals(12_000L, start)
        assertEquals(2, playback.activations.size)
    }

    @Test
    fun watchNowTripAsksDetailToPlayOnLoad() = runTest {
        val viewModel = harness.start(this)
        val trips = mutableListOf<FeedDetailTrip>()
        backgroundScope.launch { viewModel.detailTrips.collect { trips += it } }

        viewModel.onIntent(TrailerFeedIntent.WatchNow)
        runCurrent()

        assertTrue(trips.single().playOnLoad)
        assertEquals(FeedActionKind.WATCH_NOW, session.actions.single())
        assertEquals(1, playback.parks)
    }

    @Test
    fun leavingWithoutATripClosesTheSessionAndReleasesThePlayer() = runTest {
        val viewModel = harness.start(this)

        viewModel.onScreenDisposed()
        runCurrent()

        assertEquals(1, session.closes)
        assertEquals(1, playback.releases)
        assertEquals(TrailerFeedUiState(), viewModel.uiState.value)

        viewModel.enter()
        runCurrent()
        assertEquals(2, session.opens)
    }

    @Test
    fun leavingPrewarmsTheNextFeed() = runTest {
        val viewModel = harness.start(this)
        assertEquals(0, session.prewarms)

        viewModel.leave()
        viewModel.leave()

        assertEquals(1, session.prewarms)
    }

    @Test
    fun enteringAPrewarmedFeedShowsItsCurrentTitleAtOnce() = runTest {
        val viewModel = harness.create()
        runCurrent()
        session.load(feedItems(3))
        runCurrent()
        assertTrue(playback.shows.isEmpty())

        viewModel.enter()
        runCurrent()

        assertEquals("tt0", playback.shows.single().first.current.key)
        assertFalse(viewModel.uiState.value.railHidden)
    }

    @Test
    fun appStopParksAndStartResumesWithoutReopening() = runTest {
        val viewModel = harness.start(this)
        playback.progress(positionMs = 5_000L, durationMs = 30_000L)
        runCurrent()

        viewModel.park()
        viewModel.park()
        viewModel.enter()
        runCurrent()

        assertEquals(1, playback.parks)
        assertEquals(1, session.opens)
        assertEquals(0, session.closes)
        assertEquals("tt0" to 5_000L, playback.shows.last().let { it.first.current.key to it.second })
    }

    @Test
    fun myListAddTeachesTheFeedAndRemoveDoesNot() = runTest {
        val viewModel = harness.start(this)
        val entry = slot<LibraryEntryInput>()
        viewModel.onIntent(TrailerFeedIntent.OpenButtons)

        viewModel.onIntent(TrailerFeedIntent.ToggleMyList)
        assertEquals(FeedMode.WATCH, viewModel.uiState.value.mode)
        runCurrent()
        coVerify { harness.repository.toggleDefault(capture(entry), any()) }
        assertEquals("tt0", entry.captured.itemId)
        assertEquals(FeedToast.ADDED, viewModel.uiState.value.toast)
        assertEquals(listOf(FeedActionKind.MY_LIST), session.actions)

        harness.inMyList.value = true
        runCurrent()
        assertTrue(viewModel.uiState.value.inMyList)
        viewModel.onIntent(TrailerFeedIntent.ToggleMyList)
        runCurrent()
        assertEquals(FeedToast.REMOVED, viewModel.uiState.value.toast)
        assertEquals(listOf(FeedActionKind.MY_LIST), session.actions)
    }

    @Test
    fun myListRemovalThatNeedsConfirmationChangesNothing() = runTest {
        harness.toggleResult = TrackingMembershipApplyResult(
            listOf(TrackingMembershipRemovalConfirmation(TrackingProviderId.TRAKT, emptySet()))
        )
        harness.inMyList.value = true
        val viewModel = harness.start(this)

        viewModel.onIntent(TrailerFeedIntent.ToggleMyList)
        runCurrent()

        assertNull(viewModel.uiState.value.toast)
        assertTrue(session.actions.isEmpty())
    }

    @Test
    fun notInterestedTeachesTheFeedAndReturnsToWatching() = runTest {
        val viewModel = harness.start(this)
        viewModel.onIntent(TrailerFeedIntent.OpenButtons)
        assertEquals(FeedMode.BUTTONS, viewModel.uiState.value.mode)

        viewModel.onIntent(TrailerFeedIntent.NotInterested)

        assertEquals(listOf(FeedActionKind.NOT_INTERESTED), session.actions)
        assertEquals(FeedMode.WATCH, viewModel.uiState.value.mode)
        assertEquals(FeedToast.NOT_INTERESTED, viewModel.uiState.value.toast)
    }

    @Test
    fun enteringOnAFreshQueueDiscardsWarmPreloadsFirst() = runTest {
        val viewModel = harness.create()
        runCurrent()

        viewModel.enter()

        assertEquals(listOf("discardWarm", "activate"), playback.calls.take(2))
    }

    @Test
    fun enteringOnAnAdoptedWarmQueueKeepsItsPreloads() = runTest {
        val viewModel = harness.create()
        session.load(feedItems(3))
        runCurrent()

        viewModel.enter()

        assertFalse("discardWarm" in playback.calls)
        assertEquals(listOf("activate", "show:tt0"), playback.calls.take(2))
    }
}
