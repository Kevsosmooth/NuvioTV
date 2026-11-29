package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.data.simkl.SimklAuthRepository
import com.nuvio.tv.data.simkl.SimklRelatedService
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SimklRelatedFeedSource"

/**
 * Simkl related titles for the page's seeds, through SimklRelatedService (cached 10 min per seed).
 * Simkl related items carry no genres, so every item inherits its seed's genres (marked inherited).
 * The detail call itself needs no login, but the feed only uses Simkl for a connected account.
 */
@Singleton
class SimklRelatedFeedSource @Inject constructor(
    private val simklRelatedService: SimklRelatedService,
    private val simklAuthRepository: SimklAuthRepository
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.RELATED_SIMKL

    override suspend fun isAvailable(): Boolean =
        simklAuthRepository.hasRequiredCredentials() && simklAuthRepository.state.value.isAuthenticated

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0 || request.seeds.isEmpty() || !isAvailable()) return emptyList()
        return loadRelatedFeedCandidates(kind, request, TAG) { seed ->
            simklRelatedService.getRelated(meta = seed.meta)
        }
    }
}
