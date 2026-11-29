package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.session.FeedItem

/** Turns a planned title into a playable feed item, or null when it has no usable trailer. */
interface FeedItemResolver {
    suspend fun resolve(candidate: FeedCandidate, maxHeight: Int): FeedItem?
}

/**
 * The id a title is looked up by, in alias order: its first IMDb alias, else its first alias that
 * is not a TMDB one (an add-on id), else its first alias (`tmdb:N`). Candidates always carry at
 * least one alias. Also the key of the resolve-ahead cache.
 */
fun feedLookupId(candidate: FeedCandidate): String =
    candidate.ids.firstOrNull { it.startsWith(IMDB_PREFIX) }
        ?: candidate.ids.firstOrNull { !it.startsWith(TMDB_PREFIX) }
        ?: candidate.ids.first()

private const val IMDB_PREFIX = "tt"
private const val TMDB_PREFIX = "tmdb:"
