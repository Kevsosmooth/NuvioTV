package com.nuvio.tv.domain.feed.rank

/**
 * Applies the session's follow-up signals to a ranked pool: each title loses the largest
 * [FeedSessionSignals.demotions] entry over its aliases and the pool is re-sorted, best first.
 * Without demotions the pool passes through unchanged.
 */
class FeedFollowUpBias(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun apply(ranked: List<FeedScoredCandidate>, signals: FeedSessionSignals): List<FeedScoredCandidate> {
        val demotions = signals.demotions
        if (demotions.isEmpty()) return ranked
        return ranked
            .map { item ->
                val demotion = item.candidate.ids.maxOfOrNull { demotions[it] ?: 0.0 } ?: 0.0
                item.copy(score = item.score - demotion)
            }
            .sortedByDescending { it.score }
    }
}
