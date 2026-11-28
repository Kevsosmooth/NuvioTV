package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.player.feed.FeedPlayback
import com.nuvio.tv.data.local.TrailerFeedSettingsDataStore
import com.nuvio.tv.domain.feed.session.FeedSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val PREWARM_DELAY_MS = 3_000L

/** Titles warmed ahead of the first one: their artwork is cached and their trailer preloaded. */
private const val WARM_AHEAD = 1

/**
 * Activity-scoped. Once [prewarm] runs, every queue window is warmed: the player preloads its first
 * trailer and the artwork goes into the image cache, so opening the feed shows video at once. The
 * player ignores warm calls while the feed screen owns it.
 */
@HiltViewModel
class FeedPrewarmViewModel @Inject constructor(
    private val session: FeedSession,
    private val playback: FeedPlayback,
    private val artwork: FeedArtworkPrefetcher,
    private val settingsStore: TrailerFeedSettingsDataStore
) : ViewModel() {
    private var warming = false

    fun prewarm() {
        session.prewarm()
        if (warming) return
        warming = true
        viewModelScope.launch {
            val windows = session.state
                .map { feedWindowOf(it, behind = 0, ahead = WARM_AHEAD) }
                .distinctUntilChanged()
            val captions = settingsStore.settings.map { it.captions }.distinctUntilChanged()
            combine(windows, captions, ::Pair).collect { (window, captionsOn) ->
                if (window == null) return@collect
                artwork.prefetch(listOf(window.current) + window.next)
                playback.warm(window, captionsOn)
            }
        }
    }
}

/**
 * Warms the trailer feed in the background a few seconds after the app (or a new [profileId])
 * settles, so opening the feed finds its first titles resolved, their artwork cached and the first
 * trailer preloaded.
 */
@Composable
fun FeedPrewarmEffect(profileId: Int) {
    if (!AppFeaturePolicy.inAppTrailerPlaybackEnabled) return
    val viewModel: FeedPrewarmViewModel = hiltViewModel()
    LaunchedEffect(profileId) {
        delay(PREWARM_DELAY_MS)
        viewModel.prewarm()
    }
}
