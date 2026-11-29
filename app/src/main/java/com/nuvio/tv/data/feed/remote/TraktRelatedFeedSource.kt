package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.repository.TraktAuthService
import com.nuvio.tv.data.repository.TraktRelatedService
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TraktRelatedFeedSource"

/**
 * Trakt related titles for the page's seeds, through TraktRelatedService (cached 10 min per seed).
 * Trakt items carry their own genres; any without inherit the seed's.
 */
@Singleton
class TraktRelatedFeedSource @Inject constructor(
    private val traktRelatedService: TraktRelatedService,
    private val traktAuthService: TraktAuthService,
    private val traktAuthDataStore: TraktAuthDataStore
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.RELATED_TRAKT

    override suspend fun isAvailable(): Boolean =
        traktAuthService.hasRequiredCredentials() && traktAuthDataStore.isAuthenticated.first()

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0 || request.seeds.isEmpty() || !isAvailable()) return emptyList()
        return loadRelatedFeedCandidates(kind, request, TAG) { seed ->
            traktRelatedService.getRelated(meta = seed.meta)
        }
    }
}
