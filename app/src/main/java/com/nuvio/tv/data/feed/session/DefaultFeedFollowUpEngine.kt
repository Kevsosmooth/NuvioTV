package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedFollowUpState
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.session.FeedItem
import javax.inject.Inject

/** Follow-ups over a [FeedFollowUpState]. Fetches nothing for now, so no event changes the queue. */
class DefaultFeedFollowUpEngine @Inject constructor() : FeedFollowUpEngine {
    private val state = FeedFollowUpState()

    override suspend fun onEvent(event: FeedEvent, item: FeedItem, pool: List<FeedCandidate>): FeedFollowUpResult =
        FeedFollowUpResult.NONE

    override fun onShown(candidate: FeedCandidate) {
        state.onShown(candidate)
    }

    override fun signals(visitStartMs: Long): FeedSessionSignals = state.signals(visitStartMs)
}
