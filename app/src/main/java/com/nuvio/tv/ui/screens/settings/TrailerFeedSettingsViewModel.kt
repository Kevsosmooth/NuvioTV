package com.nuvio.tv.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.data.local.TrailerFeedSettingsDataStore
import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TrailerFeedSettingsUiState(
    val watchedMode: FeedWatchedMode = FeedWatchedMode.DEFAULT,
    val feed: TrailerFeedSettings = TrailerFeedSettings()
)

@HiltViewModel
class TrailerFeedSettingsViewModel @Inject constructor(
    private val trailerSettingsDataStore: TrailerSettingsDataStore,
    private val feedSettingsDataStore: TrailerFeedSettingsDataStore,
    private val feedProfileDataStore: TrailerFeedProfileDataStore
) : ViewModel() {

    val uiState: StateFlow<TrailerFeedSettingsUiState> = combine(
        trailerSettingsDataStore.settings,
        feedSettingsDataStore.settings
    ) { trailer, feed ->
        TrailerFeedSettingsUiState(watchedMode = trailer.feedWatchedMode, feed = feed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrailerFeedSettingsUiState())

    private val resetDoneEvents = Channel<Unit>(Channel.BUFFERED)

    /** Emits once each time the feed learning has been wiped. */
    val resetDone: Flow<Unit> = resetDoneEvents.receiveAsFlow()

    fun setWatchedMode(mode: FeedWatchedMode) {
        viewModelScope.launch { trailerSettingsDataStore.setFeedWatchedMode(mode) }
    }

    fun setAutoAdvance(enabled: Boolean) {
        viewModelScope.launch { feedSettingsDataStore.setAutoAdvance(enabled) }
    }

    fun setStartWithSound(enabled: Boolean) {
        viewModelScope.launch { feedSettingsDataStore.setStartWithSound(enabled) }
    }

    fun setCaptions(enabled: Boolean) {
        viewModelScope.launch { feedSettingsDataStore.setCaptions(enabled) }
    }

    fun setUpNextChip(enabled: Boolean) {
        viewModelScope.launch { feedSettingsDataStore.setUpNextChip(enabled) }
    }

    fun resetLearning() {
        viewModelScope.launch {
            feedProfileDataStore.reset()
            resetDoneEvents.send(Unit)
        }
    }
}
