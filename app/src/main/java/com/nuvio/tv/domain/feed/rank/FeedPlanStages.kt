package com.nuvio.tv.domain.feed.rank

/**
 * What one feed visit knows besides the profile: when it started ([visitStartMs], epoch ms; the
 * seen ledger only counts entries from before it), the follow-up boost in force, and session-only
 * score demotions by alias.
 */
data class FeedSessionSignals(
    val visitStartMs: Long,
    val followUp: FeedFollowUpBoost?,
    val demotions: Map<String, Double>
)

/** A ranked pool after the plan stages; [freshShort] says too few unseen titles were left. */
data class FeedStagedRanking(
    val ranked: List<FeedScoredCandidate>,
    val freshShort: Boolean
)

/**
 * The stages between ranking and assembly, in order: the seen-ledger policy ([FeedSeenPolicy]),
 * then the follow-up bias ([FeedFollowUpBias]). [wanted] is how many titles the plan will fill.
 */
class FeedPlanStages(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    now: () -> Long = System::currentTimeMillis
) {
    private val seenPolicy = FeedSeenPolicy(feedWeights, now)
    private val followUpBias = FeedFollowUpBias(feedWeights)

    fun apply(
        ranked: List<FeedScoredCandidate>,
        profile: FeedProfile,
        signals: FeedSessionSignals,
        wanted: Int
    ): FeedStagedRanking {
        val seen = seenPolicy.apply(ranked, profile, signals.visitStartMs, wanted)
        return seen.copy(ranked = followUpBias.apply(seen.ranked, signals))
    }
}
