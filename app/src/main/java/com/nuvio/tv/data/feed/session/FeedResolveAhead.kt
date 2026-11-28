package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.session.FeedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Resolve-ahead lookups of one feed session, keyed by [feedLookupId]. At most [MAX_IN_FLIGHT]
 * resolver calls run at once; finished results stay cached for the session, so a title that leaves
 * the plan and comes back is not looked up twice. A failed or trailer-less title resolves to null.
 *
 * Not thread-safe: the session calls everything except awaiting a returned [Deferred] under its
 * queue lock.
 */
class FeedResolveAhead(
    private val resolver: FeedItemResolver,
    private val scope: CoroutineScope,
    private val maxHeight: Int
) {
    private val lookups = HashMap<String, Deferred<FeedItem?>>()
    private val permits = Semaphore(MAX_IN_FLIGHT)

    /** The lookup of [candidate], started when it is not running or cached yet. */
    fun lookupFor(candidate: FeedCandidate): Deferred<FeedItem?> =
        lookups.getOrPut(feedLookupId(candidate)) {
            scope.async { permits.withPermit { resolveSafely(candidate) } }
        }

    /** Starts the first [MAX_IN_FLIGHT] of [planned] and cancels running lookups no longer planned. */
    fun prefetch(planned: List<FeedCandidate>) {
        val wanted = planned.take(MAX_IN_FLIGHT)
        val wantedKeys = wanted.mapTo(HashSet(), ::feedLookupId)
        lookups.entries.removeAll { (key, lookup) ->
            val stale = lookup.isActive && key !in wantedKeys
            if (stale) lookup.cancel()
            stale
        }
        wanted.forEach(::lookupFor)
    }

    fun cancelAll() {
        lookups.values.forEach { it.cancel() }
        lookups.clear()
    }

    private suspend fun resolveSafely(candidate: FeedCandidate): FeedItem? = try {
        resolver.resolve(candidate, maxHeight)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    companion object {
        const val MAX_IN_FLIGHT = 2
    }
}
