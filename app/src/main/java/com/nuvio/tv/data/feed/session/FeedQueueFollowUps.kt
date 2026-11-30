package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedMixRequest
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.session.FeedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The follow-up hooks of one [FeedSessionQueue] over its [engine]: each learned event goes to the
 * engine with the pool as it is; titles it finds are screened like a page outside the queue
 * [mutex], then offered to the pool and the queue re-plans under it.
 *
 * [pageRequestLocked] and [replanLocked] are the queue's own and run under [mutex]; [wake] starts
 * the queue's pump. A failing engine only costs that follow-up, like a failing source.
 */
internal class FeedQueueFollowUps(
    private val engine: FeedFollowUpEngine,
    private val pool: FeedSessionPool,
    private val mutex: Mutex,
    private val pageRequestLocked: () -> FeedMixRequest,
    private val replanLocked: () -> Unit,
    private val wake: () -> Unit
) {
    /** A trailer became current. */
    fun onShown(candidate: FeedCandidate) = engine.onShown(candidate)

    /** What the next plan sees for a visit that started at [visitStartMs]. */
    fun signals(visitStartMs: Long): FeedSessionSignals = engine.signals(visitStartMs)

    /** Runs the follow-up of [event] about [item]: offers what the engine found and re-plans when asked. */
    suspend fun onEvent(event: FeedEvent, item: FeedItem) {
        val known = mutex.withLock { pool.candidates() }
        val result = resultOf(event, item, known)
        if (result.extra.isEmpty() && !result.replan) return
        val offered = if (result.extra.isEmpty()) {
            emptyList()
        } else {
            pool.fetchOffer(result.extra, mutex.withLock { pageRequestLocked() })
        }
        mutex.withLock {
            pool.offer(offered)
            replanLocked()
        }
        wake()
    }

    private suspend fun resultOf(event: FeedEvent, item: FeedItem, known: List<FeedCandidate>): FeedFollowUpResult =
        try {
            engine.onEvent(event, item, known)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            FeedFollowUpResult.NONE
        }
}
