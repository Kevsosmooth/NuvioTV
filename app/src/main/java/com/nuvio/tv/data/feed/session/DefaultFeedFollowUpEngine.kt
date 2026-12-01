package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedFollowUpState
import com.nuvio.tv.domain.feed.rank.FeedFollowUpTrigger
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Follow-ups over a [FeedFollowUpState]. On a FOLLOW trigger it asks the first available related
 * source for titles like the current item (that item's Meta as the only seed), tags them with the
 * item's name and arms the state with them; a DEMOTE only asks for a replan. The state is guarded
 * by a lock that is never held across the fetch.
 */
class DefaultFeedFollowUpEngine @Inject constructor(
    private val sources: Set<@JvmSuppressWildcards FeedCandidateSource>,
    private val clock: FeedSessionClock
) : FeedFollowUpEngine {
    private val lock = Any()
    private val state = FeedFollowUpState()

    override suspend fun onEvent(event: FeedEvent, item: FeedItem, pool: List<FeedCandidate>): FeedFollowUpResult =
        when (synchronized(lock) { state.trigger(event) }) {
            FeedFollowUpTrigger.NONE -> FeedFollowUpResult.NONE
            FeedFollowUpTrigger.DEMOTE -> FeedFollowUpResult(extra = emptyList(), replan = true)
            FeedFollowUpTrigger.FOLLOW -> {
                val related = fetchRelated(item)
                synchronized(lock) { state.arm(item.candidate, related, pool) }
                FeedFollowUpResult(extra = related, replan = true)
            }
        }

    override fun onShown(candidate: FeedCandidate) {
        synchronized(lock) { state.onShown(candidate) }
    }

    override fun signals(visitStartMs: Long): FeedSessionSignals =
        synchronized(lock) { state.signals(visitStartMs) }

    /** Titles related to [item] from the first available related source; empty on a timeout or error. */
    private suspend fun fetchRelated(item: FeedItem): List<FeedCandidate> {
        val request = FeedSourceRequest(
            limit = FETCH_LIMIT,
            seeds = listOf(FeedSeed(item.meta, FeedWeights.DEFAULT.scoring.seedFinished, clock.now()))
        )
        return try {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                relatedSources().firstOrNull { it.isAvailable() }?.load(request)
            }.orEmpty().map { it.copy(followUpOf = item.meta.name) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun relatedSources(): List<FeedCandidateSource> =
        sources.filter { it.kind.isRelated }.sortedBy { it.kind.ordinal }

    internal companion object {
        const val FETCH_LIMIT = 12
        const val FETCH_TIMEOUT_MS = 4_000L
    }
}
