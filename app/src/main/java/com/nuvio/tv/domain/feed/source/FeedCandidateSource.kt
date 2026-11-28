package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind

/**
 * One page request to a source. [limit] is the source's quota for this page (a cap, not a promise);
 * [pageIndex] is 0 for the first page of a feed session; [seeds] feed related sources;
 * [preferredGenres] are the viewer's top normalised genres (empty while unknown) for
 * discover-by-genre; [excludeIds] are lowercase aliases already queued, hidden or watched.
 */
data class FeedSourceRequest(
    val limit: Int,
    val pageIndex: Int = 0,
    val seeds: List<FeedSeed> = emptyList(),
    val preferredGenres: List<String> = emptyList(),
    val excludeIds: Set<String> = emptySet()
)

/** A plug-in supplier of feed candidates (add-on catalogs, My List, TMDB, Trakt, Simkl). */
interface FeedCandidateSource {
    val kind: FeedSourceKind

    /** False when the source cannot serve right now (no key, logged out, disabled). */
    suspend fun isAvailable(): Boolean

    suspend fun load(request: FeedSourceRequest): List<FeedCandidate>
}
