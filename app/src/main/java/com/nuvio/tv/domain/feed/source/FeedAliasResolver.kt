package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedCandidate

/**
 * Widens candidate aliases (for example `tmdb:N` -> IMDb id) so dedupe, hidden and watched checks
 * catch the same title arriving under another id. Run on the top of the ranked list only (the
 * recipe resolves the top 40), then re-run dedupe, hidden and watched filtering.
 *
 * Contract: returns one candidate per input, in the same order, each with `ids` a superset of the
 * input's (lowercase); a candidate that cannot be resolved comes back unchanged.
 */
interface FeedAliasResolver {
    suspend fun resolve(candidates: List<FeedCandidate>): List<FeedCandidate>
}
