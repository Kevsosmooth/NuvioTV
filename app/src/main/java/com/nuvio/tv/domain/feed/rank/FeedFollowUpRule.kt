package com.nuvio.tv.domain.feed.rank

/**
 * The follow-up placement rule of [FeedPageAssembler]: while [FeedAssemblyContext.followUp] is in
 * force, the slot at [index] (0-based from the first slot being filled) goes to a boosted title,
 * and everyone passes once [remaining] holds none. For now every title passes.
 */
class FeedFollowUpRule(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun ruleFor(
        index: Int,
        remaining: List<FeedScoredCandidate>,
        context: FeedAssemblyContext
    ): (FeedCandidate) -> Boolean = { true }
}
