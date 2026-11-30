package com.nuvio.tv.domain.feed.rank

/**
 * Applies the session's follow-up signals ([FeedSessionSignals.demotions]) to a ranked pool. For
 * now the pool passes through unchanged.
 */
class FeedFollowUpBias(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun apply(ranked: List<FeedScoredCandidate>, signals: FeedSessionSignals): List<FeedScoredCandidate> = ranked
}
