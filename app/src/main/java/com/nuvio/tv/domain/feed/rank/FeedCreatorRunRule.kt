package com.nuvio.tv.domain.feed.rank

/**
 * The creator-run placement rule of [FeedPageAssembler]: a title may not follow the last of
 * [recent] when both share a known franchise or a director (names compared like affinity keys).
 * Titles without those facts always pass.
 */
class FeedCreatorRunRule(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun ruleFor(recent: List<FeedCandidate>): (FeedCandidate) -> Boolean {
        val last = recent.lastOrNull() ?: return { true }
        val franchise = last.franchise
        val directors = directorsOf(last)
        if (franchise == null && directors.isEmpty()) return { true }
        return { candidate ->
            (franchise == null || candidate.franchise != franchise) && directorsOf(candidate).none { it in directors }
        }
    }

    private fun directorsOf(candidate: FeedCandidate): Set<String> =
        candidate.directors.filter(String::isNotBlank).mapTo(HashSet(), FeedAffinityKeys::normalName)
}
