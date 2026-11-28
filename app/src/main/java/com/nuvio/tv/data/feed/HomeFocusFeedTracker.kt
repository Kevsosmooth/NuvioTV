package com.nuvio.tv.data.feed

import android.util.Log
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedWeights
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Teaches the trailer feed from Home: a title that keeps focus for the minimum dwell writes one
 * [FeedEvent.HomeFocus] with its genres. Moving focus before then cancels the pending write.
 * Does nothing when in-app trailer playback is off for this build.
 */
@Singleton
class HomeFocusFeedTracker internal constructor(
    private val profileStore: TrailerFeedProfileDataStore,
    private val scope: CoroutineScope,
    private val enabled: Boolean,
    private val learner: FeedLearner = FeedLearner()
) {
    @Inject
    constructor(profileStore: TrailerFeedProfileDataStore) : this(
        profileStore = profileStore,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + logFailures),
        enabled = AppFeaturePolicy.inAppTrailerPlaybackEnabled
    )

    private companion object {
        const val TAG = "HomeFocusFeedTracker"
        val logFailures = CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Home focus learning write failed", error)
        }
    }

    private val dwellMs = FeedWeights.DEFAULT.learning.homeFocusMinDwellMs
    private var focusedId: String? = null
    private var pending: Job? = null

    @Synchronized
    fun onFocus(itemId: String, genres: List<String>) {
        if (!enabled || itemId == focusedId) return
        focusedId = itemId
        pending?.cancel()
        pending = if (genres.isEmpty()) null else scope.launch {
            delay(dwellMs)
            profileStore.update { profile ->
                learner.apply(profile, FeedEvent.HomeFocus(genres = genres, dwellMs = dwellMs))
            }
        }
    }
}
