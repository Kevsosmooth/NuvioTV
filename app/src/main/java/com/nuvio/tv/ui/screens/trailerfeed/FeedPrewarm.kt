package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.domain.feed.session.FeedSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import javax.inject.Inject

private const val PREWARM_DELAY_MS = 3_000L

@HiltViewModel
class FeedPrewarmViewModel @Inject constructor(private val session: FeedSession) : ViewModel() {
    fun prewarm() = session.prewarm()
}

/**
 * Warms the trailer feed in the background a few seconds after the app (or a new [profileId])
 * settles, so opening the feed finds its first titles already resolved.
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
