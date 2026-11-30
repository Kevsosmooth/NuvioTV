package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.session.FeedItem

/** What a feed event produced: [extra] titles to offer the pool, and whether to [replan] the queue ahead. */
data class FeedFollowUpResult(
    val extra: List<FeedCandidate>,
    val replan: Boolean
) {
    companion object {
        val NONE = FeedFollowUpResult(extra = emptyList(), replan = false)
    }
}

/**
 * The data side of follow-ups for one feed session. [onEvent] gets each learned feed event with the
 * current [item] and the session's candidate [pool], and may fetch titles related to that item;
 * [onShown] gets each trailer that becomes current; [signals] is what the next plan sees.
 */
interface FeedFollowUpEngine {
    suspend fun onEvent(event: FeedEvent, item: FeedItem, pool: List<FeedCandidate>): FeedFollowUpResult

    fun onShown(candidate: FeedCandidate)

    fun signals(visitStartMs: Long): FeedSessionSignals
}
