package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.data.local.TrailerFeedSettingsDataStore
import com.nuvio.tv.data.local.TrailerSettings
import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TrailerFeedSettingsViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val trailerSettings = MutableStateFlow(TrailerSettings())
    private val feedSettings = MutableStateFlow(TrailerFeedSettings())
    private val trailerStore = mockk<TrailerSettingsDataStore> {
        every { settings } returns trailerSettings
        coEvery { setFeedWatchedMode(any()) } coAnswers {
            trailerSettings.value = trailerSettings.value.copy(feedWatchedMode = firstArg())
        }
    }
    private val feedStore = mockk<TrailerFeedSettingsDataStore>(relaxed = true) {
        every { settings } returns feedSettings
    }
    private val profileStore = mockk<TrailerFeedProfileDataStore>(relaxed = true)

    private fun createViewModel() = TrailerFeedSettingsViewModel(trailerStore, feedStore, profileStore)

    @Test
    fun defaultsMatchTheSpec() = runTest {
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(FeedWatchedMode.HIDE_STARTED_OR_FINISHED, state.watchedMode)
        assertEquals(TrailerFeedSettings(true, true, false, false), state.feed)
    }

    @Test
    fun stateFollowsBothStores() = runTest {
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        trailerSettings.value = TrailerSettings(feedWatchedMode = FeedWatchedMode.SHOW_ALL)
        feedSettings.value = TrailerFeedSettings(autoAdvance = false, captions = true)
        runCurrent()

        assertEquals(FeedWatchedMode.SHOW_ALL, viewModel.uiState.value.watchedMode)
        assertEquals(TrailerFeedSettings(autoAdvance = false, captions = true), viewModel.uiState.value.feed)
    }

    @Test
    fun watchedModeWritesTheSyncedTrailerStore() = runTest {
        val viewModel = createViewModel()
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.setWatchedMode(FeedWatchedMode.HIDE_FINISHED)
        runCurrent()

        coVerify(exactly = 1) { trailerStore.setFeedWatchedMode(FeedWatchedMode.HIDE_FINISHED) }
        assertEquals(FeedWatchedMode.HIDE_FINISHED, viewModel.uiState.value.watchedMode)
    }

    @Test
    fun togglesWriteTheFeedStore() = runTest {
        val viewModel = createViewModel()

        viewModel.setAutoAdvance(false)
        viewModel.setStartWithSound(false)
        viewModel.setCaptions(true)
        viewModel.setUpNextChip(true)
        runCurrent()

        coVerify(exactly = 1) { feedStore.setAutoAdvance(false) }
        coVerify(exactly = 1) { feedStore.setStartWithSound(false) }
        coVerify(exactly = 1) { feedStore.setCaptions(true) }
        coVerify(exactly = 1) { feedStore.setUpNextChip(true) }
    }

    @Test
    fun resetWipesTheProfileThenSignalsDone() = runTest {
        val viewModel = createViewModel()

        viewModel.resetLearning()
        runCurrent()

        coVerify(exactly = 1) { profileStore.reset() }
        assertEquals(Unit, viewModel.resetDone.first())
    }
}
