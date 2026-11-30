package com.nuvio.tv.domain.feed.rank

/**
 * The creator-run placement rule of [FeedPageAssembler]: a title should not follow the last of
 * [recent] when both share a franchise or a director. For now every title passes.
 */
class FeedCreatorRunRule(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun ruleFor(recent: List<FeedCandidate>): (FeedCandidate) -> Boolean = { true }
}
