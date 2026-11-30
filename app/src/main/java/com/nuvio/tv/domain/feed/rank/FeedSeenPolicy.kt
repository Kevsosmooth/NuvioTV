package com.nuvio.tv.domain.feed.rank

/**
 * Applies the seen ledger ([FeedProfile.seenLog]) to a ranked pool at plan time, counting only
 * entries from before [visitStartMs] so a visit never reacts to its own plays. For now the pool
 * passes through unchanged and is never short of fresh titles.
 */
class FeedSeenPolicy(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    now: () -> Long = System::currentTimeMillis
) {
    fun apply(
        ranked: List<FeedScoredCandidate>,
        profile: FeedProfile,
        visitStartMs: Long,
        wanted: Int
    ): FeedStagedRanking = FeedStagedRanking(ranked, freshShort = false)
}
