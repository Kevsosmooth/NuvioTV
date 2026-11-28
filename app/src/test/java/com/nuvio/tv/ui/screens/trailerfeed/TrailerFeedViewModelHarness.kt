package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.core.tracking.TrackingMembershipApplyResult
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.data.local.TrailerFeedSettingsDataStore
import com.nuvio.tv.domain.repository.LibraryRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

/**
 * A [TrailerFeedViewModel] over the fakes. Settings are a replaying flow so a test can hold back
 * the first emission ([initialSettings] = null) to check that playback waits for them.
 */
class TrailerFeedViewModelHarness(initialSettings: TrailerFeedSettings? = TrailerFeedSettings()) {
    val session = FakeFeedSession()
    val playback = FakeFeedPlayback()
    val settings = MutableSharedFlow<TrailerFeedSettings>(replay = 1)
    val inMyList = MutableStateFlow(false)
    var toggleResult = TrackingMembershipApplyResult()

    val repository = mockk<LibraryRepository> {
        every { isInLibrary(any(), any()) } returns inMyList
        coEvery { toggleDefault(any(), any()) } answers { toggleResult }
    }
    private val settingsStore = mockk<TrailerFeedSettingsDataStore> {
        every { settings } returns this@TrailerFeedViewModelHarness.settings
    }

    init {
        initialSettings?.let(settings::tryEmit)
    }

    fun create(): TrailerFeedViewModel = TrailerFeedViewModel(
        session = session,
        playback = playback,
        limits = FakeFeedDeviceLimits(),
        library = FeedLibraryActions(repository),
        settingsStore = settingsStore
    )

    /** A view model that entered the screen with [count] titles loaded and the first one current. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(scope: TestScope, count: Int = 5): TrailerFeedViewModel {
        val viewModel = create()
        scope.runCurrent()
        viewModel.enter()
        session.load(feedItems(count))
        scope.runCurrent()
        return viewModel
    }
}
