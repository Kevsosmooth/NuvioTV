package com.nuvio.tv.domain.feed.rank

/**
 * The follow-up placement rule of [FeedPageAssembler]: while [FeedAssemblyContext.followUp] is in
 * force, the slot at [index] (0-based from the first slot being filled) goes to a boosted title.
 * Boosted titles already pinned in [FeedAssemblyContext.previous] use up slots of the window, and everyone passes past the
 * window or once [remaining] holds no such title.
 */
class FeedFollowUpRule(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun ruleFor(
        index: Int,
        remaining: List<FeedScoredCandidate>,
        context: FeedAssemblyContext
    ): (FeedCandidate) -> Boolean {
        val boost = context.followUp ?: return PASS
        val pinnedBoosted = context.previous.count { it.sharesAliasWith(boost.ids) }
        if (index >= boost.slotsLeft - pinnedBoosted) return PASS
        val wanted: (FeedCandidate) -> Boolean = { it.sharesAliasWith(boost.ids) }
        if (remaining.none { wanted(it.candidate) }) return PASS
        return wanted
    }

    private companion object {
        val PASS: (FeedCandidate) -> Boolean = { true }
    }
}
